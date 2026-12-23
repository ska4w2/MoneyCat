package io.github.localledger.capture;

import android.accessibilityservice.AccessibilityService;
import android.graphics.Rect;
import android.os.Build;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** 有界 BFS，只复制文本/类名/viewId/位置；不保留 NodeInfo。 */
public final class NodeSnapshotter {
    private static final int MAX_NODES = 180;
    private static final int MAX_DEPTH = 12;
    private static final int MAX_TEXT_CHARS = 6_000;
    private static final int MAX_TEXT_NODES = 80;
    private static final int MAX_CLASSES = 32;
    private static final int MAX_IDS = 40;
    private static final int MAX_TARGET_WINDOWS = 4;

    private NodeSnapshotter() {
    }

    /** 旧入口保留给旧调用；真实采集应使用 captureWindows 验证前台主窗口。 */
    public static PageSnapshot capture(AccessibilityService service, String packageName,
                                       String className, String eventText) {
        long now = System.currentTimeMillis();
        AccessibilityNodeInfo root = null;
        try {
            root = service.getRootInActiveWindow();
            if (root == null) {
                return empty(packageName, className, className, eventText, now, -1, 0, 0);
            }
            if (root.getPackageName() == null || !packageName.equals(root.getPackageName().toString())) {
                return empty(packageName, className, className, eventText, now, -1, 0, 0);
            }
            Rect rect = new Rect();
            root.getBoundsInScreen(rect);
            int id = root.getWindowId();
            return snapshotNode(root, true, packageName, className, eventText, className,
                    id, Math.max(0, rect.width()), Math.max(0, rect.height()), now);
        } catch (Exception ex) {
            return empty(packageName, className, className, eventText, now, -1, 0, 0);
        } finally {
            // snapshotNode 已经回收 root；只有提前返回时 root 仍归本方法所有。
            if (root != null) {
                try {
                    root.recycle();
                } catch (Exception ignored) {
                    // API 33+ recycle 为 no-op；提前返回场景可能已回收，重复无副作用。
                }
            }
        }
    }

    /**
     * 读取可交互目标窗口。目标包必须至少有一个 active/focused 窗口；从目标包的所有可见根中
     * 选面积最大者（同面积优先 active/focused），绝不因 rootInActiveWindow 是浮层而误判。
     * eventSourceRoot 是绑定服务借给本次读取的节点，本方法不回收它。
     */
    public static WindowSurvey captureWindows(AccessibilityService service, String packageName,
                                               String eventClassName, String eventText,
                                               String activityClass, AccessibilityNodeInfo eventSourceRoot) {
        long now = System.currentTimeMillis();
        String cls = activityClass == null ? "" : activityClass;
        List<WindowCandidate> candidates = new ArrayList<>();
        Set<Integer> candidateIds = new HashSet<>();
        boolean targetForeground = false;
        AccessibilityNodeInfo sourceRoot = eventSourceRoot;
        int sourceWindowId = -1;
        String sourcePackage = "";
        if (sourceRoot != null) {
            try {
                sourceWindowId = sourceRoot.getWindowId();
                CharSequence pkg = sourceRoot.getPackageName();
                sourcePackage = pkg == null ? "" : pkg.toString();
            } catch (Exception ignored) {
                sourceRoot = null;
            }
        }

        try {
            List<AccessibilityWindowInfo> windows = service.getWindows();
            if (windows != null) {
                for (AccessibilityWindowInfo window : windows) {
                    if (window == null) continue;
                    AccessibilityNodeInfo root = null;
                    try {
                        int id = window.getId();
                        Rect rect = new Rect();
                        window.getBoundsInScreen(rect);
                        int type = window.getType();
                        boolean active = window.isActive();
                        boolean focused = window.isFocused();
                        root = window.getRoot();
                        if (root == null) continue;
                        CharSequence packageValue = root.getPackageName();
                        String rootPackage = packageValue == null ? "" : packageValue.toString();
                        if (!packageName.equals(rootPackage)) {
                            recycle(root);
                            root = null;
                            continue;
                        }
                        if (active || focused) targetForeground = true;
                        if (candidates.size() < MAX_TARGET_WINDOWS) {
                            candidates.add(new WindowCandidate(root, true, id, type, active, focused,
                                    rect.left, rect.top, rect.right, rect.bottom));
                            candidateIds.add(id);
                            root = null; // 所有权交给 candidate
                        } else {
                            recycle(root);
                            root = null;
                        }
                    } catch (Exception ignored) {
                        if (root != null) recycle(root);
                    }
                }
            }

            if (sourceRoot != null && packageName.equals(sourcePackage) && sourceWindowId > 0
                    && !candidateIds.contains(sourceWindowId) && candidates.size() < MAX_TARGET_WINDOWS) {
                Rect rect = new Rect();
                sourceRoot.getBoundsInScreen(rect);
                boolean knownTargetWindow = false;
                int type = 0;
                boolean active = false;
                boolean focused = false;
                if (windows != null) {
                    for (AccessibilityWindowInfo window : windows) {
                        if (window == null || window.getId() != sourceWindowId) continue;
                        knownTargetWindow = true;
                        type = window.getType();
                        active = window.isActive();
                        focused = window.isFocused();
                        window.getBoundsInScreen(rect);
                        break;
                    }
                }
                if (!knownTargetWindow) {
                    // 事件来源本身来自目标包（入口已包名过滤）；没有窗口清单时将其作为
                    // 单个回退候选并允许读取，但后续截图仍必须通过窗口清单验证。
                    active = true;
                }
                if (active || focused) targetForeground = true;
                candidates.add(new WindowCandidate(sourceRoot, false, sourceWindowId, type, active,
                        focused, rect.left, rect.top, rect.right, rect.bottom));
            }

            if (candidates.isEmpty()) {
                AccessibilityNodeInfo activeRoot = null;
                try {
                    activeRoot = service.getRootInActiveWindow();
                    if (activeRoot != null) {
                        CharSequence pkg = activeRoot.getPackageName();
                        if (pkg != null && packageName.equals(pkg.toString())) {
                            Rect rect = new Rect();
                            activeRoot.getBoundsInScreen(rect);
                            int id = activeRoot.getWindowId();
                            candidates.add(new WindowCandidate(activeRoot, true, id,
                                    AccessibilityWindowInfo.TYPE_APPLICATION, true, true,
                                    rect.left, rect.top, rect.right, rect.bottom));
                            activeRoot = null; // ownership to candidate
                            targetForeground = true;
                        }
                    }
                } catch (Exception ignored) {
                    // 忽略无法读取的 active root
                } finally {
                    if (activeRoot != null) recycle(activeRoot);
                }
            }
        } catch (Exception ignored) {
            // getWindows 对不支持/OEM 异常时退到 source/active root 候选
        }

        if (candidates.isEmpty()) {
            return WindowSurvey.none(Collections.<CaptureWindowInfo>emptyList(), targetForeground,
                    targetForeground ? "no_target_root" : "target_not_foreground");
        }

        Collections.sort(candidates, new Comparator<WindowCandidate>() {
            @Override
            public int compare(WindowCandidate a, WindowCandidate b) {
                int byArea = Integer.compare(b.area(), a.area());
                if (byArea != 0) return byArea;
                return Boolean.compare(b.active || b.focused, a.active || a.focused);
            }
        });

        List<SnapshotCandidate> snapshots = new ArrayList<>();
        try {
            for (WindowCandidate c : candidates) {
                PageSnapshot snap = snapshotNode(c.root, c.owned, packageName, eventClassName,
                        eventText, cls, c.windowId, Math.max(0, c.right - c.left),
                        Math.max(0, c.bottom - c.top), now);
                snapshots.add(new SnapshotCandidate(snap, c));
            }
        } finally {
            for (WindowCandidate c : candidates) {
                if (c.owned) recycle(c.root);
            }
        }

        SnapshotCandidate selected = null;
        for (SnapshotCandidate c : snapshots) {
            if (selected == null || c.candidate.area() > selected.candidate.area()) selected = c;
        }
        List<CaptureWindowInfo> infos = new ArrayList<>();
        for (SnapshotCandidate s : snapshots) {
            PageSnapshot p = s.page;
            WindowCandidate c = s.candidate;
            infos.add(new CaptureWindowInfo(c.windowId, packageName, c.type, c.active, c.focused,
                    c.left, c.top, c.right, c.bottom, p.nodeCount, p.treeText.length(), p.getTextEmpty,
                    s == selected));
        }
        if (!targetForeground || selected == null) {
            return WindowSurvey.none(infos, targetForeground, targetForeground ? "no_snapshot" : "target_not_foreground");
        }
        return new WindowSurvey(selected.page, infos, true, "ok");
    }

    private static PageSnapshot snapshotNode(AccessibilityNodeInfo root, boolean recycleRoot,
                                              String packageName, String className, String eventText,
                                              String activityClass, int windowId, int windowWidth,
                                              int windowHeight, long now) {
        ArrayDeque<Frame> queue = new ArrayDeque<>();
        queue.add(new Frame(root, 0));
        Set<String> classNames = new LinkedHashSet<>();
        Set<String> viewIds = new LinkedHashSet<>();
        List<PageSnapshot.TextNode> textNodes = new ArrayList<>();
        StringBuilder tree = new StringBuilder();
        boolean sawGetText = false;
        int nodes = 0;
        int sensitive = 0;
        int sensitiveEmpty = 0;

        try {
            while (!queue.isEmpty() && nodes < MAX_NODES) {
                Frame frame = queue.removeFirst();
                AccessibilityNodeInfo node = frame.node;
                // 根节点所有权始终留在调用方（capture/captureWindows 的 finally），
                // 这里只回收 BFS 过程中新建的子节点，避免二次 recycle。
                boolean recycle = frame.depth != 0;
                nodes++;
                if (frame.depth < MAX_DEPTH) {
                    for (int i = 0; i < node.getChildCount(); i++) {
                        AccessibilityNodeInfo child = null;
                        try {
                            child = node.getChild(i);
                            if (child != null) queue.addLast(new Frame(child, frame.depth + 1));
                        } catch (Exception ignored) {
                            // 节点被系统回收时跳过该子树
                        }
                    }
                }
                try {
                    CharSequence classNameValue = node.getClassName();
                    String nodeClass = classNameValue == null ? "" : classNameValue.toString();
                    if (!nodeClass.isEmpty() && classNames.size() < MAX_CLASSES) classNames.add(nodeClass);
                    CharSequence viewId = node.getViewIdResourceName();
                    String idValue = viewId == null ? "" : viewId.toString();
                    if (!idValue.isEmpty() && viewIds.size() < MAX_IDS) viewIds.add(idValue);
                    if (Build.VERSION.SDK_INT >= 34 && node.isAccessibilityDataSensitive()) {
                        sensitive++;
                        CharSequence sensitiveText = node.getText();
                        if (sensitiveText == null || sensitiveText.length() == 0) sensitiveEmpty++;
                    }
                    if (node.isPassword()) continue;
                    CharSequence text = node.getText();
                    CharSequence description = null;
                    if (text == null || text.length() == 0) {
                        try {
                            description = node.getContentDescription();
                        } catch (Exception ignored) {
                            description = null;
                        }
                    }
                    boolean hasGetText = text != null && text.length() > 0;
                    if (hasGetText) sawGetText = true;
                    CharSequence shown = hasGetText ? text : description;
                    if (shown == null || shown.length() == 0) continue;
                    String display = shown.toString().trim();
                    if (display.isEmpty()) continue;
                    if (tree.length() < MAX_TEXT_CHARS) {
                        int room = MAX_TEXT_CHARS - tree.length();
                        tree.append(display.length() > room ? display.substring(0, room) : display).append('\n');
                    }
                    if (textNodes.size() < MAX_TEXT_NODES) {
                        Rect rect = new Rect();
                        try {
                            node.getBoundsInScreen(rect);
                        } catch (Exception ignored) {
                            rect.setEmpty();
                        }
                        // 优先保留真正 getText() 的内容；contentDescription 只作补充。
                        textNodes.add(new PageSnapshot.TextNode(display, idValue, nodeClass,
                                rect.left, rect.top, rect.right, rect.bottom));
                    }
                } catch (Exception ignored) {
                    // 忽略已失效节点
                } finally {
                    if (recycle) recycle(node);
                }
            }
        } catch (Exception ignored) {
            // 返回已读取的部分，节点在 finally 中回收
        }
        String treeText = tree.length() > MAX_TEXT_CHARS
                ? tree.substring(0, MAX_TEXT_CHARS) : tree.toString();
        return new PageSnapshot(packageName, className, new ArrayList<>(classNames),
                new ArrayList<>(viewIds), eventText, treeText, !sawGetText,
                nodes, sensitive, sensitiveEmpty, now, textNodes, activityClass,
                windowId, windowWidth, windowHeight);
    }

    private static void recycle(AccessibilityNodeInfo node) {
        if (node == null) return;
        try {
            node.recycle();
        } catch (Exception ignored) {
            // API 33+ recycle 为 no-op
        }
    }

    private static PageSnapshot empty(String packageName, String className, String activityClass,
                                      String eventText, long now, int windowId, int width, int height) {
        return new PageSnapshot(packageName, className, null, null, eventText,
                "", true, 0, 0, 0, now, null, activityClass, windowId, width, height);
    }

    private static final class Frame {
        final AccessibilityNodeInfo node;
        final int depth;

        Frame(AccessibilityNodeInfo node, int depth) {
            this.node = node;
            this.depth = depth;
        }
    }

    private static final class WindowCandidate {
        final AccessibilityNodeInfo root;
        final boolean owned;
        final int windowId;
        final int type;
        final boolean active;
        final boolean focused;
        final int left, top, right, bottom;

        WindowCandidate(AccessibilityNodeInfo root, boolean owned, int windowId, int type,
                        boolean active, boolean focused, int left, int top, int right, int bottom) {
            this.root = root;
            this.owned = owned;
            this.windowId = windowId;
            this.type = type;
            this.active = active;
            this.focused = focused;
            this.left = left;
            this.top = top;
            this.right = right;
            this.bottom = bottom;
        }

        int area() {
            return Math.max(0, right - left) * Math.max(0, bottom - top);
        }
    }

    private static final class SnapshotCandidate {
        final PageSnapshot page;
        final WindowCandidate candidate;

        SnapshotCandidate(PageSnapshot page, WindowCandidate candidate) {
            this.page = page;
            this.candidate = candidate;
        }
    }
}

package io.github.localledger.capture;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** 只读页面快照；不持有 NodeInfo，避免系统回收后悬空。 */
public final class PageSnapshot {
    public final String packageName;
    /** 触发本次事件/检测的窗口类名，保留用于旧调用与诊断。 */
    public final String className;
    /** 当前真实 Activity 或最近可验证的页面类名；主窗口 root 类不作页面凭据。 */
    public final String activityClass;
    public final List<String> classNames;
    public final List<String> keyViewIds;
    public final String eventText;
    public final String treeText;
    public final boolean getTextEmpty;
    public final int nodeCount;
    public final int sensitiveNodeCount;
    public final int sensitiveEmptyCount;
    public final long capturedAtEpoch;
    public final List<TextNode> textNodes;
    /** 对应 AccessibilityWindowInfo.getId()；旧构造/测试为 -1。 */
    public final int windowId;
    public final int windowWidth;
    public final int windowHeight;

    /** 单节点文本与屏幕位置；只复制数据，不持有 AccessibilityNodeInfo。 */
    public static final class TextNode {
        public final String text;
        public final String viewId;
        public final String className;
        public final int left;
        public final int top;
        public final int right;
        public final int bottom;

        public TextNode(String text, String viewId, String className,
                        int left, int top, int right, int bottom) {
            this.text = text == null ? "" : text;
            this.viewId = viewId == null ? "" : viewId;
            this.className = className == null ? "" : className;
            this.left = left;
            this.top = top;
            this.right = right;
            this.bottom = bottom;
        }
    }

    public PageSnapshot(String packageName,
                        String className,
                        List<String> classNames,
                        List<String> keyViewIds,
                        String eventText,
                        String treeText,
                        boolean getTextEmpty,
                        int nodeCount,
                        int sensitiveNodeCount,
                        int sensitiveEmptyCount,
                        long capturedAtEpoch) {
        this(packageName, className, classNames, keyViewIds, eventText, treeText, getTextEmpty,
                nodeCount, sensitiveNodeCount, sensitiveEmptyCount, capturedAtEpoch,
                Collections.<TextNode>emptyList(), className, -1, 0, 0);
    }

    public PageSnapshot(String packageName,
                        String className,
                        List<String> classNames,
                        List<String> keyViewIds,
                        String eventText,
                        String treeText,
                        boolean getTextEmpty,
                        int nodeCount,
                        int sensitiveNodeCount,
                        int sensitiveEmptyCount,
                        long capturedAtEpoch,
                        List<TextNode> textNodes,
                        String activityClass,
                        int windowId,
                        int windowWidth,
                        int windowHeight) {
        this.packageName = safe(packageName);
        this.className = safe(className);
        this.activityClass = safe(activityClass);
        this.classNames = immutable(classNames);
        this.keyViewIds = immutable(keyViewIds);
        this.eventText = safe(eventText);
        this.treeText = safe(treeText);
        this.getTextEmpty = getTextEmpty;
        this.nodeCount = nodeCount;
        this.sensitiveNodeCount = sensitiveNodeCount;
        this.sensitiveEmptyCount = sensitiveEmptyCount;
        this.capturedAtEpoch = capturedAtEpoch;
        this.textNodes = immutableNodes(textNodes);
        this.windowId = windowId;
        this.windowWidth = windowWidth;
        this.windowHeight = windowHeight;
    }

    public String allText() {
        String tree = treeText.trim();
        String event = eventText.trim();
        if (tree.isEmpty()) return event;
        if (event.isEmpty() || tree.contains(event)) return tree;
        return tree + "\n" + event;
    }

    public String effectiveActivityClass() {
        if (!activityClass.trim().isEmpty()) return activityClass;
        return className;
    }

    public boolean empty() {
        return allText().trim().isEmpty();
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    private static List<String> immutable(List<String> values) {
        return values == null ? Collections.emptyList() : Collections.unmodifiableList(new ArrayList<>(values));
    }

    private static List<TextNode> immutableNodes(List<TextNode> values) {
        if (values == null) return Collections.emptyList();
        List<TextNode> copy = new ArrayList<>();
        for (TextNode value : values) {
            if (value != null && !value.text.trim().isEmpty()) copy.add(value);
        }
        return Collections.unmodifiableList(copy);
    }
}

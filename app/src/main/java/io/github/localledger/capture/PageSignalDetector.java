package io.github.localledger.capture;

import io.github.localledger.config.RuleConfig;
import io.github.localledger.util.AmountParser;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * 支付结果页门控。必须同时满足：顶部的完整成功标题、附近的正金额、至少一类结果页辅助结构；
 * 仅出现“支付成功/转账成功”等字样、只有 Activity 名、或空树，都不能触发 OCR/记账。
 */
public final class PageSignalDetector {

    public PageSignal detect(PageSnapshot snapshot) {
        if (snapshot == null) return PageSignal.none("", "no_snapshot");
        return detect(snapshot, snapshot.effectiveActivityClass());
    }

    /** 用已绑定到主窗口的 Activity 类做门控；OCR 也走同一套结构化判定。 */
    public PageSignal detect(PageSnapshot snapshot, String activityClass) {
        if (snapshot == null) return PageSignal.none("", "no_snapshot");
        String activity = activityClass == null ? "" : activityClass;
        if (CapturePolicy.isChatActivity(activity, null)) {
            return PageSignal.none(activity, "chat_activity");
        }
        return detectStructured(snapshot.allText(), activity, snapshot.empty(),
                snapshot.textNodes, snapshot.windowHeight);
    }

    /** 供 OCR 与旧测试调用；没有节点位置时按非空行顺序作为相对位置。 */
    public PageSignal detectText(String text, String className, boolean emptyText) {
        String cls = className == null ? "" : className;
        if (CapturePolicy.isChatActivity(cls, null)) {
            return PageSignal.none(cls, "chat_activity");
        }
        return detectStructured(text, cls, emptyText, Collections.<PageSnapshot.TextNode>emptyList(), 0);
    }

    private PageSignal detectStructured(String text, String cls, boolean emptyText,
                                        List<PageSnapshot.TextNode> textNodes, int windowHeight) {
        String safe = text == null ? "" : text;
        if (CapturePolicy.isChatActivity(cls, null)) {
            return PageSignal.none(cls, "chat_activity");
        }
        if (emptyText || safe.trim().isEmpty()) {
            return new PageSignal(false, false, true, 0d, cls, "empty_text_no_ocr");
        }
        for (String reject : RuleConfig.REJECT_ANCHORS) {
            if (safe.contains(reject)) return PageSignal.none(cls, "reject_anchor:" + reject);
        }

        List<DisplayNode> nodes = displayNodes(safe, textNodes, windowHeight);
        if (nodes.isEmpty()) return PageSignal.none(cls, "no_title_node");
        sortByPosition(nodes);
        String structuredText = structuredText(nodes, safe);
        int height = windowHeight;
        if (height <= 0) {
            int maxBottom = 0;
            for (DisplayNode node : nodes) maxBottom = Math.max(maxBottom, node.bottom);
            height = Math.max(maxBottom, nodes.size() * 100);
        }
        int topLimit = Math.max(80, (int) (height * 0.55d));

        DisplayNode titleNode = null;
        String title = null;
        boolean weak = false;
        for (DisplayNode node : nodes) {
            if (node.top > topLimit) break;
            String normalized = normalizeTitle(node.text);
            for (String anchor : RuleConfig.STRONG_PAGE_ANCHORS) {
                if (matchesResultTitle(normalized, anchor)) {
                    titleNode = node;
                    title = anchor;
                    weak = false;
                    break;
                }
            }
            if (title != null) break;
            for (String anchor : RuleConfig.WEAK_PAGE_ANCHORS) {
                if (matchesResultTitle(normalized, anchor)) {
                    titleNode = node;
                    title = anchor;
                    weak = true;
                    break;
                }
            }
            if (title != null) break;
        }
        if (title == null || titleNode == null) return PageSignal.none(cls, "no_complete_result_title");

        int proximity = Math.max(180, (int) (height * 0.35d));
        DisplayNode amountNode = null;
        Long amount = null;
        for (DisplayNode node : nodes) {
            Long found = AmountParser.extractFirst(node.text);
            if (found == null || found <= 0) continue;
            if (node.top < titleNode.top - 20) continue;
            if (node.top - titleNode.top > proximity) continue;
            amount = found;
            amountNode = node;
            break;
        }
        if (amount == null || amountNode == null) {
            return PageSignal.none(cls, "title_without_near_amount:" + title);
        }

        int auxCategories = countAuxiliaryCategories(structuredText);
        if (weak && auxCategories < 2) {
            return PageSignal.none(cls, "weak_title_without_enough_aux:" + title);
        }
        if (auxCategories < 1) {
            return PageSignal.none(cls, "title_without_aux_structure:" + title);
        }
        boolean activityHint = RuleConfig.PAYMENT_ACTIVITY.matcher(cls == null ? "" : cls).find();
        double confidence = weak ? (activityHint ? 0.74d : 0.66d)
                : (activityHint ? 0.90d : 0.82d);
        return new PageSignal(true, true, false, confidence, cls,
                "title:" + title + ";amount_near;aux:" + auxCategories
                        + ";top:" + titleNode.top + ";amount_top:" + amountNode.top);
    }

    private static List<DisplayNode> displayNodes(String text, List<PageSnapshot.TextNode> textNodes,
                                                   int windowHeight) {
        List<DisplayNode> nodes = new ArrayList<>();
        if (textNodes != null && !textNodes.isEmpty()) {
            for (PageSnapshot.TextNode node : textNodes) {
                if (node == null || node.text.trim().isEmpty()) continue;
                nodes.add(new DisplayNode(node.text.trim(), node.top, node.bottom,
                        node.left, node.right));
            }
            return nodes;
        }
        String[] lines = text == null ? new String[0] : text.split("\\r?\\n");
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].trim();
            if (line.isEmpty()) continue;
            nodes.add(new DisplayNode(line, i * 100, i * 100 + 80, 0, 100));
        }
        return nodes;
    }

    private static void sortByPosition(List<DisplayNode> nodes) {
        Collections.sort(nodes, new Comparator<DisplayNode>() {
            @Override
            public int compare(DisplayNode a, DisplayNode b) {
                int byTop = Integer.compare(a.top, b.top);
                if (byTop != 0) return byTop;
                return Integer.compare(a.left, b.left);
            }
        });
    }

    private static String structuredText(List<DisplayNode> nodes, String fallback) {
        if (nodes.isEmpty()) return fallback;
        StringBuilder out = new StringBuilder();
        for (DisplayNode node : nodes) {
            if (out.length() > 0) out.append('\n');
            out.append(node.text);
        }
        return out.toString();
    }

    /** 去掉空白与常见句尾标点后比较完整标题；OCR 可能把金额粘在标题后。 */
    private static String normalizeTitle(String text) {
        if (text == null) return "";
        return text.replaceAll("[\\s，,。.!！:：;；|｜·]", "");
    }

    private static boolean matchesResultTitle(String normalized, String anchor) {
        if (normalized.equals(anchor)) return true;
        if (!normalized.startsWith(anchor)) return false;
        String rest = normalized.substring(anchor.length());
        // “支付成功¥12.34”“支付成功12.34元”可作为完整结果标题；更长说明不算。
        return rest.matches("(?:[¥￥]?[0-9][0-9,.]*(?:元)?|感谢使用|感谢您的支付|已完成|完成)");
    }

    private static int countAuxiliaryCategories(String text) {
        String safe = text == null ? "" : text;
        int count = 0;
        if (containsAny(safe, RuleConfig.AUX_MERCHANT_LABELS)) count++;
        if (containsAny(safe, RuleConfig.AUX_METADATA_LABELS)) count++;
        if (containsAny(safe, RuleConfig.AUX_ACCOUNT_LABELS)) count++;
        if (containsAny(safe, RuleConfig.AUX_ACTION_LABELS)) count++;
        return count;
    }

    private static boolean containsAny(String text, List<String> anchors) {
        for (String anchor : anchors) {
            if (text.contains(anchor)) return true;
        }
        return false;
    }

    private static final class DisplayNode {
        final String text;
        final int top;
        final int bottom;
        final int left;
        final int right;

        DisplayNode(String text, int top, int bottom, int left, int right) {
            this.text = text;
            this.top = top;
            this.bottom = bottom;
            this.left = left;
            this.right = right;
        }
    }
}

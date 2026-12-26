package io.github.localledger.model;

public enum PendingReason {
    LOW_CONFIDENCE("LOW_CONFIDENCE", "置信度低"),
    MISSING_AMOUNT("MISSING_AMOUNT", "金额缺失"),
    MISSING_MERCHANT("MISSING_MERCHANT", "商户缺失"),
    TYPE_UNKNOWN("TYPE_UNKNOWN", "方向不明"),
    SOURCE_CONFLICT("SOURCE_CONFLICT", "多源冲突"),
    REFUND_UNLINKED("REFUND_UNLINKED", "退款未关联原支出"),
    NOTIFICATION_ONLY("NOTIFICATION_ONLY", "仅通知来源"),
    EMPTY_ACCESSIBILITY("EMPTY_ACCESSIBILITY", "无障碍空文本"),
    CAPTURE_FAILED("CAPTURE_FAILED", "采集失败"),
    MANUAL_REVIEW("MANUAL_REVIEW", "需要人工核对"),
    MISSING_ACCOUNT("MISSING_ACCOUNT", "未确定账户"),
    SOURCE_ACCOUNT_UNMAPPED("SOURCE_ACCOUNT_UNMAPPED", "通知来源未匹配账户"),
    SOURCE_ACCOUNT_AMBIGUOUS("SOURCE_ACCOUNT_AMBIGUOUS", "通知来源匹配到多个账户"),
    UNKNOWN_CATEGORY("UNKNOWN_CATEGORY", "分类未确定"),
    UNKNOWN_NATURE("UNKNOWN_NATURE", "交易性质未确定"),
    AMBIGUOUS_TRANSFER("AMBIGUOUS_TRANSFER", "转账配对不唯一"),
    MISSING_DATE("MISSING_DATE", "日期缺失");

    public final String wireName;
    public final String displayName;

    PendingReason(String wireName, String displayName) {
        this.wireName = wireName;
        this.displayName = displayName;
    }

    public static PendingReason fromWire(String value) {
        if (value == null) return MANUAL_REVIEW;
        for (PendingReason reason : values()) {
            if (reason.wireName.equalsIgnoreCase(value)) return reason;
        }
        return MANUAL_REVIEW;
    }
}
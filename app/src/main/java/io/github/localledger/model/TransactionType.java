package io.github.localledger.model;

/** 正式版只允许四种交易类型；还款是 TRANSFER 的子类，不是第五种类型。 */
public enum TransactionType {
    EXPENSE("EXPENSE", "支出"),
    INCOME("INCOME", "收入"),
    TRANSFER("TRANSFER", "转账"),
    REFUND("REFUND", "退款"),
    ADJUSTMENT("ADJUSTMENT", "调整"),
    UNKNOWN("UNKNOWN", "待判定");

    public final String wireName;
    public final String displayName;

    TransactionType(String wireName, String displayName) {
        this.wireName = wireName;
        this.displayName = displayName;
    }

    public static TransactionType fromWire(String value) {
        if (value == null) return null;
        for (TransactionType type : values()) {
            if (type.wireName.equalsIgnoreCase(value)) return type;
        }
        return null;
    }
}
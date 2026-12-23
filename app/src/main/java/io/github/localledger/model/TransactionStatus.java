package io.github.localledger.model;

public enum TransactionStatus {
    CONFIRMED("CONFIRMED", "已确认"),
    PENDING("PENDING", "待确认"),
    REFUND_UNLINKED("REFUND_UNLINKED", "退款待关联");

    public final String wireName;
    public final String displayName;

    TransactionStatus(String wireName, String displayName) {
        this.wireName = wireName;
        this.displayName = displayName;
    }

    public boolean isOpen() {
        return this != CONFIRMED;
    }

    public static TransactionStatus fromWire(String value) {
        if (value == null) return PENDING;
        for (TransactionStatus status : values()) {
            if (status.wireName.equalsIgnoreCase(value)) return status;
        }
        return PENDING;
    }
}

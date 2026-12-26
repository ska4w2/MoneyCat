package io.github.localledger.model;

/** 账户类型；只用于展示和默认推断，不影响记账规则。 */
public enum AccountType {
    WECHAT("WECHAT", "微信零钱"),
    ALIPAY("ALIPAY", "支付宝余额"),
    BANK("BANK", "银行卡"),
    CASH("CASH", "现金"),
    CREDIT_CARD("CREDIT_CARD", "信用卡"),
    OTHER("OTHER", "其他");

    public final String wireName;
    public final String displayName;

    AccountType(String wireName, String displayName) {
        this.wireName = wireName;
        this.displayName = displayName;
    }

    public String displayName() {
        return displayName;
    }

    public static AccountType fromWire(String value) {
        if (value != null) {
            for (AccountType type : values()) {
                if (type.wireName.equals(value)) return type;
            }
        }
        return OTHER;
    }

    @Override
    public String toString() {
        return displayName;
    }
}
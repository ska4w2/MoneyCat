package io.github.localledger.model;

/** 本地账户。余额 = 期初 + 已确认流水 + 校准调整，详见 BalanceCalculator。 */
public final class Account {
    public long id;
    public String name = "";
    public AccountType type = AccountType.OTHER;
    public long openingBalanceCents;
    public long openingDate;
    public String currency = "CNY";
    public boolean archived;
    public int sortOrder;
    public long createdAt;
    public long updatedAt;

    public String displayName() {
        if (name != null && !name.isEmpty()) return name;
        return type == null ? "账户" : type.displayName;
    }

    public Account copy() {
        Account copy = new Account();
        copy.id = id;
        copy.name = name;
        copy.type = type;
        copy.openingBalanceCents = openingBalanceCents;
        copy.openingDate = openingDate;
        copy.currency = currency;
        copy.archived = archived;
        copy.sortOrder = sortOrder;
        copy.createdAt = createdAt;
        copy.updatedAt = updatedAt;
        return copy;
    }
}

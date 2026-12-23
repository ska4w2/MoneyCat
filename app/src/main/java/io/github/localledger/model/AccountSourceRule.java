package io.github.localledger.model;

/** 通知来源到账户的本地映射。目标为银行卡时忽略渠道与关键词，只按来源 App。 */
public final class AccountSourceRule {
    public long id;
    public String packageName = "";
    public String channelId = "";
    public String channelName = "";
    public String keyword = "";
    public long accountId;
    public boolean enabled = true;
    public long createdAt;
    public long updatedAt;

    public boolean isBankDedicated(Account account) {
        return account != null && account.type == AccountType.BANK;
    }

    public AccountSourceRule copy() {
        AccountSourceRule copy = new AccountSourceRule();
        copy.id = id;
        copy.packageName = packageName == null ? "" : packageName;
        copy.channelId = channelId == null ? "" : channelId;
        copy.channelName = channelName == null ? "" : channelName;
        copy.keyword = keyword == null ? "" : keyword;
        copy.accountId = accountId;
        copy.enabled = enabled;
        copy.createdAt = createdAt;
        copy.updatedAt = updatedAt;
        return copy;
    }
}

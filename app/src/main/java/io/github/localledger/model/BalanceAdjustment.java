package io.github.localledger.model;

/** 余额校准记录；不伪装成收入/支出，也不参与分类统计。 */
public final class BalanceAdjustment {
    public long id;
    public long accountId;
    public long amountCents;
    public String reason = "";
    public long adjustedAt;
    public long createdAt;
}

package io.github.localledger.balance;

import io.github.localledger.model.Account;

/** 单个账户的余额与待确认金额。 */
public final class AccountBalance {
    public final Account account;
    public final long balanceCents;
    public final long pendingCents;
    public final int pendingCount;

    public AccountBalance(Account account, long balanceCents, long pendingCents, int pendingCount) {
        this.account = account;
        this.balanceCents = balanceCents;
        this.pendingCents = pendingCents;
        this.pendingCount = pendingCount;
    }
}

package io.github.localledger.balance;

import java.util.ArrayList;
import java.util.List;

/** 一次余额计算的完整结果。 */
public final class BalanceSnapshot {
    public final List<AccountBalance> accounts;
    public final long totalCents;
    public final long pendingCents;
    public final int pendingCount;
    /** 已确认但未分配账户/方向的金额；不计入总余额。 */
    public final long unassignedCents;

    public BalanceSnapshot(List<AccountBalance> accounts, long totalCents, long pendingCents,
                           int pendingCount, long unassignedCents) {
        this.accounts = accounts == null ? new ArrayList<>() : accounts;
        this.totalCents = totalCents;
        this.pendingCents = pendingCents;
        this.pendingCount = pendingCount;
        this.unassignedCents = unassignedCents;
    }

    public AccountBalance find(long accountId) {
        for (AccountBalance balance : accounts) {
            if (balance.account.id == accountId) return balance;
        }
        return null;
    }
}

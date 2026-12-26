package io.github.localledger.balance;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import io.github.localledger.model.Account;
import io.github.localledger.model.BalanceAdjustment;
import io.github.localledger.model.Transaction;
import io.github.localledger.model.TransactionStatus;
import io.github.localledger.model.TransactionType;

/**
 * 余额的唯一计算入口。
 *
 * 只统计已确认交易；期初、普通收/支、退款、内部转账、外部转账、还款和校准调整
 * 都在这里落成账户余额。待确认不进入余额，单独展示。
 */
public final class BalanceCalculator {
    public BalanceCalculator() {
    }

    public static BalanceSnapshot compute(List<Account> accounts,
                                          List<Transaction> transactions,
                                          List<BalanceAdjustment> adjustments) {
        List<Account> accountList = accounts == null ? new ArrayList<>() : accounts;
        Map<Long, Long> balances = new HashMap<>();
        Map<Long, Long> pending = new HashMap<>();
        Map<Long, Integer> pendingCounts = new HashMap<>();
        for (Account account : accountList) {
            balances.put(account.id, account.openingBalanceCents);
            pending.put(account.id, 0L);
            pendingCounts.put(account.id, 0);
        }

        long pendingTotal = 0L;
        int pendingTotalCount = 0;
        long unassigned = 0L;
        if (transactions != null) {
            for (Transaction transaction : transactions) {
                if (transaction == null || transaction.amountCents == null
                        || transaction.amountCents <= 0) {
                    continue;
                }
                long amount = transaction.amountCents;
                if (transaction.status != TransactionStatus.CONFIRMED) {
                    pendingTotal += amount;
                    pendingTotalCount++;
                    Long accountId = transaction.accountId;
                    if (accountId != null && pending.containsKey(accountId)) {
                        pending.put(accountId, pending.get(accountId) + amount);
                        pendingCounts.put(accountId, pendingCounts.get(accountId) + 1);
                    }
                    continue;
                }
                unassigned += applyConfirmed(transaction, amount, balances);
            }
        }

        // 外部交易里未分配账户的已确认金额，单独统计，不污染任何账户余额。
        long unassignedFinal = unassigned;
        if (adjustments != null) {
            for (BalanceAdjustment adjustment : adjustments) {
                Long current = balances.get(adjustment.accountId);
                if (current != null) {
                    balances.put(adjustment.accountId, current + adjustment.amountCents);
                }
            }
        }

        List<AccountBalance> result = new ArrayList<>();
        long total = 0L;
        for (Account account : accountList) {
            long balance = balances.getOrDefault(account.id, account.openingBalanceCents);
            long pendingForAccount = pending.getOrDefault(account.id, 0L);
            int countForAccount = pendingCounts.getOrDefault(account.id, 0);
            result.add(new AccountBalance(account, balance, pendingForAccount, countForAccount));
            if (!account.archived) total += balance;
        }
        return new BalanceSnapshot(result, total, pendingTotal, pendingTotalCount, unassignedFinal);
    }

    /** @return 未分配账户/方向的金额，由调用方累计，不计入任何账户。 */
    private static long applyConfirmed(Transaction transaction, long amount,
                                       Map<Long, Long> balances) {
        if (transaction.type == TransactionType.TRANSFER) {
            String direction = transaction.transferDirection == null
                    ? "" : transaction.transferDirection;
            if (Transaction.TRANSFER_INTERNAL.equals(direction)) {
                if (transaction.transferFromAccountId == null
                        || transaction.transferToAccountId == null
                        || !balances.containsKey(transaction.transferFromAccountId)
                        || !balances.containsKey(transaction.transferToAccountId)) {
                    return amount;
                }
                add(balances, transaction.transferFromAccountId, -amount);
                add(balances, transaction.transferToAccountId, amount);
                return 0L;
            }
            if (transaction.accountId == null) return amount;
            if (Transaction.TRANSFER_IN.equals(direction)) {
                add(balances, transaction.accountId, amount);
            } else if (Transaction.TRANSFER_OUT.equals(direction)) {
                add(balances, transaction.accountId, -amount);
            } else {
                // 方向为空：旧转账待补全，不计入余额。
                return amount;
            }
            return 0L;
        }

        if (transaction.accountId == null) return amount;
        if (!balances.containsKey(transaction.accountId)) return amount;
        if (transaction.type == TransactionType.EXPENSE
                || (transaction.type == TransactionType.ADJUSTMENT
                && Transaction.TRANSFER_OUT.equals(transaction.transferDirection))) {
            add(balances, transaction.accountId, -amount);
        } else if (transaction.type == TransactionType.INCOME
                || transaction.type == TransactionType.REFUND
                || (transaction.type == TransactionType.ADJUSTMENT
                && Transaction.TRANSFER_IN.equals(transaction.transferDirection))) {
            add(balances, transaction.accountId, amount);
        }
        return 0L;
    }

    private static void add(Map<Long, Long> balances, long accountId, long delta) {
        Long current = balances.get(accountId);
        if (current != null) balances.put(accountId, current + delta);
    }
}
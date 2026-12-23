package io.github.localledger.balance;

import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import io.github.localledger.model.Transaction;
import io.github.localledger.model.TransactionType;

/**
 * 用户口径的总支出：EXPENSE + TRANSFER。
 * 退款按 linked_expense_id 冲正原支出（在支出发生月份扣减），未关联退款不冲减。
 */
public final class MonthlyExpenseCalculator {

    private MonthlyExpenseCalculator() {
    }

    public static long sumInMonth(List<Transaction> transactions, long nowEpochMillis) {
        if (transactions == null || transactions.isEmpty()) return 0L;
        ZoneId zone = ZoneId.systemDefault();
        YearMonth month = YearMonth.from(Instant.ofEpochMilli(nowEpochMillis).atZone(zone));
        long start = month.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli();
        long end = month.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli();
        return sum(transactions, start, end);
    }

    public static long sumAll(List<Transaction> transactions) {
        return sum(transactions, Long.MIN_VALUE, Long.MAX_VALUE);
    }

    public static long sumBetween(List<Transaction> transactions, long startEpoch, long endEpoch) {
        return sum(transactions, startEpoch, endEpoch);
    }

    private static long sum(List<Transaction> transactions, long start, long end) {
        Map<Long, Transaction> byId = new HashMap<>();
        for (Transaction transaction : transactions) {
            if (transaction != null && transaction.id > 0) {
                byId.put(transaction.id, transaction);
            }
        }

        long total = 0L;
        for (Transaction transaction : transactions) {
            if (transaction == null || transaction.excludeFromStats
                    || transaction.amountCents == null
                    || transaction.amountCents <= 0 || !inPeriod(transaction, start, end)) {
                continue;
            }
            if (transaction.type == TransactionType.EXPENSE
                    || transaction.type == TransactionType.TRANSFER) {
                total += transaction.amountCents;
            }
        }

        // 退款冲正原支出：只冲减已关联、且原支出在本统计周期内的退款，累计不超过原支出。
        Map<Long, Long> usedRefund = new HashMap<>();
        for (Transaction transaction : transactions) {
            if (transaction == null || transaction.excludeFromStats
                    || transaction.type != TransactionType.REFUND
                    || transaction.amountCents == null || transaction.amountCents <= 0
                    || transaction.linkedExpenseId == null) {
                continue;
            }
            Transaction original = byId.get(transaction.linkedExpenseId);
            if (original == null || original.excludeFromStats
                    || !inPeriod(original, start, end)) continue;
            long already = usedRefund.containsKey(original.id) ? usedRefund.get(original.id) : 0L;
            long remaining = Math.max(0L, original.amountCents - already);
            long applied = Math.min(remaining, transaction.amountCents);
            total -= applied;
            usedRefund.put(original.id, already + applied);
        }
        return total;
    }

    private static boolean inPeriod(Transaction transaction, long start, long end) {
        return transaction.eventTime >= start && transaction.eventTime < end;
    }
}

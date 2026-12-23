package io.github.localledger.balance;

import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import io.github.localledger.model.Categories;
import io.github.localledger.model.Transaction;
import io.github.localledger.model.TransactionType;

/** 与首页总支出完全一致的分类/日汇总；只读计算，不联网、不写库。 */
public final class SpendingStatistics {
    public static final class CategoryTotal {
        public final String category;
        public final long amountCents;

        CategoryTotal(String category, long amountCents) {
            this.category = category;
            this.amountCents = amountCents;
        }
    }

    public static final class MonthSnapshot {
        public final YearMonth month;
        public final long totalCents;
        public final List<CategoryTotal> categories;
        public final Map<LocalDate, Long> dailyCents;
        public final Map<LocalDate, Integer> dailyCounts;

        MonthSnapshot(YearMonth month, long totalCents, List<CategoryTotal> categories,
                      Map<LocalDate, Long> dailyCents, Map<LocalDate, Integer> dailyCounts) {
            this.month = month;
            this.totalCents = totalCents;
            this.categories = Collections.unmodifiableList(categories);
            this.dailyCents = Collections.unmodifiableMap(dailyCents);
            this.dailyCounts = Collections.unmodifiableMap(dailyCounts);
        }
    }

    private SpendingStatistics() {
    }

    public static MonthSnapshot month(List<Transaction> transactions, YearMonth month,
                                      ZoneId zone) {
        ZoneId usedZone = zone == null ? ZoneId.systemDefault() : zone;
        YearMonth usedMonth = month == null ? YearMonth.now(usedZone) : month;
        long start = usedMonth.atDay(1).atStartOfDay(usedZone).toInstant().toEpochMilli();
        long end = usedMonth.plusMonths(1).atDay(1).atStartOfDay(usedZone).toInstant().toEpochMilli();
        Map<Long, Long> refunds = new HashMap<>();
        Map<Long, Transaction> originals = new HashMap<>();
        if (transactions != null) {
            for (Transaction item : transactions) {
                if (item != null && item.id > 0 && isSpending(item)) originals.put(item.id, item);
            }
            for (Transaction item : transactions) {
                if (item == null || item.excludeFromStats
                        || item.type != TransactionType.REFUND
                        || item.amountCents == null || item.amountCents <= 0
                        || item.linkedExpenseId == null) continue;
                Transaction original = originals.get(item.linkedExpenseId);
                if (original == null) continue;
                refunds.merge(item.linkedExpenseId, item.amountCents, Long::sum);
            }
        }

        Map<String, Long> byCategory = new HashMap<>();
        Map<LocalDate, Long> daily = new HashMap<>();
        Map<LocalDate, Integer> dailyCounts = new HashMap<>();
        long total = 0L;
        if (transactions != null) {
            for (Transaction item : transactions) {
                if (!isSpending(item) || item.eventTime < start || item.eventTime >= end) continue;
                long reduction = 0L;
                Long linkedRefund = refunds.get(item.id);
                if (item.id > 0 && linkedRefund != null) {
                    reduction = Math.min(item.amountCents, linkedRefund);
                }
                long net = item.amountCents - reduction;
                if (net <= 0) continue;
                String category = Categories.safe(item.category);
                byCategory.merge(category, net, Long::sum);
                LocalDate date = Instant.ofEpochMilli(item.eventTime).atZone(usedZone).toLocalDate();
                daily.merge(date, net, Long::sum);
                dailyCounts.merge(date, 1, Integer::sum);
                total += net;
            }
        }
        List<CategoryTotal> categories = new ArrayList<>();
        for (Map.Entry<String, Long> entry : byCategory.entrySet()) {
            if (entry.getValue() > 0) {
                categories.add(new CategoryTotal(entry.getKey(), entry.getValue()));
            }
        }
        Collections.sort(categories, new Comparator<CategoryTotal>() {
            @Override
            public int compare(CategoryTotal left, CategoryTotal right) {
                int byAmount = Long.compare(right.amountCents, left.amountCents);
                return byAmount != 0 ? byAmount : left.category.compareTo(right.category);
            }
        });
        return new MonthSnapshot(usedMonth, total, categories, daily, dailyCounts);
    }

    public static MonthSnapshot month(List<Transaction> transactions, YearMonth month) {
        return month(transactions, month, ZoneId.systemDefault());
    }

    private static boolean isSpending(Transaction transaction) {
        return transaction != null && !transaction.excludeFromStats
                && transaction.amountCents != null
                && transaction.amountCents > 0
                && (transaction.type == TransactionType.EXPENSE
                || transaction.type == TransactionType.TRANSFER);
    }
}

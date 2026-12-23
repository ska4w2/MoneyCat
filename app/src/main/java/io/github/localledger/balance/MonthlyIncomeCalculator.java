package io.github.localledger.balance;

import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;

import io.github.localledger.model.Transaction;
import io.github.localledger.model.TransactionType;

/** 首页“本月收入”：只取 INCOME，退款和转账不算收入。 */
public final class MonthlyIncomeCalculator {
    private MonthlyIncomeCalculator() {
    }

    public static long sumInMonth(List<Transaction> transactions, long nowEpochMillis) {
        if (transactions == null || transactions.isEmpty()) return 0L;
        ZoneId zone = ZoneId.systemDefault();
        YearMonth month = YearMonth.from(Instant.ofEpochMilli(nowEpochMillis).atZone(zone));
        long start = month.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli();
        long end = month.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli();
        long total = 0L;
        for (Transaction t : transactions) {
            if (t == null || t.excludeFromStats || t.type != TransactionType.INCOME
                    || t.amountCents == null || t.amountCents <= 0) continue;
            if (t.eventTime >= start && t.eventTime < end) total += t.amountCents;
        }
        return total;
    }
}

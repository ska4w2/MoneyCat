package io.github.localledger.balance;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import org.junit.Test;

import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import io.github.localledger.model.Transaction;
import io.github.localledger.model.TransactionType;

public class SpendingStatisticsTest {
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    @Test
    public void monthSplitsCategoriesDaysAndCapsLinkedRefund() {
        List<Transaction> data = new ArrayList<>();
        data.add(transaction(1, TransactionType.EXPENSE, 1000L, "餐饮", at(2026, 12, 5, 10, 0)));
        data.add(transaction(2, TransactionType.TRANSFER, 2000L, "转账", at(2026, 12, 6, 9, 0)));
        data.add(transaction(3, TransactionType.INCOME, 5000L, "其他", at(2026, 12, 6, 9, 0)));
        Transaction refund = transaction(4, TransactionType.REFUND, 600L, "其他", at(2026, 12, 20, 9, 0));
        refund.linkedExpenseId = 1L;
        data.add(refund);
        data.add(transaction(5, TransactionType.EXPENSE, 300L, "购物", at(2027, 1, 1, 0, 1)));

        SpendingStatistics.MonthSnapshot snapshot = SpendingStatistics.month(
                data, YearMonth.of(2026, 12), ZONE);
        assertEquals(2400L, snapshot.totalCents);
        assertEquals(2, snapshot.categories.size());
        assertEquals("转账", snapshot.categories.get(0).category);
        assertEquals(2000L, snapshot.categories.get(0).amountCents);
        assertEquals("餐饮", snapshot.categories.get(1).category);
        assertEquals(400L, snapshot.categories.get(1).amountCents);
        assertEquals(Long.valueOf(400L), snapshot.dailyCents.get(
                LocalDateTime.of(2026, 12, 5, 0, 0).toLocalDate()));
        assertFalse(snapshot.dailyCents.containsKey(
                LocalDateTime.of(2026, 12, 20, 0, 0).toLocalDate()));
    }

    private static Transaction transaction(long id, TransactionType type, long amount,
                                           String category, long epoch) {
        Transaction transaction = new Transaction();
        transaction.id = id;
        transaction.type = type;
        transaction.amountCents = amount;
        transaction.category = category;
        transaction.eventTime = epoch;
        return transaction;
    }

    private static long at(int year, int month, int day, int hour, int minute) {
        return LocalDateTime.of(year, month, day, hour, minute)
                .atZone(ZONE).toInstant().toEpochMilli();
    }
}

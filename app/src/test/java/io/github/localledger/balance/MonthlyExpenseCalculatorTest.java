package io.github.localledger.balance;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;

import io.github.localledger.model.Transaction;
import io.github.localledger.model.TransactionType;

public class MonthlyExpenseCalculatorTest {

    @Test
    public void sumsExpenseAndTransferButNotIncomeOrRefund() {
        long now = System.currentTimeMillis();
        ZonedDateTime month = ZonedDateTime.ofInstant(Instant.ofEpochMilli(now), ZoneId.systemDefault())
                .withDayOfMonth(1).withHour(0).withMinute(0).withSecond(0).withNano(0);
        long start = month.toInstant().toEpochMilli();
        List<Transaction> rows = new ArrayList<>();
        rows.add(transaction(TransactionType.EXPENSE, 1000L, start + 60_000L));
        rows.add(transaction(TransactionType.TRANSFER, 2000L, start + 120_000L));
        rows.add(transaction(TransactionType.INCOME, 3000L, start + 180_000L));
        rows.add(transaction(TransactionType.REFUND, 4000L, start + 240_000L));
        rows.add(transaction(TransactionType.EXPENSE, null, start + 300_000L));
        assertEquals(3000L, MonthlyExpenseCalculator.sumInMonth(rows, now));
    }

    @Test
    public void includesPendingAndExcludesPreviousAndNextMonth() {
        long now = System.currentTimeMillis();
        ZoneId zone = ZoneId.systemDefault();
        ZonedDateTime month = ZonedDateTime.ofInstant(Instant.ofEpochMilli(now), zone)
                .withDayOfMonth(1).withHour(0).withMinute(0).withSecond(0).withNano(0);
        long start = month.toInstant().toEpochMilli();
        long next = month.plusMonths(1).toInstant().toEpochMilli();
        List<Transaction> rows = new ArrayList<>();
        rows.add(transaction(TransactionType.EXPENSE, 100L, start - 1L));
        rows.add(transaction(TransactionType.TRANSFER, 200L, start));
        rows.add(transaction(TransactionType.EXPENSE, 300L, next - 1L));
        rows.add(transaction(TransactionType.TRANSFER, 400L, next));
        assertEquals(500L, MonthlyExpenseCalculator.sumInMonth(rows, now));
    }

    @Test
    public void linkedRefundReducesOriginalExpense() {
        long now = System.currentTimeMillis();
        long start = ZonedDateTime.ofInstant(Instant.ofEpochMilli(now), ZoneId.systemDefault())
                .withDayOfMonth(1).withHour(0).withMinute(0).withSecond(0).withNano(0)
                .toInstant().toEpochMilli();
        Transaction expense = transaction(TransactionType.EXPENSE, 10_000L, start + 60_000L);
        expense.id = 7L;
        Transaction refund = transaction(TransactionType.REFUND, 3_000L, start + 120_000L);
        refund.linkedExpenseId = 7L;
        Transaction unlinked = transaction(TransactionType.REFUND, 2_000L, start + 180_000L);
        List<Transaction> rows = new ArrayList<>();
        rows.add(expense);
        rows.add(refund);
        rows.add(unlinked);
        assertEquals(7_000L, MonthlyExpenseCalculator.sumInMonth(rows, now));
        assertEquals(7_000L, MonthlyExpenseCalculator.sumAll(rows));
    }

    private static Transaction transaction(TransactionType type, Long amount, long eventTime) {
        Transaction transaction = new Transaction();
        transaction.type = type;
        transaction.amountCents = amount;
        transaction.eventTime = eventTime;
        return transaction;
    }
}

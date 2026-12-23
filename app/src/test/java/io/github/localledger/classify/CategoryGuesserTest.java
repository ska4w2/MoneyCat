package io.github.localledger.classify;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import org.junit.Test;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;

import io.github.localledger.model.Transaction;
import io.github.localledger.model.TransactionStatus;
import io.github.localledger.model.TransactionType;

public class CategoryGuesserTest {

    @Test
    public void learnedCategoryWins() {
        Transaction target = expense(3000L, noon());
        CategoryGuesser.Guess guess = CategoryGuesser.guess(target, new ArrayList<>(), "购物");
        assertNotNull(guess);
        assertEquals("购物", guess.category);
        assertEquals("学习习惯", guess.reason);
    }

    @Test
    public void learnsFromSimilarAmountAndTime() {
        long targetTime = noon();
        Transaction target = expense(3000L, targetTime);
        List<Transaction> history = new ArrayList<>();
        history.add(confirmedExpense(3050L, targetTime - 30 * 60_000L, "餐饮"));
        history.add(confirmedExpense(2980L, targetTime - 20 * 60_000L, "餐饮"));
        history.add(confirmedExpense(9000L, targetTime - 10 * 60_000L, "购物"));

        CategoryGuesser.Guess guess = CategoryGuesser.guess(target, history, null);
        assertNotNull(guess);
        assertEquals("餐饮", guess.category);
        assertEquals("历史习惯", guess.reason);
    }

    @Test
    public void fallsBackToTimeThenAmount() {
        Transaction lunch = expense(5000L, noon());
        assertEquals("餐饮", CategoryGuesser.guess(lunch, new ArrayList<>(), null).category);

        Transaction morning = expense(5000L, at(8, 0));
        assertEquals("交通", CategoryGuesser.guess(morning, new ArrayList<>(), null).category);

        Transaction night = expense(5000L, at(23, 0));
        assertEquals("购物", CategoryGuesser.guess(night, new ArrayList<>(), null).category);
    }

    private static Transaction expense(long cents, long time) {
        Transaction transaction = new Transaction();
        transaction.type = TransactionType.EXPENSE;
        transaction.amountCents = cents;
        transaction.eventTime = time;
        return transaction;
    }

    private static Transaction confirmedExpense(long cents, long time, String category) {
        Transaction transaction = expense(cents, time);
        transaction.status = TransactionStatus.CONFIRMED;
        transaction.category = category;
        return transaction;
    }

    private static long noon() {
        return at(12, 0);
    }

    private static long at(int hour, int minute) {
        return ZonedDateTime.now(ZoneId.systemDefault())
                .withHour(hour).withMinute(minute).withSecond(0).withNano(0)
                .toInstant().toEpochMilli();
    }
}

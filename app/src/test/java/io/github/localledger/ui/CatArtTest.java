package io.github.localledger.ui;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.time.ZoneId;
import java.time.ZonedDateTime;

import io.github.localledger.model.Categories;
import io.github.localledger.model.Transaction;
import io.github.localledger.model.TransactionStatus;
import io.github.localledger.model.TransactionType;

/** The cat is presentation only: these assertions protect its day/night meaning. */
public final class CatArtTest {
    private static long at(int hour, int minute) {
        return ZonedDateTime.of(2026, 12, 23, hour, minute, 0, 0,
                ZoneId.systemDefault()).toInstant().toEpochMilli();
    }

    private static Transaction tx(TransactionType type, long amount, String category, int hour) {
        Transaction t = new Transaction();
        t.type = type;
        t.status = TransactionStatus.CONFIRMED;
        t.amountCents = amount;
        t.category = category;
        t.eventTime = at(hour, 0);
        return t;
    }

    @Test
    public void spriteNamesMatchTheBundledFileNames() {
        assertEquals("cat_fish.png", CatArt.assetFile(CatArt.FISH));
        assertEquals("cat_question.png", CatArt.assetFile(CatArt.QUESTION));
        assertEquals("coin.png", CatArt.assetFile(CatArt.COIN));
        assertEquals("coin_spin.png", CatArt.assetFile("coin_spin"));
    }

    @Test
    public void pendingOrMissingAmountUsesQuestion() {
        Transaction pending = tx(TransactionType.EXPENSE, 2000L, "餐饮", 12);
        pending.status = TransactionStatus.PENDING;
        assertEquals(CatArt.QUESTION, CatArt.forTransaction(pending, false, at(12, 0)));

        Transaction noAmount = tx(TransactionType.EXPENSE, 0L, "餐饮", 12);
        noAmount.amountCents = null;
        assertEquals(CatArt.QUESTION, CatArt.forTransaction(noAmount, false, at(12, 0)));
    }

    @Test
    public void foodAndEverydayUseTheirOwnCat() {
        assertEquals(CatArt.FISH, CatArt.forTransaction(
                tx(TransactionType.EXPENSE, 2600L, "餐饮", 12), false, at(12, 0)));
        assertEquals(CatArt.MORE, CatArt.forTransaction(
                tx(TransactionType.EXPENSE, 3490L, "购物", 12), false, at(12, 0)));
    }

    @Test
    public void entertainmentNeverUsesTheOtherThemesAsset() {
        Transaction entertainment = tx(TransactionType.EXPENSE, 6800L, "娱乐", 21);
        assertEquals(CatArt.MUSIC, CatArt.forTransaction(entertainment, false, at(21, 0)));
        assertEquals(CatArt.HEART, CatArt.forTransaction(entertainment, true, at(21, 0)));
    }

    @Test
    public void incomeRefundAndLargeExpenseKeepTheirMeaning() {
        assertEquals(CatArt.HAPPY, CatArt.forTransaction(
                tx(TransactionType.INCOME, 8800L, "人情", 9), true, at(9, 0)));
        assertEquals(CatArt.HAPPY, CatArt.forTransaction(
                tx(TransactionType.REFUND, 1200L, "购物", 15), false, at(15, 0)));
        assertEquals(CatArt.ALERT, CatArt.forTransaction(
                tx(TransactionType.EXPENSE, CatArt.LARGE_EXPENSE_CENTS, "教育", 12),
                false, at(12, 0)));
    }

    @Test
    public void deepNightSleepsUnlessIncomeOrPending() {
        assertEquals(CatArt.SLEEP, CatArt.forTransaction(
                tx(TransactionType.EXPENSE, 3800L, "餐饮", 23), false, at(23, 0)));
        assertEquals(CatArt.SLEEP, CatArt.forTransaction(
                tx(TransactionType.EXPENSE, 1000L, "购物", 5), false, at(5, 0)));
        Transaction unknown = tx(TransactionType.INCOME, 100L, Categories.NONE, 23);
        assertEquals(CatArt.QUESTION, CatArt.forTransaction(unknown, false, at(23, 0)));
    }
}

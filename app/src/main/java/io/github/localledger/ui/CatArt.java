package io.github.localledger.ui;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;

import io.github.localledger.model.Categories;
import io.github.localledger.model.Transaction;
import io.github.localledger.model.TransactionStatus;
import io.github.localledger.model.TransactionType;

/**
 * Presentation-only cat choice. Never changes a transaction, amount, category
 * or statistic; it just picks the sprite shown beside the row.
 */
public final class CatArt {
    public static final long LARGE_EXPENSE_CENTS = 50_000L;
    public static final String ALERT = "alert";
    public static final String FISH = "fish";
    public static final String HAPPY = "happy";
    public static final String HEART = "heart";
    public static final String MORE = "more";
    public static final String MUSIC = "music";
    public static final String QUESTION = "question";
    public static final String SLEEP = "sleep";
    public static final String COIN = "coin";

    private CatArt() {
    }

    /**
     * Returns an asset basename. The night entertainment sprite is heart,
     * while every other theme uses its own day/night folder with the same name.
     */
    public static String forTransaction(Transaction transaction, boolean night, long nowMillis) {
        if (transaction == null || transaction.status != TransactionStatus.CONFIRMED
                || transaction.amountCents == null || transaction.amountCents <= 0L
                || transaction.category == null || transaction.category.isEmpty()
                || Categories.NONE.equals(transaction.category)) {
            return "question";
        }
        if (transaction.type == TransactionType.INCOME) return "happy";
        if (transaction.type == TransactionType.REFUND) return "happy";
        if (transaction.type == TransactionType.EXPENSE
                && transaction.amountCents >= LARGE_EXPENSE_CENTS) return "alert";

        long when = transaction.eventTime > 0L ? transaction.eventTime : nowMillis;
        ZonedDateTime local = Instant.ofEpochMilli(when).atZone(ZoneId.systemDefault());
        int hour = local.getHour();
        if (hour >= 23 || hour < 6) return "sleep";
        if ("餐饮".equals(transaction.category)) return "fish";
        if ("娱乐".equals(transaction.category)) return night ? "heart" : "music";
        return "more";
    }

    /** Asset basename for a sprite name returned by this class. */
    public static String assetFile(String name) {
        return (name.equals(COIN) || name.startsWith("coin_")) ? name + ".png" : "cat_" + name + ".png";
    }

    public static String companionCat(boolean hasTransactions) {
        return hasTransactions ? "coin" : "happy";
    }
}

package io.github.localledger.classify;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;

import io.github.localledger.model.Categories;
import io.github.localledger.model.Transaction;
import io.github.localledger.model.TransactionStatus;
import io.github.localledger.model.TransactionType;

public class PredictionQuickConfirmTest {
    private static Transaction pending(TransactionType type) {
        Transaction transaction = new Transaction();
        transaction.status = TransactionStatus.PENDING;
        transaction.type = type;
        transaction.category = Categories.NONE;
        transaction.pendingReasons = new ArrayList<>();
        return transaction;
    }

    @Test public void appliesCategoryAndConfirms() {
        Transaction source = pending(TransactionType.EXPENSE);
        source.pendingReasons.add(io.github.localledger.model.PendingReason.MANUAL_REVIEW);
        Transaction applied = PredictionQuickConfirm.apply(source, "餐饮", 123L);
        assertTrue(applied.category.equals("餐饮"));
        assertTrue(applied.status == TransactionStatus.CONFIRMED);
        assertTrue(applied.pendingReasons.isEmpty());
        assertTrue(applied.updatedAt == 123L);
        assertTrue(source.status == TransactionStatus.PENDING);
    }

    @Test public void rejectsMissingCategoryAndUnlinkedRefund() {
        assertFalse(PredictionQuickConfirm.canApply(pending(TransactionType.EXPENSE), null));
        assertFalse(PredictionQuickConfirm.canApply(pending(TransactionType.EXPENSE), Categories.NONE));
        Transaction refund = pending(TransactionType.REFUND);
        assertFalse(PredictionQuickConfirm.canApply(refund, "餐饮"));
        refund.linkedExpenseId = 42L;
        assertTrue(PredictionQuickConfirm.canApply(refund, "餐饮"));
    }
}

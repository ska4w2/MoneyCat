package io.github.localledger.capture;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import io.github.localledger.model.PendingReason;
import io.github.localledger.model.Transaction;
import io.github.localledger.model.TransactionStatus;
import io.github.localledger.model.TransactionType;

public class AutoPostPolicyTest {
    private static Transaction expense() {
        Transaction transaction = new Transaction();
        transaction.type = TransactionType.EXPENSE;
        transaction.amountCents = 1_500L;
        transaction.accountId = 1L;
        transaction.status = TransactionStatus.PENDING;
        transaction.pendingReasons.add(PendingReason.LOW_CONFIDENCE);
        return transaction;
    }

    private static Transaction transfer() {
        Transaction transaction = new Transaction();
        transaction.type = TransactionType.TRANSFER;
        transaction.amountCents = 5_000L;
        transaction.accountId = 1L;
        transaction.transferFromAccountId = 1L;
        transaction.transferDirection = Transaction.TRANSFER_OUT;
        transaction.status = TransactionStatus.PENDING;
        return transaction;
    }

    @Test
    public void completeExpenseIsConfirmedAndReasonsCleared() {
        Transaction transaction = expense();
        assertNull(AutoPostPolicy.blockingReason(transaction));
        AutoPostPolicy.apply(transaction);
        assertEquals(TransactionStatus.CONFIRMED, transaction.status);
        assertTrue(transaction.pendingReasons.isEmpty());
    }

    @Test
    public void missingAmountBlocksAutoPosting() {
        Transaction transaction = expense();
        transaction.amountCents = null;
        assertEquals(PendingReason.MISSING_AMOUNT, AutoPostPolicy.blockingReason(transaction));
        assertFalse(AutoPostPolicy.apply(transaction));
        assertEquals(TransactionStatus.PENDING, transaction.status);
    }

    @Test
    public void missingAccountBlocksExpense() {
        Transaction transaction = expense();
        transaction.accountId = null;
        assertEquals(PendingReason.MISSING_ACCOUNT, AutoPostPolicy.blockingReason(transaction));
    }

    @Test
    public void manualReviewBlocksEvenWhenOtherFieldsExist() {
        Transaction transaction = expense();
        transaction.pendingReasons.add(PendingReason.MANUAL_REVIEW);
        assertEquals(PendingReason.MANUAL_REVIEW, AutoPostPolicy.blockingReason(transaction));
    }

    @Test
    public void sourceConflictBlocksAutoPosting() {
        Transaction transaction = expense();
        transaction.pendingReasons.add(PendingReason.SOURCE_CONFLICT);
        assertEquals(PendingReason.SOURCE_CONFLICT, AutoPostPolicy.blockingReason(transaction));
    }

    @Test
    public void exactTransferDirectionCanAutoPost() {
        Transaction transaction = transfer();
        assertNull(AutoPostPolicy.blockingReason(transaction));
        AutoPostPolicy.apply(transaction);
        assertEquals(TransactionStatus.CONFIRMED, transaction.status);
    }

    @Test
    public void transferWithMismatchedDirectionStaysPending() {
        Transaction transaction = transfer();
        transaction.transferFromAccountId = 2L;
        assertEquals(PendingReason.MANUAL_REVIEW, AutoPostPolicy.blockingReason(transaction));
    }

    @Test
    public void internalTransferNeedsTwoDifferentAccounts() {
        Transaction transaction = transfer();
        transaction.transferDirection = Transaction.TRANSFER_INTERNAL;
        transaction.transferToAccountId = 1L;
        assertEquals(PendingReason.MANUAL_REVIEW, AutoPostPolicy.blockingReason(transaction));
        transaction.transferToAccountId = 2L;
        assertNull(AutoPostPolicy.blockingReason(transaction));
    }

    @Test
    public void unlinkedRefundIsNeverAutoPosted() {
        Transaction transaction = expense();
        transaction.type = TransactionType.REFUND;
        transaction.status = TransactionStatus.REFUND_UNLINKED;
        assertEquals(PendingReason.REFUND_UNLINKED, AutoPostPolicy.blockingReason(transaction));
        AutoPostPolicy.apply(transaction);
        assertFalse(transaction.status == TransactionStatus.CONFIRMED);
    }

    @Test
    public void missingTypeStaysPending() {
        Transaction transaction = expense();
        transaction.type = null;
        assertEquals(PendingReason.TYPE_UNKNOWN, AutoPostPolicy.blockingReason(transaction));
    }
}

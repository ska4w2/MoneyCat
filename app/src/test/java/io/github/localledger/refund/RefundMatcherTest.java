package io.github.localledger.refund;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import io.github.localledger.model.Transaction;
import io.github.localledger.model.TransactionType;

public class RefundMatcherTest {
    private static Transaction expense(long id, long amount) {
        Transaction transaction = new Transaction();
        transaction.id = id;
        transaction.type = TransactionType.EXPENSE;
        transaction.amountCents = amount;
        return transaction;
    }

    private static Transaction refund(long amount) {
        Transaction transaction = new Transaction();
        transaction.type = TransactionType.REFUND;
        transaction.amountCents = amount;
        return transaction;
    }

    @Test
    public void exactAmountWinsWhenMultipleCandidates() {
        Transaction exact = expense(1, 2000);
        RefundMatcher.Match match = RefundMatcher.choose(
                Arrays.asList(expense(2, 5000), exact), 2000);
        assertNotNull(match);
        assertEquals(1, match.expense.id);
        assertTrue(match.isFullRefund(refund(2000)));
    }

    @Test
    public void singleCandidateSupportsPartialRefund() {
        RefundMatcher.Match match = RefundMatcher.choose(
                Collections.singletonList(expense(1, 5000)), 1200);
        assertNotNull(match);
        assertEquals(1, match.expense.id);
        assertFalse(match.isFullRefund(refund(1200)));
    }

    @Test
    public void multipleCandidatesAreNotGuessed() {
        assertNull(RefundMatcher.choose(
                Arrays.asList(expense(1, 5000), expense(2, 6000)), 1200));
    }

    @Test
    public void emptyCandidatesReturnNull() {
        assertNull(RefundMatcher.choose(Collections.emptyList(), 100));
        assertNull(RefundMatcher.choose(null, 100));
    }
}

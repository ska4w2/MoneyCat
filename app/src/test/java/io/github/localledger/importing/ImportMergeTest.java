package io.github.localledger.importing;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import io.github.localledger.model.CaptureChannel;
import io.github.localledger.model.ChannelStatus;
import io.github.localledger.model.PendingReason;
import io.github.localledger.model.SourceSnapshot;
import io.github.localledger.model.Transaction;
import io.github.localledger.model.TransactionStatus;
import io.github.localledger.model.TransactionType;

public class ImportMergeTest {
    private static final long T = 1_793_000_000_000L;

    @Test
    public void matchesUniqueSameMerchantWithinWindow() {
        Transaction existing = existing(41L, "全家", T);
        ImportRow official = row("import:wx:new-1", "全家", T + 1_000, "OUT", 7L);
        ImportPlanner.Plan plan = new ImportPlanner().plan(
                Collections.singletonList(official), withTransactions(existing), true);
        assertEquals(1, plan.merges.size());
        assertEquals(41L, plan.merges.get(0).existingId);
        assertTrue(plan.importable.isEmpty());
        assertEquals(0, plan.duplicateRows);
        assertEquals(0, plan.heldRows);
    }

    @Test
    public void outsideWindowDoesNotMergeOrHold() {
        Transaction existing = existing(41L, "全家", T);
        ImportRow official = row("import:wx:new-1", "全家",
                T + ImportPlanner.MERGE_WINDOW_MS + 1, "OUT", 7L);
        ImportPlanner.Plan plan = new ImportPlanner().plan(
                Collections.singletonList(official), withTransactions(existing), true);
        assertTrue(plan.merges.isEmpty());
        assertEquals(1, plan.importable.size());
        assertEquals(0, plan.heldRows);
    }

    @Test
    public void differentMerchantIsHeldInsteadOfMergedOrDuplicated() {
        Transaction existing = existing(41L, "全家", T);
        ImportRow official = row("import:wx:new-1", "罗森", T + 1_000, "OUT", 7L);
        ImportPlanner.Plan plan = new ImportPlanner().plan(
                Collections.singletonList(official), withTransactions(existing), true);
        assertTrue(plan.merges.isEmpty());
        assertTrue(plan.importable.isEmpty());
        assertEquals(1, plan.heldRows);
    }

    @Test
    public void ambiguousSameAmountCandidatesAreHeld() {
        Transaction first = existing(41L, "全家", T);
        Transaction second = existing(42L, "全家", T + 2_000);
        ImportRow official = row("import:wx:new-1", "全家", T + 1_000, "OUT", 7L);
        ImportPlanner.Plan plan = new ImportPlanner().plan(
                Collections.singletonList(official),
                new ImportPlanner.ExistingIndex(Collections.emptySet(), Collections.emptySet(),
                        Arrays.asList(first, second)), true);
        assertTrue(plan.merges.isEmpty());
        assertTrue(plan.importable.isEmpty());
        assertEquals(1, plan.heldRows);
    }

    @Test
    public void missingMerchantOnExistingCanUseUniqueCandidate() {
        Transaction existing = existing(41L, "", T);
        ImportRow official = row("import:wx:new-1", "全家", T + 1_000, "OUT", 7L);
        ImportPlanner.Plan plan = new ImportPlanner().plan(
                Collections.singletonList(official), withTransactions(existing), true);
        assertEquals(1, plan.merges.size());
        assertEquals(41L, plan.merges.get(0).existingId);
        assertTrue(plan.importable.isEmpty());
    }

    @Test
    public void transferDirectionConflictIsHeld() {
        Transaction existing = existing(41L, "张三", T);
        existing.type = TransactionType.TRANSFER;
        existing.transferDirection = Transaction.TRANSFER_OUT;
        ImportRow official = row("import:wx:new-1", "张三", T + 1_000, "IN", 7L);
        official.transaction.type = TransactionType.TRANSFER;
        official.transaction.transferDirection = Transaction.TRANSFER_IN;
        ImportPlanner.Plan plan = new ImportPlanner().plan(
                Collections.singletonList(official), withTransactions(existing), true);
        assertTrue(plan.merges.isEmpty());
        assertTrue(plan.importable.isEmpty());
        assertEquals(1, plan.heldRows);
    }

    @Test
    public void sameExistingRecordCanOnlyBeClaimedOnce() {
        Transaction existing = existing(41L, "全家", T);
        ImportRow first = row("import:wx:new-1", "全家", T + 1_000, "OUT", 7L);
        ImportRow second = row("import:wx:new-2", "全家", T + 2_000, "OUT", 7L);
        ImportPlanner.Plan plan = new ImportPlanner().plan(
                Arrays.asList(first, second), withTransactions(existing), true);
        assertEquals(1, plan.merges.size());
        assertEquals(1, plan.heldRows);
        assertTrue(plan.importable.isEmpty());
    }

    @Test
    public void importedAndManualTransactionsAreNeverMergeTargets() {
        Transaction imported = existing(41L, "全家", T);
        imported.captureChannel = CaptureChannel.IMPORT;
        Transaction manual = existing(42L, "全家", T + 2_000);
        manual.captureChannel = CaptureChannel.MANUAL;
        ImportRow official = row("import:wx:new-1", "全家", T + 1_000, "OUT", 7L);
        ImportPlanner.Plan plan = new ImportPlanner().plan(
                Collections.singletonList(official),
                new ImportPlanner.ExistingIndex(Collections.emptySet(), Collections.emptySet(),
                        Arrays.asList(imported, manual)), true);
        assertEquals(1, plan.importable.size());
        assertTrue(plan.merges.isEmpty());
    }

    @Test
    public void reconcilerFillsMissingFieldsAndAutoConfirmsEligiblePending() {
        Transaction existing = existing(41L, "", T);
        existing.captureChannel = CaptureChannel.NOTIFICATION;
        existing.status = TransactionStatus.PENDING;
        existing.pendingReasons.addAll(Arrays.asList(
                PendingReason.LOW_CONFIDENCE,
                PendingReason.MISSING_MERCHANT,
                PendingReason.NOTIFICATION_ONLY));
        existing.category = "餐饮";
        existing.note = "用户备注";
        existing.accountId = 9L;
        existing.createdAt = 123L;

        ImportRow official = row("import:wx:new-1", "罗森", T + 1_000, "OUT", 7L);
        official.transaction.createdAt = 999L;
        Transaction merged = ImportReconciler.merge(existing, official);

        assertEquals("罗森", merged.merchant);
        assertEquals(Long.valueOf(9L), merged.accountId);
        assertEquals("餐饮", merged.category);
        assertEquals("用户备注", merged.note);
        assertEquals(T, merged.eventTime);
        assertEquals(123L, merged.createdAt);
        assertEquals(TransactionStatus.CONFIRMED, merged.status);
        assertTrue(merged.pendingReasons.isEmpty());
        assertEquals(CaptureChannel.IMPORT, merged.captureChannel);
        assertEquals(ChannelStatus.SUCCESS, merged.channelStatus);
        assertEquals(0.9, merged.confidence, 0.001);
        assertEquals(4, merged.ruleVersion);
        assertEquals("official source", merged.sourceRaw);
    }

    @Test
    public void reconcilerLeavesRefundUnlinkedAndSourceConflictPending() {
        Transaction refund = existing(41L, "商家", T);
        refund.type = TransactionType.REFUND;
        refund.status = TransactionStatus.REFUND_UNLINKED;
        refund.pendingReasons.add(PendingReason.REFUND_UNLINKED);
        ImportRow refundRow = row("import:wx:refund-1", "商家", T + 1_000, "OUT", 7L);
        refundRow.transaction.type = TransactionType.REFUND;
        refundRow.transaction.status = TransactionStatus.REFUND_UNLINKED;
        refundRow.transaction.pendingReasons.add(PendingReason.REFUND_UNLINKED);
        Transaction mergedRefund = ImportReconciler.merge(refund, refundRow);
        assertEquals(TransactionStatus.REFUND_UNLINKED, mergedRefund.status);
        assertTrue(mergedRefund.pendingReasons.contains(PendingReason.REFUND_UNLINKED));

        Transaction conflict = existing(42L, "全家", T);
        conflict.pendingReasons.add(PendingReason.SOURCE_CONFLICT);
        Transaction mergedConflict = ImportReconciler.merge(conflict,
                row("import:wx:new-2", "全家", T + 1_000, "OUT", 7L));
        assertEquals(TransactionStatus.PENDING, mergedConflict.status);
        assertTrue(mergedConflict.pendingReasons.contains(PendingReason.SOURCE_CONFLICT));
    }

    private static ImportPlanner.ExistingIndex withTransactions(Transaction transaction) {
        List<Transaction> transactions = new ArrayList<>();
        transactions.add(transaction);
        return new ImportPlanner.ExistingIndex(Collections.emptySet(), Collections.emptySet(),
                transactions);
    }

    private static Transaction existing(long id, String merchant, long eventTime) {
        Transaction transaction = new Transaction();
        transaction.id = id;
        transaction.type = TransactionType.EXPENSE;
        transaction.amountCents = 2_000L;
        transaction.currency = "CNY";
        transaction.merchant = merchant;
        transaction.packageName = "com.tencent.mm";
        transaction.eventTime = eventTime;
        transaction.captureChannel = CaptureChannel.ACCESSIBILITY;
        transaction.channelStatus = ChannelStatus.SUCCESS;
        transaction.status = TransactionStatus.PENDING;
        transaction.confidence = 0.5;
        transaction.ruleVersion = 2;
        transaction.category = "未分类";
        transaction.sourceRaw = "old source";
        transaction.createdAt = 111L;
        transaction.updatedAt = 111L;
        return transaction;
    }

    private static ImportRow row(String session, String merchant, long eventTime,
                                 String direction, Long accountId) {
        Transaction transaction = new Transaction();
        transaction.type = TransactionType.EXPENSE;
        transaction.amountCents = 2_000L;
        transaction.currency = "CNY";
        transaction.merchant = merchant;
        transaction.packageName = "com.tencent.mm";
        transaction.eventTime = eventTime;
        transaction.captureChannel = CaptureChannel.IMPORT;
        transaction.channelStatus = ChannelStatus.SUCCESS;
        transaction.status = TransactionStatus.CONFIRMED;
        transaction.confidence = 0.9;
        transaction.ruleVersion = 4;
        transaction.category = "未分类";
        transaction.sourceRaw = "official source";
        transaction.transferDirection = direction;
        transaction.accountId = accountId;
        transaction.createdAt = System.currentTimeMillis();
        SourceSnapshot source = new SourceSnapshot(CaptureChannel.IMPORT,
                ChannelStatus.SUCCESS, transaction.packageName, 2_000L, merchant,
                eventTime, null, 0.9, "official source", "sha", null,
                "{}", session, false);
        return new ImportRow(transaction, Collections.singletonList(source), session);
    }
}

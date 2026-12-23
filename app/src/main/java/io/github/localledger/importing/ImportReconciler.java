package io.github.localledger.importing;

import io.github.localledger.capture.AutoPostPolicy;
import io.github.localledger.model.CaptureChannel;
import io.github.localledger.model.ChannelStatus;
import io.github.localledger.model.PendingReason;
import io.github.localledger.model.Transaction;
import io.github.localledger.model.TransactionStatus;
import io.github.localledger.model.TransactionType;
import io.github.localledger.util.Fingerprint;

/**
 * 把官方账单对上一笔应用内记录：官方来源为准，但保留用户已经填写的分类、备注、
 * 账户、不计收支和原事件时间。金额、商户、类型必须已经由 ImportPlanner 验证。
 */
public final class ImportReconciler {
    private ImportReconciler() {
    }

    public static Transaction merge(Transaction existing, ImportRow row) {
        if (existing == null) throw new IllegalArgumentException("existing == null");
        if (row == null || row.transaction == null) {
            throw new IllegalArgumentException("incoming == null");
        }
        Transaction official = row.transaction;
        Transaction merged = existing.copy();
        if (blank(merged.currency) && !blank(official.currency)) {
            merged.currency = official.currency;
        }
        if (blank(merged.merchant) && !blank(official.merchant)) {
            merged.merchant = official.merchant;
        }
        if (merged.accountId == null && official.accountId != null) {
            merged.accountId = official.accountId;
        }
        if (merged.type == TransactionType.TRANSFER) {
            if (blank(merged.transferDirection)
                    && !blank(official.transferDirection)) {
                merged.transferDirection = official.transferDirection;
            }
            if (merged.transferFromAccountId == null) {
                merged.transferFromAccountId = official.transferFromAccountId;
            }
            if (merged.transferToAccountId == null) {
                merged.transferToAccountId = official.transferToAccountId;
            }
            if (Transaction.TRANSFER_OUT.equals(merged.transferDirection)
                    && merged.transferFromAccountId == null) {
                merged.transferFromAccountId = merged.accountId;
            }
            if (Transaction.TRANSFER_IN.equals(merged.transferDirection)
                    && merged.transferToAccountId == null) {
                merged.transferToAccountId = merged.accountId;
            }
        }
        if (blank(merged.category) || "未分类".equals(merged.category)) {
            if (!blank(official.category)) merged.category = official.category;
        }
        if (merged.pageTime == null && official.pageTime != null) {
            merged.pageTime = official.pageTime;
        }
        merged.confidence = Math.max(merged.confidence, official.confidence);
        merged.ruleVersion = Math.max(merged.ruleVersion, official.ruleVersion);
        // 官方账单成为这笔账的主来源；原来的通知/无障碍/OCR 来源仍保存在 sources 中。
        merged.captureChannel = CaptureChannel.IMPORT;
        merged.channelStatus = ChannelStatus.SUCCESS;
        merged.sourceRaw = official.sourceRaw;
        merged.dedupFingerprint = Fingerprint.of(merged);
        if (merged.status == null || merged.status == TransactionStatus.PENDING) {
            clearResolvedReasons(merged);
            AutoPostPolicy.apply(merged);
        }
        merged.updatedAt = System.currentTimeMillis();
        return merged;
    }

    private static void clearResolvedReasons(Transaction merged) {
        if (merged.pendingReasons == null) return;
        merged.pendingReasons.remove(PendingReason.LOW_CONFIDENCE);
        merged.pendingReasons.remove(PendingReason.NOTIFICATION_ONLY);
        merged.pendingReasons.remove(PendingReason.EMPTY_ACCESSIBILITY);
        if (merged.amountCents != null && merged.amountCents > 0) {
            merged.pendingReasons.remove(PendingReason.MISSING_AMOUNT);
        }
        if (!blank(merged.merchant)) {
            merged.pendingReasons.remove(PendingReason.MISSING_MERCHANT);
        }
        if (merged.type != null) {
            merged.pendingReasons.remove(PendingReason.TYPE_UNKNOWN);
        }
    }

    private static boolean blank(String value) {
        return value == null || value.trim().isEmpty();
    }
}

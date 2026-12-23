package io.github.localledger.capture;

import io.github.localledger.model.PendingReason;
import io.github.localledger.model.Transaction;
import io.github.localledger.model.TransactionStatus;
import io.github.localledger.model.TransactionType;

/**
 * 自动入账的唯一门槛。只拦金额/方向缺失、多源冲突、采集失败、未关联退款、
 * 以及无法确定账户或转账方向的记录；低置信、缺商户、仅通知来源不再拦账。
 *
 * 不改写数据，方便单元测试和后续重算。
 */
public final class AutoPostPolicy {
    private AutoPostPolicy() {
    }

    /** 返回阻止自动入账的第一个具体原因；可自动入账时返回 null。 */
    public static PendingReason blockingReason(Transaction transaction) {
        if (transaction == null || transaction.type == null) return PendingReason.TYPE_UNKNOWN;
        if (transaction.type == TransactionType.REFUND
                || transaction.status == TransactionStatus.REFUND_UNLINKED) {
            return PendingReason.REFUND_UNLINKED;
        }
        if (transaction.amountCents == null || transaction.amountCents <= 0L) {
            return PendingReason.MISSING_AMOUNT;
        }
        if (contains(transaction, PendingReason.TYPE_UNKNOWN)) return PendingReason.TYPE_UNKNOWN;
        if (contains(transaction, PendingReason.SOURCE_CONFLICT)) {
            return PendingReason.SOURCE_CONFLICT;
        }
        if (contains(transaction, PendingReason.CAPTURE_FAILED)) {
            return PendingReason.CAPTURE_FAILED;
        }
        if (contains(transaction, PendingReason.MANUAL_REVIEW)) return PendingReason.MANUAL_REVIEW;
        if (contains(transaction, PendingReason.SOURCE_ACCOUNT_AMBIGUOUS)) {
            return PendingReason.SOURCE_ACCOUNT_AMBIGUOUS;
        }
        if (contains(transaction, PendingReason.SOURCE_ACCOUNT_UNMAPPED)) {
            return PendingReason.SOURCE_ACCOUNT_UNMAPPED;
        }
        if (transaction.type == TransactionType.TRANSFER) {
            if (transaction.accountId == null) return PendingReason.MISSING_ACCOUNT;
            String direction = transaction.transferDirection == null
                    ? "" : transaction.transferDirection;
            if (Transaction.TRANSFER_INTERNAL.equals(direction)) {
                return transaction.transferFromAccountId != null
                        && transaction.transferToAccountId != null
                        && !transaction.transferFromAccountId.equals(transaction.transferToAccountId)
                        ? null : PendingReason.MANUAL_REVIEW;
            }
            if (Transaction.TRANSFER_OUT.equals(direction)) {
                return transaction.accountId.equals(transaction.transferFromAccountId)
                        ? null : PendingReason.MANUAL_REVIEW;
            }
            if (Transaction.TRANSFER_IN.equals(direction)) {
                return transaction.accountId.equals(transaction.transferToAccountId)
                        ? null : PendingReason.MANUAL_REVIEW;
            }
            return PendingReason.MANUAL_REVIEW;
        }
        return transaction.accountId == null ? PendingReason.MISSING_ACCOUNT : null;
    }

    public static boolean canAutoPost(Transaction transaction) {
        return blockingReason(transaction) == null;
    }

    /**
     * 可入账时置为 CONFIRMED 并清掉所有不再成立的理由；否则原样返回 false。
     */
    public static boolean apply(Transaction transaction) {
        if (!canAutoPost(transaction)) return false;
        transaction.status = TransactionStatus.CONFIRMED;
        if (transaction.pendingReasons != null) transaction.pendingReasons.clear();
        return true;
    }

    private static boolean contains(Transaction transaction, PendingReason reason) {
        return transaction.pendingReasons != null && transaction.pendingReasons.contains(reason);
    }
}

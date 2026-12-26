package io.github.localledger.classify;

import io.github.localledger.model.Categories;
import io.github.localledger.model.ChannelStatus;
import io.github.localledger.model.Transaction;
import io.github.localledger.model.TransactionStatus;
import io.github.localledger.model.TransactionType;

/** 按推测分类入账的共用判断和应用逻辑，避免待确认列表和单据页行为分叉。 */
public final class PredictionQuickConfirm {
    private PredictionQuickConfirm() {
    }

    public static boolean canApply(Transaction transaction, String predictedCategory) {
        if (transaction == null || transaction.status == TransactionStatus.CONFIRMED) return false;
        if (predictedCategory == null || predictedCategory.isEmpty()
                || Categories.NONE.equals(predictedCategory)) return false;
        return transaction.type != TransactionType.REFUND || transaction.linkedExpenseId != null;
    }

    public static Transaction apply(Transaction transaction, String predictedCategory, long now) {
        Transaction copy = transaction.copy();
        copy.category = predictedCategory;
        copy.status = TransactionStatus.CONFIRMED;
        copy.channelStatus = ChannelStatus.SUCCESS;
        copy.pendingReasons.clear();
        copy.updatedAt = now;
        return copy;
    }
}

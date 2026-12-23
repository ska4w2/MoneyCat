package io.github.localledger.refund;

import java.util.ArrayList;
import java.util.List;

import io.github.localledger.data.LedgerStore;
import io.github.localledger.model.Transaction;

/**
 * 退款自动关联：只在候选唯一时连接，绝不猜。
 *
 * 规则：同包名、同商户、已确认支出、未退款、时间早于退款 30 天内、原金额不小于退款金额。
 * 同金额候选优先；若同金额唯一则直接关联，否则仅当全部候选唯一时才关联（部分退款）。
 * 多候选一律返回 null，由“退款待关联”队列让用户选择。
 */
public final class RefundMatcher {
    public static final long WINDOW_MS = 30L * 24 * 60 * 60 * 1000;

    private RefundMatcher() {
    }

    public static Match find(LedgerStore store, Transaction refund) {
        if (store == null || refund == null || refund.amountCents == null
                || refund.amountCents <= 0 || refund.merchant == null
                || refund.merchant.isEmpty() || refund.eventTime <= 0) {
            return null;
        }
        List<Transaction> candidates = store.findRefundCandidates(
                refund.packageName, refund.merchant, refund.amountCents,
                refund.eventTime - WINDOW_MS, refund.eventTime);
        return choose(candidates, refund.amountCents);
    }

    /**
     * 纯选择逻辑，便于单测：同金额唯一优先，其次全部候选唯一；多候选不猜。
     */
    public static Match choose(List<Transaction> candidates, long refundAmountCents) {
        if (candidates == null || candidates.isEmpty()) return null;
        List<Transaction> exact = new ArrayList<>();
        for (Transaction candidate : candidates) {
            if (candidate.amountCents != null
                    && candidate.amountCents.longValue() == refundAmountCents) {
                exact.add(candidate);
            }
        }
        if (exact.size() == 1) return new Match(exact.get(0));
        if (candidates.size() == 1) return new Match(candidates.get(0));
        return null;
    }

    public static final class Match {
        public final Transaction expense;

        public Match(Transaction expense) {
            this.expense = expense;
        }

        public boolean isFullRefund(Transaction refund) {
            return expense.amountCents != null && refund.amountCents != null
                    && expense.amountCents.longValue() == refund.amountCents.longValue();
        }
    }
}

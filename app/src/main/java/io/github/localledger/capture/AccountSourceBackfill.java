package io.github.localledger.capture;

import java.util.List;

import io.github.localledger.data.LedgerStore;
import io.github.localledger.model.Account;
import io.github.localledger.model.AccountSourceRule;
import io.github.localledger.model.CaptureChannel;
import io.github.localledger.model.PendingReason;
import io.github.localledger.model.SourceSnapshot;
import io.github.localledger.model.Transaction;
import io.github.localledger.model.TransactionSource;
import io.github.localledger.model.TransactionType;

/**
 * 用户保存通知来源规则后可显式选择“应用到未分配历史”。
 * 只处理有通知来源、账户仍为空、不是转账的历史交易；结果仍可逐笔人工改。
 */
public final class AccountSourceBackfill {
    private AccountSourceBackfill() {}

    public static final class Result {
        public int scanned;
        public int assigned;
        public int ambiguous;
        public int changed;
        public int skippedWithAccount;
        public int skippedTransfer;
    }

    public static Result apply(LedgerStore store) {
        Result result = new Result();
        List<Transaction> transactions = store.listAllTransactions();
        List<Account> accounts = store.listAccounts(false);
        for (Transaction transaction : transactions) {
            result.scanned++;
            if (transaction.accountId != null) {
                result.skippedWithAccount++;
                continue;
            }
            if (transaction.type == TransactionType.TRANSFER) {
                // 转账有转出/转入方向，来源规则不能单凭来源猜方向或内部账户。
                result.skippedTransfer++;
                continue;
            }
            SourceSnapshot notification = latestNotificationSource(store.loadSources(transaction.id));
            if (notification == null) continue;
            String channelId = "";
            try {
                org.json.JSONObject meta = new org.json.JSONObject(notification.metaJson);
                channelId = meta.optString("channel_id", "");
            } catch (Exception ignored) {
                // 旧来源没有渠道时仍尝试关键词规则。
            }
            List<AccountSourceRule> rules =
                    store.listAccountSourceRulesForPackage(notification.packageName);
            String text = (notification.rawSummary == null ? "" : notification.rawSummary)
                    + "\n" + (transaction.merchant == null ? "" : transaction.merchant);
            AccountSourceResolver.Resolution resolution = AccountSourceResolver.resolve(
                    notification.packageName, channelId, text, rules, accounts);
            if (resolution.outcome == AccountSourceResolver.Outcome.NO_RULE) continue;
            boolean changed = false;
            if (resolution.outcome == AccountSourceResolver.Outcome.MATCHED) {
                transaction.accountId = resolution.accountId;
                changed |= transaction.pendingReasons.remove(PendingReason.SOURCE_ACCOUNT_UNMAPPED);
                changed |= transaction.pendingReasons.remove(PendingReason.SOURCE_ACCOUNT_AMBIGUOUS);
                result.assigned++;
            } else if (resolution.outcome == AccountSourceResolver.Outcome.AMBIGUOUS) {
                changed |= transaction.pendingReasons.add(PendingReason.SOURCE_ACCOUNT_AMBIGUOUS);
                changed |= transaction.pendingReasons.remove(PendingReason.SOURCE_ACCOUNT_UNMAPPED);
                result.ambiguous++;
            } else if (resolution.outcome == AccountSourceResolver.Outcome.UNMAPPED) {
                changed |= transaction.pendingReasons.remove(PendingReason.SOURCE_ACCOUNT_AMBIGUOUS);
                changed |= transaction.pendingReasons.add(PendingReason.SOURCE_ACCOUNT_UNMAPPED);
            }
            if (changed) {
                transaction.updatedAt = System.currentTimeMillis();
                store.updateTransaction(transaction);
                result.changed++;
            }
        }
        return result;
    }

    private static SourceSnapshot latestNotificationSource(List<TransactionSource> sources) {
        if (sources == null) return null;
        SourceSnapshot found = null;
        for (TransactionSource source : sources) {
            if (source != null && source.snapshot != null
                    && source.snapshot.channel == CaptureChannel.NOTIFICATION) {
                found = source.snapshot;
            }
        }
        return found;
    }
}

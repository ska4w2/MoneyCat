package io.github.localledger.capture;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import io.github.localledger.config.AppConfig;
import io.github.localledger.config.RuleConfig;
import io.github.localledger.model.Categories;
import io.github.localledger.data.LedgerStore;
import io.github.localledger.model.Account;
import io.github.localledger.model.AccountSourceRule;
import io.github.localledger.model.AccountType;
import io.github.localledger.model.CaptureChannel;
import io.github.localledger.model.ChannelStatus;
import io.github.localledger.model.ParsedFields;
import io.github.localledger.model.PendingReason;
import io.github.localledger.model.SourceSnapshot;
import io.github.localledger.model.Transaction;
import io.github.localledger.model.TransactionStatus;
import io.github.localledger.model.TransactionType;
import io.github.localledger.notify.TransactionNotifier;
import io.github.localledger.refund.RefundMatcher;
import io.github.localledger.util.Sanitizer;
import io.github.localledger.util.TargetApps;

/**
 * 采集结果落账。阶段 1 不自动合并、不自动确认；冲突/缺失一律保留来源并进队列。
 */
public final class CapturePipeline {
    private final LedgerStore store;
    private final TransactionNotifier notifier;

    public CapturePipeline(LedgerStore store) {
        this(store, null);
    }

    public CapturePipeline(LedgerStore store, TransactionNotifier notifier) {
        this.store = store;
        this.notifier = notifier;
    }

    public Transaction recordAccessibility(ParsedFields parsed, PageSignal signal,
                                           SourceSnapshot source) {
        Transaction transaction = baseTransaction(parsed, source);
        transaction.status = TransactionType.REFUND == transaction.type
                ? TransactionStatus.REFUND_UNLINKED
                : TransactionStatus.PENDING;
        if (transaction.type == TransactionType.REFUND
                && !transaction.pendingReasons.contains(PendingReason.REFUND_UNLINKED)) {
            transaction.pendingReasons.add(PendingReason.REFUND_UNLINKED);
        }
        addCaptureReasons(transaction, parsed, source);
        if (hasSameMerchantDouble(transaction)) {
            addReason(transaction, PendingReason.MANUAL_REVIEW);
            transaction.confidence = Math.min(transaction.confidence, 0.6d);
        }
        RefundMatcher.Match refundMatch = prepareRefundLink(transaction);
        if (refundMatch == null) tryAutoConfirmTransferPage(transaction, parsed, signal, source);
        applyAutoPost(transaction);
        store.insertTransaction(transaction, Collections.singletonList(source));
        finishRefundLink(refundMatch, transaction);
        notifyCaptured(transaction);
        return transaction;
    }

    /** 将 OCR 结果并到同一无障碍 session；无障碍可读时以无障碍字段为准。 */
    public Transaction recordOcr(Transaction existing, ParsedFields parsed,
                                 PageSignal signal, SourceSnapshot source) {
        return recordOcr(existing, parsed, signal, source, null);
    }

    /**
     * @param expectedCents 通知/页面已有的金额；用于和 OCR 金额交叉验证。
     *                      不一致时不采用 OCR 商户，避免把别的页面文字记到这笔账上。
     */
    public Transaction recordOcr(Transaction existing, ParsedFields parsed,
                                 PageSignal signal, SourceSnapshot source,
                                 Long expectedCents) {
        boolean amountConflict = expectedCents != null && parsed.amountCents != null
                && !expectedCents.equals(parsed.amountCents);
        if (existing == null) {
            Transaction transaction = baseTransaction(parsed, source);
            transaction.channelStatus = source.status;
            addCaptureReasons(transaction, parsed, source);
            if (amountConflict) {
                addReason(transaction, PendingReason.SOURCE_CONFLICT);
            } else {
                applyOcrMerchant(transaction, parsed);
                applyMerchantCategory(transaction);
            }
            applyAutoPost(transaction);
            store.insertTransaction(transaction, Collections.singletonList(source));
            notifyCaptured(transaction);
            return transaction;
        }

        store.addSource(existing.id, source);
        boolean conflict = false;
        if (existing.amountCents == null && parsed.amountCents != null) {
            existing.amountCents = parsed.amountCents;
        } else if (existing.amountCents != null && parsed.amountCents != null
                && !existing.amountCents.equals(parsed.amountCents)) {
            conflict = true;
        }
        if (!amountConflict) {
            boolean merchantFilled = isBlank(existing.merchant)
                    && !isBlank(parsed.merchant);
            if (merchantFilled) {
                existing.merchant = parsed.merchant.trim();
            } else if (!isBlank(existing.merchant) && !isBlank(parsed.merchant)
                    && !existing.merchant.equals(parsed.merchant)) {
                conflict = true;
            }
        }
        if (existing.pageTime == null && parsed.pageTime != null) existing.pageTime = parsed.pageTime;
        if (existing.type == TransactionType.EXPENSE && parsed.type != null
                && parsed.type != TransactionType.EXPENSE) {
            // 无障碍占位 EXPENSE，但 OCR 明确判定为退款/转账/收入时，若无障碍文本为空则采用 OCR。
            if (existing.channelStatus == ChannelStatus.EMPTY_TEXT) {
                existing.type = parsed.type;
                if (parsed.type == TransactionType.REFUND) {
                    existing.status = TransactionStatus.REFUND_UNLINKED;
                    addReason(existing, PendingReason.REFUND_UNLINKED);
                }
            } else if (parsed.type == TransactionType.REFUND) {
                conflict = true;
            }
        }
        existing.confidence = Math.max(existing.confidence, parsed.confidence);
        existing.updatedAt = System.currentTimeMillis();
        existing.dedupFingerprint = fingerprint(existing);
        boolean wasConfirmed = existing.status == TransactionStatus.CONFIRMED;
        if (!wasConfirmed) {
            for (PendingReason reason : parsed.reasons) addReason(existing, reason);
        }
        if (amountConflict || conflict) {
            addReason(existing, PendingReason.SOURCE_CONFLICT);
            existing.status = TransactionStatus.PENDING;
        }
        if (!amountConflict) applyMerchantCategory(existing);
        applyAutoPost(existing);
        store.updateTransaction(existing);
        return existing;
    }

    private static void applyOcrMerchant(Transaction transaction, ParsedFields parsed) {
        if (!isBlank(parsed.merchant)) transaction.merchant = parsed.merchant.trim();
    }

    private static void applyMerchantCategory(Transaction transaction) {
        if (transaction == null || isBlank(transaction.merchant)) return;
        if (transaction.category != null && !transaction.category.isEmpty()
                && !"未分类".equals(transaction.category)) return;
        String mapped = io.github.localledger.classify.MerchantCategoryMapper.map(
                transaction.merchant);
        if (mapped != null) transaction.category = mapped;
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }

    public void recordOcrFailure(Transaction existing, SourceSnapshot source, String error) {
        if (existing == null) {
            Transaction failed = new Transaction();
            failed.captureChannel = CaptureChannel.OCR;
            failed.channelStatus = source.status;
            failed.packageName = source.packageName;
            failed.accountId = inferAccountId(source.packageName);
            failed.eventTime = source.eventTime;
            failed.confidence = 0.1d;
            failed.sourceRaw = source.rawSummary;
            failed.category = "未分类";
            failed.dedupFingerprint = "";
            failed.status = TransactionStatus.PENDING;
            failed.pendingReasons.add(PendingReason.CAPTURE_FAILED);
            failed.pendingReasons.add(PendingReason.MANUAL_REVIEW);
            failed.note = error == null ? "" : error;
            store.insertTransaction(failed, Collections.singletonList(source));
            return;
        }
        store.addSource(existing.id, source);
        addReason(existing, PendingReason.CAPTURE_FAILED);
        addReason(existing, PendingReason.MANUAL_REVIEW);
        existing.updatedAt = System.currentTimeMillis();
        store.updateTransaction(existing);
    }

    public Transaction recordNotification(ParsedFields parsed, SourceSnapshot source) {
        AccountSourceResolver.Resolution accountResolution =
                resolveNotificationSource(parsed, source);
        SourceSnapshot annotatedSource = annotateSourceAccount(source, accountResolution);
        long window = AppConfig.DEDUP_WINDOW_MS;
        List<Transaction> candidates = parsed.amountCents == null
                ? Collections.emptyList()
                : store.findRecentByAmount(source.packageName, parsed.amountCents,
                source.eventTime, window);

        Transaction match = chooseNotificationMatch(candidates, parsed);
        if (match != null) {
            String wanted = Sanitizer.normalizeMerchant(parsed.merchant);
            String existing = Sanitizer.normalizeMerchant(match.merchant);
            boolean exactCounterparty = !wanted.isEmpty() && wanted.equals(existing);
            store.addSource(match.id, tagMeta(annotatedSource, exactCounterparty
                    ? "counterparty_matched" : "merchant_fallback"));
            if (match.type != TransactionType.TRANSFER) {
                applySourceAccount(match, accountResolution);
            }
            if (match.pageTime == null) match.pageTime = parsed.pageTime;
            match.confidence = Math.max(match.confidence, Math.min(parsed.confidence,
                    AppConfig.NOTIFICATION_CONFIDENCE_CAP));
            match.updatedAt = System.currentTimeMillis();
            store.updateTransaction(match);
            return match;
        }

        Transaction transaction = baseTransaction(parsed, source);
        if (source.channel == CaptureChannel.NOTIFICATION
                && accountResolution.outcome != AccountSourceResolver.Outcome.NO_RULE) {
            // 用户已为这个通知来源配置规则：不要再用“只有一个账户”的旧回退猜账户。
            transaction.accountId = null;
            if (transaction.type != TransactionType.TRANSFER) {
                applySourceAccount(transaction, accountResolution);
            }
        }
        transaction.confidence = Math.min(transaction.confidence, AppConfig.NOTIFICATION_CONFIDENCE_CAP);
        transaction.status = transaction.type == TransactionType.REFUND
                ? TransactionStatus.REFUND_UNLINKED
                : TransactionStatus.PENDING;
        if (transaction.type == TransactionType.REFUND) addReason(transaction, PendingReason.REFUND_UNLINKED);
        addReason(transaction, PendingReason.NOTIFICATION_ONLY);
        if (candidates.size() > 1) addReason(transaction, PendingReason.SOURCE_CONFLICT);
        applyAutoPost(transaction);
        store.insertTransaction(transaction, Collections.singletonList(annotatedSource));
        notifyCaptured(transaction);
        return transaction;
    }

    private AccountSourceResolver.Resolution resolveNotificationSource(
            ParsedFields parsed, SourceSnapshot source) {
        if (source.channel != CaptureChannel.NOTIFICATION) {
            return AccountSourceResolver.resolve("", "", "",
                    Collections.emptyList(), Collections.emptyList());
        }
        String channelId = "";
        try {
            org.json.JSONObject meta = new org.json.JSONObject(source.metaJson);
            channelId = meta.optString("channel_id", "");
        } catch (Exception ignored) {
            // 旧记录可能没有渠道字段；只有关键词规则仍可命中。
        }
        List<AccountSourceRule> rules = store.listAccountSourceRulesForPackage(source.packageName);
        List<Account> accounts = store.listAccounts(false);
        String text = (source.rawSummary == null ? "" : source.rawSummary)
                + "\n" + (parsed.merchant == null ? "" : parsed.merchant);
        return AccountSourceResolver.resolve(source.packageName, channelId, text, rules, accounts);
    }

    private SourceSnapshot annotateSourceAccount(SourceSnapshot source,
                                                  AccountSourceResolver.Resolution resolution) {
        try {
            org.json.JSONObject meta = new org.json.JSONObject(source.metaJson);
            meta.put("source_account_outcome", resolution.outcome.name());
            if (resolution.ruleId > 0) meta.put("source_account_rule_id", resolution.ruleId);
            if (resolution.accountId != null) meta.put("source_account_id", resolution.accountId);
            return new SourceSnapshot(source.channel, source.status, source.packageName,
                    source.amountCents, source.merchant, source.eventTime, source.pageTime,
                    source.confidence, source.rawSummary, source.rawSha256,
                    source.notificationPostTime, meta.toString(), source.sessionId,
                    source.textEmpty);
        } catch (Exception ignored) {
            return source;
        }
    }

    private void applySourceAccount(Transaction transaction,
                                    AccountSourceResolver.Resolution resolution) {
        if (resolution.outcome == AccountSourceResolver.Outcome.MATCHED) {
            if (transaction.accountId == null) transaction.accountId = resolution.accountId;
        } else if (resolution.outcome == AccountSourceResolver.Outcome.AMBIGUOUS
                || resolution.outcome == AccountSourceResolver.Outcome.UNMAPPED) {
            if (transaction.accountId == null && resolution.pendingReason != null) {
                addReason(transaction, resolution.pendingReason);
            }
        }
    }

    private void notifyCaptured(Transaction transaction) {
        if (notifier == null) return;
        try {
            notifier.notifyCaptured(transaction);
        } catch (RuntimeException ignored) {
            // 通知失败不能影响已入库的交易。
        }
    }

    /**
     * 微信/支付宝“转账成功”“你已收款”等结果页不依赖系统通知。
     * 只自动确认强结果页上的转出或明确收款；其他情况仍进入待确认队列。
     */
    private void tryAutoConfirmTransferPage(Transaction transaction, ParsedFields parsed,
                                            PageSignal signal, SourceSnapshot source) {
        if (!CapturePolicy.isTransferPageAutoConfirmable(transaction, parsed, signal,
                source.channel, source.status)) return;
        Long accountId = transaction.accountId != null
                ? transaction.accountId : inferAccountId(source.packageName);
        if (accountId == null) return;
        if (transaction.type == TransactionType.TRANSFER) {
            transaction.accountId = accountId;
            transaction.transferDirection = Transaction.TRANSFER_OUT;
            transaction.transferFromAccountId = accountId;
            transaction.transferToAccountId = null;
        } else {
            transaction.accountId = accountId;
        }
        transaction.category = Categories.TRANSFER;
        transaction.status = TransactionStatus.CONFIRMED;
        transaction.pendingReasons.clear();
    }

    public void confirm(Transaction transaction) {
        transaction.status = TransactionStatus.CONFIRMED;
        transaction.pendingReasons.clear();
        store.updateTransaction(transaction);
    }

    /** 阶段 1 的退款手动关联：只做一对一冲正标记，不做自动匹配。 */
    public void linkRefund(Transaction refund, long expenseId) {
        Transaction expense = store.findTransaction(expenseId);
        if (expense == null) throw new IllegalArgumentException("原支出不存在");
        if (expense.type != TransactionType.EXPENSE) throw new IllegalArgumentException("只能关联支出");
        if ("资金流转-还款".equals(expense.subType)) throw new IllegalArgumentException("还款类不计消费，不能作为退款原支出");
        refund.linkedExpenseId = expenseId;
        refund.status = TransactionStatus.CONFIRMED;
        refund.pendingReasons.clear();
        store.updateTransaction(refund);
        expense.refunded = refund.amountCents != null && expense.amountCents != null
                && refund.amountCents.longValue() == expense.amountCents.longValue();
        expense.updatedAt = System.currentTimeMillis();
        store.updateTransaction(expense);
    }

    public void delete(long transactionId) {
        store.deleteTransaction(transactionId);
    }

    private RefundMatcher.Match prepareRefundLink(Transaction transaction) {
        if (transaction.type != TransactionType.REFUND) return null;
        for (PendingReason reason : transaction.pendingReasons) {
            if (reason != PendingReason.REFUND_UNLINKED
                    && reason != PendingReason.LOW_CONFIDENCE) {
                return null;
            }
        }
        RefundMatcher.Match match = RefundMatcher.find(store, transaction);
        if (match == null) return null;
        transaction.linkedExpenseId = match.expense.id;
        transaction.status = TransactionStatus.CONFIRMED;
        transaction.pendingReasons.remove(PendingReason.REFUND_UNLINKED);
        transaction.pendingReasons.remove(PendingReason.LOW_CONFIDENCE);
        return match;
    }

    private void finishRefundLink(RefundMatcher.Match match, Transaction refund) {
        if (match == null) return;
        match.expense.refunded = match.isFullRefund(refund);
        match.expense.updatedAt = System.currentTimeMillis();
        store.updateTransaction(match.expense);
    }

    /**
     * 通知与页面记录的唯一候选：社交收支看同类型 + 同对方；无对方时只接受唯一候选。
     * 多候选不自动合并，交给 SOURCE_CONFLICT 待确认，避免把两笔同金额转账合成一笔。
     */
    static Transaction chooseNotificationMatch(List<Transaction> candidates, ParsedFields parsed) {
        if (candidates == null || candidates.isEmpty()) return null;
        boolean social = parsed.type == TransactionType.TRANSFER
                || parsed.type == TransactionType.INCOME;
        String wanted = Sanitizer.normalizeMerchant(parsed.merchant);
        List<Transaction> usable = new ArrayList<>();
        for (Transaction candidate : candidates) {
            if (candidate == null || candidate.type == TransactionType.REFUND) continue;
            if (candidate.type != parsed.type) continue;
            String existing = Sanitizer.normalizeMerchant(candidate.merchant);
            if (!wanted.isEmpty() && !existing.isEmpty() && !wanted.equals(existing)) continue;
            usable.add(candidate);
        }
        if (usable.isEmpty()) return null;
        if (!social) return usable.size() == 1 ? usable.get(0) : null;

        if (!wanted.isEmpty()) {
            Transaction exact = null;
            int exactCount = 0;
            for (Transaction candidate : usable) {
                if (wanted.equals(Sanitizer.normalizeMerchant(candidate.merchant))) {
                    exact = candidate;
                    exactCount++;
                }
            }
            return exactCount == 1 ? exact : null;
        }
        return usable.size() == 1 ? usable.get(0) : null;
    }

    private static SourceSnapshot tagMeta(SourceSnapshot source, String key) {
        try {
            org.json.JSONObject meta = new org.json.JSONObject(source.metaJson);
            meta.put(key, true);
            return new SourceSnapshot(source.channel, source.status, source.packageName,
                    source.amountCents, source.merchant, source.eventTime, source.pageTime,
                    source.confidence, source.rawSummary, source.rawSha256,
                    source.notificationPostTime, meta.toString(), source.sessionId,
                    source.textEmpty);
        } catch (Exception ex) {
            return source;
        }
    }

    private Transaction baseTransaction(ParsedFields parsed, SourceSnapshot source) {
        Transaction transaction = new Transaction();
        transaction.type = parsed.type == null ? TransactionType.EXPENSE : parsed.type;
        transaction.subType = parsed.subType == null ? "" : parsed.subType;
        transaction.amountCents = parsed.amountCents;
        transaction.merchant = parsed.merchant == null ? "" : parsed.merchant;
        transaction.packageName = source.packageName;
        transaction.accountId = transaction.type == TransactionType.TRANSFER
                ? null : inferAccountId(source.packageName);
        transaction.category = "未分类";
        transaction.eventTime = source.eventTime;
        transaction.pageTime = parsed.pageTime;
        transaction.captureChannel = source.channel;
        transaction.channelStatus = source.status;
        transaction.confidence = parsed.confidence;
        transaction.sourceRaw = parsed.rawSummary == null ? source.rawSummary : parsed.rawSummary;
        transaction.dedupFingerprint = fingerprint(transaction);
        transaction.status = TransactionStatus.PENDING;
        transaction.pendingReasons = new ArrayList<>(parsed.reasons);
        transaction.ruleVersion = RuleConfig.RULE_VERSION;
        return transaction;
    }

    private void addCaptureReasons(Transaction transaction, ParsedFields parsed, SourceSnapshot source) {
        if (source.status == ChannelStatus.EMPTY_TEXT) addReason(transaction, PendingReason.EMPTY_ACCESSIBILITY);
        if (source.channel == CaptureChannel.NOTIFICATION) addReason(transaction, PendingReason.NOTIFICATION_ONLY);
        if (parsed.amountCents == null) addReason(transaction, PendingReason.MISSING_AMOUNT);
        if (parsed.type == null) addReason(transaction, PendingReason.TYPE_UNKNOWN);
        if (transaction.confidence < AppConfig.LOW_CONFIDENCE_THRESHOLD) {
            addReason(transaction, PendingReason.LOW_CONFIDENCE);
        }
    }

    /**
     * 按支付包名推断账户：微信/支付宝各恰好一个时自动归属；只有一个账户时也归属；
     * 多账户且无法唯一判断时保持未分配，交给待确认页。
     */
    private Long inferAccountId(String packageName) {
        List<Account> accounts = store.listAccounts(false);
        AccountType wanted = null;
        if (TargetApps.WECHAT.equals(packageName)) wanted = AccountType.WECHAT;
        else if (TargetApps.ALIPAY.equals(packageName)) wanted = AccountType.ALIPAY;
        Long matched = null;
        int matchCount = 0;
        for (Account account : accounts) {
            if (wanted != null && account.type == wanted) {
                matched = account.id;
                matchCount++;
            }
        }
        if (matchCount == 1) return matched;
        if (accounts.size() == 1) return accounts.get(0).id;
        return null;
    }

    private boolean hasSameMerchantDouble(Transaction transaction) {
        if (transaction.amountCents == null || transaction.merchant == null
                || transaction.merchant.isEmpty()) return false;
        List<Transaction> same = store.findSameMerchantAndAmount(transaction.packageName,
                transaction.merchant, transaction.amountCents, transaction.eventTime,
                AppConfig.SAME_MERCHANT_DOUBLE_WINDOW_MS);
        return !same.isEmpty();
    }

    private static String fingerprint(Transaction transaction) {
        if (transaction.amountCents == null) return "";
        long bucket = transaction.eventTime / AppConfig.DEDUP_WINDOW_MS;
        String basis = transaction.packageName
                + "|" + (transaction.type == null ? "" : transaction.type.wireName)
                + "|" + transaction.amountCents
                + "|" + Sanitizer.normalizeMerchant(transaction.merchant)
                + "|" + bucket;
        return Sanitizer.sha256Hex(basis);
    }

    private static void addReason(Transaction transaction, PendingReason reason) {
        if (reason != null && !transaction.pendingReasons.contains(reason)) {
            transaction.pendingReasons.add(reason);
        }
    }

    /**
     * 采集链路的统一后置步骤：满足门槛就自动入账并清掉“缺商户/低置信/仅通知”
     * 这类提醒；不满足则写下具体阻断原因，仍交给待确认队列。
     */
    private static boolean applyAutoPost(Transaction transaction) {
        if (AutoPostPolicy.apply(transaction)) return true;
        PendingReason blocker = AutoPostPolicy.blockingReason(transaction);
        if (blocker != null) addReason(transaction, blocker);
        if (transaction.pendingReasons.isEmpty()) addReason(transaction, PendingReason.MANUAL_REVIEW);
        return false;
    }
}

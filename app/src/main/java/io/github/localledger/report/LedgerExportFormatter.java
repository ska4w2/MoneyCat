package io.github.localledger.report;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.Collections;
import java.util.List;
import java.util.Map;

import io.github.localledger.model.Account;
import io.github.localledger.model.AccountSourceRule;
import io.github.localledger.model.BalanceAdjustment;
import io.github.localledger.model.CaptureChannel;
import io.github.localledger.model.CategoryRule;
import io.github.localledger.model.MonthlyBudget;
import io.github.localledger.model.PendingReason;
import io.github.localledger.model.SourceSnapshot;
import io.github.localledger.model.Transaction;
import io.github.localledger.util.AmountParser;
import io.github.localledger.util.TimeUtils;

/** JSON/CSV 导出格式化；只输出摘要和结构化字段，不输出页面原文/截图。 */
public final class LedgerExportFormatter {
    private static final String CSV_HEADER = "id,type,sub_type,amount_cents,amount_display,"
            + "currency,merchant,package_name,category,event_time,event_time_iso,page_time,"
            + "page_time_iso,capture_channel,channel_status,confidence,dedup_fingerprint,"
            + "linked_expense_id,status,pending_reasons,refunded,rule_version,note,"
            + "account_id,transfer_direction,transfer_from_account_id,transfer_to_account_id,"
            + "created_at,updated_at,source_channels,source_count,exclude_from_stats";

    private LedgerExportFormatter() {
    }

    public static JSONObject buildJson(ExportPayload payload) {
        try {
            JSONObject root = new JSONObject();
            root.put("schema_version", 5);
            root.put("exported_at", payload.exportedAtIso);
            root.put("app", payload.app);
            root.put("device", payload.device);
            root.put("target_apps", payload.targetApps);
            root.put("privacy", payload.privacy);
            int sourceCount = 0;
            JSONArray transactions = new JSONArray();
            for (Transaction transaction : payload.transactions) {
                List<SourceSnapshot> sources = payload.sources.get(transaction.id);
                JSONObject item = transactionJson(transaction);
                JSONArray sourceArray = new JSONArray();
                if (sources != null) {
                    for (SourceSnapshot source : sources) {
                        sourceArray.put(sourceJson(source));
                        sourceCount++;
                    }
                }
                item.put("sources", sourceArray);
                transactions.put(item);
            }
            JSONObject counts = new JSONObject();
            counts.put("transactions", payload.transactions.size());
            counts.put("sources", sourceCount);
            counts.put("accounts", payload.accounts.size());
            counts.put("balance_adjustments", payload.adjustments.size());
            counts.put("category_rules", payload.rules.size());
            counts.put("account_source_rules", payload.sourceRules.size());
            counts.put("monthly_budgets", payload.budgets.size());
            root.put("counts", counts);
            JSONArray accounts = new JSONArray();
            for (Account account : payload.accounts) accounts.put(accountJson(account));
            root.put("accounts", accounts);
            JSONArray adjustments = new JSONArray();
            for (BalanceAdjustment adjustment : payload.adjustments) {
                adjustments.put(adjustmentJson(adjustment));
            }
            root.put("balance_adjustments", adjustments);
            JSONArray rules = new JSONArray();
            for (CategoryRule rule : payload.rules) rules.put(categoryRuleJson(rule));
            root.put("category_rules", rules);
            JSONArray sourceRules = new JSONArray();
            for (AccountSourceRule rule : payload.sourceRules) {
                sourceRules.put(sourceRuleJson(rule));
            }
            root.put("account_source_rules", sourceRules);
            JSONArray budgets = new JSONArray();
            for (MonthlyBudget budget : payload.budgets) {
                JSONObject item = new JSONObject();
                item.put("month", budget.month);
                item.put("amount_cents", budget.amountCents);
                item.put("created_at", budget.createdAt);
                item.put("updated_at", budget.updatedAt);
                budgets.put(item);
            }
            root.put("monthly_budgets", budgets);
            root.put("transactions", transactions);
            return root;
        } catch (JSONException ex) {
            throw new IllegalStateException("生成导出 JSON 失败", ex);
        }
    }

    private static JSONObject categoryRuleJson(CategoryRule rule) throws JSONException {
        JSONObject item = new JSONObject();
        item.put("id", rule.id);
        item.put("merchant_norm", rule.merchantNorm);
        item.put("keyword", rule.keyword);
        item.put("category", rule.category);
        item.put("rule_kind", rule.kind);
        item.put("enabled", rule.enabled);
        item.put("hit_count", rule.hitCount);
        item.put("created_at", rule.createdAt);
        item.put("updated_at", rule.updatedAt);
        return item;
    }

    private static JSONObject sourceRuleJson(AccountSourceRule rule) throws JSONException {
        JSONObject item = new JSONObject();
        item.put("id", rule.id);
        item.put("package_name", rule.packageName);
        item.put("channel_id", rule.channelId);
        item.put("channel_name", rule.channelName);
        item.put("keyword", rule.keyword);
        item.put("account_id", rule.accountId);
        item.put("enabled", rule.enabled);
        item.put("created_at", rule.createdAt);
        item.put("updated_at", rule.updatedAt);
        return item;
    }

    public static String buildTransactionsCsv(List<Transaction> transactions) {
        return buildTransactionsCsv(transactions, Collections.emptyMap());
    }

    public static String buildTransactionsCsv(ExportPayload payload) {
        return buildTransactionsCsv(payload.transactions, payload.sources);
    }

    private static String buildTransactionsCsv(List<Transaction> transactions,
                                               Map<Long, List<SourceSnapshot>> sources) {
        StringBuilder builder = new StringBuilder("\ufeff");
        builder.append(CSV_HEADER).append('\n');
        if (transactions == null) return builder.toString();
        for (Transaction transaction : transactions) {
            List<SourceSnapshot> sourceList = sources.get(transaction.id);
            builder.append(csv(transaction.id));
            builder.append(',').append(csv(transaction.type == null ? "" : transaction.type.wireName));
            builder.append(',').append(csv(transaction.subType));
            builder.append(',').append(transaction.amountCents == null ? "" : transaction.amountCents);
            builder.append(',').append(csv(transaction.amountCents == null ? ""
                    : AmountParser.formatCents(transaction.amountCents)));
            builder.append(',').append(csv(transaction.currency));
            builder.append(',').append(csv(transaction.merchant));
            builder.append(',').append(csv(transaction.packageName));
            builder.append(',').append(csv(transaction.category));
            builder.append(',').append(transaction.eventTime);
            builder.append(',').append(csv(TimeUtils.iso(transaction.eventTime)));
            builder.append(',').append(transaction.pageTime == null ? "" : transaction.pageTime);
            builder.append(',').append(csv(transaction.pageTime == null ? ""
                    : TimeUtils.iso(transaction.pageTime)));
            builder.append(',').append(csv(transaction.captureChannel == null ? ""
                    : transaction.captureChannel.wireName));
            builder.append(',').append(csv(transaction.channelStatus == null ? ""
                    : transaction.channelStatus.wireName));
            builder.append(',').append(transaction.confidence);
            builder.append(',').append(csv(transaction.dedupFingerprint));
            builder.append(',').append(transaction.linkedExpenseId == null ? ""
                    : transaction.linkedExpenseId);
            builder.append(',').append(csv(transaction.status == null ? "" : transaction.status.wireName));
            builder.append(',').append(csv(joinReasons(transaction.pendingReasons)));
            builder.append(',').append(transaction.refunded ? 1 : 0);
            builder.append(',').append(transaction.ruleVersion);
            builder.append(',').append(csv(transaction.note));
            builder.append(',').append(transaction.accountId == null ? "" : transaction.accountId);
            builder.append(',').append(csv(transaction.transferDirection));
            builder.append(',').append(transaction.transferFromAccountId == null
                    ? "" : transaction.transferFromAccountId);
            builder.append(',').append(transaction.transferToAccountId == null
                    ? "" : transaction.transferToAccountId);
            builder.append(',').append(transaction.createdAt);
            builder.append(',').append(transaction.updatedAt);
            builder.append(',').append(csv(channelList(sourceList)));
            builder.append(',').append(sourceList == null ? 0 : sourceList.size());
            builder.append(',').append(transaction.excludeFromStats ? 1 : 0);
            builder.append('\n');
        }
        return builder.toString();
    }

    private static JSONObject transactionJson(Transaction transaction) throws JSONException {
        JSONObject item = new JSONObject();
        item.put("id", transaction.id);
        item.put("type", transaction.type == null ? "EXPENSE" : transaction.type.wireName);
        item.put("sub_type", transaction.subType == null ? "" : transaction.subType);
        putNullable(item, "amount_cents", transaction.amountCents);
        item.put("amount_display", transaction.amountCents == null ? ""
                : AmountParser.formatCents(transaction.amountCents));
        item.put("currency", transaction.currency == null ? "CNY" : transaction.currency);
        item.put("merchant", transaction.merchant == null ? "" : transaction.merchant);
        item.put("package_name", transaction.packageName == null ? "" : transaction.packageName);
        item.put("category", transaction.category == null ? "未分类" : transaction.category);
        item.put("event_time", transaction.eventTime);
        item.put("event_time_iso", TimeUtils.iso(transaction.eventTime));
        putNullable(item, "page_time", transaction.pageTime);
        item.put("page_time_iso", transaction.pageTime == null ? ""
                : TimeUtils.iso(transaction.pageTime));
        item.put("capture_channel", transaction.captureChannel == null ? ""
                : transaction.captureChannel.wireName);
        item.put("channel_status", transaction.channelStatus == null ? ""
                : transaction.channelStatus.wireName);
        item.put("confidence", transaction.confidence);
        item.put("dedup_fingerprint", transaction.dedupFingerprint == null
                ? "" : transaction.dedupFingerprint);
        item.put("source_raw", transaction.sourceRaw == null ? "" : transaction.sourceRaw);
        putNullable(item, "linked_expense_id", transaction.linkedExpenseId);
        item.put("status", transaction.status == null ? "PENDING" : transaction.status.wireName);
        JSONArray reasons = new JSONArray();
        if (transaction.pendingReasons != null) {
            for (PendingReason reason : transaction.pendingReasons) reasons.put(reason.wireName);
        }
        item.put("pending_reasons", reasons);
        item.put("refunded", transaction.refunded);
        item.put("rule_version", transaction.ruleVersion);
        item.put("note", transaction.note == null ? "" : transaction.note);
        putNullable(item, "account_id", transaction.accountId);
        item.put("transfer_direction", transaction.transferDirection == null
                ? "" : transaction.transferDirection);
        putNullable(item, "transfer_from_account_id", transaction.transferFromAccountId);
        putNullable(item, "transfer_to_account_id", transaction.transferToAccountId);
        item.put("created_at", transaction.createdAt);
        item.put("updated_at", transaction.updatedAt);
        item.put("exclude_from_stats", transaction.excludeFromStats);
        return item;
    }

    private static JSONObject accountJson(Account account) throws JSONException {
        JSONObject item = new JSONObject();
        item.put("id", account.id);
        item.put("name", account.name == null ? "" : account.name);
        item.put("type", account.type == null ? "OTHER" : account.type.wireName);
        item.put("opening_balance_cents", account.openingBalanceCents);
        item.put("opening_date", account.openingDate);
        item.put("opening_date_iso", account.openingDate > 0
                ? TimeUtils.iso(account.openingDate) : "");
        item.put("currency", account.currency == null ? "CNY" : account.currency);
        item.put("archived", account.archived);
        item.put("sort_order", account.sortOrder);
        item.put("created_at", account.createdAt);
        item.put("updated_at", account.updatedAt);
        return item;
    }

    private static JSONObject adjustmentJson(BalanceAdjustment adjustment) throws JSONException {
        JSONObject item = new JSONObject();
        item.put("id", adjustment.id);
        item.put("account_id", adjustment.accountId);
        item.put("amount_cents", adjustment.amountCents);
        item.put("reason", adjustment.reason == null ? "" : adjustment.reason);
        item.put("adjusted_at", adjustment.adjustedAt);
        item.put("adjusted_at_iso", TimeUtils.iso(adjustment.adjustedAt));
        item.put("created_at", adjustment.createdAt);
        return item;
    }

    private static JSONObject sourceJson(SourceSnapshot source) throws JSONException {
        JSONObject item = new JSONObject();
        item.put("channel", source.channel == null ? CaptureChannel.IMPORT.wireName
                : source.channel.wireName);
        item.put("channel_status", source.status == null ? "" : source.status.wireName);
        item.put("package_name", source.packageName == null ? "" : source.packageName);
        putNullable(item, "amount_cents", source.amountCents);
        item.put("merchant", source.merchant == null ? "" : source.merchant);
        item.put("event_time", source.eventTime);
        putNullable(item, "page_time", source.pageTime);
        item.put("confidence", source.confidence);
        item.put("raw_summary", source.rawSummary == null ? "" : source.rawSummary);
        item.put("raw_sha256", source.rawSha256 == null ? "" : source.rawSha256);
        putNullable(item, "notification_post_time", source.notificationPostTime);
        item.put("meta_json", source.metaJson == null ? "" : source.metaJson);
        item.put("session_id", source.sessionId == null ? "" : source.sessionId);
        item.put("text_empty", source.textEmpty);
        item.put("created_at", 0L);
        return item;
    }

    private static void putNullable(JSONObject object, String key, Long value) throws JSONException {
        if (value == null) object.put(key, JSONObject.NULL);
        else object.put(key, value);
    }

    private static String channelList(List<SourceSnapshot> sources) {
        if (sources == null || sources.isEmpty()) return "";
        StringBuilder builder = new StringBuilder();
        for (SourceSnapshot source : sources) {
            if (source.channel == null) continue;
            if (builder.length() > 0) builder.append('|');
            builder.append(source.channel.wireName);
        }
        return builder.toString();
    }

    private static String joinReasons(List<PendingReason> reasons) {
        if (reasons == null || reasons.isEmpty()) return "";
        StringBuilder builder = new StringBuilder();
        for (PendingReason reason : reasons) {
            if (builder.length() > 0) builder.append('|');
            builder.append(reason.wireName);
        }
        return builder.toString();
    }

    private static String csv(String value) {
        if (value == null || value.isEmpty()) return "";
        boolean quote = value.indexOf(',') >= 0 || value.indexOf('"') >= 0
                || value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0;
        if (!quote) return value;
        return '"' + value.replace("\"", "\"\"") + '"';
    }

    private static String csv(long value) {
        return String.valueOf(value);
    }
}

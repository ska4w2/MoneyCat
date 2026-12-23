package io.github.localledger.importing;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

import io.github.localledger.model.Account;
import io.github.localledger.model.AccountSourceRule;
import io.github.localledger.model.AccountType;
import io.github.localledger.model.BalanceAdjustment;
import io.github.localledger.model.CaptureChannel;
import io.github.localledger.model.CategoryRule;
import io.github.localledger.model.MonthlyBudget;
import io.github.localledger.model.ChannelStatus;
import io.github.localledger.model.PendingReason;
import io.github.localledger.model.SourceSnapshot;
import io.github.localledger.model.Transaction;
import io.github.localledger.model.TransactionStatus;
import io.github.localledger.model.TransactionType;
import io.github.localledger.util.Fingerprint;

/** 本 App 导出 JSON 的导入器；schema_version 必须为 1。 */
public final class JsonImporter {
    private JsonImporter() {
    }

    public static ParseResult parse(String json) {
        try {
            JSONObject root = new JSONObject(json);
            int version = root.optInt("schema_version", 0);
            if (version < 1 || version > 5) {
                return new ParseResult(ImportFormat.APP_JSON, new ArrayList<>(), 0,
                        java.util.Collections.singletonList("不支持的 JSON schema_version=" + version));
            }
            JSONArray array = root.optJSONArray("transactions");
            if (array == null) {
                return new ParseResult(ImportFormat.APP_JSON, new ArrayList<>(), 0,
                        java.util.Collections.singletonList("JSON 缺少 transactions 数组"));
            }
            List<Account> accounts = readAccounts(root.optJSONArray("accounts"));
            List<BalanceAdjustment> adjustments = readAdjustments(
                    root.optJSONArray("balance_adjustments"));
            List<CategoryRule> rules = readRules(root.optJSONArray("category_rules"));
            List<AccountSourceRule> sourceRules = readSourceRules(
                    root.optJSONArray("account_source_rules"));
            List<MonthlyBudget> budgets = readBudgets(root.optJSONArray("monthly_budgets"));
            List<ImportRow> rows = new ArrayList<>();
            List<String> errors = new ArrayList<>();
            for (int i = 0; i < array.length(); i++) {
                JSONObject item = array.optJSONObject(i);
                if (item == null) {
                    errors.add("第 " + (i + 1) + " 条不是对象");
                    continue;
                }
                try {
                    rows.add(readRow(item));
                } catch (RuntimeException ex) {
                    errors.add("第 " + (i + 1) + " 条：" + message(ex));
                }
            }
            return new ParseResult(ImportFormat.APP_JSON, rows, 0, errors, accounts,
                    adjustments, rules, sourceRules, budgets);
        } catch (Exception ex) {
            return new ParseResult(ImportFormat.APP_JSON, new ArrayList<>(), 0,
                    java.util.Collections.singletonList("JSON 解析失败：" + message(ex)));
        }
    }

    private static ImportRow readRow(JSONObject item) {
        Transaction transaction = new Transaction();
        transaction.id = item.optLong("id", 0);
        transaction.type = TransactionType.fromWire(item.optString("type", "EXPENSE"));
        if (transaction.type == null) transaction.type = TransactionType.EXPENSE;
        transaction.subType = item.optString("sub_type", "");
        transaction.amountCents = nullableLong(item, "amount_cents");
        transaction.currency = item.optString("currency", "CNY");
        transaction.merchant = item.optString("merchant", "");
        transaction.packageName = item.optString("package_name", "");
        transaction.category = item.optString("category", "未分类");
        transaction.eventTime = item.optLong("event_time", 0L);
        transaction.pageTime = nullableLong(item, "page_time");
        transaction.captureChannel = CaptureChannel.fromWire(item.optString("capture_channel", "IMPORT"));
        transaction.channelStatus = ChannelStatus.fromWire(item.optString("channel_status", "SUCCESS"));
        transaction.confidence = item.optDouble("confidence", 0d);
        transaction.dedupFingerprint = item.optString("dedup_fingerprint", "");
        transaction.sourceRaw = item.optString("source_raw", "");
        transaction.linkedExpenseId = nullableLong(item, "linked_expense_id");
        transaction.status = TransactionStatus.fromWire(item.optString("status", "PENDING"));
        transaction.pendingReasons = readReasons(item.optJSONArray("pending_reasons"));
        transaction.refunded = item.optBoolean("refunded", false);
        transaction.ruleVersion = item.optInt("rule_version", 1);
        transaction.note = item.optString("note", "");
        transaction.excludeFromStats = item.optBoolean("exclude_from_stats", false);
        transaction.accountId = nullableLong(item, "account_id");
        transaction.transferDirection = item.optString("transfer_direction", "");
        transaction.transferFromAccountId = nullableLong(item, "transfer_from_account_id");
        transaction.transferToAccountId = nullableLong(item, "transfer_to_account_id");
        transaction.createdAt = item.optLong("created_at", 0L);
        transaction.updatedAt = item.optLong("updated_at", 0L);
        if (transaction.eventTime <= 0) throw new IllegalArgumentException("event_time 缺失");
        if (transaction.dedupFingerprint.isEmpty()) {
            transaction.dedupFingerprint = Fingerprint.of(transaction);
        }
        if (transaction.type == TransactionType.REFUND && transaction.linkedExpenseId == null) {
            transaction.status = TransactionStatus.REFUND_UNLINKED;
            if (!transaction.pendingReasons.contains(PendingReason.REFUND_UNLINKED)) {
                transaction.pendingReasons.add(PendingReason.REFUND_UNLINKED);
            }
        }

        List<SourceSnapshot> sources = new ArrayList<>();
        JSONArray sourceArray = item.optJSONArray("sources");
        if (sourceArray != null) {
            for (int i = 0; i < sourceArray.length(); i++) {
                JSONObject source = sourceArray.optJSONObject(i);
                if (source == null) continue;
                sources.add(new SourceSnapshot(
                        CaptureChannel.fromWire(source.optString("channel", "IMPORT")),
                        ChannelStatus.fromWire(source.optString("channel_status",
                                source.optString("status", "SUCCESS"))),
                        source.optString("package_name", transaction.packageName),
                        nullableLong(source, "amount_cents"),
                        source.optString("merchant", transaction.merchant),
                        source.optLong("event_time", transaction.eventTime),
                        nullableLong(source, "page_time"),
                        source.optDouble("confidence", transaction.confidence),
                        source.optString("raw_summary", ""),
                        source.optString("raw_sha256", ""),
                        nullableLong(source, "notification_post_time"),
                        source.optString("meta_json", ""),
                        source.optString("session_id", ""),
                        source.optBoolean("text_empty", false)));
            }
        }
        String externalRef = "";
        for (SourceSnapshot source : sources) {
            if (source.sessionId != null && !source.sessionId.isEmpty()) {
                externalRef = source.sessionId;
                break;
            }
        }
        return new ImportRow(transaction, sources, externalRef);
    }

    private static List<Account> readAccounts(JSONArray array) {
        List<Account> accounts = new ArrayList<>();
        if (array == null) return accounts;
        for (int i = 0; i < array.length(); i++) {
            JSONObject item = array.optJSONObject(i);
            if (item == null) continue;
            Account account = new Account();
            account.id = item.optLong("id", 0);
            account.name = item.optString("name", "账户");
            account.type = AccountType.fromWire(item.optString("type", "OTHER"));
            account.openingBalanceCents = item.optLong("opening_balance_cents", 0);
            account.openingDate = item.optLong("opening_date", 0);
            account.currency = item.optString("currency", "CNY");
            account.archived = item.optBoolean("archived", false);
            account.sortOrder = item.optInt("sort_order", 0);
            account.createdAt = item.optLong("created_at", 0);
            account.updatedAt = item.optLong("updated_at", 0);
            accounts.add(account);
        }
        return accounts;
    }

    private static List<BalanceAdjustment> readAdjustments(JSONArray array) {
        List<BalanceAdjustment> adjustments = new ArrayList<>();
        if (array == null) return adjustments;
        for (int i = 0; i < array.length(); i++) {
            JSONObject item = array.optJSONObject(i);
            if (item == null) continue;
            BalanceAdjustment adjustment = new BalanceAdjustment();
            adjustment.id = item.optLong("id", 0);
            adjustment.accountId = item.optLong("account_id", 0);
            adjustment.amountCents = item.optLong("amount_cents", 0);
            adjustment.reason = item.optString("reason", "");
            adjustment.adjustedAt = item.optLong("adjusted_at", 0);
            adjustment.createdAt = item.optLong("created_at", 0);
            if (adjustment.accountId > 0) adjustments.add(adjustment);
        }
        return adjustments;
    }

    private static List<MonthlyBudget> readBudgets(JSONArray array) {
        List<MonthlyBudget> budgets = new ArrayList<>();
        if (array == null) return budgets;
        for (int i = 0; i < array.length(); i++) {
            JSONObject item = array.optJSONObject(i);
            if (item == null) continue;
            String month = item.optString("month", "").trim();
            long amount = item.optLong("amount_cents", 0L);
            if (month.isEmpty() || amount <= 0) continue;
            MonthlyBudget budget = new MonthlyBudget(month, amount);
            budget.createdAt = item.optLong("created_at", 0L);
            budget.updatedAt = item.optLong("updated_at", 0L);
            budgets.add(budget);
        }
        return budgets;
    }

    private static List<CategoryRule> readRules(JSONArray array) {
        List<CategoryRule> rules = new ArrayList<>();
        if (array == null) return rules;
        for (int i = 0; i < array.length(); i++) {
            JSONObject item = array.optJSONObject(i);
            if (item == null) continue;
            CategoryRule rule = new CategoryRule();
            rule.id = item.optLong("id", 0);
            rule.merchantNorm = item.optString("merchant_norm", "");
            rule.keyword = item.optString("keyword", "");
            rule.category = item.optString("category", "未分类");
            rule.kind = CategoryRule.KIND_USER.equalsIgnoreCase(item.optString("rule_kind", ""))
                    ? CategoryRule.KIND_USER : CategoryRule.KIND_LEARNED;
            rule.enabled = item.optBoolean("enabled", true);
            rule.hitCount = Math.max(1, item.optInt("hit_count", 1));
            rule.createdAt = item.optLong("created_at", 0);
            rule.updatedAt = item.optLong("updated_at", 0);
            rules.add(rule);
        }
        return rules;
    }

    private static List<AccountSourceRule> readSourceRules(JSONArray array) {
        List<AccountSourceRule> rules = new ArrayList<>();
        if (array == null) return rules;
        for (int i = 0; i < array.length(); i++) {
            JSONObject item = array.optJSONObject(i);
            if (item == null) continue;
            String packageName = item.optString("package_name", "").trim();
            long accountId = item.optLong("account_id", 0L);
            if (packageName.isEmpty() || accountId <= 0) continue;
            AccountSourceRule rule = new AccountSourceRule();
            rule.id = item.optLong("id", 0L);
            rule.packageName = packageName;
            rule.channelId = item.optString("channel_id", "");
            rule.channelName = item.optString("channel_name", "");
            rule.keyword = item.optString("keyword", "");
            rule.accountId = accountId;
            rule.enabled = item.optBoolean("enabled", true);
            rule.createdAt = item.optLong("created_at", 0L);
            rule.updatedAt = item.optLong("updated_at", 0L);
            rules.add(rule);
        }
        return rules;
    }

    private static List<PendingReason> readReasons(JSONArray array) {
        List<PendingReason> reasons = new ArrayList<>();
        if (array == null) return reasons;
        for (int i = 0; i < array.length(); i++) {
            String value = array.optString(i, "");
            for (PendingReason reason : PendingReason.values()) {
                if (reason.wireName.equalsIgnoreCase(value) || reason.name().equalsIgnoreCase(value)) {
                    if (!reasons.contains(reason)) reasons.add(reason);
                    break;
                }
            }
        }
        return reasons;
    }

    private static Long nullableLong(JSONObject object, String key) {
        if (!object.has(key) || object.isNull(key)) return null;
        long value = object.optLong(key, 0L);
        return value <= 0 ? null : value;
    }

    private static String message(Exception ex) {
        String value = ex.getMessage();
        return value == null || value.isEmpty() ? ex.getClass().getSimpleName() : value;
    }
}

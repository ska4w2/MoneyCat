package io.github.localledger.report;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Collections;
import java.util.List;
import java.util.Map;

import io.github.localledger.model.Account;
import io.github.localledger.model.AccountSourceRule;
import io.github.localledger.model.BalanceAdjustment;
import io.github.localledger.model.CategoryRule;
import io.github.localledger.model.MonthlyBudget;
import io.github.localledger.model.SourceSnapshot;
import io.github.localledger.model.Transaction;

/** 导出所需数据的纯容器；格式化器不触碰 DB/Android。 */
public final class ExportPayload {
    public final String exportedAtIso;
    public final JSONObject app;
    public final JSONObject device;
    public final JSONArray targetApps;
    public final JSONObject privacy;
    public final List<Transaction> transactions;
    public final Map<Long, List<SourceSnapshot>> sources;
    public final List<Account> accounts;
    public final List<BalanceAdjustment> adjustments;
    public final List<CategoryRule> rules;
    public final List<AccountSourceRule> sourceRules;
    public final List<MonthlyBudget> budgets;

    public ExportPayload(String exportedAtIso, JSONObject app, JSONObject device,
                         JSONArray targetApps, JSONObject privacy,
                         List<Transaction> transactions,
                         Map<Long, List<SourceSnapshot>> sources) {
        this(exportedAtIso, app, device, targetApps, privacy, transactions, sources,
                Collections.emptyList(), Collections.emptyList(), Collections.emptyList());
    }

    public ExportPayload(String exportedAtIso, JSONObject app, JSONObject device,
                         JSONArray targetApps, JSONObject privacy,
                         List<Transaction> transactions,
                         Map<Long, List<SourceSnapshot>> sources,
                         List<Account> accounts,
                         List<BalanceAdjustment> adjustments) {
        this(exportedAtIso, app, device, targetApps, privacy, transactions, sources,
                accounts, adjustments, Collections.emptyList());
    }

    public ExportPayload(String exportedAtIso, JSONObject app, JSONObject device,
                         JSONArray targetApps, JSONObject privacy,
                         List<Transaction> transactions,
                         Map<Long, List<SourceSnapshot>> sources,
                         List<Account> accounts,
                         List<BalanceAdjustment> adjustments,
                         List<CategoryRule> rules) {
        this(exportedAtIso, app, device, targetApps, privacy, transactions, sources,
                accounts, adjustments, rules, Collections.emptyList());
    }

    public ExportPayload(String exportedAtIso, JSONObject app, JSONObject device,
                         JSONArray targetApps, JSONObject privacy,
                         List<Transaction> transactions,
                         Map<Long, List<SourceSnapshot>> sources,
                         List<Account> accounts,
                         List<BalanceAdjustment> adjustments,
                         List<CategoryRule> rules,
                         List<AccountSourceRule> sourceRules) {
        this(exportedAtIso, app, device, targetApps, privacy, transactions, sources,
                accounts, adjustments, rules, sourceRules, Collections.emptyList());
    }

    public ExportPayload(String exportedAtIso, JSONObject app, JSONObject device,
                         JSONArray targetApps, JSONObject privacy,
                         List<Transaction> transactions,
                         Map<Long, List<SourceSnapshot>> sources,
                         List<Account> accounts,
                         List<BalanceAdjustment> adjustments,
                         List<CategoryRule> rules,
                         List<AccountSourceRule> sourceRules,
                         List<MonthlyBudget> budgets) {
        this.exportedAtIso = exportedAtIso;
        this.app = app == null ? new JSONObject() : app;
        this.device = device == null ? new JSONObject() : device;
        this.targetApps = targetApps == null ? new JSONArray() : targetApps;
        this.privacy = privacy == null ? new JSONObject() : privacy;
        this.transactions = transactions == null
                ? Collections.emptyList() : transactions;
        this.sources = sources == null ? Collections.emptyMap() : sources;
        this.accounts = accounts == null ? Collections.emptyList() : accounts;
        this.adjustments = adjustments == null ? Collections.emptyList() : adjustments;
        this.rules = rules == null ? Collections.emptyList() : rules;
        this.sourceRules = sourceRules == null ? Collections.emptyList() : sourceRules;
        this.budgets = budgets == null ? Collections.emptyList() : budgets;
    }
}

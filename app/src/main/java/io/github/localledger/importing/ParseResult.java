package io.github.localledger.importing;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import io.github.localledger.model.Account;
import io.github.localledger.model.AccountSourceRule;
import io.github.localledger.model.BalanceAdjustment;
import io.github.localledger.model.CategoryRule;
import io.github.localledger.model.MonthlyBudget;

/** 解析结果；还没有做数据库查重。 */
public final class ParseResult {
    public final ImportFormat format;
    public final List<ImportRow> candidates;
    public final int ignoredRows;
    public final List<String> errors;
    public final List<Account> accounts;
    public final List<BalanceAdjustment> adjustments;
    public final List<CategoryRule> rules;
    public final List<AccountSourceRule> sourceRules;
    public final List<MonthlyBudget> budgets;
    public String fileName = "";
    public String fileSha256 = "";
    public final List<String> warnings = new ArrayList<>();

    public ParseResult(ImportFormat format, List<ImportRow> candidates, int ignoredRows,
                       List<String> errors) {
        this(format, candidates, ignoredRows, errors, Collections.emptyList(),
                Collections.emptyList(), Collections.emptyList());
    }

    public ParseResult(ImportFormat format, List<ImportRow> candidates, int ignoredRows,
                       List<String> errors, List<Account> accounts,
                       List<BalanceAdjustment> adjustments) {
        this(format, candidates, ignoredRows, errors, accounts, adjustments,
                Collections.emptyList());
    }

    public ParseResult(ImportFormat format, List<ImportRow> candidates, int ignoredRows,
                       List<String> errors, List<Account> accounts,
                       List<BalanceAdjustment> adjustments, List<CategoryRule> rules) {
        this(format, candidates, ignoredRows, errors, accounts, adjustments, rules,
                Collections.emptyList());
    }

    public ParseResult(ImportFormat format, List<ImportRow> candidates, int ignoredRows,
                       List<String> errors, List<Account> accounts,
                       List<BalanceAdjustment> adjustments, List<CategoryRule> rules,
                       List<AccountSourceRule> sourceRules) {
        this(format, candidates, ignoredRows, errors, accounts, adjustments, rules,
                sourceRules, Collections.emptyList());
    }

    public ParseResult(ImportFormat format, List<ImportRow> candidates, int ignoredRows,
                       List<String> errors, List<Account> accounts,
                       List<BalanceAdjustment> adjustments, List<CategoryRule> rules,
                       List<AccountSourceRule> sourceRules, List<MonthlyBudget> budgets) {
        this.format = format;
        this.candidates = candidates == null ? Collections.emptyList() : new ArrayList<>(candidates);
        this.ignoredRows = Math.max(0, ignoredRows);
        this.errors = errors == null ? Collections.emptyList() : new ArrayList<>(errors);
        this.accounts = accounts == null ? Collections.emptyList() : new ArrayList<>(accounts);
        this.adjustments = adjustments == null
                ? Collections.emptyList() : new ArrayList<>(adjustments);
        this.rules = rules == null ? Collections.emptyList() : new ArrayList<>(rules);
        this.sourceRules = sourceRules == null
                ? Collections.emptyList() : new ArrayList<>(sourceRules);
        this.budgets = budgets == null ? Collections.emptyList() : new ArrayList<>(budgets);
    }

    public int parsedRows() {
        return candidates.size() + ignoredRows + errors.size();
    }

    public static ParseResult empty(ImportFormat format) {
        return new ParseResult(format, Collections.emptyList(), 0, Collections.emptyList());
    }
}
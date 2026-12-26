package io.github.localledger.importing;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.HashMap;

import io.github.localledger.model.Account;
import io.github.localledger.model.AccountSourceRule;
import io.github.localledger.model.BalanceAdjustment;
import io.github.localledger.model.CategoryRule;
import io.github.localledger.model.MonthlyBudget;

/** 导入预览：解析后、写库前给用户确认的数字和可写入行。 */
public final class ImportPreview {
    public final ImportFormat format;
    public final int parsedRows;
    public final int importableRows;
    public final int duplicateRows;
    public final int ignoredRows;
    public final int errorRows;
    public final List<String> errors;
    public final List<String> notes;
    public final List<ImportRow> rows;
    public final List<Account> accounts;
    public final List<BalanceAdjustment> adjustments;
    public final List<CategoryRule> rules;
    public final List<AccountSourceRule> sourceRules;
    public final List<ImportMerge> merges;
    public final int heldRows;
    public final List<MonthlyBudget> budgets;
    public int presetCategories;
    public String fileName = "";
    public String fileSha256 = "";
    public String batchNo = "";
    public final List<String> warnings = new ArrayList<>();
    public Map<String,Integer> pendingBreakdown = new HashMap<>();

    public ImportPreview(ImportFormat format, int parsedRows, int importableRows,
                         int duplicateRows, int ignoredRows, int errorRows,
                         List<String> errors, List<String> notes, List<ImportRow> rows) {
        this(format, parsedRows, importableRows, duplicateRows, ignoredRows, errorRows,
                errors, notes, rows, Collections.emptyList(), Collections.emptyList(),
                Collections.emptyList());
    }

    public ImportPreview(ImportFormat format, int parsedRows, int importableRows,
                         int duplicateRows, int ignoredRows, int errorRows,
                         List<String> errors, List<String> notes, List<ImportRow> rows,
                         List<Account> accounts, List<BalanceAdjustment> adjustments) {
        this(format, parsedRows, importableRows, duplicateRows, ignoredRows, errorRows,
                errors, notes, rows, accounts, adjustments, Collections.emptyList());
    }

    public ImportPreview(ImportFormat format, int parsedRows, int importableRows,
                         int duplicateRows, int ignoredRows, int errorRows,
                         List<String> errors, List<String> notes, List<ImportRow> rows,
                         List<Account> accounts, List<BalanceAdjustment> adjustments,
                         List<CategoryRule> rules) {
        this(format, parsedRows, importableRows, duplicateRows, ignoredRows, errorRows,
                errors, notes, rows, accounts, adjustments, rules,
                Collections.emptyList());
    }

    public ImportPreview(ImportFormat format, int parsedRows, int importableRows,
                         int duplicateRows, int ignoredRows, int errorRows,
                         List<String> errors, List<String> notes, List<ImportRow> rows,
                         List<Account> accounts, List<BalanceAdjustment> adjustments,
                         List<CategoryRule> rules, List<AccountSourceRule> sourceRules) {
        this(format, parsedRows, importableRows, duplicateRows, ignoredRows, errorRows,
                errors, notes, rows, accounts, adjustments, rules, sourceRules,
                Collections.emptyList(), 0);
    }

    public ImportPreview(ImportFormat format, int parsedRows, int importableRows,
                         int duplicateRows, int ignoredRows, int errorRows,
                         List<String> errors, List<String> notes, List<ImportRow> rows,
                         List<Account> accounts, List<BalanceAdjustment> adjustments,
                         List<CategoryRule> rules, List<AccountSourceRule> sourceRules,
                         List<ImportMerge> merges, int heldRows) {
        this(format, parsedRows, importableRows, duplicateRows, ignoredRows, errorRows,
                errors, notes, rows, accounts, adjustments, rules, sourceRules, merges,
                heldRows, Collections.emptyList());
    }

    public ImportPreview(ImportFormat format, int parsedRows, int importableRows,
                         int duplicateRows, int ignoredRows, int errorRows,
                         List<String> errors, List<String> notes, List<ImportRow> rows,
                         List<Account> accounts, List<BalanceAdjustment> adjustments,
                         List<CategoryRule> rules, List<AccountSourceRule> sourceRules,
                         List<ImportMerge> merges, int heldRows,
                         List<MonthlyBudget> budgets) {
        this.format = format;
        this.parsedRows = parsedRows;
        this.importableRows = importableRows;
        this.duplicateRows = duplicateRows;
        this.ignoredRows = ignoredRows;
        this.errorRows = errorRows;
        this.errors = errors == null ? Collections.emptyList() : new ArrayList<>(errors);
        this.notes = notes == null ? Collections.emptyList() : new ArrayList<>(notes);
        this.rows = rows == null ? Collections.emptyList() : new ArrayList<>(rows);
        this.accounts = accounts == null ? Collections.emptyList() : new ArrayList<>(accounts);
        this.adjustments = adjustments == null
                ? Collections.emptyList() : new ArrayList<>(adjustments);
        this.rules = rules == null ? Collections.emptyList() : new ArrayList<>(rules);
        this.sourceRules = sourceRules == null
                ? Collections.emptyList() : new ArrayList<>(sourceRules);
        this.merges = merges == null
                ? Collections.emptyList() : new ArrayList<>(merges);
        this.heldRows = Math.max(0, heldRows);
        this.budgets = budgets == null ? Collections.emptyList() : new ArrayList<>(budgets);
    }

    public boolean canImport() {
        return importableRows > 0 || !merges.isEmpty()
                || !rules.isEmpty() || !sourceRules.isEmpty() || !budgets.isEmpty();
    }

    public String summaryText() {
        StringBuilder builder = new StringBuilder();
        builder.append("文件类型：").append(format.displayName).append('\n');
        builder.append("可导入：").append(importableRows).append(" 笔\n");
        if (!merges.isEmpty()) {
            builder.append("合并更新：").append(merges.size()).append(" 笔（只补官方来源，不重复入账）\n");
        }
        if (heldRows > 0) {
            builder.append("存疑未导入：").append(heldRows).append(" 笔（需人工核对后重导）\n");
        }
        if (!accounts.isEmpty()) {
            builder.append("账户：").append(accounts.size()).append(" 个");
            if (!adjustments.isEmpty()) builder.append("，校准记录：")
                    .append(adjustments.size()).append(" 条");
            builder.append('\n');
        }
        if (presetCategories > 0) {
            builder.append("规则直接分类：").append(presetCategories).append(" 笔\n");
        }
        if (!pendingBreakdown.isEmpty()) {
            builder.append("待确认原因：");
            int n=0;
            for (Map.Entry<String,Integer> e : pendingBreakdown.entrySet()) {
                if (n++>0) builder.append("、");
                builder.append(e.getKey()).append(" ").append(e.getValue());
            }
            builder.append("\n");
        }
        if (!warnings.isEmpty()) builder.append(String.join("\n", warnings)).append("\n");
        if (!rules.isEmpty()) builder.append("分类规则：").append(rules.size()).append(" 条\n");
        if (!budgets.isEmpty()) builder.append("预算：").append(budgets.size()).append(" 个月\n");
        builder.append("重复跳过：").append(duplicateRows).append(" 笔\n");
        if (ignoredRows > 0) builder.append("忽略/汇总行：").append(ignoredRows).append(" 行\n");
        if (errorRows > 0) builder.append("错误：").append(errorRows).append(" 行\n");
        if (!notes.isEmpty()) {
            builder.append('\n').append(String.join("\n", notes));
        }
        if (!errors.isEmpty()) {
            builder.append('\n');
            for (int i = 0; i < Math.min(3, errors.size()); i++) {
                builder.append("· ").append(errors.get(i)).append('\n');
            }
        }
        return builder.toString().trim();
    }
}
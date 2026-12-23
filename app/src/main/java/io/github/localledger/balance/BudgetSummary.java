package io.github.localledger.balance;

import java.util.List;

import io.github.localledger.model.MonthlyBudget;
import io.github.localledger.model.Transaction;

/** 某月预算与首页同口径总支出的比较结果。 */
public final class BudgetSummary {
    public final boolean configured;
    public final long budgetCents;
    public final long spentCents;
    public final long remainingCents;
    public final long overCents;

    private BudgetSummary(boolean configured, long budgetCents, long spentCents) {
        this.configured = configured;
        this.budgetCents = budgetCents;
        this.spentCents = spentCents;
        this.remainingCents = configured ? Math.max(0L, budgetCents - spentCents) : 0L;
        this.overCents = configured ? Math.max(0L, spentCents - budgetCents) : 0L;
    }

    public static BudgetSummary compute(MonthlyBudget budget, List<Transaction> transactions,
                                        long nowEpochMillis) {
        long spent = MonthlyExpenseCalculator.sumInMonth(transactions, nowEpochMillis);
        if (budget == null || budget.amountCents <= 0) {
            return new BudgetSummary(false, 0L, spent);
        }
        return new BudgetSummary(true, budget.amountCents, spent);
    }

    public boolean isOver() {
        return configured && overCents > 0;
    }
}

package io.github.localledger.model;

/** 某个本地自然月的总预算；month 为 yyyy-MM。 */
public final class MonthlyBudget {
    public String month = "";
    public long amountCents;
    public long createdAt;
    public long updatedAt;

    public MonthlyBudget() {
    }

    public MonthlyBudget(String month, long amountCents) {
        this.month = month;
        this.amountCents = amountCents;
    }
}

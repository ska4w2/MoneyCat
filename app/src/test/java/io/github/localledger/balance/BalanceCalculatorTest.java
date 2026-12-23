package io.github.localledger.balance;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import io.github.localledger.model.Account;
import io.github.localledger.model.AccountType;
import io.github.localledger.model.BalanceAdjustment;
import io.github.localledger.model.Transaction;
import io.github.localledger.model.TransactionStatus;
import io.github.localledger.model.TransactionType;

public class BalanceCalculatorTest {
    private final BalanceCalculator calculator = new BalanceCalculator();

    private static Account account(long id, long opening) {
        Account account = new Account();
        account.id = id;
        account.name = "账户" + id;
        account.type = AccountType.OTHER;
        account.openingBalanceCents = opening;
        return account;
    }

    private static Transaction tx(long id, long accountId, TransactionType type, long amount,
                                  TransactionStatus status) {
        Transaction transaction = new Transaction();
        transaction.id = id;
        transaction.type = type;
        transaction.accountId = accountId;
        transaction.amountCents = amount;
        transaction.status = status;
        return transaction;
    }

    @Test
    public void computesConfirmedExpenseAndIncome() {
        List<Transaction> transactions = new ArrayList<>();
        transactions.add(tx(1, 1, TransactionType.EXPENSE, 3000, TransactionStatus.CONFIRMED));
        transactions.add(tx(2, 1, TransactionType.INCOME, 5000, TransactionStatus.CONFIRMED));
        BalanceSnapshot snapshot = calculator.compute(
                Collections.singletonList(account(1, 10000)), transactions,
                Collections.emptyList());
        assertEquals(12000, snapshot.totalCents);
        assertEquals(12000, snapshot.find(1).balanceCents);
    }

    @Test
    public void pendingDoesNotAffectBalance() {
        List<Transaction> transactions = Collections.singletonList(
                tx(1, 1, TransactionType.EXPENSE, 3000, TransactionStatus.PENDING));
        BalanceSnapshot snapshot = calculator.compute(
                Collections.singletonList(account(1, 10000)), transactions,
                Collections.emptyList());
        assertEquals(10000, snapshot.totalCents);
        assertEquals(3000, snapshot.pendingCents);
        assertEquals(1, snapshot.pendingCount);
        assertEquals(3000, snapshot.find(1).pendingCents);
    }

    @Test
    public void internalTransferKeepsTotalButMovesMoney() {
        List<Account> accounts = Arrays.asList(account(1, 10000), account(2, 0));
        Transaction transfer = tx(1, 0, TransactionType.TRANSFER, 4000,
                TransactionStatus.CONFIRMED);
        transfer.transferDirection = Transaction.TRANSFER_INTERNAL;
        transfer.transferFromAccountId = 1L;
        transfer.transferToAccountId = 2L;
        BalanceSnapshot snapshot = calculator.compute(accounts,
                Collections.singletonList(transfer), Collections.emptyList());
        assertEquals(10000, snapshot.totalCents);
        assertEquals(6000, snapshot.find(1).balanceCents);
        assertEquals(4000, snapshot.find(2).balanceCents);
    }

    @Test
    public void externalTransferDirectionChangesBalance() {
        Transaction out = tx(1, 1, TransactionType.TRANSFER, 2500,
                TransactionStatus.CONFIRMED);
        out.transferDirection = Transaction.TRANSFER_OUT;
        BalanceSnapshot snapshot = calculator.compute(
                Collections.singletonList(account(1, 10000)),
                Collections.singletonList(out), Collections.emptyList());
        assertEquals(7500, snapshot.totalCents);
    }

    @Test
    public void adjustmentChangesBalance() {
        BalanceAdjustment adjustment = new BalanceAdjustment();
        adjustment.accountId = 1;
        adjustment.amountCents = -1500;
        BalanceSnapshot snapshot = calculator.compute(
                Collections.singletonList(account(1, 10000)),
                Collections.emptyList(), Collections.singletonList(adjustment));
        assertEquals(8500, snapshot.totalCents);
    }

    @Test
    public void archivedAccountsAreExcludedFromTotal() {
        Account archived = account(2, 5000);
        archived.archived = true;
        BalanceSnapshot snapshot = calculator.compute(
                Arrays.asList(account(1, 10000), archived),
                Collections.emptyList(), Collections.emptyList());
        assertEquals(10000, snapshot.totalCents);
        assertNotNull(snapshot.find(2));
        assertEquals(5000, snapshot.find(2).balanceCents);
    }

    @Test
    public void unassignedConfirmedAmountIsReported() {
        BalanceSnapshot snapshot = calculator.compute(
                Collections.singletonList(account(1, 10000)),
                Collections.singletonList(
                        tx(1, 99, TransactionType.EXPENSE, 2000, TransactionStatus.CONFIRMED)),
                Collections.emptyList());
        assertEquals(10000, snapshot.totalCents);
        assertEquals(2000, snapshot.unassignedCents);
    }
}

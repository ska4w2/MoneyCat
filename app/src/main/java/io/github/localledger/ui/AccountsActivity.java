package io.github.localledger.ui;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.List;

import io.github.localledger.LedgerApp;
import io.github.localledger.R;
import io.github.localledger.balance.AccountBalance;
import io.github.localledger.balance.BalanceCalculator;
import io.github.localledger.data.LedgerStore;
import io.github.localledger.model.Account;
import io.github.localledger.model.BalanceAdjustment;
import io.github.localledger.model.Transaction;

/** 账户列表与分账户余额。 */
public class AccountsActivity extends AppCompatActivity {
    private final BalanceCalculator calculator = new BalanceCalculator();
    private LedgerApp app;
    private AccountAdapter adapter;
    private TextView empty;
    private RecyclerView list;
    private volatile boolean destroyed;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_accounts);
        app = (LedgerApp) getApplication();
        empty = findViewById(R.id.accounts_empty);
        CatAssets.setCompoundDrawableTop(empty, CatArt.MORE);
        list = findViewById(R.id.list_accounts);
        adapter = new AccountAdapter(this, balance ->
                startActivity(new Intent(this, AccountEditActivity.class)
                        .putExtra(AccountEditActivity.EXTRA_ACCOUNT_ID, balance.account.id)));
        list.setLayoutManager(new LinearLayoutManager(this));
        list.setAdapter(adapter);
        findViewById(R.id.btn_add_account).setOnClickListener(v ->
                startActivity(new Intent(this, AccountEditActivity.class)));
        findViewById(R.id.btn_accounts_back).setOnClickListener(v -> finish());
    }

    @Override
    protected void onResume() {
        super.onResume();
        load();
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        super.onDestroy();
    }

    private void load() {
        app.whenReady(new LedgerApp.ReadyCallback() {
            @Override
            public void onReady(LedgerStore store) {
                app.executors().io().execute(() -> {
                    List<Account> accounts = store.listAccounts(true);
                    List<Transaction> transactions = store.listAllTransactions();
                    List<BalanceAdjustment> adjustments = store.listAdjustments(null);
                    List<AccountBalance> balances = calculator.compute(
                            accounts, transactions, adjustments).accounts;
                    runOnUiThread(() -> {
                        if (destroyed) return;
                        adapter.submit(balances);
                        empty.setVisibility(balances.isEmpty() ? View.VISIBLE : View.GONE);
                        list.setVisibility(balances.isEmpty() ? View.GONE : View.VISIBLE);
                    });
                });
            }

            @Override
            public void onError(String message) {
                Toast.makeText(AccountsActivity.this, message, Toast.LENGTH_LONG).show();
            }
        });
    }
}

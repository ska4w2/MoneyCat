package io.github.localledger.ui;

import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import java.util.List;

import io.github.localledger.LedgerApp;
import io.github.localledger.R;
import io.github.localledger.balance.AccountBalance;
import io.github.localledger.balance.BalanceCalculator;
import io.github.localledger.data.LedgerStore;
import io.github.localledger.model.Account;
import io.github.localledger.model.BalanceAdjustment;
import io.github.localledger.model.Transaction;
import io.github.localledger.util.AmountParser;
import io.github.localledger.util.TimeUtils;

/** 校准当前余额：只生成 adjustment，不篡改历史交易。 */
public class AdjustBalanceActivity extends AppCompatActivity {
    public static final String EXTRA_ACCOUNT_ID = "account_id";

    private final BalanceCalculator calculator = new BalanceCalculator();
    private LedgerApp app;
    private long accountId;
    private Account account;
    private long currentCents;
    private TextView currentValue;
    private EditText target;
    private EditText reason;
    private LinearLayout history;
    private TextView empty;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_adjust_balance);
        app = (LedgerApp) getApplication();
        accountId = getIntent().getLongExtra(EXTRA_ACCOUNT_ID, -1);
        currentValue = findViewById(R.id.adjust_current_value);
        target = findViewById(R.id.edit_adjust_target);
        reason = findViewById(R.id.edit_adjust_reason);
        history = findViewById(R.id.adjust_history_list);
        empty = findViewById(R.id.adjust_empty);
        CatAssets.setCompoundDrawableTop(empty, CatArt.MORE);
        findViewById(R.id.btn_adjust_back).setOnClickListener(v -> finish());
        findViewById(R.id.btn_save_adjust).setOnClickListener(v -> save());
        load();
    }

    private void load() {
        app.whenReady(new LedgerApp.ReadyCallback() {
            @Override
            public void onReady(LedgerStore store) {
                app.executors().io().execute(() -> {
                    Account found = store.findAccount(accountId);
                    if (found == null) {
                        runOnUiThread(() -> {
                            Toast.makeText(AdjustBalanceActivity.this, R.string.main_db_error,
                                    Toast.LENGTH_LONG).show();
                            finish();
                        });
                        return;
                    }
                    List<Account> accounts = store.listAccounts(true);
                    List<Transaction> transactions = store.listAllTransactions();
                    List<BalanceAdjustment> adjustments = store.listAdjustments(null);
                    List<AccountBalance> balances = calculator.compute(
                            accounts, transactions, adjustments).accounts;
                    AccountBalance row = null;
                    for (AccountBalance candidate : balances) {
                        if (candidate.account.id == accountId) row = candidate;
                    }
                    long balance = row == null ? found.openingBalanceCents : row.balanceCents;
                    List<BalanceAdjustment> own = store.listAdjustments(accountId);
                    runOnUiThread(() -> {
                        account = found;
                        currentCents = balance;
                        currentValue.setText("¥" + AmountParser.formatCents(balance));
                        if (target.getText().toString().trim().isEmpty()) {
                            target.setText(AmountParser.formatCents(balance));
                        }
                        renderHistory(own);
                    });
                });
            }

            @Override
            public void onError(String message) {
                Toast.makeText(AdjustBalanceActivity.this, message, Toast.LENGTH_LONG).show();
            }
        });
    }

    private void save() {
        Long targetCents = AccountEditActivity.parseSignedCents(target.getText().toString());
        if (targetCents == null) {
            Toast.makeText(this, R.string.adjust_invalid, Toast.LENGTH_SHORT).show();
            return;
        }
        long delta = targetCents - currentCents;
        if (delta == 0) {
            Toast.makeText(this, R.string.adjust_no_change, Toast.LENGTH_SHORT).show();
            return;
        }
        String note = reason.getText().toString().trim();
        if (TextUtils.isEmpty(note)) note = getString(R.string.adjust_reason_default);

        BalanceAdjustment adjustment = new BalanceAdjustment();
        adjustment.accountId = accountId;
        adjustment.amountCents = delta;
        adjustment.reason = note;
        adjustment.adjustedAt = System.currentTimeMillis();

        app.whenReady(new LedgerApp.ReadyCallback() {
            @Override
            public void onReady(LedgerStore store) {
                app.executors().io().execute(() -> {
                    try {
                        store.insertAdjustment(adjustment);
                        runOnUiThread(() -> {
                            Toast.makeText(AdjustBalanceActivity.this, R.string.adjust_success,
                                    Toast.LENGTH_SHORT).show();
                            reason.setText("");
                            load();
                        });
                    } catch (Exception ex) {
                        runOnUiThread(() -> Toast.makeText(AdjustBalanceActivity.this,
                                "保存失败：" + ex.getMessage(), Toast.LENGTH_LONG).show());
                    }
                });
            }

            @Override
            public void onError(String message) {
                Toast.makeText(AdjustBalanceActivity.this, message, Toast.LENGTH_LONG).show();
            }
        });
    }

    private void renderHistory(List<BalanceAdjustment> adjustments) {
        history.removeAllViews();
        empty.setVisibility(adjustments.isEmpty() ? View.VISIBLE : View.GONE);
        for (BalanceAdjustment adjustment : adjustments) {
            TextView line = new TextView(this);
            String sign = adjustment.amountCents >= 0 ? "+" : "-";
            line.setText(TimeUtils.display(adjustment.adjustedAt) + "  "
                    + sign + "¥" + AmountParser.formatCents(Math.abs(adjustment.amountCents))
                    + "  " + adjustment.reason);
            line.setTextSize(13);
            line.setTextColor(getColor(R.color.ink));
            line.setPadding(0, 8, 0, 8);
            history.addView(line);
        }
    }
}

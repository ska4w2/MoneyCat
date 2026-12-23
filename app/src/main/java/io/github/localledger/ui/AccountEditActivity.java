package io.github.localledger.ui;

import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

import io.github.localledger.LedgerApp;
import io.github.localledger.R;
import io.github.localledger.data.LedgerStore;
import io.github.localledger.model.Account;
import io.github.localledger.model.AccountType;
import io.github.localledger.util.AmountParser;

/** 新建/编辑账户；校准余额跳到独立页面，保证调整记录可追溯。 */
public class AccountEditActivity extends AppCompatActivity {
    public static final String EXTRA_ACCOUNT_ID = "account_id";

    private final AccountType[] types = AccountType.values();
    private final DateTimeFormatter dateFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private LedgerApp app;
    private long accountId = -1;
    private Account editing;
    private EditText name;
    private EditText opening;
    private EditText openingDate;
    private Spinner type;
    private CheckBox archived;
    private Button calibrate;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_account_edit);
        app = (LedgerApp) getApplication();
        accountId = getIntent().getLongExtra(EXTRA_ACCOUNT_ID, -1);
        name = findViewById(R.id.edit_account_name);
        opening = findViewById(R.id.edit_account_opening);
        openingDate = findViewById(R.id.edit_account_opening_date);
        type = findViewById(R.id.spinner_account_type);
        archived = findViewById(R.id.check_account_archived);
        calibrate = findViewById(R.id.btn_calibrate_account);

        List<String> labels = new ArrayList<>();
        for (AccountType value : types) labels.add(value.displayName());
        type.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, labels));

        openingDate.setText(LocalDate.now().format(dateFormat));
        ((TextView) findViewById(R.id.account_edit_title))
                .setText(accountId > 0 ? R.string.account_edit : R.string.account_add);
        archived.setVisibility(accountId > 0 ? android.view.View.VISIBLE : android.view.View.GONE);
        calibrate.setVisibility(accountId > 0 ? android.view.View.VISIBLE : android.view.View.GONE);

        findViewById(R.id.btn_save_account).setOnClickListener(v -> save());
        findViewById(R.id.btn_account_edit_back).setOnClickListener(v -> finish());
        calibrate.setOnClickListener(v -> {
            if (accountId > 0) {
                startActivity(new Intent(this, AdjustBalanceActivity.class)
                        .putExtra(AdjustBalanceActivity.EXTRA_ACCOUNT_ID, accountId));
            }
        });
        if (accountId > 0) load();
    }

    private void load() {
        app.whenReady(new LedgerApp.ReadyCallback() {
            @Override
            public void onReady(LedgerStore store) {
                app.executors().io().execute(() -> {
                    Account account = store.findAccount(accountId);
                    runOnUiThread(() -> {
                        if (account == null) {
                            Toast.makeText(AccountEditActivity.this, R.string.main_db_error, Toast.LENGTH_LONG).show();
                            finish();
                            return;
                        }
                        editing = account;
                        name.setText(account.name);
                        opening.setText(AmountParser.formatCents(account.openingBalanceCents));
                        openingDate.setText(java.time.Instant.ofEpochMilli(account.openingDate)
                                .atZone(ZoneId.systemDefault()).toLocalDate().format(dateFormat));
                        for (int i = 0; i < types.length; i++) {
                            if (types[i] == account.type) type.setSelection(i);
                        }
                        archived.setChecked(account.archived);
                    });
                });
            }

            @Override
            public void onError(String message) {
                Toast.makeText(AccountEditActivity.this, message, Toast.LENGTH_LONG).show();
            }
        });
    }

    private void save() {
        String accountName = name.getText().toString().trim();
        if (TextUtils.isEmpty(accountName)) {
            Toast.makeText(this, R.string.account_name_required, Toast.LENGTH_SHORT).show();
            return;
        }
        Long openingCents = parseSignedCents(opening.getText().toString());
        LocalDate date;
        try {
            date = LocalDate.parse(openingDate.getText().toString().trim(), dateFormat);
        } catch (Exception ex) {
            Toast.makeText(this, R.string.account_opening_invalid, Toast.LENGTH_SHORT).show();
            return;
        }
        if (openingCents == null) {
            Toast.makeText(this, R.string.account_opening_invalid, Toast.LENGTH_SHORT).show();
            return;
        }

        Account account = editing == null ? new Account() : editing;
        account.name = accountName;
        account.type = types[Math.max(0, type.getSelectedItemPosition())];
        account.openingBalanceCents = openingCents;
        account.openingDate = date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
        account.archived = archived.isChecked();
        account.currency = "CNY";

        app.whenReady(new LedgerApp.ReadyCallback() {
            @Override
            public void onReady(LedgerStore store) {
                app.executors().io().execute(() -> {
                    try {
                        if (account.id > 0) store.updateAccount(account);
                        else store.insertAccount(account);
                        runOnUiThread(() -> {
                            Toast.makeText(AccountEditActivity.this, R.string.account_saved,
                                    Toast.LENGTH_SHORT).show();
                            finish();
                        });
                    } catch (Exception ex) {
                        runOnUiThread(() -> Toast.makeText(AccountEditActivity.this,
                                "保存失败：" + ex.getMessage(), Toast.LENGTH_LONG).show());
                    }
                });
            }

            @Override
            public void onError(String message) {
                Toast.makeText(AccountEditActivity.this, message, Toast.LENGTH_LONG).show();
            }
        });
    }

    static Long parseSignedCents(String raw) {
        if (TextUtils.isEmpty(raw)) return 0L;
        try {
            String cleaned = raw.trim().replace(",", "").replace("¥", "").replace("￥", "");
            BigDecimal value = new BigDecimal(cleaned);
            if (value.abs().compareTo(new BigDecimal("9999999.99")) > 0) return null;
            return value.movePointRight(2).setScale(0, RoundingMode.HALF_UP).longValue();
        } catch (Exception ex) {
            return null;
        }
    }
}

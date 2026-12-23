package io.github.localledger.ui;

import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.SwitchCompat;

import java.util.ArrayList;
import java.util.List;

import io.github.localledger.LedgerApp;
import io.github.localledger.R;
import io.github.localledger.capture.SourceDiscovery;
import io.github.localledger.data.LedgerStore;
import io.github.localledger.model.Account;
import io.github.localledger.model.AccountSourceRule;
import io.github.localledger.model.AccountType;

/** 新建或编辑一条通知来源 → 账户映射规则。 */
public final class AccountSourceRuleEditActivity extends AppCompatActivity {
    private static final String EXTRA_RULE_ID = "rule_id";
    private static final String EXTRA_PACKAGE = "package_name";
    private static final String EXTRA_LABEL = "app_label";
    private static final String EXTRA_CHANNEL_ID = "channel_id";
    private static final String EXTRA_CHANNEL_NAME = "channel_name";

    private long ruleId;
    private String packageName = "";
    private String appLabel = "";
    private String presetChannelId = "";
    private String presetChannelName = "";

    private Spinner accountSpinner;
    private Spinner channelSpinner;
    private EditText keywordInput;
    private SwitchCompat enabledSwitch;
    private Button deleteButton;
    private TextView appName;
    private TextView appPackage;
    private TextView bankNote;
    private TextView channelLabel;
    private TextView keywordLabel;
    private TextView keywordHint;

    private final List<Account> accounts = new ArrayList<>();
    private final List<ChannelOption> channels = new ArrayList<>();
    private AccountSourceRule existing;
    private boolean binding;

    public static Intent intent(Context context, long ruleId, String packageName,
                                String appLabel, String channelId, String channelName) {
        Intent intent = new Intent(context, AccountSourceRuleEditActivity.class);
        intent.putExtra(EXTRA_RULE_ID, ruleId);
        intent.putExtra(EXTRA_PACKAGE, packageName);
        intent.putExtra(EXTRA_LABEL, appLabel);
        intent.putExtra(EXTRA_CHANNEL_ID, channelId);
        intent.putExtra(EXTRA_CHANNEL_NAME, channelName);
        return intent;
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_account_source_rule);
        ruleId = getIntent().getLongExtra(EXTRA_RULE_ID, -1L);
        packageName = safe(getIntent().getStringExtra(EXTRA_PACKAGE));
        appLabel = safe(getIntent().getStringExtra(EXTRA_LABEL));
        presetChannelId = safe(getIntent().getStringExtra(EXTRA_CHANNEL_ID));
        presetChannelName = safe(getIntent().getStringExtra(EXTRA_CHANNEL_NAME));

        accountSpinner = findViewById(R.id.source_account_spinner);
        channelSpinner = findViewById(R.id.source_channel_spinner);
        keywordInput = findViewById(R.id.source_keyword);
        enabledSwitch = findViewById(R.id.source_rule_enabled);
        deleteButton = findViewById(R.id.source_rule_delete);
        appName = findViewById(R.id.source_app_name);
        appPackage = findViewById(R.id.source_app_package);
        bankNote = findViewById(R.id.source_bank_note);
        channelLabel = findViewById(R.id.source_channel_label);
        keywordLabel = findViewById(R.id.source_keyword_label);
        keywordHint = findViewById(R.id.source_keyword_hint);

        ((TextView) findViewById(R.id.source_rule_title)).setText(
                ruleId > 0 ? R.string.source_edit_title : R.string.source_edit_title_new);
        findViewById(R.id.source_rule_close).setOnClickListener(v -> finish());
        findViewById(R.id.source_rule_save).setOnClickListener(v -> save());
        deleteButton.setOnClickListener(v -> confirmDelete());

        LedgerApp app = LedgerApp.get(this);
        app.whenReady(new LedgerApp.ReadyCallback() {
            @Override
            public void onReady(LedgerStore store) {
                load(store);
            }

            @Override
            public void onError(String message) {
                runOnUiThread(() -> {
                    if (!isFinishing()) {
                        Toast.makeText(AccountSourceRuleEditActivity.this, message,
                                Toast.LENGTH_LONG).show();
                        finish();
                    }
                });
            }
        });
    }

    private void load(LedgerStore store) {
        AccountSourceRule rule = null;
        List<Account> loadedAccounts;
        List<ChannelOption> loadedChannels = new ArrayList<>();
        loadedChannels.add(new ChannelOption("", ""));
        try {
            if (ruleId > 0) rule = store.findAccountSourceRule(ruleId);
            loadedAccounts = store.listAccounts(true);
            String candidatePackage = rule != null ? rule.packageName : packageName;
            for (SourceDiscovery.Candidate candidate : SourceDiscovery.snapshot()) {
                if (!candidate.packageName.equals(candidatePackage)) continue;
                for (SourceDiscovery.Channel channel : candidate.channels) {
                    loadedChannels.add(new ChannelOption(channel.id, channel.name));
                }
                if (appLabel.isEmpty() && !candidate.appLabel.isEmpty()) {
                    appLabel = candidate.appLabel;
                }
            }
        } catch (RuntimeException e) {
            final String message = message(e);
            runOnUiThread(() -> {
                if (!isFinishing()) {
                    Toast.makeText(this, message, Toast.LENGTH_LONG).show();
                    finish();
                }
            });
            return;
        }
        final AccountSourceRule loadedRule = rule;
        final List<Account> resultAccounts = loadedAccounts;
        runOnUiThread(() -> show(loadedRule, resultAccounts, loadedChannels));
    }

    private void show(AccountSourceRule rule, List<Account> loadedAccounts,
                      List<ChannelOption> loadedChannels) {
        if (isFinishing()) return;
        existing = rule;
        accounts.clear();
        accounts.addAll(loadedAccounts);
        channels.clear();
        channels.addAll(loadedChannels);
        if (accounts.isEmpty()) {
            Toast.makeText(this, R.string.source_no_account, Toast.LENGTH_LONG).show();
            finish();
            return;
        }

        String pkg = rule != null ? rule.packageName : packageName;
        if (rule != null) {
            packageName = rule.packageName;
            if (appLabel.isEmpty()) appLabel = rule.packageName;
        }
        appName.setText(appLabel.isEmpty() ? packageName : appLabel);
        appPackage.setText(pkg);
        if (rule != null && !rule.channelId.isEmpty()
                && findChannel(rule.channelId) < 0) {
            String name = rule.channelName.isEmpty() ? rule.channelId : rule.channelName;
            channels.add(new ChannelOption(rule.channelId, name));
        }

        List<String> accountLabels = new ArrayList<>();
        for (Account account : accounts) {
            String label = account.name + " · " + account.type.displayName();
            if (account.archived) label += " · 已归档";
            accountLabels.add(label);
        }
        accountSpinner.setAdapter(new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item, accountLabels));
        ((ArrayAdapter<?>) accountSpinner.getAdapter()).setDropDownViewResource(
                android.R.layout.simple_spinner_dropdown_item);

        List<String> channelLabels = new ArrayList<>();
        channelLabels.add(getString(R.string.source_channel_all));
        for (int i = 1; i < channels.size(); i++) {
            ChannelOption option = channels.get(i);
            channelLabels.add(option.name.isEmpty() ? option.id : option.name);
        }
        channelSpinner.setAdapter(new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item, channelLabels));
        ((ArrayAdapter<?>) channelSpinner.getAdapter()).setDropDownViewResource(
                android.R.layout.simple_spinner_dropdown_item);

        binding = true;
        if (rule != null) {
            accountSpinner.setSelection(Math.max(0, accountIndex(rule.accountId)));
            int channelIndex = findChannel(rule.channelId);
            channelSpinner.setSelection(Math.max(0, channelIndex));
            keywordInput.setText(rule.keyword);
            enabledSwitch.setChecked(rule.enabled);
            deleteButton.setVisibility(View.VISIBLE);
        } else {
            int preferredAccount = preferredAccountIndex(pkg, accounts);
            accountSpinner.setSelection(preferredAccount);
            int preferredChannel = presetChannelId.isEmpty() ? 0 : Math.max(0,
                    findChannel(presetChannelId));
            if (preferredChannel == 0 && !presetChannelId.isEmpty()) {
                channels.add(new ChannelOption(presetChannelId,
                        presetChannelName.isEmpty() ? presetChannelId : presetChannelName));
                channelLabels.add(presetChannelName.isEmpty() ? presetChannelId : presetChannelName);
                ((ArrayAdapter<?>) channelSpinner.getAdapter()).notifyDataSetChanged();
                preferredChannel = channels.size() - 1;
            }
            channelSpinner.setSelection(preferredChannel);
            enabledSwitch.setChecked(true);
            deleteButton.setVisibility(View.GONE);
        }
        binding = false;

        accountSpinner.setOnItemSelectedListener(new SimpleItemSelected() {
            @Override
            public void onItemSelected(android.widget.AdapterView<?> parent, View view,
                                       int position, long id) {
                if (!binding) updateBankUi();
            }
        });
        updateBankUi();
    }

    private void updateBankUi() {
        int position = accountSpinner.getSelectedItemPosition();
        boolean bank = position >= 0 && position < accounts.size()
                && accounts.get(position).type == AccountType.BANK;
        channelLabel.setVisibility(bank ? View.GONE : View.VISIBLE);
        channelSpinner.setVisibility(bank ? View.GONE : View.VISIBLE);
        keywordLabel.setVisibility(bank ? View.GONE : View.VISIBLE);
        keywordInput.setVisibility(bank ? View.GONE : View.VISIBLE);
        keywordHint.setVisibility(bank ? View.GONE : View.VISIBLE);
        bankNote.setVisibility(bank ? View.VISIBLE : View.GONE);
        if (bank) {
            channelSpinner.setSelection(0);
            keywordInput.setText("");
        } else {
            keywordHint.setText(R.string.source_keyword_hint);
        }
    }

    private int accountIndex(long accountId) {
        for (int i = 0; i < accounts.size(); i++) {
            if (accounts.get(i).id == accountId) return i;
        }
        return -1;
    }

    private int findChannel(String channelId) {
        String id = channelId == null ? "" : channelId;
        for (int i = 0; i < channels.size(); i++) {
            if (channels.get(i).id.equals(id)) return i;
        }
        return -1;
    }

    private static int preferredAccountIndex(String packageName, List<Account> accounts) {
        AccountType preferredType = null;
        if ("com.tencent.mm".equals(packageName)) preferredType = AccountType.WECHAT;
        else if ("com.eg.android.AlipayGphone".equals(packageName)) preferredType = AccountType.ALIPAY;
        if (preferredType != null) {
            for (int i = 0; i < accounts.size(); i++) {
                Account account = accounts.get(i);
                if (!account.archived && account.type == preferredType) return i;
            }
        }
        for (int i = 0; i < accounts.size(); i++) {
            if (!accounts.get(i).archived) return i;
        }
        return 0;
    }

    private void save() {
        int accountPosition = accountSpinner.getSelectedItemPosition();
        if (accountPosition < 0 || accountPosition >= accounts.size()) {
            Toast.makeText(this, R.string.source_need_account, Toast.LENGTH_SHORT).show();
            return;
        }
        Account account = accounts.get(accountPosition);
        AccountSourceRule rule = existing != null ? existing.copy() : new AccountSourceRule();
        rule.packageName = packageName;
        rule.accountId = account.id;
        if (account.type == AccountType.BANK) {
            rule.channelId = "";
            rule.channelName = "";
            rule.keyword = "";
        } else {
            int channelPosition = channelSpinner.getSelectedItemPosition();
            ChannelOption option = channelPosition >= 0 && channelPosition < channels.size()
                    ? channels.get(channelPosition) : new ChannelOption("", "");
            rule.channelId = option.id;
            rule.channelName = option.name;
            rule.keyword = keywordInput.getText().toString().trim();
        }
        rule.enabled = enabledSwitch.isChecked();
        long now = System.currentTimeMillis();
        rule.updatedAt = now;
        if (rule.createdAt <= 0) rule.createdAt = now;

        LedgerApp app = LedgerApp.get(this);
        LedgerStore store = app.storeOrNull();
        if (store == null) return;
        app.executors().io().execute(() -> {
            try {
                if (rule.id > 0) store.updateAccountSourceRule(rule);
                else store.insertAccountSourceRule(rule);
            } catch (RuntimeException e) {
                final String message = message(e);
                runOnUiThread(() -> Toast.makeText(this, message, Toast.LENGTH_LONG).show());
                return;
            }
            runOnUiThread(() -> {
                Toast.makeText(this, R.string.source_saved, Toast.LENGTH_SHORT).show();
                finish();
            });
        });
    }

    private void confirmDelete() {
        if (existing == null) return;
        new AlertDialog.Builder(this)
                .setTitle(R.string.source_delete)
                .setMessage(R.string.source_delete_confirm)
                .setNegativeButton(R.string.source_action_cancel, null)
                .setPositiveButton(R.string.source_delete, (dialog, which) -> deleteRule())
                .show();
    }

    private void deleteRule() {
        LedgerApp app = LedgerApp.get(this);
        LedgerStore store = app.storeOrNull();
        if (store == null || existing == null) return;
        final long id = existing.id;
        app.executors().io().execute(() -> {
            try {
                store.deleteAccountSourceRule(id);
            } catch (RuntimeException e) {
                final String message = message(e);
                runOnUiThread(() -> Toast.makeText(this, message, Toast.LENGTH_LONG).show());
                return;
            }
            runOnUiThread(() -> {
                Toast.makeText(this, R.string.source_deleted, Toast.LENGTH_SHORT).show();
                finish();
            });
        });
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    private static String message(Throwable error) {
        String text = error.getMessage();
        return text == null || text.trim().isEmpty() ? error.getClass().getSimpleName() : text;
    }

    private static final class ChannelOption {
        final String id;
        final String name;

        ChannelOption(String id, String name) {
            this.id = id == null ? "" : id;
            this.name = name == null ? "" : name;
        }
    }

    /** 让来源页和本页共用简单的 Spinner 选择回调，避免重复匿名类。 */
    private abstract static class SimpleItemSelected implements android.widget.AdapterView.OnItemSelectedListener {
        @Override
        public void onNothingSelected(android.widget.AdapterView<?> parent) {
        }
    }
}

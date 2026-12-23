package io.github.localledger.ui;

import android.app.AlertDialog;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.NotificationManagerCompat;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import io.github.localledger.LedgerApp;
import io.github.localledger.R;
import io.github.localledger.capture.AccountSourceBackfill;
import io.github.localledger.capture.SourceDiscovery;
import io.github.localledger.data.LedgerStore;
import io.github.localledger.model.Account;
import io.github.localledger.model.AccountSourceRule;
import io.github.localledger.util.TimeUtils;

/**
 * 引导式来源账户设置：只观察用户主动扫描窗口内到达的通知来源，
 * 然后为每个 App/通知渠道选择账户。银行卡不读取卡号或尾号。
 */
public final class SourceAccountsActivity extends AppCompatActivity {
    private static final long TICK_MS = 1000L;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<SourceDiscovery.Candidate> candidates = new ArrayList<>();
    private final List<AccountSourceRule> rules = new ArrayList<>();
    private final Map<Long, String> accountNames = new HashMap<>();
    private String candidateSignature = "";
    private boolean loadingRules;

    private TextView scanStatus;
    private Button scanStart;
    private Button scanStop;
    private LinearLayout candidatesContainer;
    private LinearLayout rulesContainer;
    private Button backfill;

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            if (isFinishing()) return;
            updateScanState();
            renderCandidates();
            handler.postDelayed(this, TICK_MS);
        }
    };

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_source_accounts);
        scanStatus = findViewById(R.id.source_scan_status);
        scanStart = findViewById(R.id.source_scan_start);
        scanStop = findViewById(R.id.source_scan_stop);
        candidatesContainer = findViewById(R.id.source_candidates_container);
        rulesContainer = findViewById(R.id.source_rules_container);
        backfill = findViewById(R.id.source_backfill);

        scanStart.setOnClickListener(v -> beginScan());
        scanStop.setOnClickListener(v -> {
            SourceDiscovery.stop();
            updateScanState();
        });
        backfill.setOnClickListener(v -> confirmBackfill());
        findViewById(R.id.source_close).setOnClickListener(v -> finish());
        updateScanState();
        renderCandidates();
    }

    @Override
    protected void onResume() {
        super.onResume();
        handler.removeCallbacks(ticker);
        handler.post(ticker);
        loadRules();
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(ticker);
        super.onPause();
    }

    private LedgerApp app() {
        return LedgerApp.get(this);
    }

    private void beginScan() {
        long now = System.currentTimeMillis();
        SourceDiscovery.start(now);
        candidateSignature = "";
        renderCandidates();
        updateScanState();
        if (!NotificationManagerCompat.getEnabledListenerPackages(this).contains(getPackageName())) {
            Toast.makeText(this, R.string.source_listener_off, Toast.LENGTH_LONG).show();
        } else {
            Toast.makeText(this, R.string.source_scan_start, Toast.LENGTH_SHORT).show();
        }
    }

    private void updateScanState() {
        long now = System.currentTimeMillis();
        boolean active = SourceDiscovery.isActive(now);
        int seconds = (int) (io.github.localledger.config.AppConfig.SOURCE_DISCOVERY_WINDOW_MS / 1000L);
        scanStatus.setText(active
                ? getString(R.string.source_scan_active, seconds)
                : getString(R.string.source_scan_idle));
        scanStart.setVisibility(active ? View.GONE : View.VISIBLE);
        scanStop.setVisibility(active ? View.VISIBLE : View.GONE);
    }

    private void loadRules() {
        LedgerStore store = app().storeOrNull();
        if (store == null || loadingRules) return;
        loadingRules = true;
        app().executors().io().execute(() -> {
            List<AccountSourceRule> loadedRules;
            Map<Long, String> loadedNames = new HashMap<>();
            try {
                loadedRules = store.listAccountSourceRules();
                for (Account account : store.listAccounts(true)) {
                    loadedNames.put(account.id, account.name);
                }
            } catch (RuntimeException e) {
                loadedRules = new ArrayList<>();
            }
            final List<AccountSourceRule> resultRules = loadedRules;
            final Map<Long, String> resultNames = loadedNames;
            runOnUiThread(() -> {
                loadingRules = false;
                if (isFinishing()) return;
                rules.clear();
                rules.addAll(resultRules);
                accountNames.clear();
                accountNames.putAll(resultNames);
                renderRules();
            });
        });
    }

    private void renderCandidates() {
        List<SourceDiscovery.Candidate> snapshot = SourceDiscovery.snapshot();
        StringBuilder signature = new StringBuilder();
        long now = System.currentTimeMillis();
        for (SourceDiscovery.Candidate candidate : snapshot) {
            signature.append(candidate.packageName).append('|').append(candidate.count).append('|')
                    .append(candidate.lastSeenAt).append('|');
            for (SourceDiscovery.Channel channel : candidate.channels) {
                signature.append(channel.id).append(':').append(channel.name).append(',');
            }
            signature.append(';');
        }
        String current = signature.toString();
        if (current.equals(candidateSignature)) return;
        candidateSignature = current;
        candidates.clear();
        candidates.addAll(snapshot);
        candidatesContainer.removeAllViews();
        if (candidates.isEmpty()) {
            candidatesContainer.addView(emptyText(R.string.source_candidates_empty));
            return;
        }
        for (SourceDiscovery.Candidate candidate : candidates) {
            candidatesContainer.addView(buildCandidateCard(candidate, now));
        }
    }

    private View buildCandidateCard(SourceDiscovery.Candidate candidate, long now) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.bg_card);
        card.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cardParams.bottomMargin = dp(8);
        card.setLayoutParams(cardParams);

        TextView title = new TextView(this);
        title.setText(candidate.displayName());
        title.setTextColor(getColor(R.color.ink));
        title.setTextSize(15f);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        card.addView(title);

        TextView meta = new TextView(this);
        meta.setText(getString(R.string.source_candidate_meta, candidate.displayName(),
                TimeUtils.relative(candidate.lastSeenAt, now), candidate.count));
        meta.setTextAppearance(R.style.Text_Meta);
        card.addView(meta);

        if (!candidate.channels.isEmpty()) {
            StringBuilder names = new StringBuilder();
            for (SourceDiscovery.Channel channel : candidate.channels) {
                if (names.length() > 0) names.append("、");
                names.append(channel.name);
            }
            TextView channels = new TextView(this);
            channels.setText(getString(R.string.source_candidate_channels, names));
            channels.setTextAppearance(R.style.Text_Meta);
            card.addView(channels);
        }

        Button whole = smallButton(R.string.source_candidate_whole);
        whole.setOnClickListener(v -> openEditor(-1, candidate.packageName,
                candidate.appLabel, "", ""));
        card.addView(whole);
        for (SourceDiscovery.Channel channel : candidate.channels) {
            Button one = smallButton(0);
            one.setText(getString(R.string.source_candidate_channel, channel.name));
            one.setOnClickListener(v -> openEditor(-1, candidate.packageName,
                    candidate.appLabel, channel.id, channel.name));
            card.addView(one);
        }
        return card;
    }

    private void openEditor(long ruleId, String packageName, String appLabel,
                            String channelId, String channelName) {
        startActivity(AccountSourceRuleEditActivity.intent(this, ruleId, packageName,
                appLabel, channelId, channelName));
    }

    private void renderRules() {
        rulesContainer.removeAllViews();
        if (rules.isEmpty()) {
            rulesContainer.addView(emptyText(R.string.source_rules_empty));
            return;
        }
        for (AccountSourceRule rule : rules) {
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackgroundResource(R.drawable.bg_card);
            card.setPadding(dp(14), dp(12), dp(14), dp(10));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            params.bottomMargin = dp(8);
            card.setLayoutParams(params);

            TextView title = new TextView(this);
            title.setText(appLabel(rule.packageName));
            title.setTextColor(getColor(R.color.ink));
            title.setTextSize(15f);
            title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            card.addView(title);

            TextView target = new TextView(this);
            target.setText(targetText(rule));
            target.setTextAppearance(R.style.Text_Meta);
            card.addView(target);

            TextView account = new TextView(this);
            String name = accountNames.get(rule.accountId);
            account.setText(getString(R.string.source_rule_meta,
                    name == null ? ("#" + rule.accountId) : name));
            account.setTextAppearance(R.style.Text_Body);
            card.addView(account);

            if (!rule.enabled) {
                TextView disabled = new TextView(this);
                disabled.setText(R.string.source_rule_disabled);
                disabled.setTextAppearance(R.style.Text_Meta);
                disabled.setTextColor(getColor(R.color.amber));
                card.addView(disabled);
            }

            LinearLayout actions = new LinearLayout(this);
            actions.setOrientation(LinearLayout.HORIZONTAL);
            card.addView(actions);
            Button edit = smallButton(R.string.source_rule_edit);
            edit.setOnClickListener(v -> openEditor(rule.id, rule.packageName,
                    appLabel(rule.packageName), "", ""));
            actions.addView(edit, weightParams());
            Button toggle = smallButton(rule.enabled
                    ? R.string.source_rule_disable : R.string.source_rule_enable);
            toggle.setOnClickListener(v -> toggleRule(rule));
            actions.addView(toggle, weightParams());
            rulesContainer.addView(card);
        }
    }

    private LinearLayout.LayoutParams weightParams() {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
    }

    private String targetText(AccountSourceRule rule) {
        if (!rule.keyword.isEmpty()) {
            return getString(R.string.source_rule_target_keyword, rule.keyword);
        }
        if (!rule.channelId.isEmpty()) {
            String channel = rule.channelName.isEmpty() ? rule.channelId : rule.channelName;
            return getString(R.string.source_rule_target_channel, channel);
        }
        return getString(R.string.source_rule_target_all);
    }

    private String appLabel(String packageName) {
        if ("com.tencent.mm".equals(packageName)) return "微信";
        if ("com.eg.android.AlipayGphone".equals(packageName)) return "支付宝";
        try {
            PackageManager pm = getPackageManager();
            ApplicationInfo info = pm.getApplicationInfo(packageName, 0);
            return pm.getApplicationLabel(info).toString();
        } catch (PackageManager.NameNotFoundException e) {
            return packageName;
        }
    }

    private void toggleRule(AccountSourceRule rule) {
        LedgerStore store = app().storeOrNull();
        if (store == null) return;
        final boolean enabled = !rule.enabled;
        app().executors().io().execute(() -> {
            try {
                store.setAccountSourceRuleEnabled(rule.id, enabled);
            } catch (RuntimeException e) {
                runOnUiThread(() -> Toast.makeText(this, e.getMessage(), Toast.LENGTH_LONG).show());
                return;
            }
            runOnUiThread(() -> {
                renderRules();
                loadRules();
            });
        });
    }

    private void confirmBackfill() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.source_backfill)
                .setMessage(R.string.source_backfill_confirm)
                .setNegativeButton(R.string.source_action_cancel, null)
                .setPositiveButton(R.string.source_action_positive, (dialog, which) -> runBackfill())
                .show();
    }

    private void runBackfill() {
        LedgerStore store = app().storeOrNull();
        if (store == null) return;
        app().executors().io().execute(() -> {
            try {
                AccountSourceBackfill.Result result = AccountSourceBackfill.apply(store);
                runOnUiThread(() -> Toast.makeText(this,
                        getString(R.string.source_backfill_done, result.scanned,
                                result.assigned, result.ambiguous),
                        Toast.LENGTH_LONG).show());
            } catch (RuntimeException e) {
                runOnUiThread(() -> Toast.makeText(this,
                        getString(R.string.source_backfill_failed, message(e)),
                        Toast.LENGTH_LONG).show());
            }
        });
    }

    private Button smallButton(int textRes) {
        Button button = new Button(this, null, 0, R.style.Button_Secondary);
        button.setAllCaps(false);
        button.setText(textRes);
        button.setMinHeight(dp(42));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(6);
        button.setLayoutParams(params);
        return button;
    }

    private TextView emptyText(int res) {
        TextView text = new TextView(this);
        text.setText(res);
        text.setTextAppearance(R.style.Text_Meta);
        text.setPadding(dp(4), dp(8), dp(4), dp(8));
        return text;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private static String message(Throwable error) {
        String text = error.getMessage();
        return text == null || text.trim().isEmpty() ? error.getClass().getSimpleName() : text;
    }
}

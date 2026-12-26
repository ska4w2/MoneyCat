package io.github.localledger.ui;

import android.Manifest;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.accessibility.AccessibilityManager;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.SwitchCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

import io.github.localledger.LedgerApp;
import io.github.localledger.R;
import io.github.localledger.balance.BalanceCalculator;
import io.github.localledger.balance.BalanceSnapshot;
import io.github.localledger.balance.BudgetSummary;
import io.github.localledger.balance.MonthlyExpenseCalculator;
import io.github.localledger.balance.MonthlyIncomeCalculator;
import io.github.localledger.capture.CaptureState;
import io.github.localledger.capture.CaptureStatus;
import io.github.localledger.config.AppConfig;
import io.github.localledger.config.CalibrationProfile;
import io.github.localledger.config.RuleConfig;
import io.github.localledger.data.LedgerStore;
import io.github.localledger.importing.ImportFormat;
import io.github.localledger.importing.ImportPreview;
import io.github.localledger.importing.ImportService;
import io.github.localledger.importing.ParseResult;
import io.github.localledger.model.Account;
import io.github.localledger.model.BalanceAdjustment;
import io.github.localledger.model.MonthlyBudget;
import io.github.localledger.model.Transaction;
import io.github.localledger.report.ExportPayload;
import io.github.localledger.report.LedgerExportService;
import io.github.localledger.util.AmountParser;
import io.github.localledger.util.TargetApps;
import io.github.localledger.util.TimeUtils;

public final class MainActivity extends AppCompatActivity {
    private static final long SELF_CHECK_DELAY_MS = AppConfig.SERVICE_SELF_CHECK_DELAY_MS;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final BalanceCalculator balanceCalculator = new BalanceCalculator();
    private TransactionAdapter adapter;
    private TextView statusAccessibility;
    private TextView statusAccessibilityTip;
    private TextView statusNotification;
    private TextView statusScreenshot;
    private TextView statusDb;
    private TextView statusTargets;
    private TextView statusRule;
    private TextView statusSelfCheck;
    private TextView pendingCount;
    private View recentEmpty;
    private View recentListCard;
    private ImageView heroCompanion;
    private CoinView heroCoinSpin;
    private ImageView pendingCat;
    private ImageView recentEmptyCat;
    private TextView themeLabel;
    private TextView heroDate;
    private TextView heroGreeting;
    private TextView budgetBadge;
    private ProgressBar budgetProgress;
    private TextView recentCollapsedHint;
    private RecyclerView recentList;
    private ImageView recentToggleIcon;
    private View recentToggle;
    private boolean recentCollapsed;
    private boolean recentIsEmpty = true;
    private int recentCount;
    private TextView balanceTotal;
    private TextView balanceTotalExpense;
    private TextView balanceMonthlyExpense;
    private TextView balanceMonthlyIncome;
    private TextView balanceMonthlyBudget;
    private TextView balancePending;
    private TextView balanceUnassigned;
    private TextView dbErrorText;
    private android.view.View dbErrorCard;
    private LedgerStore store;
    private ActivityResultLauncher<String> exportJsonLauncher;
    private ActivityResultLauncher<String> exportCsvLauncher;
    private ActivityResultLauncher<String[]> importLauncher;
    private ActivityResultLauncher<String> notificationPermissionLauncher;
    private boolean dataBusy;
    private boolean notificationPermissionAsked;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        registerDataLaunchers();
        registerNotificationPermission();
        bindViews();
        adapter = new TransactionAdapter(transaction ->
                startActivity(TransactionEditActivity.intent(this, transaction.id)));
        recentList = findViewById(R.id.list_recent);
        recentList.setLayoutManager(new LinearLayoutManager(this));
        recentList.setAdapter(adapter);
        CatAssets.load(heroCompanion, "coin_shell");
        CatAssets.load(heroCoinSpin, "coin_spin");
        CatAssets.load(pendingCat, CatArt.QUESTION);
        CatAssets.load(recentEmptyCat, CatArt.HAPPY);
        recentCollapsed = getSharedPreferences(AppConfig.PREFS, MODE_PRIVATE)
                .getBoolean(AppConfig.KEY_RECENT_COLLAPSED, false);
        setupActions();
        applyRecentVisibility();
        LedgerApp.get(this).whenReady(new LedgerApp.ReadyCallback() {
            @Override
            public void onReady(LedgerStore ready) {
                store = ready;
                runOnUiThread(() -> {
                    updateStatus();
                    loadData();
                });
            }

            @Override
            public void onError(String message) {
                runOnUiThread(() -> showDbError(message));
            }
        });
        updateStatus();
    }

    private void bindViews() {
        statusAccessibility = findViewById(R.id.status_accessibility);
        statusAccessibilityTip = findViewById(R.id.status_accessibility_tip);
        statusNotification = findViewById(R.id.status_notification);
        statusScreenshot = findViewById(R.id.status_screenshot);
        statusDb = findViewById(R.id.status_db);
        statusTargets = findViewById(R.id.status_targets);
        statusRule = findViewById(R.id.status_rule);
        statusSelfCheck = findViewById(R.id.status_self_check);
        pendingCount = findViewById(R.id.pending_count);
        recentEmpty = findViewById(R.id.recent_empty);
        recentCollapsedHint = findViewById(R.id.recent_collapsed_hint);
        recentToggle = findViewById(R.id.recent_toggle);
        recentToggleIcon = findViewById(R.id.recent_toggle_icon);
        balanceTotal = findViewById(R.id.balance_total);
        balanceTotalExpense = findViewById(R.id.balance_total_expense);
        balanceMonthlyExpense = findViewById(R.id.balance_monthly_expense);
        balanceMonthlyIncome = findViewById(R.id.balance_monthly_income);
        balanceMonthlyBudget = findViewById(R.id.balance_monthly_budget);
        balancePending = findViewById(R.id.balance_pending);
        balanceUnassigned = findViewById(R.id.balance_unassigned);
        budgetBadge = findViewById(R.id.budget_badge);
        budgetProgress = findViewById(R.id.balance_budget_progress);
        heroCompanion = findViewById(R.id.hero_companion);
        heroCoinSpin = findViewById(R.id.hero_coin_spin);
        pendingCat = findViewById(R.id.pending_cat);
        recentEmptyCat = findViewById(R.id.recent_empty_cat);
        recentListCard = findViewById(R.id.recent_list_card);
        themeLabel = findViewById(R.id.theme_label);
        heroDate = findViewById(R.id.hero_date);
        heroGreeting = findViewById(R.id.hero_greeting);
        dbErrorText = findViewById(R.id.db_error_text);
        dbErrorCard = findViewById(R.id.db_error_card);
    }

    private void setupActions() {
        findViewById(R.id.btn_theme_toggle).setOnClickListener(v ->
                ThemeManager.setNight(this, !ThemeManager.isNight(this)));
        findViewById(R.id.btn_empty_add).setOnClickListener(v ->
                startActivity(new Intent(this, ManualEntryActivity.class)));
        findViewById(R.id.btn_accessibility_settings).setOnClickListener(v ->
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        findViewById(R.id.btn_notification_settings).setOnClickListener(v ->
                startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));
        findViewById(R.id.btn_open_pending).setOnClickListener(v ->
                startActivity(new Intent(this, PendingActivity.class)));
        findViewById(R.id.btn_manual).setOnClickListener(v ->
                startActivity(new Intent(this, ManualEntryActivity.class)));
        findViewById(R.id.btn_settings).setOnClickListener(v ->
                startActivity(new Intent(this, SettingsActivity.class)));
        findViewById(R.id.btn_refresh).setOnClickListener(v -> loadData());
        findViewById(R.id.btn_service_check).setOnClickListener(v -> chooseSelfCheckTarget());
        findViewById(R.id.btn_capture_diagnostics).setOnClickListener(v ->
                startActivity(new Intent(this, CaptureDiagnosticsActivity.class)));
        findViewById(R.id.btn_export_json).setOnClickListener(v -> beginExport(true));
        findViewById(R.id.btn_export_csv).setOnClickListener(v -> beginExport(false));
        findViewById(R.id.btn_import).setOnClickListener(v -> beginImport());
        findViewById(R.id.btn_manage_accounts).setOnClickListener(v ->
                startActivity(new Intent(this, AccountsActivity.class)));
        findViewById(R.id.btn_monthly_budget).setOnClickListener(v -> showBudgetDialog());
        findViewById(R.id.btn_batch_manage).setOnClickListener(v ->
                startActivity(new Intent(this, BatchManageActivity.class)));
        findViewById(R.id.btn_open_stats).setOnClickListener(v ->
                startActivity(new Intent(this, StatsActivity.class)));
        findViewById(R.id.btn_category_rules).setOnClickListener(v ->
                startActivity(new Intent(this, CategoryRulesActivity.class)));
        recentToggle.setOnClickListener(v -> {
            recentCollapsed = !recentCollapsed;
            getSharedPreferences(AppConfig.PREFS, MODE_PRIVATE).edit()
                    .putBoolean(AppConfig.KEY_RECENT_COLLAPSED, recentCollapsed).apply();
            applyRecentVisibility();
        });
    }

    private void registerDataLaunchers() {
        exportJsonLauncher = registerForActivityResult(
                new ActivityResultContracts.CreateDocument("application/json"),
                uri -> {
                    if (uri != null) writeExport(uri, true);
                });
        exportCsvLauncher = registerForActivityResult(
                new ActivityResultContracts.CreateDocument("text/csv"),
                uri -> {
                    if (uri != null) writeExport(uri, false);
                });
        importLauncher = registerForActivityResult(
                new ActivityResultContracts.OpenDocument(),
                uri -> {
                    if (uri != null) readImport(uri);
                });
    }

    private void registerNotificationPermission() {
        notificationPermissionLauncher = registerForActivityResult(
                new ActivityResultContracts.RequestPermission(), granted -> {
                    // 拒绝也不影响采集和账本，只是不弹“记账已完成”。
                });
    }

    private void requestNotificationPermissionIfNeeded() {
        if (notificationPermissionAsked || Build.VERSION.SDK_INT < 33) return;
        notificationPermissionAsked = true;
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS);
        }
    }

    private void beginExport(boolean json) {
        if (store == null || dataBusy) return;
        String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmm"));
        String name = "ledger-" + stamp + (json ? ".json" : ".csv");
        if (json) exportJsonLauncher.launch(name);
        else exportCsvLauncher.launch(name);
    }

    private void writeExport(Uri uri, boolean json) {
        if (store == null) return;
        setDataBusy(true);
        final LedgerStore current = store;
        LedgerApp.get(this).executors().io().execute(() -> {
            try {
                ExportPayload payload = LedgerExportService.collect(
                        this, current, TimeUtils.iso(System.currentTimeMillis()));
                String text = json ? LedgerExportService.jsonText(payload)
                        : LedgerExportService.csvText(payload);
                writeText(uri, text);
                runOnUiThread(() -> {
                    setDataBusy(false);
                    Toast.makeText(this, json ? R.string.export_success_json
                            : R.string.export_success_csv, Toast.LENGTH_LONG).show();
                });
            } catch (Exception ex) {
                runOnUiThread(() -> {
                    setDataBusy(false);
                    Toast.makeText(this, getString(R.string.export_failed, message(ex)),
                            Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private void beginImport() {
        if (store == null || dataBusy) return;
        importLauncher.launch(new String[]{"application/json", "text/csv",
                "text/comma-separated-values", "text/plain",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                "application/vnd.ms-excel", "application/octet-stream"});
    }

    private void readImport(Uri uri) {
        if (store == null) return;
        setDataBusy(true);
        Toast.makeText(this, R.string.import_reading, Toast.LENGTH_SHORT).show();
        final LedgerStore current = store;
        LedgerApp.get(this).executors().io().execute(() -> {
            try {
                ParseResult parsed = ImportService.parseUri(this, uri);
                ImportPreview preview = ImportService.preview(parsed, current, false);
                runOnUiThread(() -> {
                    setDataBusy(false);
                    showImportPreview(preview, parsed, false);
                });
            } catch (Exception ex) {
                runOnUiThread(() -> {
                    setDataBusy(false);
                    Toast.makeText(this, getString(R.string.import_failed, message(ex)),
                            Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private static boolean isOfficialBill(ImportFormat format) {
        return format == ImportFormat.WECHAT_CSV || format == ImportFormat.ALIPAY_CSV
                || format == ImportFormat.WECHAT_XLSX || format == ImportFormat.ALIPAY_XLSX
                || format == ImportFormat.GENERIC_CSV || format == ImportFormat.GENERIC_XLSX;
    }

    private String importPreviewMessage(ImportPreview preview, boolean mergeRequested) {
        int template;
        if (!isOfficialBill(preview.format)) {
            template = R.string.import_json_note;
        } else if (mergeRequested) {
            template = R.string.import_merge_note_on;
        } else {
            template = R.string.import_merge_note_off;
        }
        return getString(template, preview.summaryText());
    }

    private void showImportPreview(final ImportPreview preview, final ParseResult parsed,
                                   final boolean mergeRequested) {
        View content = getLayoutInflater().inflate(R.layout.dialog_import_preview, null);
        TextView previewText = content.findViewById(R.id.import_preview_text);
        SwitchCompat mergeSwitch = content.findViewById(R.id.switch_import_merge);
        final boolean official = isOfficialBill(preview.format);
        previewText.setText(importPreviewMessage(preview, mergeRequested));
        mergeSwitch.setVisibility(official ? View.VISIBLE : View.GONE);
        mergeSwitch.setChecked(mergeRequested);
        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle(R.string.import_preview_title)
                .setView(content);
        if (preview.canImport()) {
            builder.setPositiveButton(R.string.import_preview_confirm,
                    (dialog, which) -> commitImport(preview));
        }
        builder.setNegativeButton(R.string.import_cancel, null);
        final AlertDialog dialog = builder.create();
        if (official) {
            mergeSwitch.setOnCheckedChangeListener((buttonView, checked) -> {
                // 只有用户切换才重算；初始 setChecked 发生在设置监听器之前。
                if (dialog.isShowing()) dialog.dismiss();
                recomputeImportPreview(parsed, current -> {
                    showImportPreview(current, parsed, checked);
                }, checked);
            });
        }
        dialog.show();
    }

    private interface PreviewCallback {
        void onPreview(ImportPreview preview);
    }

    private void recomputeImportPreview(ParseResult parsed, PreviewCallback callback,
                                        boolean mergeRequested) {
        if (store == null) return;
        setDataBusy(true);
        Toast.makeText(this, R.string.import_merge_recomputing, Toast.LENGTH_SHORT).show();
        final LedgerStore current = store;
        LedgerApp.get(this).executors().io().execute(() -> {
            try {
                ImportPreview refreshed = ImportService.preview(parsed, current, mergeRequested);
                runOnUiThread(() -> {
                    setDataBusy(false);
                    callback.onPreview(refreshed);
                });
            } catch (Exception ex) {
                runOnUiThread(() -> {
                    setDataBusy(false);
                    Toast.makeText(this, getString(R.string.import_failed, message(ex)),
                            Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private void commitImport(ImportPreview preview) {
        if (store == null) return;
        setDataBusy(true);
        Toast.makeText(this, R.string.import_committing, Toast.LENGTH_SHORT).show();
        final LedgerStore current = store;
        LedgerApp.get(this).executors().io().execute(() -> {
            try {
                ImportService.commit(current, preview);
                runOnUiThread(() -> {
                    setDataBusy(false);
                    Toast.makeText(this, getString(R.string.import_success,
                                    preview.rows.size(), preview.merges.size()),
                            Toast.LENGTH_LONG).show();
                    loadData();
                });
            } catch (Exception ex) {
                runOnUiThread(() -> {
                    setDataBusy(false);
                    Toast.makeText(this, getString(R.string.import_failed, message(ex)),
                            Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private void writeText(Uri uri, String text) throws Exception {
        try (OutputStream stream = getContentResolver().openOutputStream(uri, "wt")) {
            if (stream == null) throw new IllegalStateException("无法打开导出文件");
            OutputStreamWriter writer = new OutputStreamWriter(stream, StandardCharsets.UTF_8);
            writer.write(text);
            writer.flush();
        }
    }

    private void setDataBusy(boolean busy) {
        dataBusy = busy;
        findViewById(R.id.btn_export_json).setEnabled(!busy);
        findViewById(R.id.btn_export_csv).setEnabled(!busy);
        findViewById(R.id.btn_import).setEnabled(!busy);
    }

    private String message(Exception ex) {
        String text = ex.getMessage();
        return text == null || text.isEmpty() ? ex.getClass().getSimpleName() : text;
    }

    private void chooseSelfCheckTarget() {
        final String[] labels = {getString(R.string.main_service_check_wechat),
                getString(R.string.main_service_check_alipay)};
        new AlertDialog.Builder(this)
                .setTitle(R.string.main_service_check)
                .setItems(labels, (dialog, which) -> startSelfCheck(which == 0
                        ? TargetApps.WECHAT : TargetApps.ALIPAY))
                .show();
    }

    private void startSelfCheck(String packageName) {
        Intent launch = getPackageManager().getLaunchIntentForPackage(packageName);
        if (launch == null) {
            Toast.makeText(this, R.string.toast_no_target_app, Toast.LENGTH_SHORT).show();
            return;
        }
        long start = System.currentTimeMillis();
        CaptureState state = LedgerApp.get(this).captureState();
        state.startSelfTest(start);
        statusSelfCheck.setText(R.string.main_service_check_running);
        startActivity(launch);
        handler.postDelayed(() -> {
            CaptureStatus.SelfCheckResult result = CaptureStatus.classifySelfCheck(
                    accessibilityEnabled(), state.connectedAt(), state.disconnectedAt(),
                    start, state.selfTestEventAt());
            if (result == CaptureStatus.SelfCheckResult.EVENT_RECEIVED) {
                statusSelfCheck.setText(R.string.main_service_check_ok);
                return;
            }
            int reason;
            if (result == CaptureStatus.SelfCheckResult.SYSTEM_OFF) {
                reason = R.string.main_service_check_system_off;
            } else if (result == CaptureStatus.SelfCheckResult.NOT_CONNECTED) {
                reason = R.string.main_service_check_not_connected;
            } else {
                reason = R.string.main_service_check_connected_no_event;
            }
            String message = getString(R.string.main_service_check_failed,
                    getString(reason));
            statusSelfCheck.setText(message);
            Toast.makeText(this, message, Toast.LENGTH_LONG).show();
        }, SELF_CHECK_DELAY_MS);
    }

    private void updateStatus() {
        boolean accessibility = accessibilityEnabled();
        boolean notification = NotificationManagerCompat.getEnabledListenerPackages(this)
                .contains(getPackageName());
        boolean screenshot = screenshotCapable();
        statusAccessibility.setText(accessibility ? R.string.main_accessibility_on
                : R.string.main_accessibility_off);
        statusAccessibilityTip.setVisibility(accessibility ? View.GONE : View.VISIBLE);
        statusAccessibility.setTextColor(getColor(accessibility ? R.color.green : R.color.red));
        statusNotification.setText(notification ? R.string.main_notification_on
                : R.string.main_notification_off);
        statusNotification.setTextColor(getColor(notification ? R.color.green : R.color.amber));
        statusScreenshot.setText(screenshot ? R.string.main_screenshot_on
                : R.string.main_screenshot_off);
        statusScreenshot.setTextColor(getColor(screenshot ? R.color.green : R.color.amber));

        String wechat = TargetApps.version(this, TargetApps.WECHAT).versionName;
        String alipay = TargetApps.version(this, TargetApps.ALIPAY).versionName;
        statusTargets.setText(getString(R.string.main_target_versions,
                wechat == null ? getString(R.string.main_target_missing) : wechat,
                alipay == null ? getString(R.string.main_target_missing) : alipay));
        statusRule.setText(getString(R.string.main_rule_version, RuleConfig.RULE_VERSION));

        if (store != null) {
            statusDb.setText(R.string.main_db_ready);
            statusDb.setTextColor(getColor(R.color.green));
            dbErrorCard.setVisibility(android.view.View.GONE);
        } else if (LedgerApp.get(this).storeError() != null) {
            showDbError(LedgerApp.get(this).storeError());
        } else {
            statusDb.setText(R.string.main_db_locked);
            statusDb.setTextColor(getColor(R.color.muted));
        }
    }

    private void showDbError(String message) {
        statusDb.setText(R.string.main_db_error);
        statusDb.setTextColor(getColor(R.color.red));
        dbErrorCard.setVisibility(android.view.View.VISIBLE);
        dbErrorText.setText(getString(R.string.db_error_body, message));
    }

    private void loadData() {
        if (store == null) return;
        LedgerApp.get(this).executors().io().execute(() -> {
            final int pending = store.countPending();
            final List<Transaction> recent = store.listTransactions(30);
            final List<Account> accounts = store.listAccounts(true);
            final List<BalanceAdjustment> adjustments = store.listAdjustments(null);
            final List<Transaction> allTransactions = store.listAllTransactions();
            final BalanceSnapshot snapshot = balanceCalculator.compute(
                    accounts, allTransactions, adjustments);
            final long totalExpense = MonthlyExpenseCalculator.sumAll(allTransactions);
            final long monthlyExpense = MonthlyExpenseCalculator.sumInMonth(
                    allTransactions, System.currentTimeMillis());
            final long monthlyIncome = MonthlyIncomeCalculator.sumInMonth(
                    allTransactions, System.currentTimeMillis());
            final String month = YearMonth.now().toString();
            final MonthlyBudget budget = store.findEffectiveBudget(month);
            final BudgetSummary budgetSummary = BudgetSummary.compute(
                    budget, allTransactions, System.currentTimeMillis());
            final int budgetPercent = budgetSummary.configured && budgetSummary.budgetCents > 0
                    ? (int) Math.min(9999L,
                    Math.round(budgetSummary.spentCents * 100.0 / budgetSummary.budgetCents))
                    : 0;
            runOnUiThread(() -> {
                pendingCount.setText(getString(R.string.main_pending_count, pending));
                adapter.submit(recent);
                recentCount = recent.size();
                recentIsEmpty = recent.isEmpty();
                applyRecentVisibility();
                balanceTotal.setText("¥" + AmountParser.formatCents(snapshot.totalCents));
                balanceTotalExpense.setText(getString(R.string.balance_total_expense,
                        "¥" + AmountParser.formatCents(totalExpense)));
                balanceMonthlyExpense.setText("¥" + AmountParser.formatCents(monthlyExpense));
                balanceMonthlyIncome.setText((monthlyIncome > 0 ? "+" : "")
                        + "¥" + AmountParser.formatCents(monthlyIncome));
                if (!budgetSummary.configured) {
                    balanceMonthlyBudget.setText(R.string.balance_budget_unset);
                    budgetBadge.setText(R.string.home_budget_unset);
                    budgetBadge.setTextColor(getColor(R.color.amber));
                    budgetProgress.setProgress(0);
                } else if (budgetSummary.isOver()) {
                    balanceMonthlyBudget.setText(getString(R.string.balance_budget_over,
                            "¥" + AmountParser.formatCents(budgetSummary.budgetCents),
                            "¥" + AmountParser.formatCents(budgetSummary.overCents)));
                    budgetBadge.setText(R.string.home_budget_over);
                    budgetBadge.setTextColor(getColor(R.color.red));
                    budgetProgress.setProgress(1000);
                } else {
                    balanceMonthlyBudget.setText(getString(R.string.balance_budget_remaining,
                            "¥" + AmountParser.formatCents(budgetSummary.budgetCents),
                            "¥" + AmountParser.formatCents(budgetSummary.remainingCents)));
                    budgetBadge.setText(getString(R.string.home_budget_used, budgetPercent));
                    budgetBadge.setTextColor(getColor(R.color.amber));
                    budgetProgress.setProgress(Math.min(1000, budgetPercent * 10));
                }
                if (snapshot.pendingCount > 0) {
                    balancePending.setVisibility(android.view.View.VISIBLE);
                    balancePending.setText(getString(R.string.balance_pending,
                            "¥" + AmountParser.formatCents(snapshot.pendingCents)));
                } else {
                    balancePending.setVisibility(android.view.View.GONE);
                }
                if (snapshot.unassignedCents != 0) {
                    balanceUnassigned.setVisibility(android.view.View.VISIBLE);
                    balanceUnassigned.setText(getString(R.string.balance_unassigned,
                            "¥" + AmountParser.formatCents(snapshot.unassignedCents)));
                } else {
                    balanceUnassigned.setVisibility(android.view.View.GONE);
                }
            });
        });
    }

    private void showBudgetDialog() {
        if (store == null) return;
        final String month = YearMonth.now().toString();
        final LedgerStore current = store;
        LedgerApp.get(this).executors().io().execute(() -> {
            MonthlyBudget existing;
            try {
                existing = current.findEffectiveBudget(month);
            } catch (RuntimeException ex) {
                existing = null;
            }
            final long preset = existing == null ? 0L : existing.amountCents;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                EditText input = new EditText(this);
                input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER
                        | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
                input.setHint(R.string.budget_dialog_hint);
                if (preset > 0) input.setText(AmountParser.formatCents(preset));
                input.setSelection(input.getText().length());
                int padding = Math.round(20 * getResources().getDisplayMetrics().density);
                input.setPadding(padding, padding, padding, 0);
                new AlertDialog.Builder(this)
                        .setTitle(getString(R.string.budget_dialog_title, month))
                        .setMessage(R.string.budget_dialog_note)
                        .setView(input)
                        .setPositiveButton(android.R.string.ok,
                                (dialog, which) -> saveBudget(month, input.getText().toString()))
                        .setNegativeButton(android.R.string.cancel, null)
                        .show();
            });
        });
    }

    private void saveBudget(String month, String input) {
        if (store == null) return;
        Long parsed = AmountParser.parseCents(input);
        if (parsed == null || parsed <= 0) {
            Toast.makeText(this, R.string.budget_invalid, Toast.LENGTH_SHORT).show();
            return;
        }
        final long amount = parsed;
        final LedgerStore current = store;
        LedgerApp.get(this).executors().io().execute(() -> {
            try {
                current.saveMonthlyBudget(month, amount);
                runOnUiThread(() -> {
                    Toast.makeText(this, R.string.budget_saved, Toast.LENGTH_SHORT).show();
                    loadData();
                });
            } catch (Exception ex) {
                runOnUiThread(() -> Toast.makeText(this,
                        getString(R.string.budget_save_failed, message(ex)),
                        Toast.LENGTH_LONG).show());
            }
        });
    }

    private void applyRecentVisibility() {
        recentList.setVisibility(recentCollapsed ? View.GONE : View.VISIBLE);
        recentListCard.setVisibility(recentCollapsed ? View.GONE : View.VISIBLE);
        recentEmpty.setVisibility(!recentCollapsed && recentIsEmpty
                ? View.VISIBLE : View.GONE);
        recentCollapsedHint.setVisibility(recentCollapsed ? View.VISIBLE : View.GONE);
        if (recentCount == 0) {
            recentCollapsedHint.setText(R.string.main_recent_collapsed_empty);
        } else {
            recentCollapsedHint.setText(getString(R.string.main_recent_collapsed, recentCount));
        }
        recentToggleIcon.setRotation(recentCollapsed ? -90f : 0f);
        recentToggle.setContentDescription(getString(recentCollapsed
                ? R.string.main_recent_expand : R.string.main_recent_collapse));
    }

    private boolean accessibilityEnabled() {
        AccessibilityManager manager = (AccessibilityManager) getSystemService(ACCESSIBILITY_SERVICE);
        if (manager == null || !manager.isEnabled()) return false;
        for (AccessibilityServiceInfo info : manager.getEnabledAccessibilityServiceList(
                AccessibilityServiceInfo.FEEDBACK_ALL_MASK)) {
            if (info.getId() != null && info.getId().endsWith("AccessibilityCaptureService")) {
                return true;
            }
        }
        return false;
    }

    private boolean screenshotCapable() {
        AccessibilityManager manager = (AccessibilityManager) getSystemService(ACCESSIBILITY_SERVICE);
        if (manager == null) return false;
        for (AccessibilityServiceInfo info : manager.getEnabledAccessibilityServiceList(
                AccessibilityServiceInfo.FEEDBACK_ALL_MASK)) {
            if (info.getId() != null && info.getId().endsWith("AccessibilityCaptureService")
                    && (info.getCapabilities()
                    & AccessibilityServiceInfo.CAPABILITY_CAN_TAKE_SCREENSHOT) != 0) {
                return true;
            }
        }
        return false;
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateGreeting();
        CatMotion.start(heroCoinSpin);
        themeLabel.setText(ThemeManager.isNight(this) ? R.string.theme_night
                : R.string.theme_day);
        requestNotificationPermissionIfNeeded();
        updateStatus();
        loadData();
    }

    @Override
    protected void onPause() {
        CatMotion.stop(heroCoinSpin);
        super.onPause();
    }

    private void updateGreeting() {
        LocalDateTime now = LocalDateTime.now();
        heroDate.setText(now.format(
                DateTimeFormatter.ofPattern("M月d日 · EEEE", Locale.CHINA)));
        int hour = now.getHour();
        heroGreeting.setText(hour >= 5 && hour < 11 ? R.string.home_greeting_morning
                : hour >= 11 && hour < 17 ? R.string.home_greeting_afternoon
                : R.string.home_greeting_evening);
    }
}

package io.github.localledger.ui;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.SwitchCompat;

import io.github.localledger.BuildConfig;
import io.github.localledger.LedgerApp;
import io.github.localledger.R;
import io.github.localledger.capture.CaptureState;
import io.github.localledger.capture.CaptureStatus;
import io.github.localledger.config.CalibrationProfile;
import io.github.localledger.data.LedgerStore;
import io.github.localledger.scheduled.ReportPrefs;
import io.github.localledger.scheduled.ReportScheduler;
import io.github.localledger.util.TimeUtils;

public final class SettingsActivity extends AppCompatActivity {
    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);
        LedgerApp app = LedgerApp.get(this);
        CatAssets.load(findViewById(R.id.settings_cat), CatArt.COIN);
        SwitchCompat nightMode = findViewById(R.id.switch_night_mode);
        nightMode.setChecked(ThemeManager.isNight(this));
        nightMode.setOnCheckedChangeListener((button, checked) ->
                ThemeManager.setNight(this, checked));
        SwitchCompat coinAnimation = findViewById(R.id.switch_coin_animation);
        coinAnimation.setChecked(ThemeManager.isCoinAnimationEnabled(this));
        coinAnimation.setOnCheckedChangeListener((button, checked) ->
                ThemeManager.setCoinAnimationEnabled(this, checked));
        SwitchCompat socialIncome = findViewById(R.id.switch_social_income);
        socialIncome.setChecked(app.captureState().socialTransferIncomeEnabled());
        socialIncome.setOnCheckedChangeListener((button, checked) ->
                app.captureState().setSocialTransferIncomeEnabled(checked));
        SwitchCompat scheduledReports = findViewById(R.id.switch_scheduled_reports);
        scheduledReports.setChecked(new ReportPrefs(this).enabled());
        scheduledReports.setOnCheckedChangeListener((button, checked) ->
                ReportScheduler.setEnabled(this, checked));
        ((TextView) findViewById(R.id.settings_calibration_body))
                .setText(CalibrationProfile.summaryForSettings());
        ((TextView) findViewById(R.id.settings_about_body))
                .setText(getString(R.string.settings_about_body, BuildConfig.VERSION_NAME));
        findViewById(R.id.btn_accessibility).setOnClickListener(v ->
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        findViewById(R.id.btn_notification).setOnClickListener(v ->
                startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));
        findViewById(R.id.btn_app_settings).setOnClickListener(v -> {
            Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + getPackageName()));
            startActivity(intent);
        });
        findViewById(R.id.btn_close).setOnClickListener(v -> finish());
        findViewById(R.id.btn_source_accounts).setOnClickListener(v ->
                startActivity(new Intent(this, SourceAccountsActivity.class)));
        findViewById(R.id.btn_capture_diagnostics).setOnClickListener(v ->
                startActivity(new Intent(this, CaptureDiagnosticsActivity.class)));
        renderState();
    }

    @Override
    protected void onResume() {
        super.onResume();
        renderState();
    }

    private void renderState() {
        LedgerApp app = LedgerApp.get(this);
        LedgerStore store = app.storeOrNull();
        String db;
        if (store != null) db = getString(R.string.settings_db_ready);
        else if (app.storeError() != null) db = getString(R.string.settings_db_error, app.storeError());
        else db = getString(R.string.settings_db_locked);
        ((TextView) findViewById(R.id.settings_db_body)).setText(db);

        CaptureState captureState = app.captureState();
        long lastEvent = captureState.lastEventAt();
        long lastNotification = captureState.lastNotificationAt();
        String never = getString(R.string.time_never);
        String eventText = lastEvent == 0 ? never
                : TimeUtils.display(lastEvent) + "（"
                + TimeUtils.relative(lastEvent, System.currentTimeMillis()) + "）";
        String notificationText = lastNotification == 0 ? never
                : TimeUtils.display(lastNotification) + "（"
                + TimeUtils.relative(lastNotification, System.currentTimeMillis()) + "）";
        String body = getString(R.string.settings_service_state_body,
                CaptureStatus.accessibilityEnabled(this)
                        ? getString(R.string.diag_yes) : getString(R.string.diag_no),
                CaptureStatus.notificationListenerEnabled(this)
                        ? getString(R.string.diag_yes) : getString(R.string.diag_no),
                eventText,
                notificationText);
        ((TextView) findViewById(R.id.settings_service_body)).setText(body);
    }
}

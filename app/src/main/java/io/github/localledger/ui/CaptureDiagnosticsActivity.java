package io.github.localledger.ui;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.SwitchCompat;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

import io.github.localledger.LedgerApp;
import io.github.localledger.R;
import io.github.localledger.capture.CaptureState;
import io.github.localledger.capture.CaptureStatus;
import io.github.localledger.capture.CaptureTrace;
import io.github.localledger.report.CaptureDiagnosticsReport;

/**
 * 用户主动触发的 120 秒真实支付排查。只在内存中观察阶段和布尔结果，
 * 不改变正常采集/入库流程。
 */
public final class CaptureDiagnosticsActivity extends AppCompatActivity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            render();
            handler.postDelayed(this, 1000L);
        }
    };

    private CaptureTrace trace;
    private TextView stateView;
    private TextView permissionView;
    private TextView countsView;
    private TextView entriesView;
    private Button startButton;
    private Button stopButton;
    private ActivityResultLauncher<String> exportLauncher;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        trace = LedgerApp.get(this).captureTrace();
        exportLauncher = registerForActivityResult(
                new ActivityResultContracts.CreateDocument("application/json"),
                uri -> {
                    if (uri != null) exportTo(uri);
                });
        setContentView(R.layout.activity_capture_diagnostics);
        stateView = findViewById(R.id.diag_state);
        permissionView = findViewById(R.id.diag_permission_state);
        countsView = findViewById(R.id.diag_counts);
        entriesView = findViewById(R.id.diag_entries);
        startButton = findViewById(R.id.btn_trace_start);
        stopButton = findViewById(R.id.btn_trace_stop);
        SwitchCompat includeSummary = findViewById(R.id.switch_diag_summary);
        includeSummary.setChecked(trace.includeSanitizedSummary());
        includeSummary.setOnCheckedChangeListener((button, checked) ->
                trace.setIncludeSanitizedSummary(checked));
        SwitchCompat verbose = findViewById(R.id.switch_diag_verbose);
        verbose.setChecked(trace.verboseCaptureEnabled());
        verbose.setOnCheckedChangeListener((button, checked) ->
                trace.setVerboseCaptureEnabled(checked));
        startButton.setOnClickListener(v -> startTrace());
        stopButton.setOnClickListener(v -> {
            trace.stopPaymentTrace();
            render();
            Toast.makeText(this, R.string.diag_stopped, Toast.LENGTH_SHORT).show();
        });
        findViewById(R.id.btn_trace_copy).setOnClickListener(v -> copyTrace());
        findViewById(R.id.btn_trace_export).setOnClickListener(v -> {
            String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US)
                    .format(new Date());
            exportLauncher.launch("moneycat-capture-" + stamp + ".json");
        });
        findViewById(R.id.btn_trace_reset).setOnClickListener(v -> {
            trace.resetEntries();
            render();
            Toast.makeText(this, R.string.diag_reset_done, Toast.LENGTH_SHORT).show();
        });
    }

    private void startTrace() {
        trace.beginPaymentTrace(System.currentTimeMillis());
        render();
        Toast.makeText(this, R.string.diag_started, Toast.LENGTH_LONG).show();
    }

    private void copyTrace() {
        ClipboardManager clipboard = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (clipboard == null) return;
        clipboard.setPrimaryClip(ClipData.newPlainText("moneycat capture trace",
                trace.summaryText()));
        Toast.makeText(this, R.string.diag_copied, Toast.LENGTH_SHORT).show();
    }

    private void exportTo(Uri uri) {
        Toast.makeText(this, R.string.diag_exporting, Toast.LENGTH_SHORT).show();
        LedgerApp.get(this).executors().io().execute(() -> {
            try {
                String json = CaptureDiagnosticsReport.build(this, trace).toString(2);
                try (OutputStream stream = getContentResolver().openOutputStream(uri, "wt")) {
                    if (stream == null) throw new IllegalStateException("无法打开导出文件");
                    OutputStreamWriter writer =
                            new OutputStreamWriter(stream, StandardCharsets.UTF_8);
                    writer.write(json);
                    writer.flush();
                }
                runOnUiThread(() -> Toast.makeText(this, R.string.diag_exported,
                        Toast.LENGTH_SHORT).show());
            } catch (Exception ex) {
                String message = ex.getMessage();
                if (message == null || message.isEmpty()) message = ex.getClass().getSimpleName();
                final String reason = message;
                runOnUiThread(() -> Toast.makeText(this,
                        getString(R.string.diag_export_failed, reason), Toast.LENGTH_LONG).show());
            }
        });
    }

    private void render() {
        long now = System.currentTimeMillis();
        long remaining = trace.remainingMs(now);
        boolean armed = remaining > 0;
        stateView.setText(armed
                ? getString(R.string.diag_state_running, (int) Math.ceil(remaining / 1000.0))
                : (trace.verboseCaptureEnabled() ? getString(R.string.diag_state_verbose)
                : getString(R.string.diag_state_idle)));
        startButton.setEnabled(!armed);
        stopButton.setEnabled(armed);

        boolean accessibility = CaptureStatus.accessibilityEnabled(this);
        boolean screenshot = CaptureStatus.screenshotCapable(this);
        boolean listenerEnabled = CaptureStatus.notificationListenerEnabled(this);
        CaptureState state = LedgerApp.get(this).captureState();
        boolean listenerConnected = state.notificationConnectedAt() > 0
                && (state.notificationDisconnectedAt() == 0
                || state.notificationConnectedAt() > state.notificationDisconnectedAt());
        permissionView.setText(getString(R.string.diag_permission_state,
                getString(accessibility ? R.string.diag_yes : R.string.diag_no),
                getString(screenshot ? R.string.diag_yes : R.string.diag_no),
                getString(listenerEnabled ? R.string.diag_yes : R.string.diag_no),
                getString(listenerConnected ? R.string.diag_yes : R.string.diag_no)));

        JSONArray entries = trace.snapshotEntries();
        countsView.setText(countsText(CaptureTrace.totals(entries)));
        entriesView.setText(entriesText(entries));
    }

    private String countsText(JSONObject counts) {
        List<String> keys = new ArrayList<>();
        Iterator<String> iterator = counts.keys();
        while (iterator.hasNext()) keys.add(iterator.next());
        if (keys.isEmpty()) return getString(R.string.diag_no_entries);
        Collections.sort(keys);
        StringBuilder builder = new StringBuilder();
        for (String key : keys) {
            if (builder.length() > 0) builder.append("\n");
            builder.append(key).append("：").append(counts.optInt(key));
        }
        return builder.toString();
    }

    private String entriesText(JSONArray entries) {
        int total = entries.length();
        if (total == 0) return getString(R.string.diag_no_entries);
        int from = Math.max(0, total - 30);
        StringBuilder builder = new StringBuilder();
        if (from > 0) {
            builder.append("仅显示最后 ").append(total - from)
                    .append(" 条，共 ").append(total).append(" 条；完整内容请导出。\n\n");
        }
        for (int i = from; i < total; i++) {
            JSONObject entry = entries.optJSONObject(i);
            if (entry == null) continue;
            String time = entry.optString("time", "");
            if (time.length() >= 19) time = time.substring(11, 19);
            builder.append(time).append(' ')
                    .append(entry.optString("stage", "?"));
            String pkg = entry.optString("pkg", "");
            if (!pkg.isEmpty()) builder.append(" [").append(pkg).append(']');
            String reason = entry.optString("reason", "");
            if (!reason.isEmpty()) builder.append(' ').append(reason);
            String cls = entry.optString("cls", "");
            if (!cls.isEmpty()) builder.append(' ').append(cls);
            int repeat = entry.optInt("repeat", 1);
            if (repeat > 1) builder.append(" ×").append(repeat);
            JSONObject extra = new JSONObject();
            Iterator<String> keys = entry.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                if (key.equals("t") || key.equals("time") || key.equals("stage")
                        || key.equals("pkg") || key.equals("cls")
                        || key.equals("reason") || key.equals("repeat")
                        || key.equals("last_t")) continue;
                try {
                    extra.put(key, entry.opt(key));
                } catch (Exception ignored) {
                    // 诊断显示失败不能影响真实支付。
                }
            }
            if (extra.length() > 0) builder.append(' ').append(extra);
            builder.append('\n');
        }
        return builder.toString();
    }

    @Override
    protected void onResume() {
        super.onResume();
        handler.removeCallbacks(ticker);
        handler.post(ticker);
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(ticker);
        super.onPause();
    }
}

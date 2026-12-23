package io.github.localledger.report;

import android.content.Context;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import io.github.localledger.BuildConfig;
import io.github.localledger.LedgerApp;
import io.github.localledger.capture.CaptureState;
import io.github.localledger.capture.CaptureStatus;
import io.github.localledger.capture.CaptureTrace;
import io.github.localledger.config.RuleConfig;
import io.github.localledger.util.TargetApps;
import io.github.localledger.util.TimeUtils;

/**
 * 采集诊断导出。默认不包含页面正文、通知正文、金额、商户、订单号或截图。
 * 只有用户在诊断页主动开启且处于排查窗口内时，trace 才可能附带脱敏短摘要。
 */
public final class CaptureDiagnosticsReport {
    private CaptureDiagnosticsReport() {
    }

    public static JSONObject build(Context context, CaptureTrace trace) {
        Context appContext = context.getApplicationContext();
        LedgerApp app = LedgerApp.get(appContext);
        CaptureState state = app.captureState();
        JSONObject root = new JSONObject();
        long now = System.currentTimeMillis();
        try {
            root.put("schema_version", 1);
            root.put("kind", "capture_diagnostics");
            root.put("exported_at", TimeUtils.iso(now));
            JSONObject privacy = new JSONObject();
            privacy.put("local_only", true);
            privacy.put("network_permission", false);
            privacy.put("raw_page_text", false);
            privacy.put("raw_notification_text", false);
            privacy.put("amount_or_merchant", false);
            privacy.put("screenshots", false);
            privacy.put("optional_sanitized_page_summary",
                    trace.includeSanitizedSummary());
            root.put("privacy", privacy);

            JSONObject application = new JSONObject();
            application.put("package_name", BuildConfig.APPLICATION_ID);
            application.put("version_name", BuildConfig.VERSION_NAME);
            application.put("version_code", BuildConfig.VERSION_CODE);
            application.put("rule_version", RuleConfig.RULE_VERSION);
            root.put("app", application);

            JSONObject device = new JSONObject();
            device.put("manufacturer", Build.MANUFACTURER);
            device.put("brand", Build.BRAND);
            device.put("model", Build.MODEL);
            device.put("android_release", Build.VERSION.RELEASE);
            device.put("sdk_int", Build.VERSION.SDK_INT);
            device.put("build_display", Build.DISPLAY);
            root.put("device", device);

            JSONObject targets = new JSONObject();
            TargetApps.AppVersion wx = TargetApps.version(appContext, TargetApps.WECHAT);
            TargetApps.AppVersion ali = TargetApps.version(appContext, TargetApps.ALIPAY);
            targets.put("wechat", target(targets.optJSONObject("wechat"), wx));
            targets.put("alipay", target(targets.optJSONObject("alipay"), ali));
            root.put("target_apps", targets);

            JSONObject permissions = new JSONObject();
            permissions.put("accessibility_service_enabled",
                    CaptureStatus.accessibilityEnabled(appContext));
            permissions.put("screenshot_capable", CaptureStatus.screenshotCapable(appContext));
            permissions.put("notification_listener_enabled",
                    CaptureStatus.notificationListenerEnabled(appContext));
            root.put("permissions", permissions);

            JSONObject capture = new JSONObject();
            capture.put("service_connected_at", TimeUtils.isoOrEmpty(state.connectedAt()));
            capture.put("service_connected_at_epoch", state.connectedAt());
            capture.put("service_disconnected_at", TimeUtils.isoOrEmpty(state.disconnectedAt()));
            capture.put("service_disconnected_at_epoch", state.disconnectedAt());
            capture.put("last_accessibility_event_at", TimeUtils.isoOrEmpty(state.lastEventAt()));
            capture.put("last_accessibility_event_at_epoch", state.lastEventAt());
            capture.put("last_service_gap_ms", state.lastGapMs());
            capture.put("notification_listener_connected_at",
                    TimeUtils.isoOrEmpty(state.notificationConnectedAt()));
            capture.put("notification_listener_connected_at_epoch", state.notificationConnectedAt());
            capture.put("notification_listener_disconnected_at",
                    TimeUtils.isoOrEmpty(state.notificationDisconnectedAt()));
            capture.put("notification_listener_disconnected_at_epoch", state.notificationDisconnectedAt());
            capture.put("last_target_notification_at", TimeUtils.isoOrEmpty(state.lastNotificationAt()));
            capture.put("last_target_notification_at_epoch", state.lastNotificationAt());
            capture.put("store_ready", app.storeOrNull() != null);
            String storeError = app.storeError();
            capture.put("store_error", storeError == null ? "" : storeError);
            root.put("capture_state", capture);

            root.put("armed", trace.isArmed());
            root.put("verbose_capture_enabled", trace.verboseCaptureEnabled());
            root.put("armed_until", TimeUtils.isoOrEmpty(trace.armedUntil()));
            root.put("armed_remaining_ms", trace.remainingMs(now));
            root.put("trace_capacity", CaptureTrace.CAPACITY);
            JSONArray entries = trace.snapshotEntries();
            root.put("trace_count", entries.length());
            root.put("totals", CaptureTrace.totals(entries));
            root.put("entries", entries);
        } catch (JSONException ignored) {
            // 所有字段都是受控字符串/数字，理论上不会失败。
        }
        return root;
    }

    private static JSONObject target(JSONObject existing, TargetApps.AppVersion version)
            throws JSONException {
        JSONObject item = existing == null ? new JSONObject() : existing;
        item.put("installed", version.installed);
        item.put("version_name", version.versionName);
        item.put("version_code", version.versionCode);
        return item;
    }
}

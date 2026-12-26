package io.github.localledger.capture;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Map;
import java.util.Properties;

import io.github.localledger.config.AppConfig;

/** 无障碍服务存活/自检状态。只记录时间戳，不记录页面内容。 */
public final class CaptureState {
    private static final String KEY_CONNECTED_AT = "svc_connected_at";
    private static final String KEY_DISCONNECTED_AT = "svc_disconnected_at";
    private static final String KEY_LAST_EVENT_AT = "svc_last_event_at";
    private static final String KEY_GAP_MS = "svc_gap_ms";
    private static final String KEY_FIRST_AFTER_GAP = "svc_first_after_gap";
    private static final String KEY_SELFTEST_START = "selftest_start";
    private static final String KEY_SELFTEST_EVENT = "selftest_event";
    private static final String KEY_SOCIAL_INCOME = "social_transfer_income_enabled";
    private static final String KEY_NOTIFICATION_CONNECTED_AT = "notif_connected_at";
    private static final String KEY_NOTIFICATION_DISCONNECTED_AT = "notif_disconnected_at";
    private static final String KEY_LAST_NOTIFICATION_AT = "notif_last_post_at";
    private static final String[] LEGACY_KEYS = {
            KEY_CONNECTED_AT, KEY_DISCONNECTED_AT, KEY_LAST_EVENT_AT, KEY_GAP_MS,
            KEY_FIRST_AFTER_GAP, KEY_SELFTEST_START, KEY_SELFTEST_EVENT, KEY_SOCIAL_INCOME,
            KEY_NOTIFICATION_CONNECTED_AT, KEY_NOTIFICATION_DISCONNECTED_AT,
            KEY_LAST_NOTIFICATION_AT
    };

    private final ProcessStateFile store;
    private volatile long lastEventWriteAt;

    public CaptureState(Context context) {
        store = new ProcessStateFile(context, "capture_state");
        migrateLegacy(context);
    }

    /** 首次上线独立进程时保留原 SharedPreferences 里的时间戳与设置。 */
    private void migrateLegacy(Context context) {
        SharedPreferences prefs = context.getApplicationContext()
                .getSharedPreferences(AppConfig.PREFS, Context.MODE_PRIVATE);
        Map<String, ?> all = prefs.getAll();
        Properties seed = new Properties();
        for (String key : LEGACY_KEYS) {
            if (all.containsKey(key)) seed.setProperty(key, String.valueOf(all.get(key)));
        }
        if (!seed.isEmpty()) store.initialize(seed);
    }

    public synchronized void onConnected(long now) {
        store.update(properties -> {
            long previousDisconnect = parseLong(properties.getProperty(KEY_DISCONNECTED_AT), 0L);
            long gap = previousDisconnect > 0 ? Math.max(0, now - previousDisconnect) : 0L;
            properties.setProperty(KEY_CONNECTED_AT, Long.toString(now));
            properties.setProperty(KEY_GAP_MS, Long.toString(gap));
            properties.setProperty(KEY_FIRST_AFTER_GAP, Boolean.toString(gap > 0));
        });
    }

    public synchronized void onDisconnected(long now) {
        store.update(properties -> properties.setProperty(KEY_DISCONNECTED_AT, Long.toString(now)));
    }

    public synchronized void onEvent(long now) {
        // 页面切换时事件很密，诊断时间戳最多每 200 毫秒落盘一次，避免拖慢采集。
        long previous = lastEventWriteAt;
        if (now >= previous && now - previous < 200L) return;
        lastEventWriteAt = now;
        store.update(properties -> properties.setProperty(KEY_LAST_EVENT_AT, Long.toString(now)));
    }

    public synchronized void onNotificationConnected(long now) {
        store.update(properties ->
                properties.setProperty(KEY_NOTIFICATION_CONNECTED_AT, Long.toString(now)));
    }

    public synchronized void onNotificationDisconnected(long now) {
        store.update(properties ->
                properties.setProperty(KEY_NOTIFICATION_DISCONNECTED_AT, Long.toString(now)));
    }

    /** 目标 App 的最近一次通知回调，即使通知正文为空也会更新。 */
    public synchronized void onNotificationPosted(long now) {
        store.update(properties -> properties.setProperty(KEY_LAST_NOTIFICATION_AT, Long.toString(now)));
    }

    public synchronized void startSelfTest(long now) {
        store.update(properties -> {
            properties.setProperty(KEY_SELFTEST_START, Long.toString(now));
            properties.setProperty(KEY_SELFTEST_EVENT, "0");
        });
    }

    public synchronized boolean markSelfTestEvent(long now) {
        boolean[] marked = {false};
        store.update(properties -> {
            long start = parseLong(properties.getProperty(KEY_SELFTEST_START), 0L);
            if (start <= 0) return;
            if (parseLong(properties.getProperty(KEY_SELFTEST_EVENT), 0L) > 0) return;
            properties.setProperty(KEY_SELFTEST_EVENT, Long.toString(now));
            properties.setProperty(KEY_SELFTEST_START, "0");
            marked[0] = true;
        });
        return marked[0];
    }

    public boolean socialTransferIncomeEnabled() {
        return store.getBoolean(KEY_SOCIAL_INCOME, true);
    }

    public void setSocialTransferIncomeEnabled(boolean enabled) {
        store.update(properties -> properties.setProperty(KEY_SOCIAL_INCOME, Boolean.toString(enabled)));
    }

    public long lastEventAt() {
        return store.getLong(KEY_LAST_EVENT_AT, 0L);
    }

    public long connectedAt() {
        return store.getLong(KEY_CONNECTED_AT, 0L);
    }

    public long notificationConnectedAt() {
        return store.getLong(KEY_NOTIFICATION_CONNECTED_AT, 0L);
    }

    public long notificationDisconnectedAt() {
        return store.getLong(KEY_NOTIFICATION_DISCONNECTED_AT, 0L);
    }

    public long lastNotificationAt() {
        return store.getLong(KEY_LAST_NOTIFICATION_AT, 0L);
    }

    public long disconnectedAt() {
        return store.getLong(KEY_DISCONNECTED_AT, 0L);
    }

    public long lastGapMs() {
        return store.getLong(KEY_GAP_MS, 0L);
    }

    public synchronized boolean consumeFirstAfterGap() {
        boolean[] value = {false};
        store.update(properties -> {
            value[0] = Boolean.parseBoolean(properties.getProperty(KEY_FIRST_AFTER_GAP, "false"));
            if (value[0]) properties.setProperty(KEY_FIRST_AFTER_GAP, "false");
        });
        return value[0];
    }

    public synchronized long consumeSelfTestStart() {
        long[] value = {0L};
        store.update(properties -> {
            value[0] = parseLong(properties.getProperty(KEY_SELFTEST_START), 0L);
            if (value[0] > 0) properties.setProperty(KEY_SELFTEST_START, "0");
        });
        return value[0];
    }

    public long selfTestEventAt() {
        return store.getLong(KEY_SELFTEST_EVENT, 0L);
    }

    private static long parseLong(String value, long fallback) {
        if (value == null) return fallback;
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }
}

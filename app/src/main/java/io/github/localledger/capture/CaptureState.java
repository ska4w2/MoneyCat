package io.github.localledger.capture;

import android.content.Context;
import android.content.SharedPreferences;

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

    private final SharedPreferences prefs;

    public CaptureState(Context context) {
        prefs = context.getApplicationContext()
                .getSharedPreferences(AppConfig.PREFS, Context.MODE_PRIVATE);
    }

    public synchronized void onConnected(long now) {
        long previousDisconnect = prefs.getLong(KEY_DISCONNECTED_AT, 0L);
        long gap = previousDisconnect > 0 ? Math.max(0, now - previousDisconnect) : 0L;
        prefs.edit()
                .putLong(KEY_CONNECTED_AT, now)
                .putLong(KEY_GAP_MS, gap)
                .putBoolean(KEY_FIRST_AFTER_GAP, gap > 0)
                .apply();
    }

    public synchronized void onDisconnected(long now) {
        prefs.edit().putLong(KEY_DISCONNECTED_AT, now).apply();
    }

    public synchronized void onEvent(long now) {
        prefs.edit().putLong(KEY_LAST_EVENT_AT, now).apply();
    }

    public synchronized void onNotificationConnected(long now) {
        prefs.edit().putLong(KEY_NOTIFICATION_CONNECTED_AT, now).apply();
    }

    public synchronized void onNotificationDisconnected(long now) {
        prefs.edit().putLong(KEY_NOTIFICATION_DISCONNECTED_AT, now).apply();
    }

    /** 目标 App 的最近一次通知回调，即使通知正文为空也会更新。 */
    public synchronized void onNotificationPosted(long now) {
        prefs.edit().putLong(KEY_LAST_NOTIFICATION_AT, now).apply();
    }

    public synchronized void startSelfTest(long now) {
        prefs.edit().putLong(KEY_SELFTEST_START, now).putLong(KEY_SELFTEST_EVENT, 0L).apply();
    }

    public synchronized boolean markSelfTestEvent(long now) {
        long start = prefs.getLong(KEY_SELFTEST_START, 0L);
        if (start <= 0) return false;
        if (prefs.getLong(KEY_SELFTEST_EVENT, 0L) > 0) return false;
        prefs.edit().putLong(KEY_SELFTEST_EVENT, now).putLong(KEY_SELFTEST_START, 0L).apply();
        return true;
    }

    public boolean socialTransferIncomeEnabled() {
        return prefs.getBoolean(KEY_SOCIAL_INCOME, true);
    }

    public void setSocialTransferIncomeEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_SOCIAL_INCOME, enabled).apply();
    }

    public long lastEventAt() {
        return prefs.getLong(KEY_LAST_EVENT_AT, 0L);
    }

    public long connectedAt() {
        return prefs.getLong(KEY_CONNECTED_AT, 0L);
    }

    public long notificationConnectedAt() {
        return prefs.getLong(KEY_NOTIFICATION_CONNECTED_AT, 0L);
    }

    public long notificationDisconnectedAt() {
        return prefs.getLong(KEY_NOTIFICATION_DISCONNECTED_AT, 0L);
    }

    public long lastNotificationAt() {
        return prefs.getLong(KEY_LAST_NOTIFICATION_AT, 0L);
    }

    public long disconnectedAt() {
        return prefs.getLong(KEY_DISCONNECTED_AT, 0L);
    }

    public long lastGapMs() {
        return prefs.getLong(KEY_GAP_MS, 0L);
    }

    public synchronized boolean consumeFirstAfterGap() {
        boolean value = prefs.getBoolean(KEY_FIRST_AFTER_GAP, false);
        if (value) prefs.edit().putBoolean(KEY_FIRST_AFTER_GAP, false).apply();
        return value;
    }

    public synchronized long consumeSelfTestStart() {
        long start = prefs.getLong(KEY_SELFTEST_START, 0L);
        if (start > 0) prefs.edit().putLong(KEY_SELFTEST_START, 0L).apply();
        return start;
    }

    public synchronized long selfTestEventAt() {
        return prefs.getLong(KEY_SELFTEST_EVENT, 0L);
    }
}

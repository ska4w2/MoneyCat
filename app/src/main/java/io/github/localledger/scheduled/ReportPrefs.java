package io.github.localledger.scheduled;

import android.content.Context;
import android.content.SharedPreferences;

import io.github.localledger.config.AppConfig;

/** 定时账单开关、启用时间与每种账单最后成功处理的周期 key。 */
public final class ReportPrefs {
    private static final String KEY_ENABLED = "scheduled_reports_enabled";
    private static final String KEY_ENABLED_AT = "scheduled_reports_enabled_at";
    private static final String KEY_LAST_PREFIX = "scheduled_reports_last_";
    private final SharedPreferences prefs;

    public ReportPrefs(Context context) {
        prefs = context.getApplicationContext()
                .getSharedPreferences(AppConfig.PREFS, Context.MODE_PRIVATE);
    }

    public boolean enabled() {
        return prefs.getBoolean(KEY_ENABLED, true);
    }

    public long enabledAt() {
        long value = prefs.getLong(KEY_ENABLED_AT, 0L);
        if (value == 0L) {
            value = System.currentTimeMillis();
            prefs.edit().putLong(KEY_ENABLED_AT, value).apply();
        }
        return value;
    }

    public void setEnabled(boolean enabled) {
        SharedPreferences.Editor editor = prefs.edit().putBoolean(KEY_ENABLED, enabled);
        if (enabled) editor.putLong(KEY_ENABLED_AT, System.currentTimeMillis());
        editor.apply();
    }

    public String lastKey(String type) {
        return prefs.getString(KEY_LAST_PREFIX + type, null);
    }

    public void markDelivered(String type, String key) {
        prefs.edit().putString(KEY_LAST_PREFIX + type, key).apply();
    }
}

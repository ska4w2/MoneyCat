package io.github.localledger.capture;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.Map;
import java.util.Properties;

import io.github.localledger.util.Sanitizer;
import io.github.localledger.util.TimeUtils;

/**
 * 本地采集链路诊断。只保存阶段、类名、布尔值、长度和原因码，
 * 不保存支付页正文、商户、金额、通知正文或截图。
 */
public final class CaptureTrace {
    public static final String PREFS = "capture_trace_prefs";
    public static final int CAPACITY = 160;
    public static final long PAYMENT_TRACE_WINDOW_MS = 120_000L;
    private static final long COLLAPSE_WINDOW_MS = 1_500L;
    private static final String KEY_ENTRIES = "entries";
    private static final String KEY_ARMED_UNTIL = "armed_until";
    private static final String KEY_INCLUDE_SUMMARY = "include_sanitized_summary";
    private static final String KEY_VERBOSE_CAPTURE = "verbose_capture";

    private final ProcessStateFile store;

    public CaptureTrace(Context context) {
        store = new ProcessStateFile(context, "capture_trace");
        migrateLegacy(context);
    }

    private void migrateLegacy(Context context) {
        SharedPreferences prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        Map<String, ?> all = prefs.getAll();
        Properties seed = new Properties();
        for (Map.Entry<String, ?> entry : all.entrySet()) {
            if (entry.getKey() != null && entry.getValue() != null) {
                seed.setProperty(entry.getKey(), String.valueOf(entry.getValue()));
            }
        }
        if (!seed.isEmpty()) store.initialize(seed);
    }

    public synchronized void record(String stage, String packageName, String className,
                                    String reason) {
        record(stage, packageName, className, reason, null);
    }

    public synchronized void record(String stage, String packageName, String className,
                                    String reason, JSONObject extra) {
        long now = System.currentTimeMillis();
        try {
            JSONObject entry = new JSONObject();
            entry.put("t", now);
            entry.put("time", TimeUtils.iso(now));
            entry.put("stage", stage);
            String pkg = packageAlias(packageName);
            if (!pkg.isEmpty()) entry.put("pkg", pkg);
            if (!safe(className).isEmpty()) entry.put("cls", clip(className, 180));
            if (!safe(reason).isEmpty()) entry.put("reason", clip(reason, 180));
            if (extra != null) {
                java.util.Iterator<String> keys = extra.keys();
                while (keys.hasNext()) {
                    String key = keys.next();
                    entry.put(key, extra.get(key));
                }
            }
            store.update(properties -> {
                try {
                    JSONArray entries = readEntries(properties);
                    if (entries.length() > 0) {
                        JSONObject last = entries.optJSONObject(entries.length() - 1);
                        if (last != null && now - last.optLong("t", 0L) < COLLAPSE_WINDOW_MS
                                && stage.equals(last.optString("stage"))
                                && packageAlias(packageName).equals(last.optString("pkg"))
                                && safe(className).equals(last.optString("cls"))
                                && safe(reason).equals(last.optString("reason"))) {
                            last.put("repeat", last.optInt("repeat", 1) + 1);
                            last.put("last_t", now);
                            save(properties, entries);
                            return;
                        }
                    }
                    save(properties, appendBounded(entries, entry, CAPACITY));
                } catch (JSONException ignored) {
                    // 单条诊断格式异常时丢弃这条，不影响采集主流程。
                }
            });
        } catch (JSONException ignored) {
            // 诊断失败不能影响采集/记账主流程。
        }
    }

    public void recordIfArmed(String stage, String packageName, String className, String reason) {
        if (isArmed()) record(stage, packageName, className, reason);
    }

    public void recordIfArmed(String stage, String packageName, String className, String reason,
                              JSONObject extra) {
        if (isArmed()) record(stage, packageName, className, reason, extra);
    }

    /**
     * 用户持久开启的“详细采集诊断”。它是普通开关，不依赖 120 秒排查窗口；
     * 仍只记录阶段、类名、布尔值、长度、错误码和可选脱敏摘要，不保存截图或通知正文。
     */
    public boolean verboseCaptureEnabled() {
        return store.getBoolean(KEY_VERBOSE_CAPTURE, false);
    }

    public void setVerboseCaptureEnabled(boolean enabled) {
        store.update(properties ->
                properties.setProperty(KEY_VERBOSE_CAPTURE, Boolean.toString(enabled)));
    }

    /** 持久诊断开关或一次 120 秒真实支付排查，任一开启即可写入链路阶段。 */
    public boolean isCollecting() {
        return verboseCaptureEnabled() || isArmed();
    }

    public void recordIfCollecting(String stage, String packageName, String className, String reason) {
        if (isCollecting()) record(stage, packageName, className, reason);
    }

    public void recordIfCollecting(String stage, String packageName, String className, String reason,
                                   JSONObject extra) {
        if (isCollecting()) record(stage, packageName, className, reason, extra);
    }

    public boolean isArmed() {
        return store.getLong(KEY_ARMED_UNTIL, 0L) > System.currentTimeMillis();
    }

    public long armedUntil() {
        return store.getLong(KEY_ARMED_UNTIL, 0L);
    }

    public long remainingMs(long now) {
        return Math.max(0L, armedUntil() - now);
    }

    /** 开始一次 120 秒真实支付排查，并清空上一次排查记录。 */
    public synchronized void beginPaymentTrace(long now) {
        store.update(properties -> {
            properties.setProperty(KEY_ARMED_UNTIL,
                    Long.toString(now + PAYMENT_TRACE_WINDOW_MS));
            properties.setProperty(KEY_ENTRIES, "[]");
        });
        record("TRACE_START", "", "", "window_ms=" + PAYMENT_TRACE_WINDOW_MS);
    }

    public synchronized void stopPaymentTrace() {
        store.update(properties -> properties.setProperty(KEY_ARMED_UNTIL, "0"));
    }

    public synchronized void resetEntries() {
        store.update(properties -> properties.setProperty(KEY_ENTRIES, "[]"));
    }

    public boolean includeSanitizedSummary() {
        return store.getBoolean(KEY_INCLUDE_SUMMARY, false);
    }

    public void setIncludeSanitizedSummary(boolean include) {
        store.update(properties ->
                properties.setProperty(KEY_INCLUDE_SUMMARY, Boolean.toString(include)));
    }

    /**
     * 只有用户主动开启且排查窗口内，才附一段已脱敏的短摘要用于识别规则变更。
     * 默认返回 null；不会进入交易 raw_summary。
     */
    public String optionalPageSummary(String text) {
        if (text == null || text.trim().isEmpty() || !isCollecting()
                || !includeSanitizedSummary()) return null;
        return Sanitizer.summarize(text, 220);
    }

    public synchronized JSONArray snapshotEntries() {
        return readEntries(store.getString(KEY_ENTRIES, "[]"));
    }

    public String summaryText() {
        return snapshotEntries().toString();
    }

    private static JSONArray readEntries(Properties properties) {
        try {
            return new JSONArray(properties.getProperty(KEY_ENTRIES, "[]"));
        } catch (JSONException ex) {
            return new JSONArray();
        }
    }

    private static JSONArray readEntries(String value) {
        try {
            return new JSONArray(value);
        } catch (JSONException ex) {
            return new JSONArray();
        }
    }

    private static void save(Properties properties, JSONArray entries) {
        properties.setProperty(KEY_ENTRIES, entries.toString());
    }

    public static JSONArray appendBounded(JSONArray source, JSONObject entry, int cap) {
        JSONArray result = new JSONArray();
        int keep = Math.max(0, cap - 1);
        int from = Math.max(0, source.length() - keep);
        for (int i = from; i < source.length(); i++) {
            JSONObject item = source.optJSONObject(i);
            if (item != null) result.put(item);
        }
        result.put(entry);
        return result;
    }

    public static JSONObject totals(JSONArray entries) {
        JSONObject counts = new JSONObject();
        for (int i = 0; i < entries.length(); i++) {
            JSONObject entry = entries.optJSONObject(i);
            if (entry == null) continue;
            String stage = entry.optString("stage", "?");
            try {
                counts.put(stage, counts.optInt(stage, 0) + entry.optInt("repeat", 1));
            } catch (JSONException ignored) {
                // 计数失败不影响诊断内容。
            }
        }
        return counts;
    }

    static String packageAlias(String packageName) {
        String value = safe(packageName);
        if (value.equals("com.tencent.mm")) return "wx";
        if (value.equals("com.eg.android.AlipayGphone")) return "ali";
        return value;
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    private static String clip(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max);
    }
}

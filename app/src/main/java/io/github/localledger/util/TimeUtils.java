package io.github.localledger.util;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

public final class TimeUtils {
    private static final DateTimeFormatter ISO = DateTimeFormatter
            .ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", Locale.US)
            .withZone(ZoneId.systemDefault());
    private static final DateTimeFormatter DISPLAY = DateTimeFormatter
            .ofPattern("MM-dd HH:mm", Locale.CHINA)
            .withZone(ZoneId.systemDefault());
    private static final DateTimeFormatter FULL = DateTimeFormatter
            .ofPattern("yyyy-MM-dd HH:mm", Locale.CHINA)
            .withZone(ZoneId.systemDefault());

    private TimeUtils() {
    }

    public static String iso(long epochMillis) {
        return ISO.format(Instant.ofEpochMilli(epochMillis));
    }

    public static String isoOrEmpty(long epochMillis) {
        return epochMillis > 0 ? iso(epochMillis) : "";
    }

    public static String display(long epochMillis) {
        return DISPLAY.format(Instant.ofEpochMilli(epochMillis));
    }

    public static String full(long epochMillis) {
        return FULL.format(Instant.ofEpochMilli(epochMillis));
    }

    public static String relative(long epochMillis, long now) {
        if (epochMillis <= 0) return "从未";
        long delta = Math.max(0, now - epochMillis);
        if (delta < 60_000L) return "刚刚";
        if (delta < 3_600_000L) return TimeUnit.MILLISECONDS.toMinutes(delta) + " 分钟前";
        if (delta < 86_400_000L) return TimeUnit.MILLISECONDS.toHours(delta) + " 小时前";
        return display(epochMillis);
    }

    public static String duration(long millis) {
        if (millis <= 0) return "—";
        if (millis < 1000) return millis + "ms";
        return String.format(Locale.US, "%.1fs", millis / 1000d);
    }
}

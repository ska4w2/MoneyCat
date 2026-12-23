package io.github.localledger.capture;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 从支付页文本提取页面时间；解析失败返回 null，不猜测。 */
public final class PageTimeParser {
    private static final Pattern FULL = Pattern.compile(
            "(20\\d{2})[-/年.](1[0-2]|0?[1-9])[-/月.](3[01]|[12]\\d|0?[1-9])日?[\\sT]+"
                    + "([01]?\\d|2[0-3]):([0-5]\\d)(?::([0-5]\\d))?");
    private static final Pattern MONTH_DAY = Pattern.compile(
            "(1[0-2]|0?[1-9])[-/月.](3[01]|[12]\\d|0?[1-9])日?[\\sT]+"
                    + "([01]?\\d|2[0-3]):([0-5]\\d)(?::([0-5]\\d))?");
    private static final Pattern TIME_ONLY = Pattern.compile(
            "([01]?\\d|2[0-3]):([0-5]\\d)(?::([0-5]\\d))?");
    private static final Pattern TIME_LABEL = Pattern.compile(
            "(时间|交易时间|支付时间|付款时间|创建时间|发生时间)");
    private static final DateTimeFormatter DISPLAY = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private PageTimeParser() {
    }

    public static PageTime parse(String text, long nowEpochMillis) {
        if (text == null || text.isEmpty()) return null;
        ZoneId zone = ZoneId.systemDefault();
        LocalDateTime now = LocalDateTime.ofInstant(Instant.ofEpochMilli(nowEpochMillis), zone);
        String[] lines = text.split("\\r?\\n");
        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.isEmpty()) continue;
            boolean dateLike = FULL.matcher(trimmed).find() || MONTH_DAY.matcher(trimmed).find();

            Matcher full = FULL.matcher(trimmed);
            if (full.find()) {
                LocalDateTime value = build(
                        Integer.parseInt(full.group(1)),
                        Integer.parseInt(full.group(2)),
                        Integer.parseInt(full.group(3)),
                        Integer.parseInt(full.group(4)),
                        Integer.parseInt(full.group(5)),
                        full.group(6) == null ? 0 : Integer.parseInt(full.group(6)));
                if (value != null) return result(value, zone, trimmed);
            }

            Matcher monthDay = MONTH_DAY.matcher(trimmed);
            if (monthDay.find()) {
                int month = Integer.parseInt(monthDay.group(1));
                int day = Integer.parseInt(monthDay.group(2));
                int year = now.getYear();
                LocalDateTime value = build(year, month, day,
                        Integer.parseInt(monthDay.group(3)),
                        Integer.parseInt(monthDay.group(4)),
                        monthDay.group(5) == null ? 0 : Integer.parseInt(monthDay.group(5)));
                if (value != null && value.isAfter(now.plusDays(1))) {
                    value = build(year - 1, month, day,
                            Integer.parseInt(monthDay.group(3)),
                            Integer.parseInt(monthDay.group(4)),
                            monthDay.group(5) == null ? 0 : Integer.parseInt(monthDay.group(5)));
                }
                if (value != null) return result(value, zone, trimmed);
            }

            Matcher label = TIME_LABEL.matcher(trimmed);
            if (!dateLike && label.find()) {
                Matcher time = TIME_ONLY.matcher(trimmed);
                if (time.find()) {
                    LocalDateTime value = build(now.getYear(), now.getMonthValue(), now.getDayOfMonth(),
                            Integer.parseInt(time.group(1)),
                            Integer.parseInt(time.group(2)),
                            time.group(3) == null ? 0 : Integer.parseInt(time.group(3)));
                    if (value != null && value.isAfter(now.plusHours(6))) value = value.minusDays(1);
                    if (value != null) return result(value, zone, trimmed);
                }
            }
        }
        return null;
    }

    private static LocalDateTime build(int year, int month, int day, int hour, int minute, int second) {
        try {
            return LocalDateTime.of(year, month, day, hour, minute, second);
        } catch (java.time.DateTimeException ex) {
            return null;
        }
    }

    private static PageTime result(LocalDateTime value, ZoneId zone, String matched) {
        return new PageTime(value.atZone(zone).toInstant().toEpochMilli(), matched);
    }

    public static final class PageTime {
        public final long epochMillis;
        public final String matchedText;
        public final String display;

        PageTime(long epochMillis, String matchedText) {
            this.epochMillis = epochMillis;
            this.matchedText = matchedText;
            this.display = DISPLAY.format(LocalDateTime.ofInstant(
                    Instant.ofEpochMilli(epochMillis), ZoneId.systemDefault()));
        }
    }
}

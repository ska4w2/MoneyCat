package io.github.localledger.scheduled;

import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;

/** 日/月/季已关闭周期与下一次执行时间；纯时间计算，可单测。 */
public final class ReportPeriods {
    public static final String DAILY = "daily";
    public static final String MONTHLY = "monthly";
    public static final String QUARTERLY = "quarterly";
    public static final String FIXED_TEXT =
            "截至23:59，延迟交易将在次日补记并更新账单。";

    public static final class Period {
        public final String type;
        public final String key;
        public final String title;
        public final String body;
        public final long startEpoch;
        public final long endEpoch;
        public final int year;
        public final int month;

        Period(String type, String key, String title, String body, long startEpoch,
               long endEpoch, int year, int month) {
            this.type = type;
            this.key = key;
            this.title = title;
            this.body = body;
            this.startEpoch = startEpoch;
            this.endEpoch = endEpoch;
            this.year = year;
            this.month = month;
        }
    }

    private ReportPeriods() {
    }

    public static List<Period> latestClosed(long nowEpochMillis, ZoneId zone) {
        ZoneId usedZone = zone == null ? ZoneId.systemDefault() : zone;
        LocalDate today = Instant.ofEpochMilli(nowEpochMillis).atZone(usedZone).toLocalDate();
        List<Period> result = new ArrayList<>();

        LocalDate yesterday = today.minusDays(1);
        result.add(new Period(DAILY, "daily:" + yesterday, "每日账单",
                "昨日支出 %s。" + FIXED_TEXT,
                yesterday.atStartOfDay(usedZone).toInstant().toEpochMilli(),
                today.atStartOfDay(usedZone).toInstant().toEpochMilli(),
                yesterday.getYear(), yesterday.getMonthValue()));

        YearMonth lastMonth = YearMonth.from(today).minusMonths(1);
        result.add(new Period(MONTHLY, "monthly:" + lastMonth,
                "月度账单 · " + lastMonth.getYear() + "年" + lastMonth.getMonthValue() + "月",
                "上月支出 %s。" + FIXED_TEXT,
                lastMonth.atDay(1).atStartOfDay(usedZone).toInstant().toEpochMilli(),
                lastMonth.plusMonths(1).atDay(1).atStartOfDay(usedZone).toInstant().toEpochMilli(),
                lastMonth.getYear(), lastMonth.getMonthValue()));

        int quarterStartMonth = ((today.getMonthValue() - 1) / 3) * 3 + 1;
        YearMonth currentQuarterFirst = YearMonth.of(today.getYear(), quarterStartMonth);
        YearMonth previousQuarterFirst = currentQuarterFirst.minusMonths(3);
        YearMonth previousQuarterLast = currentQuarterFirst.minusMonths(1);
        String quarterLabel = previousQuarterFirst.getYear() + "年第"
                + (((previousQuarterFirst.getMonthValue() - 1) / 3) + 1) + "季度";
        result.add(new Period(QUARTERLY, "quarterly:" + previousQuarterFirst, "季度账单 · " + quarterLabel,
                "上季支出 %s。" + FIXED_TEXT,
                previousQuarterFirst.atDay(1).atStartOfDay(usedZone).toInstant().toEpochMilli(),
                previousQuarterLast.plusMonths(1).atDay(1).atStartOfDay(usedZone).toInstant().toEpochMilli(),
                previousQuarterLast.getYear(), previousQuarterLast.getMonthValue()));
        return result;
    }

    /** 启用前的已关闭周期不补发；同周期只发一次。 */
    public static boolean shouldNotify(Period period, long enabledAt, String lastDeliveredKey) {
        if (period == null || period.endEpoch <= enabledAt) return false;
        return lastDeliveredKey == null || !period.key.equals(lastDeliveredKey);
    }

    public static long nextRunAt(long nowEpochMillis, ZoneId zone) {
        ZoneId usedZone = zone == null ? ZoneId.systemDefault() : zone;
        ZonedDateTime now = Instant.ofEpochMilli(nowEpochMillis).atZone(usedZone);
        ZonedDateTime candidate = now.toLocalDate().atTime(0, 5).atZone(usedZone);
        if (!candidate.isAfter(now)) candidate = candidate.plusDays(1);
        return candidate.toInstant().toEpochMilli();
    }
}

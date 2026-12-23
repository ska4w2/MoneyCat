package io.github.localledger.scheduled;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

public class ReportPeriodsTest {
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    @Test
    public void picksYesterdayPreviousMonthAndPreviousQuarter() {
        long now = at(2026, 3, 15, 10, 0);
        List<ReportPeriods.Period> periods = ReportPeriods.latestClosed(now, ZONE);
        assertEquals(3, periods.size());
        assertEquals("daily:2026-03-14", periods.get(0).key);
        assertEquals("monthly:2026-02", periods.get(1).key);
        assertEquals("quarterly:2025-10", periods.get(2).key);
        assertEquals(2025, periods.get(2).year);
        assertEquals(12, periods.get(2).month);
        assertEquals(at(2026, 3, 14, 0, 0), periods.get(0).startEpoch);
        assertEquals(at(2026, 3, 15, 0, 0), periods.get(0).endEpoch);
        assertEquals(at(2026, 2, 1, 0, 0), periods.get(1).startEpoch);
        assertEquals(at(2026, 3, 1, 0, 0), periods.get(1).endEpoch);
        assertEquals(at(2025, 10, 1, 0, 0), periods.get(2).startEpoch);
        assertEquals(at(2026, 1, 1, 0, 0), periods.get(2).endEpoch);
    }

    @Test
    public void onlyNotifiesClosedPeriodsAfterEnableAndOnlyOnce() {
        ReportPeriods.Period quarter = ReportPeriods.latestClosed(
                at(2026, 1, 2, 0, 6), ZONE).get(2);
        assertTrue(ReportPeriods.shouldNotify(quarter, 0L, null));
        assertFalse(ReportPeriods.shouldNotify(quarter,
                quarter.endEpoch, null));
        assertFalse(ReportPeriods.shouldNotify(quarter, 0L, quarter.key));
    }

    @Test
    public void schedulesNextLocalFiveMinutes() {
        assertEquals(at(2026, 3, 15, 0, 5), ReportPeriods.nextRunAt(
                at(2026, 3, 15, 0, 4), ZONE));
        assertEquals(at(2026, 3, 16, 0, 5), ReportPeriods.nextRunAt(
                at(2026, 3, 15, 0, 6), ZONE));
    }

    private static long at(int year, int month, int day, int hour, int minute) {
        return LocalDateTime.of(year, month, day, hour, minute)
                .atZone(ZONE).toInstant().toEpochMilli();
    }
}

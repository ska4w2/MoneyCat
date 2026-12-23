package io.github.localledger.capture;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.concurrent.TimeUnit;

import org.junit.Test;

public class PageTimeParserTest {

    @Test
    public void parsesFullLocalDateTime() {
        long now = System.currentTimeMillis();
        PageTimeParser.PageTime time = PageTimeParser.parse("支付时间 2026-12-07 12:30:00", now);
        assertNotNull(time);
        assertEquals(2026, LocalDateTime.ofInstant(
                java.time.Instant.ofEpochMilli(time.epochMillis), ZoneId.systemDefault()).getYear());
    }

    @Test
    public void timeOnlyBeforeNowStaysToday() {
        long now = System.currentTimeMillis();
        PageTimeParser.PageTime time = PageTimeParser.parse("时间 00:30", now);
        assertNotNull(time);
        long delta = now - time.epochMillis;
        assertTrue(delta >= 0);
        assertTrue(delta < TimeUnit.DAYS.toMillis(1));
    }

    @Test
    public void rejectsInvalidDate() {
        assertNull(PageTimeParser.parse("支付时间 2026-02-31 10:00", System.currentTimeMillis()));
    }

    @Test
    public void ignoresAmountOnly() {
        assertNull(PageTimeParser.parse("金额 20.00", System.currentTimeMillis()));
    }

    private static void assertTrue(boolean value) {
        org.junit.Assert.assertTrue(value);
    }
}

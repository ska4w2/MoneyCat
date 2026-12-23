package io.github.localledger.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class AmountParserTest {

    @Test
    public void parsesCurrencyAndThousands() {
        assertEquals(Long.valueOf(123456L), AmountParser.parseCents("¥1,234.56"));
    }

    @Test
    public void parsesLabelAmount() {
        assertEquals(Long.valueOf(2000L), AmountParser.extractFirst("支付金额 20.00 元"));
    }

    @Test
    public void parsesDecimalComma() {
        assertEquals(Long.valueOf(1234L), AmountParser.parseCents("12,34"));
    }

    @Test
    public void rejectsZeroAndYearLikeValue() {
        assertNull(AmountParser.parseCents("0.00"));
        assertNull(AmountParser.extractFirst("订单时间 2025-12-07 12:00"));
    }

    @Test
    public void formatsCents() {
        assertEquals("12.34", AmountParser.formatCents(1234L));
        assertEquals("20.00", AmountParser.formatCents(2000L));
    }
}

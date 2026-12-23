package io.github.localledger.capture;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import io.github.localledger.model.ParsedFields;

public class CapturePolicyOcrTest {
    @Test
    public void needsOcrOnlyWhenMerchantOrAmountMissing() {
        ParsedFields complete = new ParsedFields();
        complete.merchant = "瑞幸咖啡";
        complete.amountCents = 2500L;
        assertFalse(CapturePolicy.needsOcr(complete));

        ParsedFields noMerchant = new ParsedFields();
        noMerchant.merchant = "";
        noMerchant.amountCents = 2500L;
        assertTrue(CapturePolicy.needsOcr(noMerchant));

        ParsedFields noAmount = new ParsedFields();
        noAmount.merchant = "瑞幸咖啡";
        noAmount.amountCents = null;
        assertTrue(CapturePolicy.needsOcr(noAmount));
    }

    @Test
    public void validatesAmountAcrossSources() {
        assertTrue(CapturePolicy.amountsMatch(null, 2500L));
        assertTrue(CapturePolicy.amountsMatch(2500L, 2500L));
        assertFalse(CapturePolicy.amountsMatch(2500L, 2600L));
        assertFalse(CapturePolicy.amountsMatch(2500L, null));
    }
}

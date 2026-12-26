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
    private static final String WX = "com.tencent.mm";
    private static final String EMPTY_LITE = "com.tencent.mm.plugin.lite.ui.WxaLiteAppTransparentLiteUI";
    private static final String ORDER = "com.tencent.mm.plugin.wallet_index.ui.OrderHandlerUI";

    @Test public void paymentWindowEvidenceIsNarrow() {
        assertTrue(CapturePolicy.isPaymentWindowEvidence(ORDER));
        assertFalse(CapturePolicy.isPaymentWindowEvidence(EMPTY_LITE));
        assertFalse(CapturePolicy.isPaymentWindowEvidence("com.tencent.mm.ui.chatting.ChattingUI"));
        assertFalse(CapturePolicy.isPaymentWindowEvidence("android.widget.LinearLayout"));
        assertTrue(CapturePolicy.isPaymentWindowEvidence(WX, ORDER));
        assertTrue(CapturePolicy.isPaymentWindowEvidence(WX, EMPTY_LITE));
        assertFalse(CapturePolicy.isPaymentWindowEvidence("com.eg.android.AlipayGphone", EMPTY_LITE));
    }

    @Test public void emptyTreeOcrNeedsRecentPaymentWindowEvidence() {
        assertTrue(CapturePolicy.allowEmptyTextOcr(true, WX, EMPTY_LITE, WX, ORDER,
                1000L, false, true));
        assertTrue("same known WeChat Lite window is enough evidence",
                CapturePolicy.allowEmptyTextOcr(true, WX, EMPTY_LITE, WX, EMPTY_LITE,
                        1000L, false, true));
        assertFalse("not actually empty", CapturePolicy.allowEmptyTextOcr(false, WX, EMPTY_LITE,
                WX, ORDER, 1000L, false, true));
        assertFalse("no evidence", CapturePolicy.allowEmptyTextOcr(true, WX, EMPTY_LITE,
                "", "", 1000L, false, true));
        assertFalse("other package", CapturePolicy.allowEmptyTextOcr(true, WX, EMPTY_LITE,
                "com.eg.android.AlipayGphone", ORDER, 1000L, false, true));
        assertFalse("expired", CapturePolicy.allowEmptyTextOcr(true, WX, EMPTY_LITE, WX, ORDER,
                CapturePolicy.EMPTY_OCR_EVIDENCE_TTL_MS + 1L, false, true));
        assertFalse("already tried", CapturePolicy.allowEmptyTextOcr(true, WX, EMPTY_LITE,
                WX, ORDER, 1000L, true, true));
        assertFalse("no screenshot", CapturePolicy.allowEmptyTextOcr(true, WX, EMPTY_LITE,
                WX, ORDER, 1000L, false, false));
        assertFalse("chat activity", CapturePolicy.allowEmptyTextOcr(true, WX,
                "com.tencent.mm.ui.chatting.ChattingUI", WX, ORDER, 1000L, false, true));
        assertFalse("chat evidence", CapturePolicy.allowEmptyTextOcr(true, WX, EMPTY_LITE, WX,
                "com.tencent.mm.ui.chatting.ChattingUI", 1000L, false, true));
    }

}

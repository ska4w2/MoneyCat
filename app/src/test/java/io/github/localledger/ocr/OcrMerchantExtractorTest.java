package io.github.localledger.ocr;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class OcrMerchantExtractorTest {
    @Test
    public void findsMerchantNearMatchingAmount() {
        String text = "微信支付\n支付成功\n¥25.00\n瑞幸咖啡(国贸店)\n支付时间 12:30";
        assertEquals("瑞幸咖啡(国贸店)", OcrMerchantExtractor.extract(text, 2500L));
    }

    @Test
    public void skipsGenericLinesBeforeMerchant() {
        String text = "支付成功\n商户名称：盒马鲜生\n金额 88.50 元";
        assertEquals("盒马鲜生", OcrMerchantExtractor.extract(text, 8850L));
    }

    @Test
    public void doesNotUseTextNearAnotherAmount() {
        String text = "支付成功\n¥10.00\n瑞幸咖啡";
        assertEquals("", OcrMerchantExtractor.extract(text, 2500L));
    }
}

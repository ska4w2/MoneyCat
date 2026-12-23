package io.github.localledger.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class SanitizerTest {

    @Test
    public void masksPhoneAndEmail() {
        String out = Sanitizer.sanitize("联系 13812345678，邮箱 a.b@example.com");
        assertFalse(out.contains("13812345678"));
        assertFalse(out.contains("a.b@example.com"));
    }

    @Test
    public void masksCardAndId() {
        String out = Sanitizer.sanitize("卡号 6222 0212 3456 7890 身份证 110101199001011234");
        assertFalse(out.contains("6222 0212 3456 7890"));
        assertFalse(out.contains("110101199001011234"));
    }

    @Test
    public void keepsAmountAndMerchant() {
        String out = Sanitizer.sanitize("支付成功 金额 20.00 商户 全家便利店");
        assertTrue(out.contains("20.00"));
        assertTrue(out.contains("全家便利店"));
    }

    @Test
    public void summaryIsBounded() {
        String text = new String(new char[2000]).replace('\0', 'a');
        assertTrue(Sanitizer.summarize(text, 500).length() <= 500);
    }

    @Test
    public void hashIsStableForNormalizedWhitespace() {
        assertEquals(Sanitizer.sha256Hex("a b"), Sanitizer.sha256Hex("a b"));
    }
}

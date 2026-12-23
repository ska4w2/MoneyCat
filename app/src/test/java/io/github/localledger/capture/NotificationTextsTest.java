package io.github.localledger.capture;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;

import io.github.localledger.model.ParsedFields;
import io.github.localledger.model.TransactionType;

import org.junit.Test;

public class NotificationTextsTest {

    @Test
    public void combinesAllFieldsAndDropsDuplicates() {
        String combined = NotificationTexts.combine(Arrays.asList(
                "微信支付", "", "已支付¥18.80", "已支付¥18.80", "微信支付", null));
        assertEquals("微信支付\n已支付¥18.80", combined);
    }

    @Test
    public void keepsOrderOfDistinctLines() {
        String combined = NotificationTexts.combine(Arrays.asList(
                "标题", "正文", "扩展行", "会话消息"));
        assertEquals("标题\n正文\n扩展行\n会话消息", combined);
    }

    @Test
    public void emptyInputProducesEmptyText() {
        assertEquals("", NotificationTexts.combine(Arrays.asList("", " ", null)));
        assertEquals("", NotificationTexts.combine(null));
    }

    @Test
    public void shortWechatPaymentNoticeStillYieldsAmountAndExpense() {
        ParsedFields parsed = new PaymentTextParser().parse(
                NotificationTexts.combine(Arrays.asList("微信支付", "已支付¥18.80")),
                null, 1797940000000L);
        assertEquals(TransactionType.EXPENSE, parsed.type);
        assertEquals(Long.valueOf(1880L), parsed.amountCents);
        assertTrue(parsed.amountCents > 0);
    }

    @Test
    public void messagingStylePaymentTextIsUsableAfterCombine() {
        String combined = NotificationTexts.combine(Arrays.asList(
                "微信支付", "已支付¥6.62", "已支付¥6.62"));
        ParsedFields parsed = new PaymentTextParser().parse(combined, null, 1797940000000L);
        assertEquals(TransactionType.EXPENSE, parsed.type);
        assertEquals(Long.valueOf(662L), parsed.amountCents);
    }
}

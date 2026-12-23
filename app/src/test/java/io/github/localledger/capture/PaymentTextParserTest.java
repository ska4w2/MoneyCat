package io.github.localledger.capture;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import io.github.localledger.model.ParsedFields;
import io.github.localledger.model.PendingReason;
import io.github.localledger.model.TransactionType;

import org.junit.Test;

public class PaymentTextParserTest {

    private final PaymentTextParser parser = new PaymentTextParser();

    @Test
    public void parsesExpenseWithMerchantAndAmount() {
        ParsedFields fields = parser.parse(
                "微信支付\n支付成功\n金额 ¥20.00\n商户 全家便利店\n支付时间 2026-12-07 12:30",
                new PageSignal(true, true, false, 0.9, "PayResultUI", "anchor"),
                System.currentTimeMillis());
        assertEquals(TransactionType.EXPENSE, fields.type);
        assertEquals(Long.valueOf(2000L), fields.amountCents);
        assertEquals("全家便利店", fields.merchant);
        assertNotNull(fields.pageTime);
    }

    @Test
    public void refundAlwaysNeedsLink() {
        ParsedFields fields = parser.parse(
                "退款成功\n退款金额 ¥5.00\n商户 全家便利店",
                new PageSignal(true, true, false, 0.9, "RefundResultUI", "anchor"),
                System.currentTimeMillis());
        assertEquals(TransactionType.REFUND, fields.type);
        assertTrue(fields.reasons.contains(PendingReason.REFUND_UNLINKED));
    }

    @Test
    public void repaymentIsTransferSubtype() {
        ParsedFields fields = parser.parse(
                "还款成功\n金额 ¥1000.00\n收款方 招商银行信用卡",
                new PageSignal(true, true, false, 0.9, "RepayResultUI", "anchor"),
                System.currentTimeMillis());
        assertEquals(TransactionType.TRANSFER, fields.type);
        assertEquals("资金流转-还款", fields.subType);
    }

    @Test
    public void missingAmountAddsReason() {
        ParsedFields fields = parser.parse(
                "支付成功\n商户 便利店",
                new PageSignal(true, true, false, 0.8, "PayResultUI", "anchor"),
                System.currentTimeMillis());
        assertTrue(fields.reasons.contains(PendingReason.MISSING_AMOUNT));
    }

    @Test
    public void activeTransferPageIsTransferWithCounterparty() {
        ParsedFields fields = parser.parse(
                "转账成功\n金额 ¥20.00\n转账给 张三",
                new PageSignal(true, true, false, 0.9, "TransferResultUI", "anchor"),
                System.currentTimeMillis());
        assertEquals(TransactionType.TRANSFER, fields.type);
        assertEquals("张三", fields.merchant);
    }

    @Test
    public void receiptConfirmationIsIncomeEvenWithTransferWord() {
        ParsedFields fields = parser.parse(
                "确认收款\n金额 ¥20.00\n付款方 张三\n来自转账",
                new PageSignal(true, true, false, 0.9, "PayResultUI", "anchor"),
                System.currentTimeMillis());
        assertEquals(TransactionType.INCOME, fields.type);
        assertEquals("张三", fields.merchant);
    }

    @Test
    public void receivedTransferResultIsIncomeAndUsesReceiptAlias() {
        ParsedFields fields = parser.parse(
                "你已收款，资金已存入零钱\n金额 ¥52.00\n来自 李四",
                new PageSignal(true, true, false, 0.9, "TransferResultUI", "anchor"),
                System.currentTimeMillis());
        assertEquals(TransactionType.INCOME, fields.type);
        assertTrue(fields.incomingReceipt);
        assertEquals("李四", fields.merchant);
    }

    @Test
    public void otherPartyReceivedNeverFlipsOutgoingTransferToIncome() {
        ParsedFields fields = parser.parse(
                "转账成功\n金额 ¥20.00\n转账给 张三\n对方已收钱",
                new PageSignal(true, true, false, 0.9, "TransferResultUI", "anchor"),
                System.currentTimeMillis());
        assertEquals(TransactionType.TRANSFER, fields.type);
        assertFalse(fields.incomingReceipt);
        assertEquals("张三", fields.merchant);
    }

    @Test
    public void counterpartBeforeTransferCanFillMerchant() {
        ParsedFields fields = parser.parse(
                "转账成功\n金额 ¥35.00\n王五向你转账",
                new PageSignal(true, true, false, 0.9, "TransferResultUI", "anchor"),
                System.currentTimeMillis());
        assertEquals("王五", fields.merchant);
    }
}

package io.github.localledger.importing;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.StringReader;
import java.util.List;

import io.github.localledger.model.PendingReason;
import io.github.localledger.model.TransactionStatus;
import io.github.localledger.model.TransactionType;

public class OfficialBillParserTest {
    @Test
    public void parsesWechatBillRows() throws Exception {
        String csv = "微信支付账单明细\n"
                + "交易时间,交易类型,交易对方,商品,收/支,金额(元),支付方式,当前状态,交易单号,商户单号,备注\n"
                + "2026-12-01 12:30:00,商户消费,全家便利店,饮料,支出,¥12.50,零钱,支付成功,wx001,m001,\n"
                + "2026-12-02 09:00:00,退款,全家便利店,退款,收入,¥12.50,零钱,退款成功,wx002,m001,\n"
                + "2026-12-03 10:00:00,转账,张三,转账,不计收支,¥100.00,零钱,朋友已收钱,wx003,,\n"
                + "2026-12-04 11:00:00,商户消费,某店,商品,支出,¥8.00,零钱,交易关闭,wx004,,\n";
        List<List<String>> rows = CsvReader.read(new StringReader(csv));
        ParseResult result = OfficialBillParser.parse(rows, "微信支付账单.csv");
        assertEquals(ImportFormat.WECHAT_CSV, result.format);
        assertEquals(2, result.candidates.size());
        assertEquals(2, result.ignoredRows);
        assertEquals(0, result.errors.size());

        ImportRow expense = result.candidates.get(0);
        assertEquals(TransactionType.EXPENSE, expense.transaction.type);
        assertEquals(Long.valueOf(1250), expense.transaction.amountCents);
        assertEquals("全家便利店", expense.transaction.merchant);
        assertEquals(TransactionStatus.CONFIRMED, expense.transaction.status);
        assertEquals("import:wx:wx001", expense.sourceSessionId());

        ImportRow refund = result.candidates.get(1);
        assertEquals(TransactionType.REFUND, refund.transaction.type);
        assertEquals(TransactionStatus.REFUND_UNLINKED, refund.transaction.status);
        assertTrue(refund.transaction.pendingReasons.contains(PendingReason.REFUND_UNLINKED));
    }

    @Test
    public void parsesAlipayBillAndRepayment() throws Exception {
        String csv = "支付宝账单明细\n"
                + "交易时间,交易分类,交易对方,商品说明,收/支,金额,交易状态,交易订单号,备注\n"
                + "2026/12/05 08:15,信用卡还款,招商银行,还款,支出,1234.56,交易成功,ali001,\n"
                + "2026/12/06 20:00,餐饮,某餐厅,晚餐,支出,88.00,交易成功,ali002,\n"
                + "2026/12/07 09:00,转账,李四,转账,收入,200.00,交易成功,ali003,\n";
        List<List<String>> rows = CsvReader.read(new StringReader(csv));
        ParseResult result = OfficialBillParser.parse(rows, "alipay.csv");
        assertEquals(ImportFormat.ALIPAY_CSV, result.format);
        assertEquals(3, result.candidates.size());

        ImportRow repayment = result.candidates.get(0);
        assertEquals(TransactionType.TRANSFER, repayment.transaction.type);
        assertEquals("资金流转-还款", repayment.transaction.subType);
        assertEquals("com.eg.android.AlipayGphone", repayment.transaction.packageName);

        assertEquals(TransactionType.EXPENSE, result.candidates.get(1).transaction.type);
        assertEquals(TransactionType.TRANSFER, result.candidates.get(2).transaction.type);
        assertNotNull(result.candidates.get(2).transaction.dedupFingerprint);
    }

    @Test
    public void rejectsMissingHeader() throws Exception {
        List<List<String>> rows = CsvReader.read(new StringReader("a,b\n1,2\n"));
        ParseResult result = OfficialBillParser.parse(rows, "unknown.csv");
        assertEquals(ImportFormat.UNKNOWN, result.format);
        assertEquals(0, result.candidates.size());
    }
}

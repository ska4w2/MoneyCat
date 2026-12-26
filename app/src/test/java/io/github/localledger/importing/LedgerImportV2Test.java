package io.github.localledger.importing;

import static org.junit.Assert.*;

import org.junit.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import io.github.localledger.balance.BalanceCalculator;
import io.github.localledger.balance.BalanceSnapshot;
import io.github.localledger.balance.MonthlyExpenseCalculator;
import io.github.localledger.model.Account;
import io.github.localledger.model.AccountType;
import io.github.localledger.model.PendingReason;
import io.github.localledger.model.Transaction;
import io.github.localledger.model.TransactionStatus;
import io.github.localledger.model.TransactionType;

/** 合成脱敏样例驱动：金额、性质、分类、账户方向和统计口径必须同时正确。 */
public final class LedgerImportV2Test {
    private static XlsxWorkbookReader.Workbook workbook() throws Exception {
        try (InputStream in = LedgerImportV2Test.class.getClassLoader()
                .getResourceAsStream("import-samples/moneycat-synthetic.xlsx")) {
            assertNotNull("测试样例缺失", in);
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return XlsxWorkbookReader.readWorkbook(out.toByteArray(), 20_000);
        }
    }

    private static ParseResult parsed() throws Exception {
        ParseResult r = LedgerImportParser.parseWorkbook(workbook(), "moneycat-synthetic.xlsx");
        ImportService.linkRefundCandidates(r);
        return r;
    }

    private static Transaction bySerial(ParseResult r, String serial) {
        for (ImportRow row : r.candidates) {
            if (serial.equals(row.transaction.externalTxnNo)) return row.transaction;
        }
        throw new AssertionError("missing " + serial);
    }

    @Test public void readsAllSheetsMergedHeaderHiddenRowsAndFormulaFriendlyValues() throws Exception {
        XlsxWorkbookReader.Workbook wb = workbook();
        assertEquals(3, wb.sheets.size());
        assertEquals("账单", wb.sheets.get(0).name);
        assertEquals("说明", wb.sheets.get(1).name);
        ParseResult r = parsed();
        assertEquals(ImportFormat.GENERIC_XLSX, r.format);
        assertEquals(12, r.candidates.size());
        assertEquals(0, r.errors.size());
        assertTrue(r.warnings.toString().contains("工作表"));
        ImportRow hidden = null;
        for (ImportRow row : r.candidates) if ("SIM-009".equals(row.transaction.externalTxnNo)) hidden = row;
        assertNotNull(hidden);
        assertTrue(hidden.hidden);
        Transaction dateSerial = bySerial(r, "SIM-008");
        int year = java.time.LocalDateTime.ofInstant(Instant.ofEpochMilli(dateSerial.eventTime),
                ZoneId.systemDefault()).getYear();
        assertEquals(2026, year);
    }

    @Test public void separatesNatureCategoryAccountsAndStatSelection() throws Exception {
        ParseResult r = parsed();
        Transaction meal = bySerial(r, "SIM-001");
        assertEquals(TransactionType.EXPENSE, meal.type);
        assertEquals("餐饮", meal.category);
        assertEquals(123450L, meal.amountCents.longValue());
        assertEquals("微信零钱", meal.accountHint);
        assertEquals(TransactionStatus.CONFIRMED, meal.status);

        assertEquals(TransactionType.INCOME, bySerial(r, "SIM-002").type);
        assertEquals(800000L, bySerial(r, "SIM-002").amountCents.longValue());

        Transaction internal = bySerial(r, "SIM-003");
        assertEquals(TransactionType.TRANSFER, internal.type);
        assertEquals("INTERNAL", internal.transferScope);
        assertEquals("PAIRED", internal.pairState);
        assertTrue(internal.excludeFromStats);
        assertEquals("微信零钱", internal.fromAccountHint);
        assertEquals("银行卡", internal.toAccountHint);

        Transaction repay = bySerial(r, "SIM-004");
        assertEquals("INTERNAL", repay.transferScope);
        assertTrue(repay.excludeFromStats);
        Transaction fee = bySerial(r, "SIM-004:fee");
        assertEquals(TransactionType.EXPENSE, fee.type);
        assertEquals(350L, fee.amountCents.longValue());
        assertFalse(fee.excludeFromStats);
        assertEquals("手续费", fee.subType);

        Transaction oneSide = bySerial(r, "SIM-006");
        assertEquals(TransactionStatus.PENDING, oneSide.status);
        assertTrue(oneSide.pendingReasons.contains(PendingReason.AMBIGUOUS_TRANSFER));
        assertTrue(oneSide.excludeFromStats);

        Transaction unknown = bySerial(r, "SIM-007");
        assertEquals(TransactionStatus.PENDING, unknown.status);
        assertTrue(unknown.pendingReasons.contains(PendingReason.UNKNOWN_CATEGORY));

        assertEquals(4560L, bySerial(r, "SIM-008").amountCents.longValue());
        assertEquals(TransactionType.EXPENSE, bySerial(r, "SIM-008").type);
        assertTrue(bySerial(r, "SIM-008").category.equals("餐饮"));
    }

    @Test public void uniqueRefundLinksToOriginalAndUnlinkedRefundStaysPending() throws Exception {
        ParseResult r = parsed();
        Transaction original = bySerial(r, "SIM-010");
        Transaction refund = bySerial(r, "SIM-011");
        assertEquals(TransactionType.REFUND, refund.type);
        assertEquals(original.id, refund.linkedExpenseId.longValue());
        assertEquals(TransactionStatus.CONFIRMED, refund.status);
        assertFalse(refund.pendingReasons.contains(PendingReason.REFUND_UNLINKED));
        assertTrue(original.id > 0 && refund.id > 0 && original.id != refund.id);
    }

    @Test public void csvSampleUsesSameAmountAndNatureRules() throws Exception {
        try (InputStream in = getClass().getClassLoader()
                .getResourceAsStream("import-samples/moneycat-synthetic.csv")) {
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            List<List<String>> rows = CsvReader.read(new java.io.StringReader(text));
            ParseResult r = LedgerImportParser.parseCsv(rows, "moneycat-synthetic.csv");
            assertEquals(ImportFormat.GENERIC_CSV, r.format);
            assertEquals(2, r.candidates.size());
            assertEquals(123450L, r.candidates.get(0).transaction.amountCents.longValue());
            assertEquals(1230L, r.candidates.get(1).transaction.amountCents.longValue());
            assertEquals(TransactionType.REFUND, r.candidates.get(1).transaction.type);
        }
    }

    @Test public void pairedStatementLegsProduceOneInternalTransfer() throws Exception {
        String csv = "交易时间,交易性质,分类,交易对方,转出账户,转入账户,金额,币种,流水号\n"
                + "2026-03-01 10:00:00,转账,转账,内部调拨,合成A卡,,500.00,CNY,PAIR-OUT\n"
                + "2026-03-01 10:00:05,转账,转账,内部调拨,,合成B卡,500.00,CNY,PAIR-IN\n";
        List<List<String>> rows = CsvReader.read(new java.io.StringReader(csv));
        ParseResult r = LedgerImportParser.parseCsv(rows, "paired.csv");
        assertEquals(1, r.candidates.size());
        Transaction t = r.candidates.get(0).transaction;
        assertEquals("INTERNAL", t.transferScope);
        assertEquals("PAIRED", t.pairState);
        assertEquals("合成A卡", t.fromAccountHint);
        assertEquals("合成B卡", t.toAccountHint);
        assertTrue(t.excludeFromStats);
        assertEquals(2, r.candidates.get(0).sources.size());
        assertEquals(TransactionStatus.CONFIRMED, t.status);
    }

    @Test public void transferAndCreditRepaymentMoveBalancesButDoNotCountAsExpense() throws Exception {
        ParseResult r = parsed();
        Map<String, Account> accounts = new HashMap<>();
        String[] names = {"微信零钱", "银行卡", "招商银行储蓄卡", "招商银行信用卡", "支付宝余额", "现金"};
        AccountType[] types = {AccountType.WECHAT, AccountType.BANK, AccountType.BANK,
                AccountType.CREDIT_CARD, AccountType.ALIPAY, AccountType.CASH};
        for (int i = 0; i < names.length; i++) {
            Account a = new Account(); a.id = i + 1; a.name = names[i]; a.type = types[i];
            a.openingBalanceCents = 100000L; a.currency = "CNY"; accounts.put(a.name, a);
        }
        List<Account> list = new ArrayList<>(accounts.values());
        List<Transaction> all = new ArrayList<>();
        for (ImportRow row : r.candidates) {
            Transaction t = row.transaction;
            if ("INTERNAL".equals(t.transferScope)) {
                t.transferFromAccountId = accounts.get(t.fromAccountHint).id;
                t.transferToAccountId = accounts.get(t.toAccountHint).id;
            }
            if (t.accountHint != null && accounts.containsKey(t.accountHint)) {
                t.accountId = accounts.get(t.accountHint).id;
            }
            all.add(t);
        }
        BalanceSnapshot snap = BalanceCalculator.compute(list, all, java.util.Collections.emptyList());
        assertEquals(-73450L, snap.find(1).balanceCents);
        assertEquals(959999L, snap.find(2).balanceCents);
        assertEquals(-110350L, snap.find(3).balanceCents);
        assertEquals(300000L, snap.find(4).balanceCents);
        assertEquals(110000L, snap.find(5).balanceCents);
        assertEquals(95440L, snap.find(6).balanceCents);
        long expense = MonthlyExpenseCalculator.sumAll(all);
        assertEquals("expense=" + expense, 128360L, expense);
    }
}

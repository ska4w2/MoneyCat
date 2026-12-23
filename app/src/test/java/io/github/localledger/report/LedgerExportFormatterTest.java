package io.github.localledger.report;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.json.JSONObject;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import io.github.localledger.model.CaptureChannel;
import io.github.localledger.model.ChannelStatus;
import io.github.localledger.model.MonthlyBudget;
import io.github.localledger.model.PendingReason;
import io.github.localledger.model.SourceSnapshot;
import io.github.localledger.model.Transaction;
import io.github.localledger.model.TransactionStatus;
import io.github.localledger.model.TransactionType;

public class LedgerExportFormatterTest {
    @Test
    public void jsonContainsTransactionAndSource() throws Exception {
        Transaction transaction = sample();
        SourceSnapshot source = new SourceSnapshot(CaptureChannel.ACCESSIBILITY,
                ChannelStatus.SUCCESS, "com.tencent.mm", 2050L, "全家",
                1764550000000L, 1764550000500L, 0.8, "摘要", "sha",
                1764550001000L, "{}", "wx-1", false);
        ExportPayload payload = payload(transaction, source);
        JSONObject root = LedgerExportFormatter.buildJson(payload);
        assertEquals(5, root.getInt("schema_version"));
        assertEquals(0, root.getJSONObject("counts").getInt("accounts"));
        assertEquals(1, root.getJSONObject("counts").getInt("transactions"));
        assertEquals(1, root.getJSONObject("counts").getInt("sources"));
        JSONObject item = root.getJSONArray("transactions").getJSONObject(0);
        assertEquals("EXPENSE", item.getString("type"));
        assertEquals(2050L, item.getLong("amount_cents"));
        assertEquals("20.50", item.getString("amount_display"));
        assertEquals("PENDING", item.getString("status"));
        assertEquals("LOW_CONFIDENCE", item.getJSONArray("pending_reasons").getString(0));
        assertEquals("ACCESSIBILITY", item.getJSONArray("sources").getJSONObject(0)
                .getString("channel"));
    }

    @Test
    public void csvHasBomAndEscapesAndSourceColumns() {
        Transaction transaction = sample();
        transaction.merchant = "全家,便利店";
        transaction.note = "他说\"好\"";
        SourceSnapshot source = new SourceSnapshot(CaptureChannel.OCR,
                ChannelStatus.SUCCESS, "com.tencent.mm", 2050L, "全家",
                1764550000000L, null, 0.6, "", "", null, "{}", "s1", false);
        String csv = LedgerExportFormatter.buildTransactionsCsv(payload(transaction, source));
        assertTrue(csv.startsWith("\ufeffid,type,sub_type"));
        assertTrue(csv.contains("\"全家,便利店\""));
        assertTrue(csv.contains("\"他说\"\"好\"\"\""));
        assertTrue(csv.contains("OCR,1"));
        String[] lines = csv.split("\n");
        assertEquals(2, lines.length);
    }

    @Test
    public void jsonContainsAccountsAndTransferFields() throws Exception {
        Transaction transfer = sample();
        transfer.type = TransactionType.TRANSFER;
        transfer.transferDirection = Transaction.TRANSFER_INTERNAL;
        transfer.accountId = 3L;
        transfer.transferFromAccountId = 3L;
        transfer.transferToAccountId = 4L;
        io.github.localledger.model.Account account = new io.github.localledger.model.Account();
        account.id = 3L;
        account.name = "微信零钱";
        account.type = io.github.localledger.model.AccountType.WECHAT;
        account.openingBalanceCents = 10000L;
        io.github.localledger.model.BalanceAdjustment adjustment =
                new io.github.localledger.model.BalanceAdjustment();
        adjustment.id = 1L;
        adjustment.accountId = 3L;
        adjustment.amountCents = -500L;
        Map<Long, List<SourceSnapshot>> sources = new LinkedHashMap<>();
        ExportPayload payload = new ExportPayload("2026-12-07T15:00:00.000+08:00",
                new JSONObject(), new JSONObject(), new org.json.JSONArray(), new JSONObject(),
                new ArrayList<>(Collections.singletonList(transfer)), sources,
                new ArrayList<>(Collections.singletonList(account)),
                new ArrayList<>(Collections.singletonList(adjustment)));
        JSONObject root = LedgerExportFormatter.buildJson(payload);
        assertEquals(5, root.getInt("schema_version"));
        assertEquals("微信零钱", root.getJSONArray("accounts").getJSONObject(0)
                .getString("name"));
        assertEquals(-500L, root.getJSONArray("balance_adjustments").getJSONObject(0)
                .getLong("amount_cents"));
        JSONObject item = root.getJSONArray("transactions").getJSONObject(0);
        assertEquals(3L, item.getLong("account_id"));
        assertEquals("INTERNAL", item.getString("transfer_direction"));
        assertEquals(4L, item.getLong("transfer_to_account_id"));
    }

    @Test
    public void jsonExportsSourceAccountRulesWithoutCardNumbers() throws Exception {
        io.github.localledger.model.AccountSourceRule rule =
                new io.github.localledger.model.AccountSourceRule();
        rule.id = 9L;
        rule.packageName = "com.example.bank";
        rule.channelId = "";
        rule.channelName = "";
        rule.keyword = "";
        rule.accountId = 3L;
        rule.enabled = true;
        ExportPayload payload = new ExportPayload("2026-12-16T10:00:00.000+08:00",
                new JSONObject(), new JSONObject(), new org.json.JSONArray(), new JSONObject(),
                new ArrayList<>(), new LinkedHashMap<>(), new ArrayList<>(),
                new ArrayList<>(), new ArrayList<>(),
                new ArrayList<>(Collections.singletonList(rule)));
        JSONObject root = LedgerExportFormatter.buildJson(payload);
        assertEquals(5, root.getInt("schema_version"));
        assertEquals(1, root.getJSONObject("counts").getInt("account_source_rules"));
        JSONObject exported = root.getJSONArray("account_source_rules").getJSONObject(0);
        assertEquals("com.example.bank", exported.getString("package_name"));
        assertEquals("", exported.getString("channel_id"));
        assertEquals("", exported.getString("keyword"));
        assertEquals(3L, exported.getLong("account_id"));
        assertTrue(!exported.has("card_number"));
    }

    @Test
    public void jsonAndCsvIncludeBudgetAndExcludeFromStats() throws Exception {
        Transaction transaction = sample();
        transaction.excludeFromStats = true;
        MonthlyBudget budget = new MonthlyBudget("2026-12", 300000L);
        budget.createdAt = 11L;
        budget.updatedAt = 12L;
        ExportPayload payload = new ExportPayload("2026-12-16T10:00:00.000+08:00",
                new JSONObject(), new JSONObject(), new org.json.JSONArray(), new JSONObject(),
                new ArrayList<>(Collections.singletonList(transaction)), new LinkedHashMap<>(),
                new ArrayList<>(), new ArrayList<>(), new ArrayList<>(), new ArrayList<>(),
                new ArrayList<>(Collections.singletonList(budget)));
        JSONObject root = LedgerExportFormatter.buildJson(payload);
        assertEquals(1, root.getJSONObject("counts").getInt("monthly_budgets"));
        JSONObject exportedBudget = root.getJSONArray("monthly_budgets").getJSONObject(0);
        assertEquals("2026-12", exportedBudget.getString("month"));
        assertEquals(300000L, exportedBudget.getLong("amount_cents"));
        assertTrue(root.getJSONArray("transactions").getJSONObject(0)
                .getBoolean("exclude_from_stats"));
        String csv = LedgerExportFormatter.buildTransactionsCsv(payload);
        String[] lines = csv.split("\n");
        assertTrue(lines[0].endsWith(",exclude_from_stats"));
        assertTrue(lines[1].endsWith(",1"));
    }

    private static ExportPayload payload(Transaction transaction, SourceSnapshot source) {
        Map<Long, List<SourceSnapshot>> sources = new LinkedHashMap<>();
        sources.put(transaction.id, new ArrayList<>(Collections.singletonList(source)));
        return new ExportPayload("2026-12-07T15:00:00.000+08:00",
                new JSONObject(), new JSONObject(), new org.json.JSONArray(),
                new JSONObject(),
                new ArrayList<>(Collections.singletonList(transaction)), sources);
    }

    private static Transaction sample() {
        Transaction transaction = new Transaction();
        transaction.id = 7;
        transaction.type = TransactionType.EXPENSE;
        transaction.amountCents = 2050L;
        transaction.merchant = "全家";
        transaction.packageName = "com.tencent.mm";
        transaction.eventTime = 1764550000000L;
        transaction.pageTime = 1764550000500L;
        transaction.captureChannel = CaptureChannel.ACCESSIBILITY;
        transaction.channelStatus = ChannelStatus.SUCCESS;
        transaction.confidence = 0.8;
        transaction.status = TransactionStatus.PENDING;
        transaction.pendingReasons.add(PendingReason.LOW_CONFIDENCE);
        transaction.ruleVersion = 1;
        transaction.createdAt = 1L;
        transaction.updatedAt = 2L;
        return transaction;
    }
}

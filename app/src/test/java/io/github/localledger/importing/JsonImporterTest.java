package io.github.localledger.importing;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import io.github.localledger.model.CaptureChannel;
import io.github.localledger.model.TransactionStatus;
import io.github.localledger.model.TransactionType;

public class JsonImporterTest {
    @Test
    public void restoresTransactionAndSource() {
        String json = "{\"schema_version\":1,\"transactions\":[{"
                + "\"id\":7,\"type\":\"EXPENSE\",\"sub_type\":\"\",\"amount_cents\":2050,"
                + "\"currency\":\"CNY\",\"merchant\":\"全家\",\"package_name\":\"com.tencent.mm\","
                + "\"category\":\"餐饮\",\"event_time\":1764550000000,\"page_time\":null,"
                + "\"capture_channel\":\"ACCESSIBILITY\",\"channel_status\":\"SUCCESS\","
                + "\"confidence\":0.8,\"dedup_fingerprint\":\"abc\",\"status\":\"PENDING\","
                + "\"pending_reasons\":[\"LOW_CONFIDENCE\"],\"created_at\":1,\"updated_at\":2,"
                + "\"sources\":[{\"channel\":\"ACCESSIBILITY\",\"channel_status\":\"SUCCESS\","
                + "\"package_name\":\"com.tencent.mm\",\"amount_cents\":2050,"
                + "\"merchant\":\"全家\",\"event_time\":1764550000000,\"session_id\":\"wx-1\"}]"
                + "}]}";
        ParseResult result = JsonImporter.parse(json);
        assertEquals(ImportFormat.APP_JSON, result.format);
        assertEquals(1, result.candidates.size());
        ImportRow row = result.candidates.get(0);
        assertEquals(7, row.transaction.id);
        assertEquals(Long.valueOf(2050), row.transaction.amountCents);
        assertEquals(TransactionType.EXPENSE, row.transaction.type);
        assertEquals(TransactionStatus.PENDING, row.transaction.status);
        assertEquals(CaptureChannel.ACCESSIBILITY, row.sources.get(0).channel);
        assertEquals("wx-1", row.sourceSessionId());
    }

    @Test
    public void refundWithoutLinkGoesToUnlinked() {
        String json = "{\"schema_version\":1,\"transactions\":[{"
                + "\"type\":\"REFUND\",\"amount_cents\":500,\"event_time\":1764550000000,"
                + "\"status\":\"CONFIRMED\"}]}";
        ParseResult result = JsonImporter.parse(json);
        assertEquals(1, result.candidates.size());
        ImportRow row = result.candidates.get(0);
        assertEquals(TransactionStatus.REFUND_UNLINKED, row.transaction.status);
        assertTrue(row.transaction.pendingReasons.stream()
                .anyMatch(reason -> reason.name().equals("REFUND_UNLINKED")));
    }

    @Test
    public void restoresAccountsAndTransferFields() {
        String json = "{\"schema_version\":2,\"accounts\":[{\"id\":3,\"name\":\"微信零钱\","
                + "\"type\":\"WECHAT\",\"opening_balance_cents\":10000,\"opening_date\":"
                + "1764550000000,\"currency\":\"CNY\",\"archived\":false,\"sort_order\":0}],"
                + "\"balance_adjustments\":[{\"id\":1,\"account_id\":3,"
                + "\"amount_cents\":-500,\"reason\":\"校准\",\"adjusted_at\":1764550000000}],"
                + "\"transactions\":[{\"id\":7,\"type\":\"TRANSFER\",\"amount_cents\":2000,"
                + "\"event_time\":1764550000000,\"account_id\":3,"
                + "\"transfer_direction\":\"INTERNAL\",\"transfer_from_account_id\":3,"
                + "\"transfer_to_account_id\":4,\"status\":\"CONFIRMED\"}]}";
        ParseResult result = JsonImporter.parse(json);
        assertEquals(1, result.accounts.size());
        assertEquals("微信零钱", result.accounts.get(0).name);
        assertEquals(1, result.adjustments.size());
        ImportRow row = result.candidates.get(0);
        assertEquals(Long.valueOf(3), row.transaction.accountId);
        assertEquals("INTERNAL", row.transaction.transferDirection);
        assertEquals(Long.valueOf(4), row.transaction.transferToAccountId);
    }

    @Test
    public void rejectsWrongSchema() {
        ParseResult result = JsonImporter.parse("{\"schema_version\":99,\"transactions\":[]}");
        assertEquals(0, result.candidates.size());
        assertTrue(result.errors.get(0).contains("schema_version"));
    }

    @Test
    public void restoresPresetAndLearnedCategoryRules() {
        String json = "{\"schema_version\":3,\"transactions\":[],\"category_rules\":["
                + "{\"merchant_norm\":\"星巴克\",\"keyword\":\"\",\"category\":\"餐饮\","
                + "\"rule_kind\":\"USER\",\"enabled\":true,\"hit_count\":3},"
                + "{\"keyword\":\"咖啡\",\"category\":\"餐饮\","
                + "\"rule_kind\":\"LEARNED\",\"enabled\":false,\"hit_count\":2}]}";
        ParseResult result = JsonImporter.parse(json);
        assertEquals(2, result.rules.size());
        assertEquals("USER", result.rules.get(0).kind);
        assertEquals("星巴克", result.rules.get(0).merchantNorm);
        assertEquals("餐饮", result.rules.get(0).category);
        assertEquals(3, result.rules.get(0).hitCount);
        assertEquals("LEARNED", result.rules.get(1).kind);
        assertEquals("咖啡", result.rules.get(1).keyword);
        assertTrue(!result.rules.get(1).enabled);
    }

    @Test
    public void restoresNotificationSourceAccountRules() {
        String json = "{\"schema_version\":4,\"transactions\":[],\"account_source_rules\":[{"
                + "\"id\":9,\"package_name\":\"com.example.bank\",\"channel_id\":\"\","
                + "\"channel_name\":\"\",\"keyword\":\"\",\"account_id\":3,"
                + "\"enabled\":true,\"created_at\":10,\"updated_at\":20},"
                + "{\"package_name\":\"com.tencent.mm\",\"channel_id\":\"transfer\","
                + "\"channel_name\":\"转账\",\"keyword\":\"到账\",\"account_id\":4,"
                + "\"enabled\":false}]}";
        ParseResult result = JsonImporter.parse(json);
        assertEquals(2, result.sourceRules.size());
        assertEquals("com.example.bank", result.sourceRules.get(0).packageName);
        assertEquals(3L, result.sourceRules.get(0).accountId);
        assertEquals("transfer", result.sourceRules.get(1).channelId);
        assertEquals("到账", result.sourceRules.get(1).keyword);
        assertTrue(!result.sourceRules.get(1).enabled);
    }

    @Test
    public void restoresMonthlyBudgetAndExcludedFlag() {
        String json = "{\"schema_version\":5,\"transactions\":[{\"id\":1,"
                + "\"type\":\"EXPENSE\",\"amount_cents\":1200,\"event_time\":1766000000000,"
                + "\"exclude_from_stats\":true}],"
                + "\"monthly_budgets\":[{\"month\":\"2026-12\",\"amount_cents\":300000,"
                + "\"created_at\":10,\"updated_at\":20}]}";
        ParseResult result = JsonImporter.parse(json);
        assertEquals(1, result.candidates.size());
        assertTrue(result.candidates.get(0).transaction.excludeFromStats);
        assertEquals(1, result.budgets.size());
        assertEquals("2026-12", result.budgets.get(0).month);
        assertEquals(300000L, result.budgets.get(0).amountCents);
    }
}

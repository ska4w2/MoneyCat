package io.github.localledger.importing;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import io.github.localledger.model.TransactionType;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class XlsxReaderTest {

    @Test
    public void readsSharedStringsInlineStringsAndExcelDate() throws Exception {
        List<List<String>> rows = XlsxReader.read(sampleXlsx(), 20_000);

        assertEquals(3, rows.size());
        assertEquals("微信支付账单明细", rows.get(0).get(0));
        assertEquals("交易时间", rows.get(1).get(0));
        assertEquals("金额(元)", rows.get(1).get(1));
        assertEquals("2026-01-02 03:04:05", rows.get(2).get(0));
        assertEquals("20", rows.get(2).get(1));
        assertEquals("测试商户", rows.get(2).get(2));
        assertEquals("支出", rows.get(2).get(3));
        assertEquals("wx-order-1", rows.get(2).get(6));
    }

    @Test
    public void parsedRowsBecomeWechatXlsxTransactions() throws Exception {
        List<List<String>> rows = XlsxReader.read(sampleXlsx(), 20_000);
        ParseResult result = OfficialBillParser.parseXlsx(rows, "微信支付账单.xlsx");

        assertEquals(ImportFormat.WECHAT_XLSX, result.format);
        assertEquals(1, result.candidates.size());
        assertEquals(2000L, result.candidates.get(0).transaction.amountCents.longValue());
        assertEquals(TransactionType.EXPENSE, result.candidates.get(0).transaction.type);
        assertEquals("import:wx:wx-order-1", result.candidates.get(0).sourceSessionId());
    }

    @Test
    public void recognizesAlipayXlsxHeader() {
        List<List<String>> rows = java.util.Arrays.asList(
                java.util.Collections.singletonList("支付宝交易记录明细"),
                java.util.Arrays.asList("交易时间", "交易分类", "交易对方", "收/支",
                        "金额", "交易订单号", "交易状态"),
                java.util.Arrays.asList("2026-01-02 03:04:05", "餐饮美食", "测试餐厅",
                        "支出", "20.00", "ali-order-1", "交易成功"));
        ParseResult result = OfficialBillParser.parseXlsx(rows, "支付宝账单.xlsx");

        assertEquals(ImportFormat.ALIPAY_XLSX, result.format);
        assertEquals(1, result.candidates.size());
        assertEquals("com.eg.android.AlipayGphone",
                result.candidates.get(0).transaction.packageName);
        assertEquals("import:ali:ali-order-1", result.candidates.get(0).sourceSessionId());
    }

    private static byte[] sampleXlsx() throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            put(zip, "[Content_Types].xml",
                    "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                            + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                            + "<Default Extension=\"xml\" ContentType=\"application/xml\"/>"
                            + "<Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>"
                            + "<Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>"
                            + "</Types>");
            put(zip, "xl/workbook.xml",
                    "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                            + "<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\""
                            + " xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">"
                            + "<sheets><sheet name=\"账单\" sheetId=\"1\" r:id=\"rId1\"/></sheets>"
                            + "</workbook>");
            put(zip, "xl/_rels/workbook.xml.rels",
                    "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                            + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                            + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet1.xml\"/>"
                            + "</Relationships>");
            put(zip, "xl/sharedStrings.xml",
                    "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                            + "<sst xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" count=\"9\" uniqueCount=\"9\">"
                            + "<si><t>微信支付账单明细</t></si>"
                            + "<si><t>交易时间</t></si>"
                            + "<si><t>金额(元)</t></si>"
                            + "<si><t>交易对方</t></si>"
                            + "<si><t>收/支</t></si>"
                            + "<si><t>交易类型</t></si>"
                            + "<si><t>当前状态</t></si>"
                            + "<si><t>交易单号</t></si>"
                            + "<si><t>测试商户</t></si>"
                            + "</sst>");
            put(zip, "xl/styles.xml",
                    "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                            + "<styleSheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">"
                            + "<numFmts count=\"1\"><numFmt numFmtId=\"164\" formatCode=\"yyyy-mm-dd hh:mm:ss\"/></numFmts>"
                            + "<cellXfs count=\"2\"><xf numFmtId=\"0\"/><xf numFmtId=\"164\" applyNumberFormat=\"1\"/></cellXfs>"
                            + "</styleSheet>");
            double serial = excelSerial(LocalDateTime.of(2026, 1, 2, 3, 4, 5));
            put(zip, "xl/worksheets/sheet1.xml",
                    "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                            + "<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">"
                            + "<sheetData>"
                            + "<row r=\"1\"><c r=\"A1\" t=\"s\"><v>0</v></c></row>"
                            + "<row r=\"2\">"
                            + "<c r=\"A2\" t=\"s\"><v>1</v></c>"
                            + "<c r=\"B2\" t=\"s\"><v>2</v></c>"
                            + "<c r=\"C2\" t=\"s\"><v>3</v></c>"
                            + "<c r=\"D2\" t=\"s\"><v>4</v></c>"
                            + "<c r=\"E2\" t=\"s\"><v>5</v></c>"
                            + "<c r=\"F2\" t=\"s\"><v>6</v></c>"
                            + "<c r=\"G2\" t=\"s\"><v>7</v></c>"
                            + "</row>"
                            + "<row r=\"3\">"
                            + "<c r=\"A3\" s=\"1\"><v>" + serial + "</v></c>"
                            + "<c r=\"B3\"><v>20.00</v></c>"
                            + "<c r=\"C3\" t=\"s\"><v>8</v></c>"
                            + "<c r=\"D3\" t=\"inlineStr\"><is><t>支出</t></is></c>"
                            + "<c r=\"E3\" t=\"inlineStr\"><is><t>商户消费</t></is></c>"
                            + "<c r=\"F3\" t=\"inlineStr\"><is><t>支付成功</t></is></c>"
                            + "<c r=\"G3\" t=\"inlineStr\"><is><t>wx-order-1</t></is></c>"
                            + "</row>"
                            + "</sheetData></worksheet>");
        }
        return bytes.toByteArray();
    }

    private static double excelSerial(LocalDateTime value) {
        long seconds = Duration.between(LocalDateTime.of(1899, 12, 30, 0, 0), value).getSeconds();
        return seconds / 86400.0;
    }

    private static void put(ZipOutputStream zip, String name, String value) throws Exception {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(value.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }
}

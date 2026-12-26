package io.github.localledger.importing;

import org.json.JSONObject;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Currency;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import io.github.localledger.config.RuleConfig;
import io.github.localledger.model.CaptureChannel;
import io.github.localledger.model.ChannelStatus;
import io.github.localledger.model.PendingReason;
import io.github.localledger.model.SourceSnapshot;
import io.github.localledger.model.Transaction;
import io.github.localledger.model.TransactionStatus;
import io.github.localledger.model.TransactionType;
import io.github.localledger.util.Sanitizer;

/**
 * 新导入器：性质、分类、账户方向和统计选择分开读取。官方微信/支付宝的固定报表
 * 使用内置 profile 推断内部转账，只有独立字段或可证明的账户关系才标转账。
 */
public final class LedgerImportParser {
    private static final List<String> TIME = Arrays.asList("交易时间", "交易日期", "日期", "时间", "记账时间", "发生时间", "入账时间");
    private static final List<String> AMOUNT = Arrays.asList("金额(元)", "金额", "交易金额", "发生额", "交易发生额");
    private static final List<String> DEBIT = Arrays.asList("借方金额", "借方发生额", "支出金额", "出账金额");
    private static final List<String> CREDIT = Arrays.asList("贷方金额", "贷方发生额", "收入金额", "入账金额");
    private static final List<String> DIRECTION = Arrays.asList("收/支", "收支", "收支方向", "收入/支出", "资金方向", "借贷标志", "借贷");
    private static final List<String> NATURE = Arrays.asList("交易性质", "资金性质", "账务类型", "业务性质", "收支性质");
    private static final List<String> CATEGORY = Arrays.asList("分类", "交易分类", "消费分类", "消费类别", "类别", "场景", "交易类别");
    private static final List<String> COUNTERPARTY = Arrays.asList("交易对方", "对方", "商户", "交易商户", "对方名称", "收款方", "付款方", "户名");
    private static final List<String> DESCRIPTION = Arrays.asList("商品", "商品说明", "说明", "摘要", "用途", "交易说明");
    private static final List<String> REMARK = Arrays.asList("备注", "交易备注");
    private static final List<String> ACCOUNT = Arrays.asList("账户", "交易账户", "本方账户", "账户名", "支付方式", "资金来源", "资金去向");
    private static final List<String> FROM = Arrays.asList("转出账户", "付款账户", "转出方账户", "转出方", "from_account");
    private static final List<String> TO = Arrays.asList("转入账户", "收款账户", "转入方账户", "转入方", "to_account");
    private static final List<String> SERIAL = Arrays.asList("交易单号", "交易订单号", "订单号", "交易流水号", "流水号", "业务单号", "交易号");
    private static final List<String> STATUS = Arrays.asList("当前状态", "交易状态", "状态");
    private static final List<String> CURRENCY = Arrays.asList("币种", "货币", "货币代码");
    private static final List<String> FEE = Arrays.asList("手续费", "费用", "交易手续费");
    private static final List<String> TYPE = Arrays.asList("交易类型", "类型", "业务类型", "交易子类型", "细分类型");
    private static final List<String> STATS = Arrays.asList("是否计入统计", "计入收支统计", "计入统计", "统计");
    private static final List<String> BALANCE = Arrays.asList("余额", "账户余额");

    private static final DateTimeFormatter[] DATE_TIME = {
            DateTimeFormatter.ofPattern("yyyy-M-d H:mm:ss", Locale.US),
            DateTimeFormatter.ofPattern("yyyy-M-d H:mm", Locale.US),
            DateTimeFormatter.ofPattern("yyyy/M/d H:mm:ss", Locale.US),
            DateTimeFormatter.ofPattern("yyyy/M/d H:mm", Locale.US),
            DateTimeFormatter.ofPattern("yyyy-M-d'T'H:mm:ss", Locale.US),
            DateTimeFormatter.ofPattern("yyyy-M-d", Locale.US),
            DateTimeFormatter.ofPattern("yyyy/M/d", Locale.US)
    };

    private LedgerImportParser() {}

    public static ParseResult parseCsv(List<List<String>> rows, String fileName) {
        List<RawSheet> sheets = new ArrayList<>();
        sheets.add(new RawSheet("CSV", rows, rowNumbers(rows), new ArrayList<Boolean>()));
        return parse(sheets, fileName, false);
    }

    public static ParseResult parseWorkbook(XlsxWorkbookReader.Workbook workbook, String fileName) {
        List<RawSheet> sheets = new ArrayList<>();
        for (XlsxWorkbookReader.Sheet sheet : workbook.sheets) {
            sheets.add(new RawSheet(sheet.name, sheet.rows, sheet.rowNumbers, sheet.hiddenRows));
        }
        return parse(sheets, fileName, true);
    }

    private static List<Integer> rowNumbers(List<List<String>> rows) {
        List<Integer> result = new ArrayList<>();
        for (int i = 0; i < rows.size(); i++) result.add(i + 1);
        return result;
    }

    private static final class RawSheet {
        final String name;
        final List<List<String>> rows;
        final List<Integer> numbers;
        final List<Boolean> hidden;
        RawSheet(String name, List<List<String>> rows, List<Integer> numbers, List<Boolean> hidden) {
            this.name = name == null ? "工作表" : name;
            this.rows = rows == null ? new ArrayList<>() : rows;
            this.numbers = numbers == null ? new ArrayList<>() : numbers;
            this.hidden = hidden == null ? new ArrayList<>() : hidden;
        }
        int number(int rowIndex) {
            return rowIndex >= 0 && rowIndex < numbers.size() && numbers.get(rowIndex) != null
                    ? numbers.get(rowIndex) : rowIndex + 1;
        }
        boolean isHidden(int rowIndex) {
            return rowIndex >= 0 && rowIndex < hidden.size() && Boolean.TRUE.equals(hidden.get(rowIndex));
        }
    }

    private static ParseResult parse(List<RawSheet> sheets, String fileName, boolean xlsx) {
        List<ImportRow> candidates = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        List<String> notes = new ArrayList<>();
        ImportFormat format = null;
        int ignored = 0;
        int headers = 0;
        boolean anySheet = false;
        long tempId = 1_000_000_000L;
        for (RawSheet sheet : sheets) {
            anySheet = true;
            int header = findHeader(sheet.rows);
            if (header < 0) continue;
            ColumnMap map = ColumnMap.from(sheet.rows.get(header));
            if (format == null) format = detectFormat(sheet.rows.subList(0, Math.min(sheet.rows.size(), header + 1)), fileName, xlsx, map);
            headers++;
            int rowsAfter = 0;
            for (int i = header + 1; i < sheet.rows.size(); i++) {
                List<String> row = sheet.rows.get(i);
                if (isEmpty(row)) continue;
                if (isHeader(row)) { ignored++; continue; }
                rowsAfter++;
                try {
                    Parsed parsed = parseRow(row, map, format, sheet.name, sheet.number(i),
                            sheet.isHidden(i), fileName);
                    if (parsed == null) { ignored++; continue; }
                    for (Transaction t : parsed.transactions) t.id = tempId++;
                    candidates.addAll(parsed.rows);
                } catch (IllegalArgumentException ex) {
                    errors.add(sheet.name + " 第 " + sheet.number(i) + " 行：" + ex.getMessage());
                }
            }
            if (rowsAfter == 0) notes.add("工作表「" + sheet.name + "」未找到交易行");
        }
        if (!anySheet || headers == 0) {
            return new ParseResult(ImportFormat.UNKNOWN, new ArrayList<>(), 0,
                    java.util.Collections.singletonList("未找到账单表头（至少需要日期 + 金额，或日期 + 借方/贷方金额）"));
        }
        if (format == null) format = xlsx ? ImportFormat.GENERIC_XLSX : ImportFormat.GENERIC_CSV;
        ParseResult result = new ParseResult(format, candidates, ignored, errors);
        result.fileName = fileName == null ? "" : fileName;
        result.warnings.addAll(notes);
        result.warnings.add("工作表 " + headers + " 个；临时关联将在预览阶段确认");
        int paired = pairTransfers(result);
        if (paired > 0) result.warnings.add("已按金额、时间和账户配对 " + paired + " 组转账");
        return result;
    }

    private static int pairTransfers(ParseResult result) {
        List<ImportRow> remove = new ArrayList<>();
        int paired = 0;
        for (ImportRow out : result.candidates) {
            Transaction a = out.transaction;
            if (a.type != TransactionType.TRANSFER || !"UNPAIRED".equals(a.pairState)
                    || a.fromAccountHint == null || a.fromAccountHint.isEmpty()
                    || a.toAccountHint != null && !a.toAccountHint.isEmpty()) continue;
            List<ImportRow> matches = new ArrayList<>();
            for (ImportRow in : result.candidates) {
                if (in == out || remove.contains(in)) continue;
                Transaction b = in.transaction;
                if (b.type != TransactionType.TRANSFER || !"UNPAIRED".equals(b.pairState)
                        || b.toAccountHint == null || b.toAccountHint.isEmpty()
                        || b.fromAccountHint != null && !b.fromAccountHint.isEmpty()) continue;
                if (a.amountCents == null || b.amountCents == null || !a.amountCents.equals(b.amountCents)
                        || !safe(a.currency).equalsIgnoreCase(safe(b.currency))) continue;
                if (Math.abs(a.eventTime - b.eventTime) > 3L * 24 * 3600 * 1000) continue;
                if (a.fromAccountHint.equals(b.toAccountHint)) continue;
                matches.add(in);
            }
            if (matches.size() != 1) continue;
            ImportRow in = matches.get(0);
            a.toAccountHint = in.transaction.toAccountHint;
            a.transferScope = "INTERNAL";
            a.transferDirection = Transaction.TRANSFER_INTERNAL;
            a.pairState = "PAIRED";
            a.excludeFromStats = true;
            a.statsReason = "导入：成对内部转账，只记一次余额";
            a.pendingReasons.remove(PendingReason.AMBIGUOUS_TRANSFER);
            if (a.pendingReasons.isEmpty()) a.status = TransactionStatus.CONFIRMED;
            out.sources.addAll(in.sources);
            remove.add(in);
            paired++;
        }
        result.candidates.removeAll(remove);
        return paired;
    }

    private static Parsed parseRow(List<String> row, ColumnMap map, ImportFormat format,
                                   String sheet, int rowNo, boolean hidden, String fileName) {
        String timeText = cell(row, map.time);
        if (timeText.isEmpty()) throw new IllegalArgumentException("日期缺失");
        long eventTime = parseTime(timeText);
        Money money = money(row, map);
        if (money == null) throw new IllegalArgumentException("金额缺失或无法识别");
        String direction = cell(row, map.direction);
        String explicitNature = cell(row, map.nature);
        String typeText = cell(row, map.type);
        String status = cell(row, map.status);
        String categoryText = cell(row, map.category);
        String accountText = cleanAccountHint(cell(row, map.account));
        String fromText = cleanAccountHint(cell(row, map.from));
        String toText = cleanAccountHint(cell(row, map.to));
        String counterparty = cleanText(cell(row, map.counterparty), 40);
        String desc = cleanText(cell(row, map.description), 220);
        String remark = cleanText(cell(row, map.remark), 220);
        String serial = cell(row, map.serial);
        String currency = currency(cell(row, map.currency), cell(row, map.amount));
        String text = lower(typeText) + " " + lower(status) + " " + lower(categoryText);
        boolean closed = containsAny(text, "交易关闭", "已关闭", "支付失败", "交易失败", "已撤销", "已取消");
        boolean refundText = containsAny(text, "退款", "退还", "冲正");
        boolean incomeDir = containsAny(lower(direction), "收入", "入账", "贷", "credit");
        boolean expenseDir = containsAny(lower(direction), "支出", "出账", "借", "debit");
        if (closed && !refundText) return null;

        TransactionType type;
        String scope = "";
        String pair = "";
        String reason = "";
        boolean excluded = false;
        boolean internalProfile = false;
        if (!explicitNature.isEmpty()) {
            type = nature(explicitNature);
        } else if (refundText && (incomeDir || direction.equals("/") || containsAny(lower(typeText), "退款", "退还", "冲正"))) {
            type = TransactionType.REFUND;
        } else if (containsAny(lower(typeText), "信用卡还款", "偿还", "零钱提现", "零钱充值", "余额宝", "零钱通", "理财通")) {
            type = TransactionType.TRANSFER;
            internalProfile = true;
        } else if (containsAny(lower(typeText), "转账")) {
            type = TransactionType.TRANSFER;
        } else if (containsAny(lower(explicitNature), "调整", "校准")) {
            type = TransactionType.ADJUSTMENT;
        } else if (incomeDir) {
            type = TransactionType.INCOME;
        } else if (expenseDir) {
            type = TransactionType.EXPENSE;
        } else if (money.negative) {
            type = TransactionType.EXPENSE;
        } else {
            type = TransactionType.UNKNOWN;
        }
        if (type == TransactionType.UNKNOWN) {
            excluded = true;
            reason = "导入：性质不明，未计入";
        }

        String wallet = walletHint(format);
        if (type == TransactionType.TRANSFER) {
            if (internalProfile || (!fromText.isEmpty() && !toText.isEmpty())) {
                scope = "INTERNAL";
                if (containsAny(lower(typeText), "零钱提现", "提现")) {
                    fromText = fromText.isEmpty() ? wallet : fromText;
                    toText = toText.isEmpty() ? accountText : toText;
                } else if (containsAny(lower(typeText), "零钱充值", "充值")) {
                    fromText = fromText.isEmpty() ? accountText : fromText;
                    toText = toText.isEmpty() ? wallet : toText;
                } else if (containsAny(lower(typeText), "信用卡还款", "偿还")) {
                    fromText = fromText.isEmpty() ? (accountText.isEmpty() ? wallet : accountText) : fromText;
                    toText = toText.isEmpty() && !counterparty.isEmpty() ? counterparty + "信用卡" : toText;
                }
                type = TransactionType.TRANSFER;
                excluded = true;
                reason = "导入：内部转账默认不计收支";
                if (!fromText.isEmpty() && !toText.isEmpty()) {
                    pair = "PAIRED";
                } else {
                    pair = "UNPAIRED";
                    excluded = true;
                    reason = "导入：单边转账待配对，未计入";
                }
            } else if (!(isWeChat(format) || isAlipay(format)) && fromText.isEmpty() && toText.isEmpty()) {
                pair = "UNPAIRED";
                excluded = true;
                reason = "导入：缺少转账双方账户，待配对";
            } else {
                scope = "EXTERNAL";
                if (!fromText.isEmpty()) { pair = "UNPAIRED"; excluded = true; }
                if (!toText.isEmpty()) { pair = "UNPAIRED"; excluded = true; }
                if (incomeDir || money.negative == false && direction.isEmpty() && !expenseDir) {
                    excluded = true;
                    reason = "导入：外部转入不计支出";
                }
            }
        }
        if (type == TransactionType.ADJUSTMENT) {
            excluded = true;
            reason = "导入：调整项默认不计收支";
        }
        String statsCell = lower(cell(row, map.stats));
        if (!statsCell.isEmpty()) {
            if (containsAny(statsCell, "否", "false", "exclude", "不计", "0")) {
                excluded = true; reason = "导入：明确不计入统计";
            } else if (containsAny(statsCell, "是", "true", "include", "计入", "1")) {
                excluded = false; reason = "导入：明确计入统计";
                if (type == TransactionType.TRANSFER && "UNPAIRED".equals(pair)) {
                    // 不能把尚未配对的转账计成支出。
                    excluded = true; reason = "导入：单边转账待配对";
                }
            }
        }

        Transaction t = new Transaction();
        t.type = type == null ? TransactionType.UNKNOWN : type;
        t.subType = cleanText(typeText, 40);
        t.amountCents = money.cents;
        t.currency = currency;
        t.merchant = counterparty;
        t.packageName = isWeChat(format) ? "com.tencent.mm" : isAlipay(format) ? "com.eg.android.AlipayGphone" : "";
        t.category = normalizeCategory(categoryText);
        t.originalCategory = categoryText;
        if (t.type == TransactionType.TRANSFER && t.category.isEmpty()) {
            t.category = "转账";
            t.classificationSource = "DEFAULT";
        } else if (t.type == TransactionType.ADJUSTMENT && t.category.isEmpty()) {
            t.category = "其他";
            t.classificationSource = "DEFAULT";
        }
        t.eventTime = eventTime;
        t.captureChannel = CaptureChannel.IMPORT;
        t.channelStatus = ChannelStatus.SUCCESS;
        t.confidence = 0.9;
        t.ruleVersion = RuleConfig.RULE_VERSION;
        t.note = desc;
        t.sourceRaw = Sanitizer.summarize(joinNonEmpty(typeText, direction, status), 160);
        t.externalTxnNo = serial;
        t.accountHint = accountText;
        t.fromAccountHint = fromText;
        t.toAccountHint = toText;
        t.transferDirection = scope.equals("INTERNAL") ? Transaction.TRANSFER_INTERNAL
                : type == TransactionType.TRANSFER ? (incomeDir || (fromText.isEmpty() && !toText.isEmpty()) ? Transaction.TRANSFER_IN : Transaction.TRANSFER_OUT)
                : type == TransactionType.ADJUSTMENT ? (money.negative ? Transaction.TRANSFER_OUT : Transaction.TRANSFER_IN) : "";
        t.transferScope = scope;
        t.pairState = pair;
        t.excludeFromStats = excluded;
        t.statsReason = reason;
        if (t.category.isEmpty()) t.classificationSource = "IMPORT";
        else if (!"DEFAULT".equals(t.classificationSource)) t.classificationSource = "EXPLICIT";
        t.refundPolicy = "LINK";
        if (t.type == TransactionType.REFUND) {
            t.status = TransactionStatus.REFUND_UNLINKED;
            t.pendingReasons.add(PendingReason.REFUND_UNLINKED);
            t.statsReason = "导入：退款待关联原支出";
        } else if (t.category.isEmpty()) {
            t.status = TransactionStatus.PENDING;
            t.pendingReasons.add(PendingReason.UNKNOWN_CATEGORY);
            t.excludeFromStats = true;
            t.statsReason = "导入：分类待确认，暂不计入统计";
        } else {
            t.status = TransactionStatus.CONFIRMED;
        }
        if ("UNPAIRED".equals(pair)) {
            t.status = TransactionStatus.PENDING;
            t.pendingReasons.add(PendingReason.AMBIGUOUS_TRANSFER);
        }
        if (t.type == TransactionType.UNKNOWN) {
            t.status = TransactionStatus.PENDING;
            t.pendingReasons.add(PendingReason.UNKNOWN_NATURE);
        }
        if (t.type == TransactionType.TRANSFER && scope.equals("INTERNAL") && "PAIRED".equals(pair)
                && (fromText.isEmpty() || toText.isEmpty())) {
            t.status = TransactionStatus.PENDING;
            t.pendingReasons.add(PendingReason.MISSING_ACCOUNT);
        }
        t.currency = currency;
        if (!"CNY".equalsIgnoreCase(currency)) {
            t.status = TransactionStatus.PENDING;
            t.excludeFromStats = true;
            t.statsReason = "导入：保留原币种，外币暂不混入人民币统计";
            if (!t.pendingReasons.contains(PendingReason.MANUAL_REVIEW)) t.pendingReasons.add(PendingReason.MANUAL_REVIEW);
        }
        t.createdAt = System.currentTimeMillis();
        t.updatedAt = t.createdAt;

        JSONObject meta = new JSONObject();
        try {
            meta.put("importer", "ledger_v2");
            meta.put("format", format.name());
            meta.put("order_no", serial);
            meta.put("direction", direction);
            meta.put("original_type", typeText);
            meta.put("status", status);
            meta.put("original_category", categoryText);
            meta.put("sheet", sheet);
            meta.put("row", rowNo);
            meta.put("hidden", hidden);
        } catch (org.json.JSONException ignoredJson) { }

        String sessionId = serial.isEmpty() ? "" : "import:"
                + (isWeChat(format) ? "wx:" : isAlipay(format) ? "ali:" : "bill:") + serial;
        t.dedupFingerprint = v2Fingerprint(t, format);
        String rawSummary = t.sourceRaw;
        SourceSnapshot source = new SourceSnapshot(CaptureChannel.IMPORT, ChannelStatus.SUCCESS,
                t.packageName, t.amountCents, counterparty, eventTime, null, 0.9, rawSummary,
                Sanitizer.sha256Hex(rawSummary), null, meta.toString(), sessionId, false);
        ImportRow importRow = new ImportRow(t, java.util.Collections.singletonList(source),
                sessionId.isEmpty() ? t.dedupFingerprint : sessionId);
        importRow.sheetName = sheet;
        importRow.sourceRow = rowNo;
        importRow.hidden = hidden;
        importRow.classificationSource = "IMPORT";

        List<ImportRow> list = new ArrayList<>();
        list.add(importRow);
        Long fee = parseCents(cell(row, map.fee));
        if (fee != null && fee > 0) {
            Transaction f = new Transaction();
            f.type = TransactionType.EXPENSE;
            f.subType = "手续费";
            f.amountCents = fee;
            f.currency = currency;
            f.merchant = counterparty;
            f.packageName = t.packageName;
            f.category = "其他";
            f.originalCategory = "手续费";
            f.eventTime = eventTime;
            f.captureChannel = CaptureChannel.IMPORT;
            f.channelStatus = ChannelStatus.SUCCESS;
            f.confidence = 0.9;
            f.note = "手续费（本金另记；配对/关联源：" + (serial.isEmpty() ? "无流水号" : serial) + "）";
            f.externalTxnNo = serial.isEmpty() ? "" : serial + ":fee";
            f.accountHint = accountText;
            f.excludeFromStats = false;
            f.statsReason = "导入：手续费单独计入支出";
            f.classificationSource = "DEFAULT";
            f.createdAt = t.createdAt;
            f.updatedAt = t.updatedAt;
            f.status = TransactionStatus.CONFIRMED;
            f.id = 0;
            f.dedupFingerprint = v2Fingerprint(f, format);
            SourceSnapshot fs = new SourceSnapshot(CaptureChannel.IMPORT, ChannelStatus.SUCCESS,
                    f.packageName, fee, counterparty, eventTime, null, 0.9, "手续费", "", null,
                    meta.toString(), "", false);
            ImportRow fr = new ImportRow(f, java.util.Collections.singletonList(fs), f.dedupFingerprint);
            fr.sheetName = sheet; fr.sourceRow = rowNo; fr.hidden = hidden;
            list.add(fr);
        }
        return new Parsed(list);
    }

    private static final class Parsed {
        final List<ImportRow> rows = new ArrayList<>();
        final List<Transaction> transactions = new ArrayList<>();
        Parsed(List<ImportRow> rows) { this.rows.addAll(rows); for (ImportRow r : rows) transactions.add(r.transaction); }
    }

    private static class Money {
        final long cents; final boolean negative;
        Money(long cents, boolean negative) { this.cents = cents; this.negative = negative; }
    }

    private static Money money(List<String> row, ColumnMap map) {
        String raw = cell(row, map.amount);
        String debit = cell(row, map.debit);
        String credit = cell(row, map.credit);
        if (!debit.isEmpty() || !credit.isEmpty()) {
            Long d = parseCents(debit), c = parseCents(credit);
            if ((d == null || d == 0) && (c == null || c == 0)) return null;
            if (d != null && d != 0 && c != null && c != 0) throw new IllegalArgumentException("借方和贷方同时有金额");
            return new Money(d != null && d != 0 ? Math.abs(d) : Math.abs(c), !(d != null && d != 0));
        }
        if (raw.isEmpty()) return null;
        String s = raw.replace(" ", "").replace("　", "").trim();
        boolean paren = (s.startsWith("(") && s.endsWith(")")) || (s.startsWith("（") && s.endsWith("）"));
        if (paren) s = s.substring(1, s.length() - 1);
        s = s.replace("¥", "").replace("￥", "").replace("$", "").replace(",", "")
                .replace("，", "").replace("元", "").replace("CNY", "").replace("RMB", "").trim();
        boolean negative = paren;
        if (s.startsWith("-")) { negative = !negative; s = s.substring(1).trim(); }
        else if (s.startsWith("+")) s = s.substring(1).trim();
        try {
            BigDecimal b = new BigDecimal(s).movePointRight(2);
            long cents = b.longValueExact();
            if (cents < 0) { negative = !negative; cents = -cents; }
            if (cents == 0) return null;
            return new Money(cents, negative);
        } catch (RuntimeException ex) {
            throw new IllegalArgumentException("金额无法识别：" + raw);
        }
    }

    private static Long parseCents(String raw) {
        if (raw == null || raw.trim().isEmpty() || "/".equals(raw.trim()) || "—".equals(raw.trim())) return null;
        try { return money(java.util.Collections.singletonList(raw), mapAmountOnly()).cents; }
        catch (RuntimeException ex) { return null; }
    }
    private static ColumnMap mapAmountOnly() { ColumnMap m = new ColumnMap(); m.amount = 0; return m; }

    private static String currency(String raw, String amountText) {
        String v = raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
        if (v.equals("CNY") || v.equals("RMB") || v.equals("元") || v.equals("人民币") || v.isEmpty()) {
            if (v.isEmpty()) {
                if (amountText != null && amountText.contains("$")) return "USD";
                if (amountText != null && amountText.contains("€")) return "EUR";
                if (amountText != null && amountText.contains("HK$")) return "HKD";
            }
            return "CNY";
        }
        try { Currency u = Currency.getInstance(v); return u.getCurrencyCode(); }
        catch (RuntimeException ex) { return v; }
    }

    private static TransactionType nature(String raw) {
        String v = lower(raw).replace(" ", "");
        if (containsAny(v, "income", "收入", "入账", "credit")) return TransactionType.INCOME;
        if (containsAny(v, "expense", "支出", "出账", "debit")) return TransactionType.EXPENSE;
        if (containsAny(v, "transfer", "转账", "调拨", "内部转")) return TransactionType.TRANSFER;
        if (containsAny(v, "refund", "退款", "冲正", "退还")) return TransactionType.REFUND;
        if (containsAny(v, "adjust", "调整", "校准")) return TransactionType.ADJUSTMENT;
        return TransactionType.UNKNOWN;
    }

    private static String walletHint(ImportFormat format) {
        if (isWeChat(format)) return "微信零钱";
        if (isAlipay(format)) return "支付宝余额";
        return "";
    }

    private static String normalizeCategory(String raw) {
        String v = raw == null ? "" : raw.trim();
        if (v.isEmpty() || "/".equals(v) || "未分类".equals(v)) return "";
        String[] names = {"餐饮", "交通", "购物", "居住", "医疗", "教育", "娱乐", "人情", "转账", "其他"};
        for (String name : names) if (v.contains(name)) return name;
        if (containsAny(v, "美食", "饮食", "餐费")) return "餐饮";
        if (containsAny(v, "出行", "打车", "公交", "地铁")) return "交通";
        if (containsAny(v, "日用", "百货", "衣服", "服饰")) return "购物";
        if (containsAny(v, "房租", "物业", "水费", "电费", "话费")) return "居住";
        if (containsAny(v, "药品", "药店", "诊所")) return "医疗";
        if (containsAny(v, "学费", "培训", "书店")) return "教育";
        if (containsAny(v, "电影", "游戏", "娱乐")) return "娱乐";
        if (containsAny(v, "红包", "礼物")) return "人情";
        return v;
    }

    private static String cleanAccountHint(String raw) {
        String v = raw == null ? "" : raw.trim();
        if (v.isEmpty() || "/".equals(v)) return "";
        v = v.replace(' ', ' ').replace('　', ' ');
        v = v.replaceAll("[（(]\\s*\\d{2,}\\s*[)）]", "").replaceAll("\\s+", " ").trim();
        if (v.equals("零钱") || v.equals("零钱通")) return "微信零钱";
        if (v.equals("余额") || v.equals("支付宝")) return "支付宝余额";
        if (v.equals("花呗")) return "花呗";
        return v;
    }

    private static String v2Fingerprint(Transaction t, ImportFormat format) {
        String basis = (isWeChat(format) ? "wx" : isAlipay(format) ? "ali" : "bill")
                + "|" + safe(t.accountHint) + "|" + safe(t.fromAccountHint) + "|" + safe(t.toAccountHint)
                + "|" + t.eventTime + "|" + t.amountCents + "|" + t.currency
                + "|" + Sanitizer.normalizeMerchant(t.merchant) + "|" + safe(t.externalTxnNo);
        return Sanitizer.sha256Hex(basis);
    }

    private static long parseTime(String raw) {
        String text = raw == null ? "" : raw.trim();
        if (text.isEmpty()) throw new IllegalArgumentException("日期缺失");
        if (text.matches("[0-9]+(\\.[0-9]+)?")) {
            try {
                double serial = Double.parseDouble(text);
                if (serial > 20000 && serial < 80000) {
                    long whole = (long) Math.floor(serial);
                    long seconds = Math.round((serial - whole) * 86400d);
                    LocalDateTime d = LocalDate.of(1899, 12, 30).plusDays(whole).atStartOfDay().plusSeconds(seconds);
                    return d.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
                }
            } catch (RuntimeException ignored) { }
        }
        text = text.replace('年', '-').replace('月', '-').replace("日", "").replace('：', ':').trim();
        for (DateTimeFormatter f : DATE_TIME) {
            try {
                if (f.toString().contains("H")) return LocalDateTime.parse(text, f).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
                return LocalDate.parse(text, f).atTime(LocalTime.MIDNIGHT).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
            } catch (DateTimeParseException ignored) { }
        }
        throw new IllegalArgumentException("日期无法识别：" + raw);
    }

    private static int findHeader(List<List<String>> rows) {
        int best = -1, score = -1;
        for (int i = 0; i < Math.min(rows.size(), 80); i++) {
            ColumnMap m = ColumnMap.from(rows.get(i));
            if (m.time >= 0 && (m.amount >= 0 || m.debit >= 0 || m.credit >= 0)) {
                int s = m.score();
                if (s > score) { score = s; best = i; }
            }
        }
        return best;
    }

    private static boolean isHeader(List<String> row) {
        String joined = lower(String.join(" ", row == null ? java.util.Collections.emptyList() : row));
        return joined.contains("交易时间") || joined.contains("交易日期") || joined.contains("记账时间");
    }

    private static ImportFormat detectFormat(List<List<String>> rows, String hint, boolean xlsx, ColumnMap map) {
        StringBuilder head = new StringBuilder();
        for (int i = 0; i < Math.min(rows.size(), 20); i++) for (String c : rows.get(i)) head.append(c).append(' ');
        String text = head.toString(), h = lower(hint == null ? "" : hint);
        boolean wechat = text.contains("微信") || h.contains("微信") || h.contains("wechat");
        boolean alipay = text.contains("支付宝") || h.contains("支付宝") || h.contains("alipay");
        if (wechat) return xlsx ? ImportFormat.WECHAT_XLSX : ImportFormat.WECHAT_CSV;
        if (alipay) return xlsx ? ImportFormat.ALIPAY_XLSX : ImportFormat.ALIPAY_CSV;
        if (map != null && map.type >= 0 && text.contains("交易分类")) return xlsx ? ImportFormat.ALIPAY_XLSX : ImportFormat.ALIPAY_CSV;
        if (map != null && map.type >= 0 && text.contains("交易类型")) return xlsx ? ImportFormat.WECHAT_XLSX : ImportFormat.WECHAT_CSV;
        return xlsx ? ImportFormat.GENERIC_XLSX : ImportFormat.GENERIC_CSV;
    }

    private static boolean isWeChat(ImportFormat f) { return f == ImportFormat.WECHAT_CSV || f == ImportFormat.WECHAT_XLSX; }
    private static boolean isAlipay(ImportFormat f) { return f == ImportFormat.ALIPAY_CSV || f == ImportFormat.ALIPAY_XLSX; }

    private static String cell(List<String> row, int i) { return row != null && i >= 0 && i < row.size() && row.get(i) != null ? row.get(i).trim() : ""; }
    private static boolean isEmpty(List<String> row) { if (row == null) return true; for (String s : row) if (s != null && !s.trim().isEmpty()) return false; return true; }
    private static String cleanText(String s, int max) { String v = s == null ? "" : s.replaceAll("\s+", " ").trim(); return v.length() > max ? v.substring(0, max) : v; }
    private static String lower(String s) { return s == null ? "" : s.toLowerCase(Locale.ROOT).replace("（", "(").replace("）", ")"); }
    private static boolean containsAny(String text, String... keys) { if (text == null) return false; for (String k : keys) if (text.contains(k)) return true; return false; }
    private static String safe(String s) { return s == null ? "" : s; }
    private static String joinNonEmpty(String... vals) { StringBuilder b = new StringBuilder(); for (String v : vals) if (v != null && !v.trim().isEmpty()) { if (b.length() > 0) b.append(" | "); b.append(v.trim()); } return b.toString(); }
    private static String normalizeHeader(String v) { return v == null ? "" : lower(v).replace("\ufeff", "").replace(" ", "").replace("_", "").trim(); }

    private static final class ColumnMap {
        int time=-1, amount=-1, debit=-1, credit=-1, direction=-1, nature=-1, category=-1, counterparty=-1, description=-1, remark=-1, account=-1, from=-1, to=-1, serial=-1, status=-1, currency=-1, fee=-1, type=-1, stats=-1, balance=-1;
        static ColumnMap from(List<String> header) {
            ColumnMap m = new ColumnMap(); if (header == null) return m;
            Map<String,Integer> idx = new HashMap<>();
            for (int i=0;i<header.size();i++) idx.put(normalizeHeader(header.get(i)), i);
            m.time=find(idx,TIME); m.amount=find(idx,AMOUNT); m.debit=find(idx,DEBIT); m.credit=find(idx,CREDIT); m.direction=find(idx,DIRECTION); m.nature=find(idx,NATURE); m.category=find(idx,CATEGORY); m.counterparty=find(idx,COUNTERPARTY); m.description=find(idx,DESCRIPTION); m.remark=find(idx,REMARK); m.account=find(idx,ACCOUNT); m.from=find(idx,FROM); m.to=find(idx,TO); m.serial=find(idx,SERIAL); m.status=find(idx,STATUS); m.currency=find(idx,CURRENCY); m.fee=find(idx,FEE); m.type=find(idx,TYPE); m.stats=find(idx,STATS); m.balance=find(idx,BALANCE);
            return m;
        }
        private static int find(Map<String,Integer> idx,List<String> names){ for(String n:names){Integer i=idx.get(normalizeHeader(n)); if(i!=null)return i;} return -1; }
        int score(){ int s=0; if(time>=0)s+=4; if(amount>=0)s+=4; if(debit>=0)s+=2; if(credit>=0)s+=2; for(int i:new int[]{direction,nature,category,counterparty,description,remark,account,from,to,serial,status,currency,fee,type,stats}) if(i>=0)s++; return s; }
    }
}
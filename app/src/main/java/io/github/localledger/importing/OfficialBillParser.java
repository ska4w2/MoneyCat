package io.github.localledger.importing;

import org.json.JSONObject;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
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
import io.github.localledger.util.AmountParser;
import io.github.localledger.util.Fingerprint;
import io.github.localledger.util.Sanitizer;

/**
 * 微信/支付宝官方账单 CSV 解析。按表头定位数据区，不依赖固定列顺序。
 */
public final class OfficialBillParser {
    private static final List<String> TIME = Arrays.asList(
            "交易时间", "交易创建时间", "创建时间", "交易日期", "时间");
    private static final List<String> AMOUNT = Arrays.asList(
            "金额(元)", "金额", "交易金额", "金额（元）");
    private static final List<String> DIRECTION = Arrays.asList(
            "收/支", "收支", "交易方向", "资金方向", "收入/支出");
    private static final List<String> COUNTERPARTY = Arrays.asList(
            "交易对方", "对方", "商户", "交易商户", "对方名称", "收款方");
    private static final List<String> TYPE = Arrays.asList(
            "交易类型", "交易分类", "类型", "业务类型");
    private static final List<String> STATUS = Arrays.asList(
            "当前状态", "交易状态", "状态");
    private static final List<String> ORDER = Arrays.asList(
            "交易单号", "交易订单号", "订单号", "商户单号");
    private static final List<String> REMARK = Arrays.asList(
            "备注", "商品说明", "商品", "交易备注");

    private static final DateTimeFormatter[] DATE_TIME = {
            DateTimeFormatter.ofPattern("yyyy-M-d H:mm:ss", Locale.US),
            DateTimeFormatter.ofPattern("yyyy-M-d H:mm", Locale.US),
            DateTimeFormatter.ofPattern("yyyy/M/d H:mm:ss", Locale.US),
            DateTimeFormatter.ofPattern("yyyy/M/d H:mm", Locale.US),
            DateTimeFormatter.ofPattern("yyyy-M-d", Locale.US),
            DateTimeFormatter.ofPattern("yyyy/M/d", Locale.US)
    };

    private OfficialBillParser() {
    }

    public static ParseResult parse(List<List<String>> rows, String fileNameHint) {
        return parse(rows, fileNameHint, false);
    }

    public static ParseResult parseXlsx(List<List<String>> rows, String fileNameHint) {
        return parse(rows, fileNameHint, true);
    }

    private static ParseResult parse(List<List<String>> rows, String fileNameHint, boolean xlsx) {
        if (rows == null || rows.isEmpty()) {
            return unknown(xlsx ? "XLSX 为空" : "CSV 为空");
        }
        ImportFormat format = detectFormat(rows, fileNameHint, xlsx);
        int headerIndex = -1;
        ColumnMap map = null;
        for (int i = 0; i < Math.min(rows.size(), 60); i++) {
            ColumnMap candidate = ColumnMap.from(rows.get(i));
            if (candidate.time >= 0 && candidate.amount >= 0
                    && candidate.score() > (map == null ? -1 : map.score())) {
                headerIndex = i;
                map = candidate;
            }
        }
        if (headerIndex < 0 || map == null) {
            return unknown("未找到账单表头（至少需要“交易时间”和“金额”列）");
        }
        if (format == ImportFormat.UNKNOWN) {
            if (map.type >= 0 && normalize(rows.get(headerIndex).get(map.type)).contains("分类")) {
                format = xlsx ? ImportFormat.ALIPAY_XLSX : ImportFormat.ALIPAY_CSV;
            } else if (map.type >= 0) {
                format = xlsx ? ImportFormat.WECHAT_XLSX : ImportFormat.WECHAT_CSV;
            }
        }
        if (format == ImportFormat.UNKNOWN) {
            return unknown("无法判断是微信还是支付宝账单；请使用官方导出的 CSV 或 XLSX");
        }

        List<ImportRow> candidates = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        int ignored = 0;
        for (int i = headerIndex + 1; i < rows.size(); i++) {
            List<String> row = rows.get(i);
            if (isEmpty(row)) continue;
            String timeText = cell(row, map.time);
            String amountText = cell(row, map.amount);
            if (timeText.isEmpty() && amountText.isEmpty()) {
                ignored++;
                continue;
            }
            try {
                long eventTime = parseTime(timeText);
                Long amount = AmountParser.parseCents(amountText.replace("¥", "").replace("￥", ""));
                if (amount == null) {
                    errors.add("第 " + (i + 1) + " 行金额无法识别：" + amountText);
                    continue;
                }
                String direction = cell(row, map.direction);
                String typeText = cell(row, map.type);
                String status = cell(row, map.status);
                String merchant = cleanMerchant(cell(row, map.counterparty));
                String remark = cell(row, map.remark);
                String orderNo = cell(row, map.order);
                String rawText = joinNonEmpty(timeText, direction, typeText, merchant, amountText,
                        status, remark, orderNo);
                RawKind kind = classify(direction, typeText, status);
                if (kind.type == null) {
                    ignored++;
                    continue;
                }
                Transaction transaction = new Transaction();
                transaction.type = kind.type;
                transaction.subType = kind.subType;
                transaction.amountCents = Math.abs(amount);
                transaction.merchant = merchant;
                transaction.packageName = isWeChat(format)
                        ? "com.tencent.mm" : "com.eg.android.AlipayGphone";
                transaction.category = "未分类";
                transaction.eventTime = eventTime;
                transaction.pageTime = null;
                transaction.captureChannel = CaptureChannel.IMPORT;
                transaction.channelStatus = ChannelStatus.SUCCESS;
                transaction.confidence = 0.9;
                transaction.status = kind.type == TransactionType.REFUND
                        ? TransactionStatus.REFUND_UNLINKED : TransactionStatus.CONFIRMED;
                if (kind.type == TransactionType.REFUND) {
                    transaction.pendingReasons.add(PendingReason.REFUND_UNLINKED);
                }
                if (kind.type == TransactionType.TRANSFER) {
                    // 官方账单的收支方向是去重/对账的一部分；不凭空推断内部转账。
                    if (direction.contains("支出")) {
                        transaction.transferDirection = Transaction.TRANSFER_OUT;
                    } else if (direction.contains("收入")) {
                        transaction.transferDirection = Transaction.TRANSFER_IN;
                    }
                }
                transaction.ruleVersion = RuleConfig.RULE_VERSION;
                String rawSummary = Sanitizer.summarize(rawText, 500);
                transaction.sourceRaw = rawSummary;
                transaction.dedupFingerprint = Fingerprint.of(transaction);
                transaction.note = "";
                transaction.createdAt = System.currentTimeMillis();
                transaction.updatedAt = transaction.createdAt;

                String sessionId = orderNo.isEmpty() ? "" : "import:"
                        + (isWeChat(format) ? "wx:" : "ali:") + orderNo;
                JSONObject meta = new JSONObject();
                try {
                    meta.put("importer", xlsx ? "official_xlsx" : "official_csv");
                    meta.put("format", format.name());
                    meta.put("order_no", orderNo);
                    meta.put("direction", direction);
                    meta.put("original_type", typeText);
                    meta.put("status", status);
                } catch (org.json.JSONException jsonError) {
                    // Android 的 JSONObject.put 声明受检异常；空对象仍可作为来源元数据。
                }
                SourceSnapshot source = new SourceSnapshot(
                        CaptureChannel.IMPORT,
                        ChannelStatus.SUCCESS,
                        transaction.packageName,
                        transaction.amountCents,
                        merchant,
                        eventTime,
                        null,
                        0.9,
                        rawSummary,
                        Sanitizer.sha256Hex(rawSummary),
                        null,
                        meta.toString(),
                        sessionId,
                        false);
                candidates.add(new ImportRow(transaction,
                        java.util.Collections.singletonList(source), sessionId));
            } catch (DateTimeParseException | IllegalArgumentException ex) {
                errors.add("第 " + (i + 1) + " 行：" + message(ex));
            }
        }
        return new ParseResult(format, candidates, ignored, errors);
    }

    private static ParseResult unknown(String message) {
        return new ParseResult(ImportFormat.UNKNOWN, new ArrayList<>(), 0,
                java.util.Collections.singletonList(message));
    }

    private static ImportFormat detectFormat(List<List<String>> rows, String fileNameHint,
                                             boolean xlsx) {
        String hint = fileNameHint == null ? "" : fileNameHint.toLowerCase(Locale.ROOT);
        StringBuilder head = new StringBuilder();
        for (int i = 0; i < Math.min(rows.size(), 15); i++) {
            for (String cell : rows.get(i)) head.append(cell).append(' ');
        }
        String text = head.toString();
        if (text.contains("微信") || hint.contains("微信") || hint.contains("wechat")) {
            return xlsx ? ImportFormat.WECHAT_XLSX : ImportFormat.WECHAT_CSV;
        }
        if (text.contains("支付宝") || hint.contains("支付宝") || hint.contains("alipay")) {
            return xlsx ? ImportFormat.ALIPAY_XLSX : ImportFormat.ALIPAY_CSV;
        }
        for (int i = 0; i < Math.min(rows.size(), 60); i++) {
            ColumnMap map = ColumnMap.from(rows.get(i));
            if (map.time >= 0 && map.amount >= 0) {
                String header = String.join(" ", rows.get(i)).toLowerCase(Locale.ROOT);
                if (header.contains("交易分类")) {
                    return xlsx ? ImportFormat.ALIPAY_XLSX : ImportFormat.ALIPAY_CSV;
                }
                if (header.contains("交易类型")) {
                    return xlsx ? ImportFormat.WECHAT_XLSX : ImportFormat.WECHAT_CSV;
                }
            }
        }
        return ImportFormat.UNKNOWN;
    }

    private static boolean isWeChat(ImportFormat format) {
        return format == ImportFormat.WECHAT_CSV || format == ImportFormat.WECHAT_XLSX;
    }

    private static RawKind classify(String direction, String typeText, String status) {
        String blob = (safe(typeText) + " " + safe(status)).toLowerCase(Locale.ROOT);
        boolean refund = blob.contains("退款");
        boolean ignore = !refund && (blob.contains("交易关闭") || blob.contains("已关闭")
                || blob.contains("支付失败") || blob.contains("交易失败")
                || blob.contains("已撤销") || blob.contains("已取消")
                || direction.contains("不计"));
        if (ignore) return RawKind.ignore();
        if (refund) return new RawKind(TransactionType.REFUND, "");
        if (blob.contains("还款")) return new RawKind(TransactionType.TRANSFER, "资金流转-还款");
        if (blob.contains("转账") || blob.contains("收款")) {
            return new RawKind(TransactionType.TRANSFER, "转账");
        }
        if (direction.contains("支出")) return new RawKind(TransactionType.EXPENSE, "");
        if (direction.contains("收入")) return new RawKind(TransactionType.INCOME, "");
        if (blob.contains("消费") || blob.contains("扣款")) {
            return new RawKind(TransactionType.EXPENSE, "");
        }
        if (blob.contains("入账") || blob.contains("到账")) {
            return new RawKind(TransactionType.INCOME, "");
        }
        throw new IllegalArgumentException("无法判断收支方向");
    }

    private static long parseTime(String raw) {
        String text = raw == null ? "" : raw.trim();
        if (text.isEmpty()) throw new IllegalArgumentException("交易时间缺失");
        text = text.replace('年', '-').replace('月', '-').replace("日", "")
                .replace('：', ':').trim();
        for (int i = 0; i < DATE_TIME.length; i++) {
            DateTimeFormatter formatter = DATE_TIME[i];
            try {
                if (i < 4) {
                    LocalDateTime value = LocalDateTime.parse(text, formatter);
                    return value.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
                }
                LocalDate date = LocalDate.parse(text, formatter);
                return date.atTime(LocalTime.MIDNIGHT).atZone(ZoneId.systemDefault())
                        .toInstant().toEpochMilli();
            } catch (DateTimeParseException ignored) {
                // 尝试下一个格式
            }
        }
        throw new IllegalArgumentException("交易时间无法识别：" + raw);
    }

    private static String cleanMerchant(String raw) {
        String value = safe(raw).trim();
        if (value.isEmpty()) return "";
        value = value.replaceAll("\\s+", " ");
        if (value.length() > 40) value = value.substring(0, 40);
        return value;
    }

    private static String cell(List<String> row, int index) {
        if (row == null || index < 0 || index >= row.size()) return "";
        String value = row.get(index);
        return value == null ? "" : value.trim();
    }

    private static boolean isEmpty(List<String> row) {
        if (row == null) return true;
        for (String value : row) {
            if (value != null && !value.trim().isEmpty()) return false;
        }
        return true;
    }

    private static String joinNonEmpty(String... values) {
        StringBuilder builder = new StringBuilder();
        for (String value : values) {
            if (value == null || value.trim().isEmpty()) continue;
            if (builder.length() > 0) builder.append(" | ");
            builder.append(value.trim());
        }
        return builder.toString();
    }

    private static String normalize(String value) {
        if (value == null) return "";
        return value.toLowerCase(Locale.ROOT)
                .replace("\ufeff", "")
                .replace("（", "(")
                .replace("）", ")")
                .replaceAll("\\s+", "")
                .trim();
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    private static String message(Exception ex) {
        String value = ex.getMessage();
        return value == null || value.isEmpty() ? ex.getClass().getSimpleName() : value;
    }

    private static final class RawKind {
        final TransactionType type;
        final String subType;

        RawKind(TransactionType type, String subType) {
            this.type = type;
            this.subType = subType;
        }

        static RawKind ignore() {
            return new RawKind(null, "");
        }
    }

    private static final class ColumnMap {
        int time = -1;
        int amount = -1;
        int direction = -1;
        int counterparty = -1;
        int type = -1;
        int status = -1;
        int order = -1;
        int remark = -1;

        static ColumnMap from(List<String> header) {
            ColumnMap map = new ColumnMap();
            if (header == null) return map;
            Map<String, Integer> index = new HashMap<>();
            for (int i = 0; i < header.size(); i++) {
                index.put(normalize(header.get(i)), i);
            }
            map.time = find(index, TIME);
            map.amount = find(index, AMOUNT);
            map.direction = find(index, DIRECTION);
            map.counterparty = find(index, COUNTERPARTY);
            map.type = find(index, TYPE);
            map.status = find(index, STATUS);
            map.order = find(index, ORDER);
            map.remark = find(index, REMARK);
            return map;
        }

        private static int find(Map<String, Integer> index, List<String> aliases) {
            for (String alias : aliases) {
                Integer value = index.get(normalize(alias));
                if (value != null) return value;
            }
            return -1;
        }

        int score() {
            int score = 0;
            if (time >= 0) score += 4;
            if (amount >= 0) score += 4;
            if (direction >= 0) score += 2;
            if (counterparty >= 0) score++;
            if (type >= 0) score++;
            if (status >= 0) score++;
            if (order >= 0) score++;
            if (remark >= 0) score++;
            return score;
        }
    }
}

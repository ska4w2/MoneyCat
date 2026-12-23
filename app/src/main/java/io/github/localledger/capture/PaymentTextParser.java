package io.github.localledger.capture;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.github.localledger.config.AppConfig;
import io.github.localledger.config.RuleConfig;
import io.github.localledger.model.ParsedFields;
import io.github.localledger.model.PendingReason;
import io.github.localledger.model.TransactionType;
import io.github.localledger.util.AmountParser;
import io.github.localledger.util.Sanitizer;

/** 通用支付文案解析；规则版本 1，没有真实样本前不做版本区间承诺。 */
public final class PaymentTextParser {
    /** 付款方页上的对方收款状态不能把转出改成收入。 */
    private static final Pattern OTHER_PARTY_RECEIVED = Pattern.compile(
            "对方(?:已|已经)?(?:确认)?(?:收款|收钱|收账|收到)");
    private static final Pattern MERCHANT_LABEL = Pattern.compile(
            "(?:商户(?:全称|名称)?|收款方|收款人|付款方|付款给|转账给|对方|商家|店铺名称|店铺)"
                    + "[:：]?\\s*([^\\n]{1,40})");
    private static final Pattern CLEAN_TAIL = Pattern.compile(
            "(?:支付成功|付款成功|转账成功|退款成功|收款成功|确认收款|已收款|交易成功|已支付|已付款|金额|时间|订单号).*$");
    private static final Pattern PUNCT_EDGE = Pattern.compile("^[\\s:：,，。;；|]+|[\\s:：,，。;；|]+$");
    private static final String PERSON = "([^\\n，,。;；\\s]{1,20})";
    private static final String PERSON_LAZY = "([^\\n，,。;；\\s]{1,20}?)";
    private static final Pattern COUNTERPARTY_LABEL = Pattern.compile(
            "(?:来自|收款方|付款方|对方|转账给|付款给)\\s*[:：]?\\s*" + PERSON);
    private static final Pattern RECEIVED_FROM = Pattern.compile(
            "收到\\s*" + PERSON_LAZY + "\\s*(?:的)?(?:转账|付款|红包)");
    private static final Pattern BEFORE_TRANSFER = Pattern.compile(
            PERSON_LAZY + "\\s*(?:向你转账|转账给你|给你转账)");

    public ParsedFields parse(String text, PageSignal signal, long nowEpochMillis) {
        ParsedFields parsed = new ParsedFields();
        String safe = text == null ? "" : text;

        parsed.amountCents = AmountParser.extractFirst(safe);
        String incomingText = OTHER_PARTY_RECEIVED.matcher(safe).replaceAll("");
        parsed.incomingReceipt = containsAny(incomingText, RuleConfig.INCOME_RECEIPT_ANCHORS);
        parsed.type = detectType(incomingText);
        parsed.subType = detectSubType(safe, parsed.type);
        parsed.merchant = extractMerchant(safe);
        PageTimeParser.PageTime pageTime = PageTimeParser.parse(safe, nowEpochMillis);
        parsed.pageTime = pageTime == null ? null : pageTime.epochMillis;

        double confidence = signal == null ? 0.1d : (signal.strong ? 0.30d : 0.15d);
        if (parsed.amountCents != null) confidence += 0.30d;
        if (parsed.merchant != null && !parsed.merchant.isEmpty()) confidence += 0.20d;
        if (parsed.type != null) confidence += 0.10d;
        if (signal != null && !signal.emptyText) confidence += 0.05d;
        parsed.confidence = Math.min(0.95d, confidence);

        if (parsed.amountCents == null) parsed.addReason(PendingReason.MISSING_AMOUNT);
        if (parsed.merchant == null || parsed.merchant.isEmpty()) parsed.addReason(PendingReason.MISSING_MERCHANT);
        if (parsed.type == null) parsed.addReason(PendingReason.TYPE_UNKNOWN);
        if (parsed.confidence < AppConfig.LOW_CONFIDENCE_THRESHOLD) parsed.addReason(PendingReason.LOW_CONFIDENCE);
        if (signal != null && signal.emptyText) parsed.addReason(PendingReason.EMPTY_ACCESSIBILITY);
        if (parsed.type == TransactionType.REFUND) parsed.addReason(PendingReason.REFUND_UNLINKED);

        parsed.rawSummary = Sanitizer.summarize(safe, AppConfig.MAX_RAW_SUMMARY_CHARS);
        parsed.rawSha256 = Sanitizer.sha256Hex(safe);
        parsed.metaJson = buildMeta(signal, pageTime);
        return parsed;
    }

    private TransactionType detectType(String text) {
        if (containsAny(text, RuleConfig.REFUND_ANCHORS)) return TransactionType.REFUND;
        // “确认收款/收款成功”页面可能同时出现“转账”字样，必须先判定为收入。
        if (containsAny(text, RuleConfig.INCOME_RECEIPT_ANCHORS)) return TransactionType.INCOME;
        if (containsAny(text, RuleConfig.TRANSFER_ANCHORS)) return TransactionType.TRANSFER;
        if (containsAny(text, RuleConfig.INCOME_ANCHORS)) return TransactionType.INCOME;
        if (containsAny(text, RuleConfig.EXPENSE_ANCHORS)) return TransactionType.EXPENSE;
        return null;
    }

    private String detectSubType(String text, TransactionType type) {
        if (type == TransactionType.TRANSFER) {
            return containsAny(text, RuleConfig.REPAYMENT_ANCHORS) ? "资金流转-还款" : "转账";
        }
        if (type == TransactionType.REFUND) return "退款";
        if (type == TransactionType.INCOME) return "收入";
        return "";
    }

    private String extractMerchant(String text) {
        Matcher matcher = MERCHANT_LABEL.matcher(text);
        while (matcher.find()) {
            String raw = matcher.group(1) == null ? "" : matcher.group(1);
            String cleaned = cleanMerchant(raw);
            if (!cleaned.isEmpty()) return cleaned;
        }
        return extractCounterparty("", text);
    }

    /** 通知标题/正文里的对方昵称；只接受短昵称，通用标题不当作对方。 */
    public static String extractCounterparty(String title, String text) {
        String safeText = text == null ? "" : text;
        String fromText = firstCounterparty(COUNTERPARTY_LABEL, safeText);
        if (fromText.isEmpty()) fromText = firstCounterparty(RECEIVED_FROM, safeText);
        if (fromText.isEmpty()) fromText = firstCounterparty(BEFORE_TRANSFER, safeText);
        if (!fromText.isEmpty()) return fromText;

        String safeTitle = title == null ? "" : title.trim();
        if (safeTitle.length() >= 2 && safeTitle.length() <= 20
                && !safeTitle.matches(".*(?:微信|支付宝|银行|零钱|余额|支付|收款|付款|转账|到账|成功|失败|通知|账单|元|\\d{2,}).*")) {
            return safeTitle;
        }
        return "";
    }

    private static String firstCounterparty(Pattern pattern, String text) {
        Matcher matcher = pattern.matcher(text);
        while (matcher.find()) {
            String candidate = cleanCounterparty(matcher.group(1));
            if (!candidate.isEmpty()) return candidate;
        }
        return "";
    }

    private static String cleanCounterparty(String raw) {
        if (raw == null) return "";
        String value = raw.trim().replaceAll("的$", "");
        value = PUNCT_EDGE.matcher(value).replaceAll("");
        if (value.length() < 2 || value.length() > 20) return "";
        if (value.matches(".*\\d{2,}.*")) return "";
        if (value.matches(".*(?:微信|支付宝|银行|零钱|余额|支付|收款|付款|转账|到账|成功|失败|通知|账单|金额|元|一笔).*")) {
            return "";
        }
        return value;
    }

    private String cleanMerchant(String raw) {
        String value = raw.trim();
        value = CLEAN_TAIL.matcher(value).replaceFirst("");
        value = value.split("[，,;；|\\n]")[0];
        value = PUNCT_EDGE.matcher(value).replaceAll("");
        value = value.replaceAll("[¥￥]\\s*\\d+(?:\\.\\d{1,2})?", "").trim();
        if (value.length() > 30) value = value.substring(0, 30);
        if (value.isEmpty()) return "";
        if (value.matches(".*(?:成功|失败|待支付|确认付款|金额|时间|订单|单号|支付方式).*")) return "";
        if (value.matches(".*\\d{2,}.*")) return "";
        return value;
    }

    private String buildMeta(PageSignal signal, PageTimeParser.PageTime pageTime) {
        org.json.JSONObject meta = new org.json.JSONObject();
        try {
            if (signal != null) {
                meta.put("page_reason", signal.reason);
                meta.put("activity_class", signal.activityClass);
                meta.put("signal_confidence", signal.confidence);
            }
            if (pageTime != null) meta.put("page_time_text", pageTime.matchedText);
        } catch (org.json.JSONException ignored) {
            // meta 只是诊断附加信息
        }
        return meta.toString();
    }

    private static boolean containsAny(String text, Iterable<String> anchors) {
        for (String anchor : anchors) {
            if (text.contains(anchor)) return true;
        }
        return false;
    }
}

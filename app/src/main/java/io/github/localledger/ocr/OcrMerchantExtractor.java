package io.github.localledger.ocr;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * OCR 文本的轻量兜底：只在金额行附近找商户，不构建语言模型。
 * 结果仍由 CapturePipeline 与通知/页面金额交叉验证。
 */
public final class OcrMerchantExtractor {
    private static final Pattern AMOUNT = Pattern.compile(
            "(?:[¥￥]\\s*|(?:金额|支付金额|付款金额|转账金额|收款金额)[:：]?\\s*)"
                    + "(\\d{1,7}(?:\\.\\d{1,2})?)");
    private static final Pattern AMOUNT_WITH_UNIT = Pattern.compile(
            "(\\d{1,7}(?:\\.\\d{1,2})?)\\s*元");
    private static final Pattern TIME = Pattern.compile(
            ".*(?:\\d{1,2}[:：]\\d{2}|\\d{4}[-/年]\\d{1,2}|\\d{1,2}月\\d{1,2}日).*");
    private static final Pattern LONG_DIGITS = Pattern.compile(".*\\d{4,}.*");
    private static final String[] GENERIC = {
            "微信", "支付宝", "支付", "付款", "收款", "转账", "退款", "到账", "成功", "失败",
            "账单", "交易", "订单", "时间", "金额", "余额", "银行卡", "零钱", "方式",
            "商品", "手续费", "币种", "备注", "详情", "完成", "确认", "当前", "账户",
            "服务", "通知", "已收", "已付", "扫一扫", "二维码"
    };

    private OcrMerchantExtractor() {
    }

    public static String extract(String text, Long expectedAmountCents) {
        if (text == null || text.trim().isEmpty()) return "";
        String[] rawLines = text.split("\\n");
        List<String> lines = new ArrayList<>();
        for (String line : rawLines) {
            if (line != null && !line.trim().isEmpty()) lines.add(line.trim());
        }
        if (lines.isEmpty()) return "";

        for (int i = 0; i < lines.size(); i++) {
            if (!lineHasAmount(lines.get(i), expectedAmountCents)) continue;
            // 先看金额下一行，再看上一行；都只看相邻两行，避免把整页文字当商户。
            for (int distance = 1; distance <= 2; distance++) {
                int next = i + distance;
                if (next < lines.size()) {
                    String candidate = clean(lines.get(next));
                    if (looksLikeMerchant(candidate)) return candidate;
                }
                int previous = i - distance;
                if (previous >= 0) {
                    String candidate = clean(lines.get(previous));
                    if (looksLikeMerchant(candidate)) return candidate;
                }
            }
        }
        return "";
    }

    private static boolean lineHasAmount(String line, Long expectedAmountCents) {
        List<Long> amounts = new ArrayList<>();
        Matcher matcher = AMOUNT.matcher(line);
        while (matcher.find()) amounts.add(cents(matcher.group(1)));
        matcher = AMOUNT_WITH_UNIT.matcher(line);
        while (matcher.find()) amounts.add(cents(matcher.group(1)));
        if (amounts.isEmpty()) return false;
        if (expectedAmountCents == null) return true;
        for (Long amount : amounts) {
            if (expectedAmountCents.equals(amount)) return true;
        }
        return false;
    }

    private static Long cents(String raw) {
        try {
            return new BigDecimal(raw).movePointRight(2).longValueExact();
        } catch (Exception ex) {
            return -1L;
        }
    }

    private static String clean(String raw) {
        String value = raw == null ? "" : raw.trim();
        value = value.replaceAll("^[\\s:：,，。;；|]+|[\\s:：,，。;；|]+$", "");
        value = value.replaceFirst("^(?:商户(?:全称|名称)?|收款方|收款人|付款方|付款给|商家|店铺名称|店铺)"
                + "\\s*[:：]?\\s*", "");
        value = value.replaceAll("[¥￥]\\s*\\d{1,7}(?:\\.\\d{1,2})?", "").trim();
        return value;
    }

    private static boolean looksLikeMerchant(String value) {
        if (value == null || value.length() < 2 || value.length() > 30) return false;
        String lower = value.toLowerCase(Locale.ROOT);
        for (String word : GENERIC) {
            if (lower.contains(word)) return false;
        }
        if (TIME.matcher(value).matches()) return false;
        if (LONG_DIGITS.matcher(value).matches()) return false;
        if (!value.matches(".*[\\p{IsHan}A-Za-z].*")) return false;
        return true;
    }
}

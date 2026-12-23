package io.github.localledger.util;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 金额解析只做“明确金额”提取；不确定时返回 null，交给待确认队列。 */
public final class AmountParser {
    private static final BigDecimal MAX = new BigDecimal("9999999.99");

    private static final Pattern LABELED = Pattern.compile(
            "(?:金额|实付|实际支付|付款|支付|收款|转账|退款|合计|总计|消费|扣款|入账|到账)"
                    + "[:：\\s]*[¥￥]?\\s*([0-9][0-9,，]*(?:\\.[0-9]{1,2})?)");
    private static final Pattern CURRENCY = Pattern.compile(
            "[¥￥]\\s*([0-9][0-9,，]*(?:\\.[0-9]{1,2})?)");
    private static final Pattern YUAN = Pattern.compile(
            "([0-9][0-9,，]*(?:\\.[0-9]{1,2})?)\\s*元");
    private static final Pattern STANDALONE = Pattern.compile(
            "^\\s*([0-9][0-9,，]*(?:\\.[0-9]{1,2})?)\\s*$");

    private AmountParser() {
    }

    public static Long extractFirst(String text) {
        if (text == null || text.isEmpty()) return null;

        Matcher labeled = LABELED.matcher(text);
        while (labeled.find()) {
            Long cents = parseCents(labeled.group(1));
            if (cents != null) return cents;
        }

        Matcher currency = CURRENCY.matcher(text);
        while (currency.find()) {
            Long cents = parseCents(currency.group(1));
            if (cents != null) return cents;
        }

        Matcher yuan = YUAN.matcher(text);
        while (yuan.find()) {
            Long cents = parseCents(yuan.group(1));
            if (cents != null) return cents;
        }

        String[] lines = text.split("\\r?\\n");
        for (String line : lines) {
            Matcher standalone = STANDALONE.matcher(line);
            if (standalone.matches()) {
                Long cents = parseCents(standalone.group(1));
                if (cents != null && !looksLikeYear(cents)) return cents;
            }
        }
        return null;
    }

    /** 返回分；空值/零/负数/过大/超过两位小数返回 null。 */
    public static Long parseCents(String raw) {
        if (raw == null) return null;
        String value = raw.trim()
                .replace("¥", "")
                .replace("￥", "")
                .replace("，", ",")
                .replace(" ", "");
        if (value.isEmpty()) return null;
        boolean negative = value.startsWith("-");
        if (negative) value = value.substring(1);
        if (value.startsWith("+")) value = value.substring(1);

        // 小数逗号：末尾逗号后 1-2 位视为小数点；其余逗号视为千分位。
        int lastComma = value.lastIndexOf(',');
        int lastDot = value.lastIndexOf('.');
        if (lastComma >= 0 && lastDot < 0 && value.length() - lastComma - 1 <= 2) {
            value = value.substring(0, lastComma) + "." + value.substring(lastComma + 1);
        } else {
            value = value.replace(",", "");
        }

        if (!value.matches("[0-9]+(?:\\.[0-9]{1,2})?")) return null;
        try {
            BigDecimal decimal = new BigDecimal(value);
            if (decimal.compareTo(BigDecimal.ZERO) <= 0) return null;
            if (decimal.compareTo(MAX) > 0) return null;
            BigDecimal cents = decimal.multiply(new BigDecimal("100")).setScale(0, RoundingMode.UNNECESSARY);
            long result = cents.longValueExact();
            return negative ? -result : result;
        } catch (ArithmeticException | NumberFormatException ex) {
            return null;
        }
    }

    private static boolean looksLikeYear(Long cents) {
        long value = Math.abs(cents);
        return value % 100 == 0 && value >= 190000 && value <= 210000;
    }

    public static String formatCents(Long cents) {
        if (cents == null) return "—";
        BigDecimal value = BigDecimal.valueOf(Math.abs(cents), 2).setScale(2, RoundingMode.HALF_UP);
        return value.toPlainString();
    }
}

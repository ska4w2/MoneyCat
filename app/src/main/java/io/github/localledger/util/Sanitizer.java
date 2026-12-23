package io.github.localledger.util;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;
import java.util.regex.Pattern;

/** 页面摘要脱敏；金额和商户保留，手机号/证件/卡号/邮箱/token 替换。 */
public final class Sanitizer {
    private static final Pattern EMAIL = Pattern.compile(
            "[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");
    private static final Pattern ID_CARD = Pattern.compile(
            "(?<!\\d)\\d{17}[\\dXx](?!\\d)");
    private static final Pattern PHONE = Pattern.compile(
            "(?<!\\d)1[3-9]\\d{9}(?!\\d)");
    private static final Pattern BANK_CARD = Pattern.compile(
            "(?<!\\d)(?:\\d[ -]?){13,19}(?!\\d)");
    private static final Pattern LONG_DIGITS = Pattern.compile(
            "(?<!\\d)\\d{8,}(?!\\d)");
    private static final Pattern TOKEN = Pattern.compile(
            "[A-Za-z0-9_\\-]{24,}");
    private static final Pattern SPACES = Pattern.compile("[\\t\\x0B\\f\\r ]+");

    private Sanitizer() {
    }

    public static String sanitize(String input) {
        if (input == null) return "";
        String text = input;
        text = EMAIL.matcher(text).replaceAll("[邮箱已脱敏]");
        text = ID_CARD.matcher(text).replaceAll("[证件号已脱敏]");
        text = PHONE.matcher(text).replaceAll("[手机号已脱敏]");
        text = BANK_CARD.matcher(text).replaceAll("[卡号已脱敏]");
        text = LONG_DIGITS.matcher(text).replaceAll("[数字已脱敏]");
        text = TOKEN.matcher(text).replaceAll("[长串已脱敏]");
        text = SPACES.matcher(text).replaceAll(" ");
        text = text.replaceAll("\\n{3,}", "\n\n");
        return text.trim();
    }

    public static String summarize(String input, int maxChars) {
        String safe = sanitize(input);
        if (safe.length() <= maxChars) return safe;
        return safe.substring(0, Math.max(0, maxChars - 1)) + "…";
    }

    public static String sha256Hex(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest((input == null ? "" : input).getBytes(StandardCharsets.UTF_8));
            StringBuilder builder = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) builder.append(String.format(Locale.US, "%02x", b));
            return builder.toString();
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    public static String normalizeMerchant(String merchant) {
        if (merchant == null) return "";
        return merchant.toLowerCase(Locale.ROOT)
                .replaceAll("[\\s\\p{Punct}，。、“”‘’：；！？（）【】《》]", "")
                .trim();
    }
}

package io.github.localledger.util;

import io.github.localledger.config.AppConfig;
import io.github.localledger.model.Transaction;

/** 与采集层一致的去重指纹；导入时复用，保证同一笔账单重复导入可识别。 */
public final class Fingerprint {
    private Fingerprint() {
    }

    public static String of(Transaction transaction) {
        if (transaction == null || transaction.amountCents == null) return "";
        long bucket = transaction.eventTime / AppConfig.DEDUP_WINDOW_MS;
        String basis = safe(transaction.packageName)
                + "|" + (transaction.type == null ? "" : transaction.type.wireName)
                + "|" + transaction.amountCents
                + "|" + Sanitizer.normalizeMerchant(transaction.merchant)
                + "|" + bucket;
        return Sanitizer.sha256Hex(basis);
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }
}

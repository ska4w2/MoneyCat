package io.github.localledger.data;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.util.Locale;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * 随机 32 字节数据库口令：Keystore AES-GCM 包装后存 SharedPreferences。
 * 密钥不可导出；Keystore 失效时数据库无法打开，绝不静默清库。
 */
public final class DbKeyManager {
    private static final String KEYSTORE = "AndroidKeyStore";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int GCM_TAG_BITS = 128;
    private static final int IV_BYTES = 12;

    private DbKeyManager() {
    }

    public static String loadOrCreate(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(io.github.localledger.config.AppConfig.PREFS, Context.MODE_PRIVATE);
        String payload = prefs.getString(io.github.localledger.config.AppConfig.KEY_WRAP_PREF, null);
        if (payload != null && !payload.isEmpty()) {
            byte[] raw = unwrap(payload);
            return toHex(raw);
        }
        byte[] raw = new byte[32];
        new SecureRandom().nextBytes(raw);
        prefs.edit().putString(io.github.localledger.config.AppConfig.KEY_WRAP_PREF, wrap(raw)).commit();
        return toHex(raw);
    }

    private static SecretKey key() {
        try {
            KeyStore keyStore = KeyStore.getInstance(KEYSTORE);
            keyStore.load(null);
            String alias = io.github.localledger.config.AppConfig.KEY_ALIAS;
            if (keyStore.containsAlias(alias)) {
                return (SecretKey) keyStore.getKey(alias, null);
            }
            KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE);
            generator.init(new KeyGenParameterSpec.Builder(
                    alias,
                    KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .setUserAuthenticationRequired(false)
                    .build());
            return generator.generateKey();
        } catch (Exception ex) {
            throw new IllegalStateException("无法访问 Android Keystore: " + ex.getMessage(), ex);
        }
    }

    private static String wrap(byte[] raw) {
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, key());
            byte[] iv = cipher.getIV();
            if (iv == null || iv.length != IV_BYTES) {
                throw new IllegalStateException("Keystore 返回了异常 GCM IV");
            }
            byte[] encrypted = cipher.doFinal(raw);
            return Base64.encodeToString(iv, Base64.NO_WRAP)
                    + ":"
                    + Base64.encodeToString(encrypted, Base64.NO_WRAP);
        } catch (Exception ex) {
            throw new IllegalStateException("无法包装数据库口令: " + ex.getMessage(), ex);
        }
    }

    private static byte[] unwrap(String payload) {
        try {
            String[] parts = payload.split(":", 2);
            if (parts.length != 2) throw new IllegalStateException("口令包装格式损坏");
            byte[] iv = Base64.decode(parts[0], Base64.NO_WRAP);
            byte[] encrypted = Base64.decode(parts[1], Base64.NO_WRAP);
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(GCM_TAG_BITS, iv));
            byte[] raw = cipher.doFinal(encrypted);
            if (raw.length < 16) throw new IllegalStateException("数据库口令长度异常");
            return raw;
        } catch (Exception ex) {
            throw new IllegalStateException("无法解开数据库口令；Keystore 可能已失效，请勿删除应用数据，先导出/联系维护者", ex);
        }
    }

    private static String toHex(byte[] bytes) {
        StringBuilder builder = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) builder.append(String.format(Locale.US, "%02x", b));
        return builder.toString();
    }
}

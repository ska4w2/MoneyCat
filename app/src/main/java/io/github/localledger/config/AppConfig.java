package io.github.localledger.config;

/** 阶段 1 集中参数。改这些值必须同步 docs/CALIBRATION.md 和规则版本。 */
public final class AppConfig {
    public static final String DB_NAME = "ledger.db";
    public static final int DB_VERSION = 5;
    public static final String PREFS = "ledger_prefs";
    public static final String KEY_ALIAS = "ledger_db_key_v1";
    public static final String KEY_WRAP_PREF = "db_key_wrapped_v1";
    public static final String KEY_RECENT_COLLAPSED = "recent_records_collapsed";
    public static final long SOURCE_DISCOVERY_WINDOW_MS = 60_000L;

    /** P7 无有效样本，采用保守默认。 */
    public static final long DEDUP_WINDOW_MS = 120_000L;
    public static final long SAME_MERCHANT_DOUBLE_WINDOW_MS = 120_000L;
    public static final long PAGE_DUPLICATE_WINDOW_MS = 8_000L;
    public static final long OCR_TIMEOUT_MS = 8_000L;
    public static final long SESSION_COOLDOWN_MS = 2_000L;
    public static final long SERVICE_SELF_CHECK_DELAY_MS = 10_000L;
    public static final long NOTIFICATION_KEY_TTL_MS = 10 * 60_000L;

    public static final int MAX_RAW_SUMMARY_CHARS = 500;
    public static final double LOW_CONFIDENCE_THRESHOLD = 0.65d;
    public static final double NOTIFICATION_CONFIDENCE_CAP = 0.45d;

    /** 阶段 1 不自动确认自动采集记录。阶段 2 才按样本调高。 */
    public static final boolean AUTO_CONFIRM_CAPTURED = false;

    /** OCR 单次兜底：只有商户、金额和关键词分类同时可靠时才直接入账。 */
    public static final boolean OCR_AUTO_CONFIRM_ENABLED = true;
    public static final double OCR_HIGH_CONFIDENCE = 0.85d;
    /** 强结果页上的转账/收款不依赖系统通知即可自动确认；必须同时有钱包账户。 */
    public static final boolean TRANSFER_PAGE_AUTO_CONFIRM_ENABLED = true;
    public static final double TRANSFER_PAGE_AUTO_CONFIRM_MIN_CONFIDENCE = 0.70d;
    /** P4 未校准，不启用前台服务常驻通知。 */
    public static final boolean FOREGROUND_SERVICE_ENABLED = false;
    /** P6 支付宝通知未测，按尽力而为处理，不创建可靠性承诺。 */
    public static final boolean ALIPAY_NOTIFICATION_BEST_EFFORT = true;
    /** 主 APK 不声明短信权限。 */
    public static final boolean SMS_MODULE_ENABLED = false;

    public static final String TESSDATA_DIR = "tesseract";
    public static final String OCR_LANGUAGES = "chi_sim+eng";

    private AppConfig() {
    }
}

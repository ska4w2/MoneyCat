package io.github.localledger.capture;

import java.util.List;

import io.github.localledger.config.AppConfig;
import io.github.localledger.config.RuleConfig;
import io.github.localledger.model.CaptureChannel;
import io.github.localledger.model.ChannelStatus;
import io.github.localledger.model.ParsedFields;
import io.github.localledger.model.PendingReason;
import io.github.localledger.model.Transaction;
import io.github.localledger.model.TransactionType;
import io.github.localledger.util.TargetApps;

/** 采集硬规则：聊天页不采集，社交收入开关只在开启时记录。 */
public final class CapturePolicy {

    private CapturePolicy() {
    }

    public static boolean isChatActivity(String className, List<String> classNames) {
        if (matches(className)) return true;
        if (classNames != null) {
            for (String name : classNames) {
                if (matches(name)) return true;
            }
        }
        return false;
    }

    public static boolean shouldIgnoreSocialIncome(TransactionType type, boolean enabled) {
        return type == TransactionType.INCOME && !enabled;
    }

    /** 最近几秒内同包曾出现过的支付结果窗口事件，才能给空树页面一次 OCR 机会。 */
    public static final long EMPTY_OCR_EVIDENCE_TTL_MS = 5_000L;

    /** 微信新版支付结果常落在这个透明 Lite 窗口；只对这个精确类名放宽候选证据。 */
    public static final String WECHAT_LITE_PAYMENT_WINDOW =
            "com.tencent.mm.plugin.lite.ui.WxaLiteAppTransparentLiteUI";

    /** 带包名的版本：普通支付类名之外，仅微信精确的透明 Lite 类可作为空页 OCR 候选证据。 */
    public static boolean isPaymentWindowEvidence(String packageName, String className) {
        if ("com.tencent.mm".equals(packageName) && WECHAT_LITE_PAYMENT_WINDOW.equals(className)) return true;
        return isPaymentWindowEvidence(className);
    }

    /** 窗口状态事件的类名是否像支付/订单结果窗口；普通聊天和系统控件类一律排除。 */
    public static boolean isPaymentWindowEvidence(String className) {
        if (className == null || className.isEmpty() || isChatActivity(className, null)) return false;
        if (className.startsWith("android.") || className.startsWith("androidx.")) return false;
        return className.indexOf('.') > 0 && RuleConfig.PAYMENT_ACTIVITY.matcher(className).find();
    }

    /**
     * 空无障碍树的支付页不能直接 OCR。只有目标 App、非聊天、截图可用、本会话未触发过，
     * 并且最近有同包支付窗口证据时才允许进入稳定复核与单次 OCR。
     */
    public static boolean allowEmptyTextOcr(boolean emptyText, String currentPackage,
                                            String activityClass, String evidencePackage,
                                            String evidenceClass, long evidenceAgeMs,
                                            boolean ocrTriggered, boolean screenshotCapable) {
        if (!emptyText || ocrTriggered || !screenshotCapable) return false;
        if (!TargetApps.isTarget(currentPackage)) return false;
        if (!currentPackage.equals(evidencePackage)) return false;
        if (evidenceAgeMs < 0L || evidenceAgeMs > EMPTY_OCR_EVIDENCE_TTL_MS) return false;
        if (isChatActivity(activityClass, null) || isChatActivity(evidenceClass, null)) return false;
        return isPaymentWindowEvidence(evidencePackage, evidenceClass);
    }

    /** 只有商户或金额缺失时才值得为这一页启动一次 OCR。 */
    public static boolean needsOcr(ParsedFields parsed) {
        return parsed == null
                || parsed.merchant == null || parsed.merchant.trim().isEmpty()
                || parsed.amountCents == null;
    }

    /** 通知/页面金额与 OCR 金额必须一致；OCR 没读到时由调用方决定是否降级。 */
    public static boolean amountsMatch(Long expectedCents, Long ocrCents) {
        return expectedCents == null || (ocrCents != null && expectedCents.equals(ocrCents));
    }

    /**
     * 转账转出与收款结果页的无通知自动确认门槛。
     * 只读成功、完整的强结果页；任一缺失、冲突、低置信或同商户双笔都必须继续待确认。
     */
    public static boolean isTransferPageAutoConfirmable(Transaction transaction,
                                                        ParsedFields parsed,
                                                        PageSignal signal,
                                                        CaptureChannel channel,
                                                        ChannelStatus status) {
        if (transaction == null || parsed == null || signal == null) return false;
        if (!AppConfig.TRANSFER_PAGE_AUTO_CONFIRM_ENABLED) return false;
        if (channel != CaptureChannel.ACCESSIBILITY || status != ChannelStatus.SUCCESS) return false;
        if (!signal.detected || !signal.strong) return false;
        if (transaction.type == null || transaction.type != parsed.type) return false;
        if (transaction.type != TransactionType.TRANSFER
                && transaction.type != TransactionType.INCOME) return false;
        if (transaction.amountCents == null || transaction.amountCents <= 0L) return false;
        if (transaction.type == TransactionType.INCOME && !parsed.incomingReceipt) return false;
        if (parsed.confidence < AppConfig.TRANSFER_PAGE_AUTO_CONFIRM_MIN_CONFIDENCE) return false;
        if (transaction.pendingReasons == null) return false;
        for (PendingReason reason : transaction.pendingReasons) {
            // 收款成功页常没有商户，可从“来⾃”或对方昵称补；没有也不应丢掉一笔确定的转账。
            if (reason != PendingReason.MISSING_MERCHANT) return false;
        }
        return true;
    }

    private static boolean matches(String className) {
        return className != null && !className.isEmpty()
                && RuleConfig.CHAT_ACTIVITY.matcher(className).find();
    }
}

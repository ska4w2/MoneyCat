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

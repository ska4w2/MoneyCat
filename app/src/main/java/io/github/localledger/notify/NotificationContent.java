package io.github.localledger.notify;

import io.github.localledger.model.Categories;
import io.github.localledger.model.Transaction;
import io.github.localledger.util.AmountParser;
import io.github.localledger.util.TargetApps;

/** 通知文案的纯函数，便于单元测试并保证与 UI 文案一致。 */
public final class NotificationContent {
    public static final String TITLE = "记账已完成 ✅";

    private NotificationContent() {
    }

    public static String title(Transaction transaction) {
        if (transaction != null) {
            if (TargetApps.WECHAT.equals(transaction.packageName)) return "微信记账已完成 ✅";
            if (TargetApps.ALIPAY.equals(transaction.packageName)) return "支付宝记账已完成 ✅";
        }
        return TITLE;
    }

    public static String text(Transaction transaction) {
        if (transaction == null) return "";
        boolean amountUnknown = transaction.amountCents == null || transaction.amountCents <= 0;
        String amount = amountUnknown ? "金额未知"
                : AmountParser.formatCents(transaction.amountCents) + "元";
        if (transaction.needsReview()) {
            return amountUnknown ? "金额未知，请点击确认分类"
                    : "金额 " + amount + "，请点击确认分类";
        }
        return "【" + transaction.typeDisplayName() + "】- "
                + Categories.safe(transaction.category) + " - " + amount;
    }
}

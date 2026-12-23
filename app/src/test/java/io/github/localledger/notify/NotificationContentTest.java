package io.github.localledger.notify;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import io.github.localledger.model.Transaction;
import io.github.localledger.model.TransactionStatus;
import io.github.localledger.model.TransactionType;

public class NotificationContentTest {

    @Test
    public void pendingWithoutAmountAsksForCategory() {
        Transaction transaction = new Transaction();
        transaction.status = TransactionStatus.PENDING;
        assertEquals("金额未知，请点击确认分类", NotificationContent.text(transaction));
    }

    @Test
    public void pendingWithAmountMentionsAmountAndCategory() {
        Transaction transaction = new Transaction();
        transaction.status = TransactionStatus.PENDING;
        transaction.amountCents = 1500L;
        assertEquals("金额 15.00元，请点击确认分类", NotificationContent.text(transaction));
    }

    @Test
    public void titleMentionsTargetApp() {
        Transaction transaction = new Transaction();
        transaction.packageName = "com.tencent.mm";
        assertEquals("微信记账已完成 ✅", NotificationContent.title(transaction));
        transaction.packageName = "com.eg.android.AlipayGphone";
        assertEquals("支付宝记账已完成 ✅", NotificationContent.title(transaction));
    }

    @Test
    public void confirmedShowsTypeCategoryAndAmount() {
        Transaction transaction = new Transaction();
        transaction.status = TransactionStatus.CONFIRMED;
        transaction.type = TransactionType.EXPENSE;
        transaction.amountCents = 1500L;
        transaction.category = "餐饮";
        assertEquals("【支出】- 餐饮 - 15.00元", NotificationContent.text(transaction));
    }
}

package io.github.localledger.capture;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import io.github.localledger.capture.PageSnapshot.TextNode;

public class PageSignalDetectorTest {

    private final PageSignalDetector detector = new PageSignalDetector();

    @Test
    public void detectsPaymentSuccessWithAmount() {
        PageSignal signal = detector.detectText(
                "微信支付\n支付成功\n金额 ¥20.00\n商户 全家便利店",
                "com.tencent.mm.plugin.pay.ui.PayResultUI", false);
        assertTrue(signal.detected);
        assertTrue(signal.strong);
    }

    @Test
    public void rejectsPendingPayment() {
        PageSignal signal = detector.detectText(
                "确认付款\n金额 ¥20.00", "com.tencent.mm.plugin.pay.ui.PayUI", false);
        assertFalse(signal.detected);
    }

    @Test
    public void rejectsChatPage() {
        PageSignal signal = detector.detectText(
                "今天吃什么\n转账", "com.tencent.mm.ui.LauncherUI", false);
        assertFalse(signal.detected);
    }

    @Test
    public void emptyPageNeverTriggersOcrEvenOnPaymentActivity() {
        PageSignal signal = detector.detectText("", "com.tencent.mm.plugin.pay.ui.PayResultUI", true);
        assertFalse(signal.detected);
        assertFalse(signal.strong);
        assertEquals("empty_text_no_ocr", signal.reason);
    }

    @Test
    public void emptyChatPageDoesNotAllowOcr() {
        PageSignal signal = detector.detectText("", "com.tencent.mm.ui.LauncherUI", true);
        assertFalse(signal.detected);
    }

    @Test
    public void recognizesReceiptConfirmationPage() {
        PageSignal signal = detector.detectText(
                "确认收款\n金额 ¥20.00\n付款方 张三",
                "com.tencent.mm.plugin.pay.ui.PayResultUI", false);
        assertTrue(signal.detected);
        assertTrue(signal.strong);
    }

    @Test
    public void recognizesReceivedTransferResultWithNewAlias() {
        PageSignal signal = detector.detectText(
                "你已收款，资金已存入零钱\n￥52.00\n零钱余额 ￥1,000.00",
                "com.tencent.mm.plugin.pay.ui.PayResultUI", false);
        assertTrue(signal.detected);
        assertTrue(signal.strong);
    }

    @Test
    public void chatActivityWinsOverTransferAnchor() {
        PageSignal signal = detector.detectText(
                "转账成功\n金额 ¥20.00",
                "com.tencent.mm.ui.chatting.ChattingUI", false);
        assertFalse(signal.detected);
    }

    @Test
    public void structuredResultNeedsTopTitleNearAmountAndAuxStructure() {
        PageSnapshot good = snapshot("com.tencent.mm.plugin.pay.ui.PayResultUI",
                "支付成功", "¥20.00", "商户 全家便利店", 200, 300, 380);
        PageSignal detected = detector.detect(good, good.activityClass);
        assertTrue(detected.detected);
        assertTrue(detected.strong);
        assertTrue(detected.reason.contains("amount_near"));

        PageSnapshot lowerTitle = snapshot("com.tencent.mm.plugin.pay.ui.PayResultUI",
                "支付成功", "¥20.00", "商户 全家便利店", 1500, 1600, 1680);
        assertFalse(detector.detect(lowerTitle, lowerTitle.activityClass).detected);

        PageSnapshot noAux = snapshot("com.tencent.mm.plugin.pay.ui.PayResultUI",
                "支付成功", "¥20.00", "", 200, 300, -1);
        assertFalse(detector.detect(noAux, noAux.activityClass).detected);
    }

    @Test
    public void weakPaidLabelNeedsMoreThanOneAuxCategory() {
        PageSnapshot weak = snapshot("com.tencent.mm.plugin.pay.ui.PayResultUI",
                "已支付", "¥20.00", "商户 全家便利店", 200, 300, 380);
        assertFalse(detector.detect(weak, weak.activityClass).detected);
    }

    @Test
    public void selectionOrShoppingCopyNeverPassesGate() {
        PageSnapshot shop = snapshot("com.taobao.tao.TradeConfirmActivity",
                "支付成功", "¥20.00", "请选择规格 立即购买", 300, 420, 520);
        assertFalse(detector.detect(shop, shop.activityClass).detected);
        assertFalse(detector.detectText("支付成功\\n¥20.00\\n立即购买", "", false).detected);
    }

    private static PageSnapshot snapshot(String activity, String title, String amount,
                                         String aux, int titleTop, int amountTop, int auxTop) {
        java.util.List<TextNode> nodes = new java.util.ArrayList<>();
        nodes.add(new TextNode(title, "", "android.widget.TextView", 80, titleTop, 700, titleTop + 80));
        nodes.add(new TextNode(amount, "", "android.widget.TextView", 80, amountTop, 700, amountTop + 80));
        if (auxTop >= 0) {
            nodes.add(new TextNode(aux, "", "android.widget.TextView", 80, auxTop, 700, auxTop + 80));
        }
        String text = title + "\\n" + amount + (auxTop >= 0 ? "\\n" + aux : "");
        return new PageSnapshot("com.tencent.mm", "android.widget.FrameLayout",
                Arrays.asList("android.widget.FrameLayout", "android.widget.TextView"),
                Collections.<String>emptyList(), "", text, false, nodes.size(), 0, 0,
                1000L, nodes, activity, 42, 1080, 2400);
    }
}

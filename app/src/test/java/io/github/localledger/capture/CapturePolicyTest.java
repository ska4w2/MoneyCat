package io.github.localledger.capture;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.ArrayList;

import io.github.localledger.model.CaptureChannel;
import io.github.localledger.model.ChannelStatus;
import io.github.localledger.model.ParsedFields;
import io.github.localledger.model.PendingReason;
import io.github.localledger.model.Transaction;
import io.github.localledger.model.TransactionType;

public class CapturePolicyTest {

    @Test
    public void detectsWechatAndAlipayChatActivities() {
        assertTrue(CapturePolicy.isChatActivity("com.tencent.mm.ui.chatting.ChattingUI", null));
        assertTrue(CapturePolicy.isChatActivity("com.alipay.mobile.chat.ui.ChatActivity", null));
        assertTrue(CapturePolicy.isChatActivity("com.tencent.mm.ui.LauncherUI",
                Arrays.asList("com.tencent.mm.ui.LauncherUI", "com.tencent.mm.plugin.chatroom.ChatroomUI")));
    }

    @Test
    public void paymentActivitiesAreNotChat() {
        assertFalse(CapturePolicy.isChatActivity("com.tencent.mm.plugin.pay.ui.PayResultUI", null));
        assertFalse(CapturePolicy.isChatActivity("com.eg.android.AlipayGphone.pay.PayResultActivity", null));
        assertFalse(CapturePolicy.isChatActivity("", null));
    }

    @Test
    public void incomeGateOnlyAffectsIncome() {
        assertTrue(CapturePolicy.shouldIgnoreSocialIncome(TransactionType.INCOME, false));
        assertFalse(CapturePolicy.shouldIgnoreSocialIncome(TransactionType.INCOME, true));
        assertFalse(CapturePolicy.shouldIgnoreSocialIncome(TransactionType.TRANSFER, false));
        assertFalse(CapturePolicy.shouldIgnoreSocialIncome(TransactionType.EXPENSE, false));
    }

    @Test
    public void onlyAppActivityClassesCanNameTheCurrentPage() {
        assertTrue(CaptureCoordinator.looksLikeActivityClass(
                "com.tencent.mm.plugin.pay.ui.PayResultUI"));
        assertTrue(CaptureCoordinator.looksLikeActivityClass(
                "com.eg.android.AlipayGphone.pay.PayResultActivity"));
        assertFalse(CaptureCoordinator.looksLikeActivityClass("android.widget.FrameLayout"));
        assertFalse(CaptureCoordinator.looksLikeActivityClass("android.view.View"));
        assertFalse(CaptureCoordinator.looksLikeActivityClass("androidx.appcompat.widget.AppCompatTextView"));
        assertFalse(CaptureCoordinator.looksLikeActivityClass("TextView"));
        assertFalse(CaptureCoordinator.looksLikeActivityClass(""));
        assertFalse(CaptureCoordinator.looksLikeActivityClass(null));
    }

    @Test
    public void completeOutgoingTransferPageCanAutoConfirmWithoutNotification() {
        Transaction transaction = transfer(TransactionType.TRANSFER, 2000L);
        ParsedFields parsed = fields(TransactionType.TRANSFER, 2000L, 0.75d, false);
        PageSignal signal = new PageSignal(true, true, false, 0.9, "TransferResultUI", "title");
        assertTrue(CapturePolicy.isTransferPageAutoConfirmable(transaction, parsed, signal,
                CaptureChannel.ACCESSIBILITY, ChannelStatus.SUCCESS));
    }

    @Test
    public void receiptAutoConfirmRequiresExplicitIncomingReceipt() {
        Transaction transaction = transfer(TransactionType.INCOME, 2000L);
        ParsedFields parsed = fields(TransactionType.INCOME, 2000L, 0.75d, false);
        PageSignal signal = new PageSignal(true, true, false, 0.9, "TransferResultUI", "title");
        assertFalse(CapturePolicy.isTransferPageAutoConfirmable(transaction, parsed, signal,
                CaptureChannel.ACCESSIBILITY, ChannelStatus.SUCCESS));
        parsed.incomingReceipt = true;
        assertTrue(CapturePolicy.isTransferPageAutoConfirmable(transaction, parsed, signal,
                CaptureChannel.ACCESSIBILITY, ChannelStatus.SUCCESS));
    }

    @Test
    public void uncertainOrConflictingTransferStaysPending() {
        Transaction transaction = transfer(TransactionType.TRANSFER, 2000L);
        ParsedFields parsed = fields(TransactionType.TRANSFER, 2000L, 0.75d, false);
        PageSignal signal = new PageSignal(true, true, false, 0.9, "TransferResultUI", "title");
        transaction.pendingReasons.add(PendingReason.SOURCE_CONFLICT);
        assertFalse(CapturePolicy.isTransferPageAutoConfirmable(transaction, parsed, signal,
                CaptureChannel.ACCESSIBILITY, ChannelStatus.SUCCESS));
        transaction.pendingReasons.clear();
        transaction.pendingReasons.add(PendingReason.MISSING_MERCHANT);
        parsed.confidence = 0.69d;
        assertFalse(CapturePolicy.isTransferPageAutoConfirmable(transaction, parsed, signal,
                CaptureChannel.ACCESSIBILITY, ChannelStatus.SUCCESS));
        parsed.confidence = 0.75d;
        parsed.amountCents = null;
        transaction.amountCents = null;
        assertFalse(CapturePolicy.isTransferPageAutoConfirmable(transaction, parsed, signal,
                CaptureChannel.ACCESSIBILITY, ChannelStatus.SUCCESS));
    }

    @Test
    public void notificationOrWeakTitleNeverAutoConfirmsTransfer() {
        Transaction transaction = transfer(TransactionType.TRANSFER, 2000L);
        ParsedFields parsed = fields(TransactionType.TRANSFER, 2000L, 0.75d, false);
        PageSignal strong = new PageSignal(true, true, false, 0.9, "TransferResultUI", "title");
        assertFalse(CapturePolicy.isTransferPageAutoConfirmable(transaction, parsed, strong,
                CaptureChannel.NOTIFICATION, ChannelStatus.SUCCESS));
        assertFalse(CapturePolicy.isTransferPageAutoConfirmable(transaction, parsed, strong,
                CaptureChannel.ACCESSIBILITY, ChannelStatus.EMPTY_TEXT));
        PageSignal weak = new PageSignal(true, false, false, 0.5, "TransferResultUI", "weak");
        assertFalse(CapturePolicy.isTransferPageAutoConfirmable(transaction, parsed, weak,
                CaptureChannel.ACCESSIBILITY, ChannelStatus.SUCCESS));
    }

    private static Transaction transfer(TransactionType type, long amount) {
        Transaction transaction = new Transaction();
        transaction.type = type;
        transaction.amountCents = amount;
        transaction.status = io.github.localledger.model.TransactionStatus.PENDING;
        transaction.pendingReasons = new ArrayList<>();
        transaction.pendingReasons.add(PendingReason.MISSING_MERCHANT);
        return transaction;
    }

    private static ParsedFields fields(TransactionType type, long amount,
                                       double confidence, boolean incomingReceipt) {
        ParsedFields parsed = new ParsedFields();
        parsed.type = type;
        parsed.amountCents = amount;
        parsed.confidence = confidence;
        parsed.incomingReceipt = incomingReceipt;
        return parsed;
    }
}

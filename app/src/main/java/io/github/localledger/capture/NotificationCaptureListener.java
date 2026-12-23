package io.github.localledger.capture;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Parcelable;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import io.github.localledger.LedgerApp;
import io.github.localledger.config.AppConfig;
import io.github.localledger.data.LedgerStore;
import io.github.localledger.model.AccountSourceRule;
import io.github.localledger.model.CaptureChannel;
import io.github.localledger.model.ChannelStatus;
import io.github.localledger.model.ParsedFields;
import io.github.localledger.model.SourceSnapshot;
import io.github.localledger.model.Transaction;
import io.github.localledger.util.Sanitizer;
import io.github.localledger.util.TargetApps;

/** 通知只做补充；支付宝按 P6 标记为尽力而为，不承诺完整。 */
public final class NotificationCaptureListener extends NotificationListenerService {
    private static final Pattern INTERESTING = Pattern.compile(
            "支付|付款|收款|转账|退款|到账|入账|扣款|消费|收入|支出|交易|账单|已支付|亲属卡");
    private volatile CapturePipeline pipeline;

    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
        LedgerApp app = LedgerApp.get(this);
        app.captureState().onNotificationConnected(System.currentTimeMillis());
        app.captureTrace().record("NOTIFICATION_CONNECTED", "", "", "connected");
        app.whenReady(new LedgerApp.ReadyCallback() {
            @Override
            public void onReady(LedgerStore store) {
                pipeline = new CapturePipeline(store,
                        new io.github.localledger.notify.TransactionNotifier(
                                NotificationCaptureListener.this));
                app.captureTrace().record("NOTIFICATION_READY", "", "", "store_ready");
            }

            @Override
            public void onError(String message) {
                pipeline = null;
                app.captureTrace().record("STORE_ERROR", "", "", "notification_ledger_not_ready");
            }
        });
    }

    @Override
    public void onListenerDisconnected() {
        LedgerApp app = LedgerApp.get(this);
        app.captureState().onNotificationDisconnected(System.currentTimeMillis());
        app.captureTrace().record("NOTIFICATION_DISCONNECTED", "", "", "disconnected");
        super.onListenerDisconnected();
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        if (sbn == null) return;
        String packageName = sbn.getPackageName();
        Notification notification = sbn.getNotification();
        if (notification == null) return;
        long now = System.currentTimeMillis();
        String channelId = notification.getChannelId() == null ? "" : notification.getChannelId();
        String channelName = channelName(channelId);
        Bundle extras = notification.extras;
        String title = text(extras, Notification.EXTRA_TITLE);
        String body = text(extras, Notification.EXTRA_TEXT);
        String big = text(extras, Notification.EXTRA_BIG_TEXT);
        String sub = text(extras, Notification.EXTRA_SUB_TEXT);
        String ticker = notification.tickerText == null ? "" : notification.tickerText.toString();
        String summary = text(extras, Notification.EXTRA_SUMMARY_TEXT);
        String info = text(extras, Notification.EXTRA_INFO_TEXT);
        String bigTitle = text(extras, Notification.EXTRA_TITLE_BIG);
        String conversationTitle = text(extras, Notification.EXTRA_CONVERSATION_TITLE);
        List<String> parts = new ArrayList<>();
        parts.add(title);
        parts.add(sub);
        parts.add(body);
        parts.add(big);
        parts.add(ticker);
        parts.add(summary);
        parts.add(info);
        parts.add(bigTitle);
        parts.add(conversationTitle);
        int lineCount = appendTextLines(extras, parts);
        int messageCount = appendMessages(extras, parts);
        String combined = NotificationTexts.combine(parts);
        LedgerApp ledgerApp = LedgerApp.get(this);
        if (TargetApps.isTarget(packageName)) {
            ledgerApp.captureState().onNotificationPosted(now);
            if (ledgerApp.captureTrace().isCollecting()) {
                JSONObject traceExtra = new JSONObject();
                try {
                    traceExtra.put("channel_id", channelId);
                    traceExtra.put("channel_name", channelName);
                    traceExtra.put("title_len", title.length());
                    traceExtra.put("text_len", body.length());
                    traceExtra.put("big_len", big.length());
                    traceExtra.put("sub_len", sub.length());
                    traceExtra.put("ticker_len", ticker.length());
                    traceExtra.put("summary_len", summary.length());
                    traceExtra.put("info_len", info.length());
                    traceExtra.put("title_big_len", bigTitle.length());
                    traceExtra.put("conversation_title_len", conversationTitle.length());
                    traceExtra.put("text_lines", lineCount);
                    traceExtra.put("message_lines", messageCount);
                    traceExtra.put("extracted_chars", combined.length());
                    traceExtra.put("visibility", notification.visibility);
                } catch (Exception ignored) {
                    // 通知正文之外的渠道字段仅作诊断。
                }
                ledgerApp.captureTrace().record("NOTIFICATION_EVENT", packageName, "",
                        "posted", traceExtra);
            }
        }
        // 仅当用户主动处于发现窗口时观察来源/渠道；不在此处保存通知正文。
        SourceDiscovery.observe(packageName, appLabel(packageName), channelId, channelName, now);
        if (!TargetApps.isTarget(packageName) && !hasEnabledSourceRule(packageName)) return;
        if (combined.isEmpty()) {
            ledgerApp.captureTrace().recordIfCollecting("NOTIFICATION_SKIPPED", packageName, "", "empty_text");
            return;
        }
        if (!INTERESTING.matcher(combined).find()) {
            ledgerApp.captureTrace().recordIfCollecting("NOTIFICATION_SKIPPED", packageName, "",
                    "no_interest_keyword");
            return;
        }
        ledgerApp.captureTrace().recordIfCollecting("NOTIFICATION_KEYWORD_MATCHED", packageName, "",
                "interesting");

        ParsedFields parsed = new PaymentTextParser().parse(combined, null, sbn.getPostTime());
        parsed.merchant = PaymentTextParser.extractCounterparty(title, combined);
        parsed.pageTime = null;
        parsed.confidence = Math.min(AppConfig.NOTIFICATION_CONFIDENCE_CAP,
                parsed.amountCents == null ? 0.25d : 0.40d);
        parsed.reasons.clear();
        if (parsed.amountCents == null) parsed.addReason(io.github.localledger.model.PendingReason.MISSING_AMOUNT);
        parsed.addReason(io.github.localledger.model.PendingReason.NOTIFICATION_ONLY);
        parsed.addReason(io.github.localledger.model.PendingReason.LOW_CONFIDENCE);
        parsed.metaJson = meta(title, packageName, notification);
        try {
            JSONObject meta = new JSONObject(parsed.metaJson);
            meta.put("channel_id", channelId);
            meta.put("channel_name", channelName);
            parsed.metaJson = meta.toString();
        } catch (org.json.JSONException ignored) {
            // 保持原有 meta；渠道字段只是辅助信息。
        }

        if (CapturePolicy.shouldIgnoreSocialIncome(parsed.type,
                ledgerApp.captureState().socialTransferIncomeEnabled())) {
            ledgerApp.captureTrace().recordIfCollecting("NOTIFICATION_SKIPPED", packageName, "",
                    "social_income_off");
            return;
        }

        ChannelStatus status = ChannelStatus.SUCCESS;
        SourceSnapshot source = new SourceSnapshot(CaptureChannel.NOTIFICATION, status,
                packageName, parsed.amountCents, parsed.merchant, sbn.getPostTime(), null,
                parsed.confidence, parsed.rawSummary, parsed.rawSha256, sbn.getPostTime(),
                parsed.metaJson, "", false);
        CapturePipeline active = pipeline;
        if (active == null) {
            LedgerApp app = LedgerApp.get(this);
            app.whenReady(new LedgerApp.ReadyCallback() {
                @Override
                public void onReady(LedgerStore store) {
                    pipeline = new CapturePipeline(store,
                            new io.github.localledger.notify.TransactionNotifier(
                                    NotificationCaptureListener.this));
                    Transaction transaction = pipeline.recordNotification(parsed, source);
                    afterNotificationRecorded(transaction);
                    requestOcrIfNeeded(transaction, parsed);
                }

                @Override
                public void onError(String message) {
                    // 账本不可用则丢弃本条通知补充，不弹错误打断用户
                }
            });
            return;
        }
        Transaction transaction = active.recordNotification(parsed, source);
        afterNotificationRecorded(transaction);
        requestOcrIfNeeded(transaction, parsed);
    }

    private void afterNotificationRecorded(Transaction transaction) {
        if (transaction == null) return;
        LedgerApp app = LedgerApp.get(this);
        CaptureTrace trace = app.captureTrace();
        if (!trace.isCollecting()) return;
        JSONObject extra = new JSONObject();
        try {
            extra.put("transaction_id", transaction.id);
            extra.put("pending", transaction.status != io.github.localledger.model.TransactionStatus.CONFIRMED);
            extra.put("amount_present", transaction.amountCents != null);
            extra.put("merchant_present", transaction.merchant != null && !transaction.merchant.trim().isEmpty());
            LedgerStore store = app.storeOrNull();
            extra.put("source_count", store == null ? 0 : store.loadSources(transaction.id).size());
        } catch (Exception ignored) {
            // 诊断附属字段失败不影响通知记录。
        }
        trace.record("NOTIFICATION_RECORDED", transaction.packageName, "", "stored", extra);
    }

    private boolean hasEnabledSourceRule(String packageName) {
        LedgerStore store = LedgerApp.get(this).storeOrNull();
        if (store == null) return false;
        try {
            List<AccountSourceRule> rules = store.listAccountSourceRulesForPackage(packageName);
            for (AccountSourceRule rule : rules) if (rule.enabled) return true;
        } catch (RuntimeException ignored) {
            return false;
        }
        return false;
    }

    private String channelName(String channelId) {
        if (channelId == null || channelId.isEmpty()) return "";
        try {
            NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (manager == null) return "";
            NotificationChannel channel = manager.getNotificationChannel(channelId);
            return channel == null || channel.getName() == null ? "" : channel.getName().toString();
        } catch (RuntimeException ignored) {
            return "";
        }
    }

    private String appLabel(String packageName) {
        try {
            PackageManager manager = getPackageManager();
            ApplicationInfo info = manager.getApplicationInfo(packageName, 0);
            CharSequence label = manager.getApplicationLabel(info);
            return label == null ? packageName : label.toString();
        } catch (PackageManager.NameNotFoundException | RuntimeException ignored) {
            return packageName;
        }
    }

    /**
     * 通知本身缺商户/金额时才尝试一次 OCR；已有商户且金额完整不截屏。
     * 截图由当前运行的无障碍服务代拍，通知监听器本身不申请任何截图权限。
     */
    private void requestOcrIfNeeded(Transaction transaction, ParsedFields parsed) {
        if (transaction == null) return;
        boolean missingMerchant = transaction.merchant == null
                || transaction.merchant.trim().isEmpty();
        boolean missingAmount = transaction.amountCents == null;
        if (!missingMerchant && !missingAmount) {
            LedgerApp.get(this).captureTrace().recordIfCollecting("NOTIFICATION_OCR_SKIP",
                    transaction.packageName, "", "fields_complete");
            return;
        }
        boolean requested = AccessibilityCaptureService.requestNotificationOcr(transaction,
                transaction.amountCents != null ? transaction.amountCents : parsed.amountCents);
        LedgerApp.get(this).captureTrace().recordIfCollecting("NOTIFICATION_OCR_REQUEST",
                transaction.packageName, "", requested ? "accepted" : "rejected");
    }

    private static String text(Bundle extras, String key) {
        if (extras == null) return "";
        CharSequence value = extras.getCharSequence(key);
        return value == null ? "" : value.toString();
    }

    private static int appendTextLines(Bundle extras, List<String> parts) {
        if (extras == null) return 0;
        try {
            CharSequence[] lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES);
            if (lines == null) return 0;
            int count = 0;
            for (CharSequence line : lines) {
                if (line == null || line.toString().trim().isEmpty()) continue;
                parts.add(line.toString());
                count++;
            }
            return count;
        } catch (RuntimeException ignored) {
            return 0;
        }
    }

    /** 读取 MessagingStyle 的文本；只取正文，不保存发送者、时间戳等会话元数据。 */
    private static int appendMessages(Bundle extras, List<String> parts) {
        if (extras == null) return 0;
        try {
            Parcelable[] messages = extras.getParcelableArray(Notification.EXTRA_MESSAGES);
            if (messages == null) return 0;
            int count = 0;
            for (Parcelable message : messages) {
                if (!(message instanceof Bundle)) continue;
                String value = text((Bundle) message, "text");
                if (value.trim().isEmpty()) continue;
                parts.add(value);
                count++;
            }
            return count;
        } catch (RuntimeException ignored) {
            return 0;
        }
    }

    private static String join(String... values) {
        StringBuilder builder = new StringBuilder();
        for (String value : values) {
            if (value == null || value.trim().isEmpty()) continue;
            if (builder.length() > 0) builder.append('\n');
            builder.append(value.trim());
        }
        return builder.toString();
    }

    private static String meta(String title, String packageName, Notification notification) {
        JSONObject meta = new JSONObject();
        try {
            meta.put("package", packageName);
            meta.put("title", Sanitizer.summarize(title, 80));
            meta.put("category", notification.category);
            meta.put("alipay_best_effort", AppConfig.ALIPAY_NOTIFICATION_BEST_EFFORT
                    && TargetApps.ALIPAY.equals(packageName));
            meta.put("channel", "notification");
        } catch (Exception ignored) {
            // 通知补充不因元数据失败中断
        }
        return meta.toString();
    }
}

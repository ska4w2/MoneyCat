package io.github.localledger.capture;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Intent;
import android.os.Build;
import android.view.accessibility.AccessibilityEvent;

import androidx.core.app.NotificationCompat;

import org.json.JSONObject;

import io.github.localledger.LedgerApp;
import io.github.localledger.R;
import io.github.localledger.data.LedgerStore;
import io.github.localledger.model.Transaction;
import io.github.localledger.ui.MainActivity;
import io.github.localledger.util.TargetApps;

/** 仅微信/支付宝前台激活；事件第一行包名过滤。 */
public final class AccessibilityCaptureService extends AccessibilityService {
    private static final String KEEPALIVE_CHANNEL = "capture_keepalive";
    private static final int KEEPALIVE_NOTIFICATION_ID = 7001;
    private static volatile AccessibilityCaptureService instance;
    private volatile CaptureCoordinator coordinator;

    /**
     * 通知监听器没有截图权限；由当前无障碍服务代拍。服务未运行/不在目标页时返回 false，
     * 通知记录照常保留为待确认，不因此启动任何常驻任务。
     */
    public static boolean requestNotificationOcr(Transaction transaction, Long expectedCents) {
        AccessibilityCaptureService service = instance;
        CaptureCoordinator active = service == null ? null : service.coordinator;
        return active != null && active.captureForNotification(transaction, expectedCents);
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        LedgerApp app = LedgerApp.get(this);
        startKeepAlive();
        app.captureState().onConnected(System.currentTimeMillis());
        JSONObject config = new JSONObject();
        try {
            AccessibilityServiceInfo info = getServiceInfo();
            if (info != null) {
                config.put("event_types", info.eventTypes);
                config.put("flags", info.flags);
                config.put("capabilities", info.getCapabilities());
                config.put("package_count", info.packageNames == null ? 0 : info.packageNames.length);
            }
        } catch (Exception ignored) {
            // 服务配置只用于诊断，读取失败不阻止连接。
        }
        app.captureTrace().record("SERVICE_CONNECTED", "", "", "connected", config);
        app.whenReady(new LedgerApp.ReadyCallback() {
            @Override
            public void onReady(LedgerStore store) {
                coordinator = new CaptureCoordinator(AccessibilityCaptureService.this, store,
                        app.captureState(), app.ocrEngine());
                app.captureTrace().record("SERVICE_READY", "", "", "store_ready");
            }

            @Override
            public void onError(String message) {
                // 账本打不开时不采集，避免生成无法落库的假记录
                coordinator = null;
                app.captureTrace().record("STORE_ERROR", "", "", "ledger_not_ready");
            }
        });
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        CharSequence packageName = event.getPackageName();
        if (packageName == null || !TargetApps.isTarget(packageName.toString())) return;
        LedgerApp app = LedgerApp.get(this);
        long now = System.currentTimeMillis();
        app.captureState().onEvent(now);
        app.captureState().markSelfTestEvent(now);
        String classNameText = event.getClassName() == null ? "" : event.getClassName().toString();
        String textText = event.getText() == null ? "" : android.text.TextUtils.join("\n", event.getText()).toString();
        if (app.captureTrace().isCollecting()) {
            JSONObject extra = new JSONObject();
            try {
                extra.put("text_len", textText.length());
                extra.put("event_time", event.getEventTime());
                extra.put("window_id", event.getWindowId());
            } catch (Exception ignored) {
                // 诊断附加字段失败不阻断事件。
            }
            app.captureTrace().record("ACCESSIBILITY_EVENT", packageName.toString(),
                    classNameText, AccessibilityEvent.eventTypeToString(event.getEventType()), extra);
        }
        CaptureCoordinator active = coordinator;
        if (active == null) {
            app.captureTrace().recordIfCollecting("EVENT_DROPPED", packageName.toString(),
                    classNameText, "coordinator_not_ready");
            return;
        }
        CharSequence className = event.getClassName();
        CharSequence text = event.getText() == null ? "" : android.text.TextUtils.join("\n", event.getText());
        android.view.accessibility.AccessibilityNodeInfo source = null;
        try {
            source = event.getSource();
        } catch (RuntimeException ignored) {
            // 个别系统/厂商实现不提供来源节点；WindowSurvey 仍可从窗口清单读取。
        }
        active.onAccessibilityEvent(packageName.toString(),
                className == null ? "" : className.toString(),
                text == null ? "" : text.toString(),
                event.getEventType(), event.getEventTime(), event.getWindowId(), source);
    }

    /** 前台服务保活：最近任务被清理时，ColorOS 会优先保留带常驻通知的采集进程。 */
    private void startKeepAlive() {
        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (manager == null) return;
        try {
            NotificationChannel channel = new NotificationChannel(KEEPALIVE_CHANNEL,
                    getString(R.string.capture_keepalive_channel),
                    NotificationManager.IMPORTANCE_LOW);
            channel.setDescription(getString(R.string.capture_keepalive_channel_desc));
            channel.setShowBadge(false);
            channel.enableLights(false);
            channel.enableVibration(false);
            channel.setSound(null, null);
            manager.createNotificationChannel(channel);

            Intent open = new Intent(this, MainActivity.class);
            open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            PendingIntent contentIntent = PendingIntent.getActivity(this, 0, open,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            NotificationCompat.Builder builder = new NotificationCompat.Builder(this, KEEPALIVE_CHANNEL)
                    .setSmallIcon(R.drawable.ic_app)
                    .setContentTitle(getString(R.string.capture_keepalive_title))
                    .setContentText(getString(R.string.capture_keepalive_text))
                    .setContentIntent(contentIntent)
                    .setOngoing(true)
                    .setShowWhen(false)
                    .setCategory(NotificationCompat.CATEGORY_SERVICE)
                    .setPriority(NotificationCompat.PRIORITY_MIN);
            startForeground(KEEPALIVE_NOTIFICATION_ID, builder.build());
            LedgerApp.get(this).captureTrace().record("KEEPALIVE_STARTED", "", "", "foreground");
        } catch (RuntimeException ex) {
            LedgerApp.get(this).captureTrace().record("KEEPALIVE_FAILED", "", "",
                    ex.getClass().getSimpleName());
        }
    }

    private void stopKeepAlive() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE);
            } else {
                stopForeground(true);
            }
        } catch (RuntimeException ignored) {
            // 前台服务已经结束或系统正在回收，无需再处理。
        }
    }

    @Override
    public void onInterrupt() {
        LedgerApp app = LedgerApp.get(this);
        app.captureState().onDisconnected(System.currentTimeMillis());
        app.captureTrace().record("SERVICE_INTERRUPT", "", "", "interrupt");
        stopKeepAlive();
        CaptureCoordinator active = coordinator;
        if (active != null) active.shutdown();
        coordinator = null;
        if (instance == this) instance = null;
    }

    @Override
    public boolean onUnbind(Intent intent) {
        LedgerApp app = LedgerApp.get(this);
        app.captureState().onDisconnected(System.currentTimeMillis());
        app.captureTrace().record("SERVICE_UNBIND", "", "", "unbound");
        stopKeepAlive();
        CaptureCoordinator active = coordinator;
        if (active != null) active.shutdown();
        coordinator = null;
        if (instance == this) instance = null;
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        LedgerApp.get(this).captureTrace().record("SERVICE_DESTROY", "", "", "destroyed");
        stopKeepAlive();
        CaptureCoordinator active = coordinator;
        if (active != null) active.shutdown();
        coordinator = null;
        if (instance == this) instance = null;
        super.onDestroy();
    }
}

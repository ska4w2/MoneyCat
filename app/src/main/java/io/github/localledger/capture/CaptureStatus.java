package io.github.localledger.capture;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.Context;
import android.view.accessibility.AccessibilityManager;

import androidx.core.app.NotificationManagerCompat;

/** 系统授权状态与自检结果判定。自检只验证目标 App 事件是否到达。 */
public final class CaptureStatus {
    public enum SelfCheckResult {
        SYSTEM_OFF, NOT_CONNECTED, NO_EVENT, EVENT_RECEIVED
    }

    private CaptureStatus() {
    }

    public static boolean accessibilityEnabled(Context context) {
        AccessibilityManager manager = (AccessibilityManager)
                context.getSystemService(Context.ACCESSIBILITY_SERVICE);
        if (manager == null || !manager.isEnabled()) return false;
        for (AccessibilityServiceInfo info : manager.getEnabledAccessibilityServiceList(
                AccessibilityServiceInfo.FEEDBACK_ALL_MASK)) {
            if (info.getId() != null && info.getId().endsWith("AccessibilityCaptureService")) {
                return true;
            }
        }
        return false;
    }

    public static boolean screenshotCapable(Context context) {
        AccessibilityManager manager = (AccessibilityManager)
                context.getSystemService(Context.ACCESSIBILITY_SERVICE);
        if (manager == null) return false;
        for (AccessibilityServiceInfo info : manager.getEnabledAccessibilityServiceList(
                AccessibilityServiceInfo.FEEDBACK_ALL_MASK)) {
            if (info.getId() != null && info.getId().endsWith("AccessibilityCaptureService")
                    && (info.getCapabilities()
                    & AccessibilityServiceInfo.CAPABILITY_CAN_TAKE_SCREENSHOT) != 0) {
                return true;
            }
        }
        return false;
    }

    public static boolean notificationListenerEnabled(Context context) {
        return NotificationManagerCompat.getEnabledListenerPackages(context)
                .contains(context.getPackageName());
    }

    public static SelfCheckResult classifySelfCheck(boolean enabled, long connectedAt,
                                                    long disconnectedAt, long startedAt,
                                                    long eventAt) {
        if (!enabled) return SelfCheckResult.SYSTEM_OFF;
        if (startedAt > 0 && eventAt >= startedAt) return SelfCheckResult.EVENT_RECEIVED;
        boolean connected = connectedAt > 0
                && (disconnectedAt == 0 || disconnectedAt < connectedAt);
        return connected ? SelfCheckResult.NO_EVENT : SelfCheckResult.NOT_CONNECTED;
    }
}

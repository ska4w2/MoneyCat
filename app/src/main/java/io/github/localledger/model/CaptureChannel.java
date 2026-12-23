package io.github.localledger.model;

/** 来源优先级：无障碍 > OCR > 通知 > 短信；手动录入不参与自动仲裁。 */
public enum CaptureChannel {
    ACCESSIBILITY("ACCESSIBILITY", "无障碍", 40),
    OCR("OCR", "OCR", 30),
    NOTIFICATION("NOTIFICATION", "通知", 20),
    SMS("SMS", "短信", 10),
    IMPORT("IMPORT", "导入", 5),
    MANUAL("MANUAL", "手动", 100);

    public final String wireName;
    public final String displayName;
    public final int priority;

    CaptureChannel(String wireName, String displayName, int priority) {
        this.wireName = wireName;
        this.displayName = displayName;
        this.priority = priority;
    }

    public static CaptureChannel fromWire(String value) {
        if (value == null) return ACCESSIBILITY;
        for (CaptureChannel channel : values()) {
            if (channel.wireName.equalsIgnoreCase(value)) return channel;
        }
        return ACCESSIBILITY;
    }
}

package io.github.localledger.capture;

public final class PageSignal {
    public final boolean detected;
    public final boolean strong;
    public final boolean emptyText;
    public final double confidence;
    public final String activityClass;
    public final String reason;

    public PageSignal(boolean detected, boolean strong, boolean emptyText,
                      double confidence, String activityClass, String reason) {
        this.detected = detected;
        this.strong = strong;
        this.emptyText = emptyText;
        this.confidence = Math.max(0d, Math.min(1d, confidence));
        this.activityClass = activityClass == null ? "" : activityClass;
        this.reason = reason == null ? "" : reason;
    }

    public static PageSignal none(String className, String reason) {
        return new PageSignal(false, false, false, 0d, className, reason);
    }
}

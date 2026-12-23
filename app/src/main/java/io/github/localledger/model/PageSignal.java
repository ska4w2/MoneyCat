package io.github.localledger.model;

/** 页面是否像支付结果页，以及为什么。 */
public final class PageSignal {
    public final boolean detected;
    public final boolean strong;
    public final boolean emptyText;
    public final double confidence;
    public final String activityClass;
    public final String reason;

    public PageSignal(boolean detected,
                      boolean strong,
                      boolean emptyText,
                      double confidence,
                      String activityClass,
                      String reason) {
        this.detected = detected;
        this.strong = strong;
        this.emptyText = emptyText;
        this.confidence = confidence;
        this.activityClass = activityClass;
        this.reason = reason;
    }

    public static PageSignal none(String reason) {
        return new PageSignal(false, false, false, 0d, null, reason);
    }
}

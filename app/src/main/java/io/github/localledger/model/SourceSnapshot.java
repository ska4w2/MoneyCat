package io.github.localledger.model;

/**
 * 一次来源采集的不可变结果。只保存脱敏摘要，不保存页面原文或截图。
 */
public final class SourceSnapshot {
    public final CaptureChannel channel;
    public final ChannelStatus status;
    public final String packageName;
    public final Long amountCents;
    public final String merchant;
    public final long eventTime;
    public final Long pageTime;
    public final double confidence;
    public final String rawSummary;
    public final String rawSha256;
    public final Long notificationPostTime;
    public final String metaJson;
    public final String sessionId;
    public final boolean textEmpty;

    public SourceSnapshot(CaptureChannel channel,
                          ChannelStatus status,
                          String packageName,
                          Long amountCents,
                          String merchant,
                          long eventTime,
                          Long pageTime,
                          double confidence,
                          String rawSummary,
                          String rawSha256,
                          Long notificationPostTime,
                          String metaJson,
                          String sessionId,
                          boolean textEmpty) {
        this.channel = channel;
        this.status = status;
        this.packageName = packageName == null ? "" : packageName;
        this.amountCents = amountCents;
        this.merchant = merchant;
        this.eventTime = eventTime;
        this.pageTime = pageTime;
        this.confidence = clamp(confidence);
        this.rawSummary = rawSummary;
        this.rawSha256 = rawSha256;
        this.notificationPostTime = notificationPostTime;
        this.metaJson = metaJson;
        this.sessionId = sessionId;
        this.textEmpty = textEmpty;
    }

    private static double clamp(double value) {
        if (Double.isNaN(value)) return 0d;
        return Math.max(0d, Math.min(1d, value));
    }
}

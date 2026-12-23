package io.github.localledger.config;

/**
 * 探针结论注入的运行时投影。数据不足的项明确标“未测”，不把默认值伪装成实测值。
 */
public final class CalibrationProfile {
    public static final String PROFILE_ID = "stage1-conservative-2026-12";

    public static final String P1 = "未测（0 个有效微信支付页样本；唯一 accessibility 记录为手动补记）";
    public static final String P2 = "未测（0 个支付宝支付页样本）";
    public static final String P3 = "未观察到（无有效支付页；sensitive 计数均为 0）";
    public static final String P4 = "无法判断（连接 1、断开 0，无回收样本）";
    public static final String P5 = "OCR 中位 568ms，P90 1028ms；内存增量峰值 55,747KB（约 54.4MiB）；真实支付页未验证";
    public static final String P6 = "微信可用（1 条已支付通知 + 2 条亲属卡通知）；支付宝未测";
    public static final String P7 = "无有效配对；默认 120 秒";
    public static final String P8 = "部分（仅退款通知；无原交易单号/商户/原金额）";
    public static final String P9 = "无真实样本；默认人工确认，不自动合并";
    public static final String P10 = "未测；短信模块不打包";

    public static final boolean OCR_PRIMARY_WHEN_ACCESSIBILITY_EMPTY = true;
    public static final boolean IS_ACCESSIBILITY_TOOL = false;
    public static final boolean USE_FOREGROUND_SERVICE = false;
    public static final boolean AUTO_LINK_REFUND = false;
    public static final boolean AUTO_MERGE_SAME_MERCHANT_DOUBLE = false;
    public static final boolean INCLUDE_SMS_MODULE = false;

    private CalibrationProfile() {
    }

    public static String summaryForSettings() {
        return "P1 " + P1 + "\n"
                + "P2 " + P2 + "\n"
                + "P3 " + P3 + "\n"
                + "P4 " + P4 + "\n"
                + "P5 " + P5 + "\n"
                + "P6 " + P6 + "\n"
                + "P7 " + P7 + "\n"
                + "P8 " + P8 + "\n"
                + "P9 " + P9 + "\n"
                + "P10 " + P10;
    }
}

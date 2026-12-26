package io.github.localledger.importing;

/** 导入文件类型。 */
public enum ImportFormat {
    APP_JSON("本 App JSON"),
    WECHAT_CSV("微信账单 CSV"),
    WECHAT_XLSX("微信账单 XLSX"),
    ALIPAY_CSV("支付宝账单 CSV"),
    ALIPAY_XLSX("支付宝账单 XLSX"),
    GENERIC_CSV("通用账单 CSV"),
    GENERIC_XLSX("通用账单 XLSX"),
    UNKNOWN("未识别");

    public final String displayName;

    ImportFormat(String displayName) {
        this.displayName = displayName;
    }
}
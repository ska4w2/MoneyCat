package io.github.localledger.util;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;

public final class TargetApps {
    public static final String WECHAT = "com.tencent.mm";
    public static final String ALIPAY = "com.eg.android.AlipayGphone";

    private TargetApps() {
    }

    public static boolean isTarget(String packageName) {
        return WECHAT.equals(packageName) || ALIPAY.equals(packageName);
    }

    public static String displayName(String packageName) {
        if (WECHAT.equals(packageName)) return "微信";
        if (ALIPAY.equals(packageName)) return "支付宝";
        return packageName == null ? "未知" : packageName;
    }

    public static AppVersion version(Context context, String packageName) {
        try {
            PackageInfo info = context.getPackageManager().getPackageInfo(packageName, 0);
            String name = info.versionName == null ? "?" : info.versionName;
            long code = info.getLongVersionCode();
            return new AppVersion(true, name, code);
        } catch (PackageManager.NameNotFoundException ex) {
            return new AppVersion(false, "未安装", -1);
        }
    }

    public static final class AppVersion {
        public final boolean installed;
        public final String versionName;
        public final long versionCode;

        AppVersion(boolean installed, String versionName, long versionCode) {
            this.installed = installed;
            this.versionName = versionName;
            this.versionCode = versionCode;
        }

        public String display() {
            return installed ? versionName : "未安装";
        }
    }
}

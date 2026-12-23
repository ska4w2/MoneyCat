package io.github.localledger.model;

public enum ChannelStatus {
    SUCCESS("SUCCESS", "成功"),
    EMPTY_TEXT("EMPTY_TEXT", "空文本"),
    TIMEOUT("TIMEOUT", "超时"),
    SERVICE_NOT_RUNNING("SERVICE_NOT_RUNNING", "服务未运行"),
    PERMISSION_MISSING("PERMISSION_MISSING", "权限缺失"),
    SYSTEM_BLOCKED("SYSTEM_BLOCKED", "系统拦截"),
    CAPTURE_FAILED("CAPTURE_FAILED", "采集失败"),
    PENDING("PENDING", "处理中");

    public final String wireName;
    public final String displayName;

    ChannelStatus(String wireName, String displayName) {
        this.wireName = wireName;
        this.displayName = displayName;
    }

    public boolean isSuccess() {
        return this == SUCCESS;
    }

    public static ChannelStatus fromWire(String value) {
        if (value == null) return CAPTURE_FAILED;
        for (ChannelStatus status : values()) {
            if (status.wireName.equalsIgnoreCase(value)) return status;
        }
        return CAPTURE_FAILED;
    }
}

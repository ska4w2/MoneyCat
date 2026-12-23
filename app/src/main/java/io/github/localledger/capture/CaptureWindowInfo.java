package io.github.localledger.capture;

/** 脱敏后的交互窗口概要，仅用于本次快照选择及本机诊断。 */
public final class CaptureWindowInfo {
    public final int windowId;
    public final String packageName;
    public final int type;
    public final boolean active;
    public final boolean focused;
    public final int left;
    public final int top;
    public final int right;
    public final int bottom;
    public final int nodeCount;
    public final int textLength;
    public final boolean getTextEmpty;
    public final boolean selected;

    public CaptureWindowInfo(int windowId, String packageName, int type, boolean active, boolean focused,
                             int left, int top, int right, int bottom, int nodeCount,
                             int textLength, boolean getTextEmpty, boolean selected) {
        this.windowId = windowId;
        this.packageName = packageName == null ? "" : packageName;
        this.type = type;
        this.active = active;
        this.focused = focused;
        this.left = left;
        this.top = top;
        this.right = right;
        this.bottom = bottom;
        this.nodeCount = nodeCount;
        this.textLength = textLength;
        this.getTextEmpty = getTextEmpty;
        this.selected = selected;
    }

    public int area() {
        return Math.max(0, right - left) * Math.max(0, bottom - top);
    }
}

package io.github.localledger.capture;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** 一次 getWindows() 读取得到的多窗口快照。primary 为最小面积以外的主窗口，而非盲取 rootInActiveWindow。 */
public final class WindowSurvey {
    public final PageSnapshot primary;
    public final List<CaptureWindowInfo> windows;
    public final boolean targetForeground;
    public final String reason;

    public WindowSurvey(PageSnapshot primary, List<CaptureWindowInfo> windows,
                        boolean targetForeground, String reason) {
        this.primary = primary;
        this.windows = windows == null ? Collections.<CaptureWindowInfo>emptyList()
                : Collections.unmodifiableList(new ArrayList<>(windows));
        this.targetForeground = targetForeground;
        this.reason = reason == null ? "" : reason;
    }

    public static WindowSurvey none(List<CaptureWindowInfo> windows, boolean targetForeground, String reason) {
        return new WindowSurvey(null, windows, targetForeground, reason);
    }
}

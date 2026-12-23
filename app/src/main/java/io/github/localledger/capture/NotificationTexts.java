package io.github.localledger.capture;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 纯文本工具：把通知的标题、正文、长文本、行文本与会话消息合并成一段去重后的文本。
 * 不读取系统状态，也不依赖 Android 框架，便于在 JVM 单元测试中验证规则。
 */
public final class NotificationTexts {
    private NotificationTexts() {}

    public static String combine(Iterable<String> values) {
        if (values == null) return "";
        List<String> ordered = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (String value : values) {
            if (value == null) continue;
            String trimmed = value.trim();
            if (trimmed.isEmpty() || !seen.add(trimmed)) continue;
            ordered.add(trimmed);
        }
        return String.join("\n", ordered);
    }
}

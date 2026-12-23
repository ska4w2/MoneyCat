package io.github.localledger.model;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** 阶段 1 只有基础分类和手动选择；关键词学习在阶段 3。 */
public final class Categories {
    public static final String NONE = "未分类";
    public static final String TRANSFER = "转账";
    public static final List<String> ALL = Collections.unmodifiableList(Arrays.asList(
            "餐饮", "交通", "购物", "居住", "医疗", "教育", "娱乐", "人情", "转账", "其他"
    ));

    private Categories() {
    }

    public static String safe(String value) {
        return value == null || value.trim().isEmpty() ? NONE : value.trim();
    }
}

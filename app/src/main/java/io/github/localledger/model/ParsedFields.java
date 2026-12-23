package io.github.localledger.model;

import java.util.ArrayList;
import java.util.List;

/** 解析层输出，不依赖 Android。 */
public final class ParsedFields {
    public Long amountCents;
    public String merchant;
    public TransactionType type;
    /** 页面是否明确处于收款方已收款的结果态。 */
    public boolean incomingReceipt;
    public String subType;
    public Long pageTime;
    public double confidence;
    public final List<PendingReason> reasons = new ArrayList<>();
    public String rawSummary;
    public String rawSha256;
    public String metaJson;

    public void addReason(PendingReason reason) {
        if (reason != null && !reasons.contains(reason)) reasons.add(reason);
    }
}

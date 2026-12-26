package io.github.localledger.model;

import java.util.ArrayList;
import java.util.List;

/**
 * 账本交易实体，与 SQLCipher 的 transactions 表一一对应。
 * type / amountCents 允许为空，表示采集后仍待确认。
 */
public final class Transaction {
    public static final String TRANSFER_OUT = "OUT";
    public static final String TRANSFER_IN = "IN";
    public static final String TRANSFER_INTERNAL = "INTERNAL";

    public long id;
    public TransactionType type = TransactionType.EXPENSE;
    public String subType = "";
    public Long amountCents;
    public String currency = "CNY";
    public String merchant = "";
    public String packageName = "";
    public String category = "未分类";
    public Long accountId;
    public String transferDirection = "";
    public Long transferFromAccountId;
    public Long transferToAccountId;
    public long eventTime;
    public Long pageTime;
    public CaptureChannel captureChannel = CaptureChannel.MANUAL;
    public ChannelStatus channelStatus = ChannelStatus.SUCCESS;
    public double confidence;
    public String dedupFingerprint = "";
    public String sourceRaw = "";
    public Long linkedExpenseId;
    public TransactionStatus status = TransactionStatus.PENDING;
    public List<PendingReason> pendingReasons = new ArrayList<>();
    public boolean refunded;
    /** 仅影响收支统计/预算/预测；仍按真实账户变动计入余额。 */
    public boolean excludeFromStats;
    public int ruleVersion = 1;
    public String note = "";
    /** 导入/人工解释为何计入或排除统计；不改变金额。 */
    public String statsReason = "";
    /** 分类和性质由哪条规则确定，例如 USER、SERIAL、KEYWORD、DEFAULT。 */
    public String classificationSource = "";
    public String originalCategory = "";
    public String transferScope = "";
    public String pairState = "";
    public String refundPolicy = "LINK";
    public long importBatchId;
    public long classificationRuleId = -1L;
    public String externalTxnNo = "";
    public String accountHint = "";
    public String fromAccountHint = "";
    public String toAccountHint = "";
    public long createdAt;
    public long updatedAt;

    /** 仅用于待确认列表的预测，不写数据库。 */
    public String predictedCategory = "";
    public String predictionReason = "";

    public boolean hasAmount() {
        return amountCents != null && amountCents > 0;
    }

    public boolean isAutoCaptured() {
        return captureChannel != CaptureChannel.MANUAL;
    }

    public boolean needsReview() {
        return status != TransactionStatus.CONFIRMED;
    }

    public String typeDisplayName() {
        return type == null ? "待判定" : type.displayName;
    }

    public Transaction copy() {
        Transaction copy = new Transaction();
        copy.id = id;
        copy.type = type;
        copy.subType = subType;
        copy.amountCents = amountCents;
        copy.currency = currency;
        copy.merchant = merchant;
        copy.packageName = packageName;
        copy.category = category;
        copy.accountId = accountId;
        copy.transferDirection = transferDirection;
        copy.transferFromAccountId = transferFromAccountId;
        copy.transferToAccountId = transferToAccountId;
        copy.eventTime = eventTime;
        copy.pageTime = pageTime;
        copy.captureChannel = captureChannel;
        copy.channelStatus = channelStatus;
        copy.confidence = confidence;
        copy.dedupFingerprint = dedupFingerprint;
        copy.sourceRaw = sourceRaw;
        copy.linkedExpenseId = linkedExpenseId;
        copy.status = status;
        copy.pendingReasons = new ArrayList<>(pendingReasons);
        copy.refunded = refunded;
        copy.excludeFromStats = excludeFromStats;
        copy.ruleVersion = ruleVersion;
        copy.note = note;
        copy.statsReason = statsReason;
        copy.classificationSource = classificationSource;
        copy.originalCategory = originalCategory;
        copy.transferScope = transferScope;
        copy.pairState = pairState;
        copy.refundPolicy = refundPolicy;
        copy.importBatchId = importBatchId;
        copy.classificationRuleId = classificationRuleId;
        copy.externalTxnNo = externalTxnNo;
        copy.accountHint = accountHint;
        copy.fromAccountHint = fromAccountHint;
        copy.toAccountHint = toAccountHint;
        copy.createdAt = createdAt;
        copy.updatedAt = updatedAt;
        copy.predictedCategory = predictedCategory;
        copy.predictionReason = predictionReason;
        return copy;
    }
}
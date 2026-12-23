package io.github.localledger.model;

public final class TransactionSource {
    public long id;
    public long transactionId;
    public SourceSnapshot snapshot;
    public long createdAt;

    public TransactionSource() {
    }

    public TransactionSource(long id, long transactionId, SourceSnapshot snapshot, long createdAt) {
        this.id = id;
        this.transactionId = transactionId;
        this.snapshot = snapshot;
        this.createdAt = createdAt;
    }
}

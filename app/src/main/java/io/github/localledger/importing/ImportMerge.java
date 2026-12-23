package io.github.localledger.importing;

/**
 * 官方账单行命中已有应用内记录后的合并计划。只补充来源，不把同一笔消费再加一次。
 */
public final class ImportMerge {
    public final long existingId;
    public final ImportRow row;

    public ImportMerge(long existingId, ImportRow row) {
        this.existingId = existingId;
        this.row = row;
    }
}

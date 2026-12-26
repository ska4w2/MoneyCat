package io.github.localledger.importing;

import java.util.ArrayList;
import java.util.List;

import io.github.localledger.model.SourceSnapshot;
import io.github.localledger.model.Transaction;

/** 一笔待导入交易及其来源。导入时重新分配 id，不覆盖现有账本。 */
public final class ImportRow {
    public final Transaction transaction;
    public final List<SourceSnapshot> sources;
    /** 官方账单单号等稳定外部标识；没有时为空。 */
    public final String externalRef;
    public String sheetName = "";
    public int sourceRow;
    public boolean hidden;
    public String classificationSource = "";

    public ImportRow(Transaction transaction, List<SourceSnapshot> sources, String externalRef) {
        this.transaction = transaction;
        this.sources = sources == null ? new ArrayList<>() : new ArrayList<>(sources);
        this.externalRef = externalRef == null ? "" : externalRef;
    }

    public String sourceSessionId() {
        if (!externalRef.isEmpty()) return externalRef;
        for (SourceSnapshot source : sources) {
            if (source.sessionId != null && !source.sessionId.isEmpty()) return source.sessionId;
        }
        return "";
    }
}
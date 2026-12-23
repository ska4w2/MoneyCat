package io.github.localledger.importing;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;

import io.github.localledger.model.CaptureChannel;
import io.github.localledger.model.ChannelStatus;
import io.github.localledger.model.SourceSnapshot;
import io.github.localledger.model.Transaction;
import io.github.localledger.model.TransactionType;

public class ImportPlannerTest {
    @Test
    public void skipsExistingSessionAndFileDuplicates() {
        ImportRow first = row("import:wx:1", "fp1");
        ImportRow duplicateSession = row("import:wx:1", "fp2");
        ImportRow duplicateFingerprint = row("import:wx:2", "fp1");
        ImportRow keep = row("import:wx:3", "fp3");
        ImportPlanner.ExistingIndex existing = new ImportPlanner.ExistingIndex(
                Collections.singleton("import:wx:3"), Collections.emptySet());
        ImportPlanner.Plan plan = new ImportPlanner().plan(
                Arrays.asList(first, duplicateSession, duplicateFingerprint, keep), existing);
        assertEquals(1, plan.importable.size());
        assertEquals(3, plan.duplicateRows);
        assertEquals(first, plan.importable.get(0));
    }

    @Test
    public void sameMerchantSameAmountDifferentOrdersAreBothKept() {
        ImportRow one = row("import:wx:1", "fp1");
        ImportRow two = row("import:wx:2", "fp2");
        List<ImportRow> rows = new ArrayList<>(Arrays.asList(one, two));
        ImportPlanner.Plan plan = new ImportPlanner().plan(rows,
                new ImportPlanner.ExistingIndex(Collections.emptySet(), Collections.emptySet()));
        assertEquals(2, plan.importable.size());
        assertEquals(0, plan.duplicateRows);
    }

    private static ImportRow row(String session, String fingerprint) {
        Transaction transaction = new Transaction();
        transaction.type = TransactionType.EXPENSE;
        transaction.amountCents = 2000L;
        transaction.merchant = "全家";
        transaction.eventTime = 1764550000000L;
        transaction.dedupFingerprint = fingerprint;
        SourceSnapshot source = new SourceSnapshot(CaptureChannel.IMPORT,
                ChannelStatus.SUCCESS, "com.tencent.mm", 2000L, "全家",
                1764550000000L, null, 0.9, "", "", null, "{}", session, false);
        return new ImportRow(transaction, Collections.singletonList(source), session);
    }
}

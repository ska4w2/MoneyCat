package io.github.localledger.importing;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import io.github.localledger.model.CaptureChannel;
import io.github.localledger.model.Transaction;
import io.github.localledger.model.TransactionType;
import io.github.localledger.util.Sanitizer;

/**
 * 导入计划：在写库前完成文件内/账本内去重。
 *
 * <p>默认仍然是旧的“重复只能跳过”。启用对账合并时，只有强匹配的官方账单行
 * 才会合并到已有应用内记录；不唯一、冲突或时间超出 120 秒的行不会偷偷写一笔新账。</p>
 */
public final class ImportPlanner {
    public static final long MERGE_WINDOW_MS = 120_000L;

    public static final class ExistingIndex {
        public final Set<String> sourceSessionIds;
        public final Set<String> fingerprints;
        public final List<Transaction> transactions;

        public ExistingIndex(Set<String> sourceSessionIds, Set<String> fingerprints) {
            this(sourceSessionIds, fingerprints, Collections.emptyList());
        }

        public ExistingIndex(Set<String> sourceSessionIds, Set<String> fingerprints,
                             List<Transaction> transactions) {
            this.sourceSessionIds = sourceSessionIds == null
                    ? Collections.emptySet() : new LinkedHashSet<>(sourceSessionIds);
            this.fingerprints = fingerprints == null
                    ? Collections.emptySet() : new LinkedHashSet<>(fingerprints);
            this.transactions = transactions == null
                    ? Collections.emptyList() : new ArrayList<>(transactions);
        }

        public static ExistingIndex empty() {
            return new ExistingIndex(Collections.emptySet(), Collections.emptySet());
        }
    }

    public static final class Plan {
        public final List<ImportRow> importable;
        public final List<ImportMerge> merges;
        public final int duplicateRows;
        public final int heldRows;
        public final List<String> notes;

        Plan(List<ImportRow> importable, int duplicateRows, List<String> notes) {
            this(importable, Collections.emptyList(), duplicateRows, 0, notes);
        }

        Plan(List<ImportRow> importable, List<ImportMerge> merges, int duplicateRows,
             int heldRows, List<String> notes) {
            this.importable = importable;
            this.merges = merges;
            this.duplicateRows = duplicateRows;
            this.heldRows = heldRows;
            this.notes = notes;
        }
    }

    public Plan plan(List<ImportRow> rows, ExistingIndex existing) {
        return plan(rows, existing, false);
    }

    /**
     * @param allowMerge true 仅用于微信/支付宝官方账单的对账合并；备份 JSON 永不走这里。
     */
    public Plan plan(List<ImportRow> rows, ExistingIndex existing, boolean allowMerge) {
        ExistingIndex index = existing == null ? ExistingIndex.empty() : existing;
        List<ImportRow> importable = new ArrayList<>();
        List<ImportMerge> merges = new ArrayList<>();
        List<String> notes = new ArrayList<>();
        Set<String> seenSessions = new LinkedHashSet<>();
        Set<String> seenFingerprints = new LinkedHashSet<>();
        Set<Long> claimedTargets = new HashSet<>();
        int duplicates = 0;
        int held = 0;
        if (rows == null) rows = Collections.emptyList();
        for (ImportRow row : rows) {
            if (row == null || row.transaction == null) {
                duplicates++;
                continue;
            }
            Transaction incoming = row.transaction;
            String session = row.sourceSessionId();
            String fingerprint = safe(incoming.dedupFingerprint);
            boolean duplicate = false;
            if (!session.isEmpty()
                    && (index.sourceSessionIds.contains(session) || seenSessions.contains(session))) {
                duplicate = true;
            }
            if (!duplicate && !fingerprint.isEmpty()) {
                if (!allowMerge) {
                    if (index.fingerprints.contains(fingerprint)
                            || seenFingerprints.contains(fingerprint)) {
                        duplicate = true;
                    }
                } else if (session.isEmpty()
                        && (index.fingerprints.contains(fingerprint)
                        || seenFingerprints.contains(fingerprint))) {
                    duplicate = true;
                }
            }
            if (duplicate) {
                duplicates++;
                note(notes, "重复跳过：" + describe(row));
                continue;
            }
            if (allowMerge) {
                Transaction target = findMergeTarget(incoming, index.transactions);
                if (target != null) {
                    if (!claimedTargets.add(target.id)) {
                        held++;
                        note(notes, "存疑未导入（同一笔已有记录命中多条导入）："
                                + describe(row));
                        remember(session, fingerprint, seenSessions, seenFingerprints);
                        continue;
                    }
                    merges.add(new ImportMerge(target.id, row));
                    remember(session, fingerprint, seenSessions, seenFingerprints);
                    continue;
                }
                if (hasNearCandidate(incoming, index.transactions)) {
                    held++;
                    note(notes, "存疑未导入（已有相同金额和时间的记录，但无法唯一确认）："
                            + describe(row));
                    remember(session, fingerprint, seenSessions, seenFingerprints);
                    continue;
                }
            }
            importable.add(row);
            remember(session, fingerprint, seenSessions, seenFingerprints);
        }
        return new Plan(importable, merges, duplicates, held, notes);
    }

    /**
     * 返回唯一可靠的目标；冲突/多候选/超过 120 秒都返回 null。
     */
    private Transaction findMergeTarget(Transaction incoming, List<Transaction> existing) {
        if (incoming == null || existing == null) return null;
        List<Transaction> candidates = nearCandidates(incoming, existing);
        if (candidates.isEmpty()) return null;
        List<Transaction> exact = new ArrayList<>();
        for (Transaction candidate : candidates) {
            if (!directionCompatible(candidate, incoming)) return null;
            String left = normalize(candidate.merchant);
            String right = normalize(incoming.merchant);
            if (!left.isEmpty() && !right.isEmpty() && left.equals(right)) {
                exact.add(candidate);
            }
        }
        if (exact.size() == 1) return exact.get(0);
        if (exact.size() > 1) return null;
        // 双方任一商户缺失时，只在 120 秒内只有一个同包名/类型/金额/方向候选时采用。
        if (candidates.size() != 1) return null;
        Transaction only = candidates.get(0);
        String left = normalize(only.merchant);
        String right = normalize(incoming.merchant);
        return (left.isEmpty() || right.isEmpty()) ? only : null;
    }

    private boolean hasNearCandidate(Transaction incoming, List<Transaction> existing) {
        return !nearCandidates(incoming, existing).isEmpty();
    }

    private List<Transaction> nearCandidates(Transaction incoming, List<Transaction> existing) {
        List<Transaction> candidates = new ArrayList<>();
        if (incoming == null || existing == null) return candidates;
        for (Transaction candidate : existing) {
            if (candidate == null || candidate.captureChannel == CaptureChannel.IMPORT
                    || candidate.captureChannel == CaptureChannel.MANUAL) continue;
            if (candidate.amountCents == null || incoming.amountCents == null
                    || candidate.amountCents.longValue() != incoming.amountCents.longValue()) continue;
            if (candidate.type == null || candidate.type != incoming.type) continue;
            if (blank(candidate.packageName) || !candidate.packageName.equals(incoming.packageName)) continue;
            if (Math.abs(candidate.eventTime - incoming.eventTime) > MERGE_WINDOW_MS) continue;
            candidates.add(candidate);
        }
        return candidates;
    }

    private static boolean directionCompatible(Transaction existing, Transaction incoming) {
        if (incoming.type != TransactionType.TRANSFER) return true;
        String left = safe(existing.transferDirection);
        String right = safe(incoming.transferDirection);
        return left.isEmpty() || right.isEmpty() || left.equals(right);
    }

    private static String normalize(String merchant) {
        String value = Sanitizer.normalizeMerchant(merchant);
        return value == null ? "" : value;
    }

    private static void remember(String session, String fingerprint,
                                 Set<String> sessions, Set<String> fingerprints) {
        if (!session.isEmpty()) sessions.add(session);
        if (!fingerprint.isEmpty()) fingerprints.add(fingerprint);
    }

    private static void note(List<String> notes, String text) {
        if (notes.size() < 5) notes.add(text);
    }

    private static String describe(ImportRow row) {
        if (row.transaction == null) return "空记录";
        String merchant = safe(row.transaction.merchant);
        return (merchant.isEmpty() ? "未命名商户" : merchant)
                + " / " + (row.transaction.amountCents == null ? "金额缺失"
                : String.format(Locale.US, "%.2f", row.transaction.amountCents / 100.0));
    }

    private static boolean blank(String value) {
        return value == null || value.trim().isEmpty();
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }
}

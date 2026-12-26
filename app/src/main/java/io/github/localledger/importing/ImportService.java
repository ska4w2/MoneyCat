package io.github.localledger.importing;

import android.content.Context;
import android.net.Uri;
import android.text.TextUtils;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.nio.charset.CharacterCodingException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.Map;
import java.util.HashMap;
import java.security.MessageDigest;

import io.github.localledger.data.LedgerStore;
import io.github.localledger.classify.CategoryAdvisor;
import io.github.localledger.model.Account;
import io.github.localledger.model.AccountType;
import io.github.localledger.model.PendingReason;
import io.github.localledger.model.TransactionStatus;
import io.github.localledger.model.TransactionType;
import io.github.localledger.model.Categories;
import io.github.localledger.model.CategoryRule;
import io.github.localledger.model.Transaction;

/** 读取文件、选择解析器、查重预览与提交。所有重 IO 方法由调用方放到 IO 线程。 */
public final class ImportService {
    private static final int MAX_CSV_ROWS = 20_000;
    private static final int MAX_BYTES = 32 * 1024 * 1024;

    private ImportService() {
    }

    public static ParseResult parseUri(Context context, Uri uri) throws IOException {
        byte[] bytes = readBytes(context, uri);
        String name = uri.getLastPathSegment();
        if (isXlsx(bytes)) {
            try {
                XlsxWorkbookReader.Workbook workbook = XlsxWorkbookReader.readWorkbook(bytes, MAX_CSV_ROWS);
                ParseResult result = LedgerImportParser.parseWorkbook(workbook, name);
                result.fileSha256 = sha256(bytes);
                return result;
            } catch (IOException | RuntimeException ex) {
                String detail = ex.getMessage();
                return new ParseResult(ImportFormat.UNKNOWN, new ArrayList<>(), 0,
                        java.util.Collections.singletonList(
                                "XLSX 读取失败：" + (detail == null || detail.isEmpty()
                                        ? ex.getClass().getSimpleName() : detail)));
            }
        }
        String text = EncodingDetector.decode(bytes);
        ParseResult textResult = parseText(text, name);
        textResult.fileSha256 = sha256(bytes);
        return textResult;
    }

    private static boolean isXlsx(byte[] bytes) {
        return bytes != null && bytes.length >= 4
                && bytes[0] == 'P' && bytes[1] == 'K'
                && bytes[2] == 3 && bytes[3] == 4;
    }

    public static ParseResult parseText(String text, String fileNameHint) {
        String value = text == null ? "" : text;
        if (!value.isEmpty() && value.charAt(0) == '\ufeff') value = value.substring(1);
        String trimmed = value.trim();
        if (trimmed.startsWith("{")) {
            return JsonImporter.parse(trimmed);
        }
        try {
            List<List<String>> rows = CsvReader.read(new StringReader(value));
            if (rows.size() > MAX_CSV_ROWS + 1) {
                return new ParseResult(ImportFormat.UNKNOWN, new ArrayList<>(), 0,
                        java.util.Collections.singletonList(
                                "CSV 超过 " + MAX_CSV_ROWS + " 行，已拒绝导入以避免内存不足"));
            }
            return LedgerImportParser.parseCsv(rows, fileNameHint);
        } catch (IOException ex) {
            return new ParseResult(ImportFormat.UNKNOWN, new ArrayList<>(), 0,
                    java.util.Collections.singletonList("CSV 读取失败：" + ex.getMessage()));
        }
    }

    public static ImportPreview preview(ParseResult parsed, LedgerStore store) {
        return preview(parsed, store, false);
    }

    /**
     * @param mergeExisting 仅在确认预览中勾选“与已有账单合并”且当前是官方账单时生效。
     */
    public static ImportPreview preview(ParseResult parsed, LedgerStore store,
                                        boolean mergeExisting) {
        boolean allowMerge = mergeExisting && isOfficial(parsed);
        boolean structured = parsed != null && parsed.format != ImportFormat.APP_JSON
                && parsed.format != ImportFormat.UNKNOWN;
        if (structured && store != null) enrichStructured(parsed, store);
        ImportPlanner.ExistingIndex existing = ImportPlanner.ExistingIndex.empty();
        if (store != null && parsed != null && !parsed.candidates.isEmpty()) {
            Set<String> sessions = new HashSet<>();
            Set<String> fingerprints = new HashSet<>();
            for (ImportRow row : parsed.candidates) {
                String session = row.sourceSessionId();
                if (!session.isEmpty()) sessions.add(session);
                if (row.transaction != null && !TextUtils.isEmpty(row.transaction.dedupFingerprint)) {
                    fingerprints.add(row.transaction.dedupFingerprint);
                }
            }
            List<Transaction> existingTransactions = allowMerge
                    ? store.listAllTransactions() : java.util.Collections.emptyList();
            existing = new ImportPlanner.ExistingIndex(
                    store.findSourceSessionIds(sessions),
                    store.findDedupFingerprints(fingerprints),
                    existingTransactions);
        }
        ImportPlanner.Plan plan = new ImportPlanner().plan(
                parsed == null ? java.util.Collections.emptyList() : parsed.candidates,
                existing, allowMerge);
        int presetCategories = 0;
        List<CategoryRule> rules = parsed == null
                ? java.util.Collections.emptyList() : parsed.rules;
        if (structured && parsed != null && store != null) {
            CategoryAdvisor advisor = CategoryAdvisor.from(store.listCategoryRules(),
                    store.listAllTransactions());
            for (ImportRow row : plan.importable) {
                if (row.transaction == null
                        || !Categories.NONE.equals(Categories.safe(row.transaction.category))) continue;
                CategoryAdvisor.Advice advice = advisor.advise(row.transaction);
                if (advice == null || (!advice.fromUserRule && advice.confidence < 0.60d)) {
                    row.transaction.predictedCategory = advice == null ? "" : advice.category;
                    row.transaction.predictionReason = advice == null ? "没有可信规则" : advice.reason;
                    continue;
                }
                row.transaction.category = Categories.safe(advice.category);
                row.transaction.classificationSource = advice.fromUserRule ? "USER" : advice.reason;
                presetCategories++;
            }
        }
        ImportPreview preview = new ImportPreview(
                parsed == null ? ImportFormat.UNKNOWN : parsed.format,
                parsed == null ? 0 : parsed.parsedRows(),
                plan.importable.size(),
                plan.duplicateRows,
                parsed == null ? 0 : parsed.ignoredRows,
                parsed == null ? 0 : parsed.errors.size(),
                parsed == null ? java.util.Collections.emptyList() : parsed.errors,
                plan.notes,
                plan.importable,
                parsed == null ? java.util.Collections.emptyList() : parsed.accounts,
                parsed == null ? java.util.Collections.emptyList() : parsed.adjustments,
                rules,
                parsed == null ? java.util.Collections.emptyList() : parsed.sourceRules,
                plan.merges, plan.heldRows,
                parsed == null ? java.util.Collections.emptyList() : parsed.budgets);
        preview.presetCategories = presetCategories;
        preview.fileName = parsed == null ? "" : parsed.fileName;
        preview.fileSha256 = parsed == null ? "" : parsed.fileSha256;
        preview.warnings.addAll(parsed == null ? java.util.Collections.<String>emptyList() : parsed.warnings);
        if (structured) preview.batchNo = "IMP-" + System.currentTimeMillis() + "-" + java.util.UUID.randomUUID().toString().substring(0, 8);
        preview.pendingBreakdown = quality(plan.importable);
        return preview;
    }

    private static Map<String,Integer> quality(List<ImportRow> rows) {
        Map<String,Integer> q = new HashMap<>();
        for (ImportRow row : rows) {
            if (row == null || row.transaction == null) continue;
            Transaction t = row.transaction;
            for (PendingReason reason : t.pendingReasons) q.merge(reason.displayName, 1, Integer::sum);
            if (t.pairState != null && t.pairState.equals("UNPAIRED")) q.merge("未配对转账", 1, Integer::sum);
            if (t.subType != null && t.subType.contains("手续费")) q.merge("手续费拆分", 1, Integer::sum);
        }
        return q;
    }

    private static void enrichStructured(ParseResult parsed, LedgerStore store) {
        List<Account> existing = store.listAccounts(true);
        List<Account> used = new ArrayList<>();
        Map<String, Account> byName = new HashMap<>();
        for (Account account : existing) byName.put(key(account.name), account);
        long nextId = -1L;
        for (ImportRow row : parsed.candidates) {
            if (row == null || row.transaction == null) continue;
            Transaction t = row.transaction;
            if (!"IMPORT".equals(t.classificationSource)) continue;
            if (t.type == TransactionType.TRANSFER) {
                if ("INTERNAL".equals(t.transferScope)) {
                    t.transferFromAccountId = accountId(t.fromAccountHint, existing, used, byName, nextId--);
                    t.transferToAccountId = accountId(t.toAccountHint, existing, used, byName, nextId--);
                } else {
                    Account account = account(t.accountHint.isEmpty() ? providerHint(parsed.format) : t.accountHint,
                            existing, used, byName, nextId);
                    if (account != null) { t.accountId = account.id; if (account.id < 0) nextId--; }
                }
            } else {
                String hint = t.accountHint;
                if (hint.isEmpty() && (t.type == TransactionType.INCOME || t.type == TransactionType.REFUND)) {
                    hint = providerHint(parsed.format);
                }
                Account account = account(hint, existing, used, byName, nextId);
                if (account != null) { t.accountId = account.id; if (account.id < 0) nextId--; }
            }
            boolean missingAccount = t.accountId == null && !(t.type == TransactionType.TRANSFER
                    && "INTERNAL".equals(t.transferScope) && t.transferFromAccountId != null && t.transferToAccountId != null);
            if (missingAccount && t.status == TransactionStatus.CONFIRMED && t.type != TransactionType.UNKNOWN) {
                t.status = TransactionStatus.PENDING;
                t.pendingReasons.add(PendingReason.MISSING_ACCOUNT);
            }
            if (t.status == TransactionStatus.CONFIRMED && t.pendingReasons.contains(PendingReason.UNKNOWN_CATEGORY)) {
                t.pendingReasons.remove(PendingReason.UNKNOWN_CATEGORY);
            }
        }
        linkRefundCandidates(parsed);
        parsed.accounts.clear();
        parsed.accounts.addAll(used);
    }

    static void linkRefundCandidates(ParseResult parsed) {
        List<Transaction> expenses = new ArrayList<>();
        for (ImportRow row : parsed.candidates) if (row != null && row.transaction != null
                && row.transaction.type == TransactionType.EXPENSE) expenses.add(row.transaction);
        for (ImportRow row : parsed.candidates) {
            Transaction refund = row.transaction;
            if (refund.type != TransactionType.REFUND || refund.linkedExpenseId != null) continue;
            List<Transaction> candidates = new ArrayList<>();
            List<Transaction> exact = new ArrayList<>();
            for (Transaction original : expenses) {
                if (original.amountCents == null || refund.amountCents == null
                        || original.amountCents < refund.amountCents
                        || original.eventTime > refund.eventTime
                        || refund.eventTime - original.eventTime > 30L * 24 * 3600 * 1000
                        || !sameCurrency(original.currency, refund.currency)
                        || original.merchant == null || refund.merchant == null
                        || original.merchant.trim().isEmpty()
                        || !original.merchant.trim().equals(refund.merchant.trim())) continue;
                candidates.add(original);
                if (original.amountCents.longValue() == refund.amountCents.longValue()) exact.add(original);
            }
            Transaction chosen = exact.size() == 1 ? exact.get(0) : (candidates.size() == 1 ? candidates.get(0) : null);
            if (chosen != null) {
                refund.linkedExpenseId = chosen.id;
                refund.status = TransactionStatus.CONFIRMED;
                refund.pendingReasons.remove(PendingReason.REFUND_UNLINKED);
                refund.refundPolicy = "LINK";
            }
        }
    }

    private static boolean sameCurrency(String a, String b) { return (a == null ? "CNY" : a).equalsIgnoreCase(b == null ? "CNY" : b); }

    private static String providerHint(ImportFormat format) {
        if (format == ImportFormat.WECHAT_CSV || format == ImportFormat.WECHAT_XLSX) return "微信零钱";
        if (format == ImportFormat.ALIPAY_CSV || format == ImportFormat.ALIPAY_XLSX) return "支付宝余额";
        return "";
    }

    private static String key(String name) {
        return name == null ? "" : name.toLowerCase(Locale.ROOT).replace(" ", "");
    }

    private static Account account(String hint, List<Account> existing, List<Account> used,
                                   Map<String, Account> byName, long newId) {
        if (hint == null || hint.trim().isEmpty()) return null;
        String k = key(hint);
        Account found = byName.get(k);
        if (found != null) {
            if (!used.contains(found)) used.add(found);
            return found;
        }
        Account a = new Account();
        a.id = newId;
        a.name = hint;
        String low = hint.toLowerCase(Locale.ROOT);
        if (low.contains("微信零钱")) a.type = AccountType.WECHAT;
        else if (low.contains("支付宝余额")) a.type = AccountType.ALIPAY;
        else if (low.contains("花呗") || low.contains("信用卡") || low.contains("白条")) a.type = AccountType.CREDIT_CARD;
        else if (low.contains("银行") || low.contains("储蓄卡") || low.contains("借记卡")) a.type = AccountType.BANK;
        else a.type = AccountType.OTHER;
        a.currency = "CNY";
        a.createdAt = System.currentTimeMillis();
        a.updatedAt = a.createdAt;
        existing.add(a); used.add(a); byName.put(k, a);
        return a;
    }

    private static Long accountId(String hint, List<Account> existing, List<Account> used,
                                  Map<String, Account> byName, long newId) {
        Account a = account(hint, existing, used, byName, newId);
        return a == null ? null : a.id;
    }

    private static String sha256(byte[] bytes) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            StringBuilder sb = new StringBuilder();
            for (byte b : digest.digest(bytes)) sb.append(String.format("%02x", b & 0xff));
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException ex) {
            return "";
        }
    }

    private static boolean isOfficial(ParseResult parsed) {
        if (parsed == null) return false;
        return parsed.format == ImportFormat.WECHAT_CSV
                || parsed.format == ImportFormat.WECHAT_XLSX
                || parsed.format == ImportFormat.ALIPAY_CSV
                || parsed.format == ImportFormat.ALIPAY_XLSX
                || parsed.format == ImportFormat.GENERIC_CSV
                || parsed.format == ImportFormat.GENERIC_XLSX;
    }

    public static int commit(LedgerStore store, ImportPreview preview) {
        if (store == null || preview == null) return 0;
        if (preview.rows.isEmpty() && preview.merges.isEmpty()
                && preview.rules.isEmpty() && preview.sourceRules.isEmpty()
                && preview.budgets.isEmpty()) {
            return 0;
        }
        int added;
        if (preview.batchNo != null && !preview.batchNo.isEmpty()) {
            added = store.importStructured(preview).size();
        } else {
            added = store.importBatchWithMerges(preview.rows, preview.accounts,
                    preview.adjustments, preview.rules, preview.sourceRules,
                    preview.budgets, preview.merges).size();
        }
        return added + preview.merges.size();
    }

    private static byte[] readBytes(Context context, Uri uri) throws IOException {
        try (InputStream input = context.getContentResolver().openInputStream(uri)) {
            if (input == null) throw new IOException("无法打开文件");
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int total = 0;
            int read;
            while ((read = input.read(buffer)) != -1) {
                total += read;
                if (total > MAX_BYTES) throw new IOException("文件超过 32MB，已拒绝导入");
                output.write(buffer, 0, read);
            }
            return output.toByteArray();
        }
    }

    public static String displayName(String uriName) {
        if (uriName == null) return "";
        int slash = uriName.lastIndexOf('/');
        String name = slash >= 0 ? uriName.substring(slash + 1) : uriName;
        return name.toLowerCase(Locale.ROOT);
    }
}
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

import io.github.localledger.data.LedgerStore;
import io.github.localledger.classify.CategoryAdvisor;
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
                List<List<String>> rows = XlsxReader.read(bytes, MAX_CSV_ROWS);
                return OfficialBillParser.parseXlsx(rows, name);
            } catch (IOException | RuntimeException ex) {
                String detail = ex.getMessage();
                return new ParseResult(ImportFormat.UNKNOWN, new ArrayList<>(), 0,
                        java.util.Collections.singletonList(
                                "XLSX 读取失败：" + (detail == null || detail.isEmpty()
                                        ? ex.getClass().getSimpleName() : detail)));
            }
        }
        String text = EncodingDetector.decode(bytes);
        return parseText(text, name);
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
            return OfficialBillParser.parse(rows, fileNameHint);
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
        if (parsed != null && parsed.format != ImportFormat.APP_JSON && store != null) {
            CategoryAdvisor advisor = CategoryAdvisor.from(store.listCategoryRules(),
                    java.util.Collections.emptyList());
            for (ImportRow row : plan.importable) {
                if (row.transaction == null
                        || !Categories.NONE.equals(Categories.safe(row.transaction.category))) continue;
                String preset = advisor.presetCategory(row.transaction);
                if (preset == null || Categories.NONE.equals(preset)) continue;
                row.transaction.category = preset;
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
        return preview;
    }

    private static boolean isOfficial(ParseResult parsed) {
        if (parsed == null) return false;
        return parsed.format == ImportFormat.WECHAT_CSV
                || parsed.format == ImportFormat.WECHAT_XLSX
                || parsed.format == ImportFormat.ALIPAY_CSV
                || parsed.format == ImportFormat.ALIPAY_XLSX;
    }

    public static int commit(LedgerStore store, ImportPreview preview) {
        if (store == null || preview == null) return 0;
        if (preview.rows.isEmpty() && preview.merges.isEmpty()
                && preview.rules.isEmpty() && preview.sourceRules.isEmpty()
                && preview.budgets.isEmpty()) {
            return 0;
        }
        int added = store.importBatchWithMerges(preview.rows, preview.accounts,
                preview.adjustments, preview.rules, preview.sourceRules,
                preview.budgets, preview.merges).size();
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

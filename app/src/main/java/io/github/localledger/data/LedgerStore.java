package io.github.localledger.data;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.text.TextUtils;

import net.zetetic.database.sqlcipher.SQLiteDatabase;

import java.io.File;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import io.github.localledger.config.AppConfig;
import io.github.localledger.importing.ImportMerge;
import io.github.localledger.importing.ImportPreview;
import io.github.localledger.importing.ImportReconciler;
import io.github.localledger.importing.ImportRow;
import io.github.localledger.model.Account;
import io.github.localledger.model.AccountSourceRule;
import io.github.localledger.model.AccountType;
import io.github.localledger.model.BalanceAdjustment;
import io.github.localledger.model.CaptureChannel;
import io.github.localledger.model.Categories;
import io.github.localledger.model.CategoryRule;
import io.github.localledger.model.ChannelStatus;
import io.github.localledger.model.MonthlyBudget;
import io.github.localledger.model.PendingReason;
import io.github.localledger.model.SourceSnapshot;
import io.github.localledger.model.Transaction;
import io.github.localledger.model.TransactionSource;
import io.github.localledger.model.TransactionStatus;
import io.github.localledger.model.TransactionType;
import io.github.localledger.util.Sanitizer;

/**
 * SQLCipher 账本。所有方法应在单写线程调用；这里额外加 synchronized 防 UI 误用。
 */
public final class LedgerStore implements AutoCloseable {
    private final Context context;
    private final String passphrase;
    private SQLiteDatabase db;

    public LedgerStore(Context context, String passphrase) {
        this.context = context.getApplicationContext();
        this.passphrase = passphrase;
    }

    public synchronized void open() {
        if (db != null && db.isOpen()) return;
        try {
            System.loadLibrary("sqlcipher");
        } catch (UnsatisfiedLinkError ex) {
            throw new IllegalStateException("SQLCipher 原生库加载失败", ex);
        }
        File file = context.getDatabasePath(AppConfig.DB_NAME);
        File parent = file.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IllegalStateException("无法创建数据库目录: " + parent);
        }
        try {
            db = SQLiteDatabase.openOrCreateDatabase(file, passphrase, null, null);
            db.execSQL("PRAGMA foreign_keys=ON");
            int version = db.getVersion();
            if (version == 0) {
                db.beginTransaction();
                try {
                    for (String sql : Schema.CREATE) db.execSQL(sql);
                    insertDefaultAccountInternal();
                    db.setVersion(AppConfig.DB_VERSION);
                    db.setTransactionSuccessful();
                } finally {
                    db.endTransaction();
                }
            } else {
                if (version == 1) {
                    migrateV1ToV2();
                    version = 2;
                }
                if (version == 2) {
                    migrateV2ToV3();
                    version = 3;
                }
                if (version == 3) {
                    migrateV3ToV4();
                    version = 4;
                }
                if (version == 4) {
                    migrateV4ToV5();
                    version = 5;
                }
                if (version == 5) {
                    migrateV5ToV6();
                    version = 6;
                }
                if (version != AppConfig.DB_VERSION) {
                    throw new IllegalStateException("数据库版本 " + version + " 与当前 "
                            + AppConfig.DB_VERSION + " 不兼容；请保留账本并反馈");
                }
            }
        } catch (Exception ex) {
            closeQuietly();
            throw new IllegalStateException("无法打开加密账本: " + ex.getMessage(), ex);
        }
    }

    private void migrateV1ToV2() {
        db.beginTransaction();
        try {
            for (String sql : Schema.MIGRATE_1_TO_2) db.execSQL(sql);
            long defaultAccountId = insertDefaultAccountInternal();
            db.execSQL("UPDATE transactions SET account_id=" + defaultAccountId
                    + " WHERE account_id IS NULL");
            db.setVersion(2);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    private void migrateV2ToV3() {
        db.beginTransaction();
        try {
            for (String sql : Schema.MIGRATE_2_TO_3) db.execSQL(sql);
            db.setVersion(3);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    private void migrateV3ToV4() {
        db.beginTransaction();
        try {
            for (String sql : Schema.MIGRATE_3_TO_4) db.execSQL(sql);
            db.setVersion(4);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    private void migrateV4ToV5() {
        db.beginTransaction();
        try {
            for (String sql : Schema.MIGRATE_4_TO_5) db.execSQL(sql);
            db.setVersion(5);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    private void migrateV5ToV6() {
        db.beginTransaction();
        try {
            for (String sql : Schema.MIGRATE_5_TO_6) db.execSQL(sql);
            db.setVersion(6);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    private long insertDefaultAccountInternal() {
        long now = System.currentTimeMillis();
        ContentValues values = new ContentValues();
        values.put("name", Schema.DEFAULT_ACCOUNT_NAME);
        values.put("type", AccountType.OTHER.wireName);
        values.put("opening_balance_cents", 0L);
        values.put("opening_date", now);
        values.put("currency", "CNY");
        values.put("archived", 0);
        values.put("sort_order", 0);
        values.put("created_at", now);
        values.put("updated_at", now);
        return db.insertOrThrow("accounts", null, values);
    }

    public synchronized long insertTransaction(Transaction transaction, List<SourceSnapshot> sources) {
        requireOpen();
        db.beginTransaction();
        try {
            long now = System.currentTimeMillis();
            if (transaction.createdAt <= 0) transaction.createdAt = now;
            if (transaction.updatedAt <= 0) transaction.updatedAt = now;
            ContentValues values = transactionValues(transaction, true);
            long id = db.insertOrThrow("transactions", null, values);
            transaction.id = id;
            if (sources != null) {
                for (SourceSnapshot source : sources) {
                    insertSourceInternal(id, source, now);
                }
            }
            db.setTransactionSuccessful();
            return id;
        } finally {
            db.endTransaction();
        }
    }

    public synchronized void updateTransaction(Transaction transaction) {
        requireOpen();
        transaction.updatedAt = System.currentTimeMillis();
        int rows = db.update("transactions", transactionValues(transaction, false),
                "id=?", new String[]{String.valueOf(transaction.id)});
        if (rows != 1) throw new IllegalStateException("更新交易失败，id=" + transaction.id);
    }

    public synchronized void addSource(long transactionId, SourceSnapshot source) {
        requireOpen();
        insertSourceInternal(transactionId, source, System.currentTimeMillis());
    }

    public synchronized Transaction findTransaction(long id) {
        requireOpen();
        try (Cursor cursor = db.query("transactions", null, "id=?",
                new String[]{String.valueOf(id)}, null, null, null, "1")) {
            if (!cursor.moveToFirst()) return null;
            return readTransaction(cursor);
        }
    }

    /** 指定月份的总预算；没有明确记录时沿用更早月份最近一次设置，不写库。 */
    public synchronized MonthlyBudget findEffectiveBudget(String month) {
        requireOpen();
        String checked = checkedMonth(month);
        try (Cursor cursor = db.query("monthly_budgets", null, "month<=?",
                new String[]{checked}, null, null, "month DESC", "1")) {
            return cursor.moveToFirst() ? readBudget(cursor) : null;
        }
    }

    public synchronized List<MonthlyBudget> listBudgets() {
        requireOpen();
        List<MonthlyBudget> result = new ArrayList<>();
        try (Cursor cursor = db.query("monthly_budgets", null, null, null, null, null,
                "month ASC", null)) {
            while (cursor.moveToNext()) result.add(readBudget(cursor));
        }
        return result;
    }

    /** 只为指定月份写入明确预算，不回溯修改历史月份。 */
    public synchronized void saveMonthlyBudget(String month, long amountCents) {
        requireOpen();
        String checked = checkedMonth(month);
        if (amountCents <= 0) throw new IllegalArgumentException("预算必须大于 0");
        long now = System.currentTimeMillis();
        db.beginTransaction();
        try {
            ContentValues values = new ContentValues();
            values.put("amount_cents", amountCents);
            values.put("updated_at", now);
            int updated = db.update("monthly_budgets", values, "month=?",
                    new String[]{checked});
            if (updated == 0) {
                values.put("month", checked);
                values.put("created_at", now);
                db.insertOrThrow("monthly_budgets", null, values);
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    private static String checkedMonth(String month) {
        return YearMonth.parse(month).toString();
    }

    private static MonthlyBudget readBudget(Cursor c) {
        MonthlyBudget budget = new MonthlyBudget(c.getString(c.getColumnIndexOrThrow("month")),
                c.getLong(c.getColumnIndexOrThrow("amount_cents")));
        budget.createdAt = c.getLong(c.getColumnIndexOrThrow("created_at"));
        budget.updatedAt = c.getLong(c.getColumnIndexOrThrow("updated_at"));
        return budget;
    }

    public synchronized List<Transaction> listTransactions(int limit) {
        requireOpen();
        List<Transaction> result = new ArrayList<>();
        try (Cursor cursor = db.query("transactions", null, null, null, null, null,
                "event_time DESC, id DESC", String.valueOf(Math.max(1, limit)))) {
            while (cursor.moveToNext()) result.add(readTransaction(cursor));
        }
        return result;
    }

    public synchronized List<Transaction> listAllTransactions() {
        requireOpen();
        List<Transaction> result = new ArrayList<>();
        try (Cursor cursor = db.query("transactions", null, null, null, null, null,
                "event_time ASC, id ASC", null)) {
            while (cursor.moveToNext()) result.add(readTransaction(cursor));
        }
        return result;
    }

    public synchronized List<Transaction> listTransactionsSince(long fromEpochMillis) {
        requireOpen();
        return query("event_time>=?", new String[]{String.valueOf(fromEpochMillis)},
                "event_time DESC, id DESC", "5000");
    }

    /** 精确商户的历史分类权重；没有则返回 null。 */
    public synchronized String findCategoryRule(String merchant) {
        requireOpen();
        String normalized = Sanitizer.normalizeMerchant(merchant);
        if (normalized.isEmpty()) return null;
        return queryCategoryRule(normalized);
    }

    /** 无商户记录在手动修正后积累的全局分类权重；没有则返回 null。 */
    public synchronized String findGlobalCategoryRule() {
        requireOpen();
        return queryCategoryRule("");
    }

    private String queryCategoryRule(String merchantNorm) {
        try (Cursor cursor = db.query("category_rules", new String[]{"category"},
                "merchant_norm=? AND keyword=?", new String[]{merchantNorm, ""},
                null, null, "hit_count DESC, updated_at DESC", "1")) {
            if (!cursor.moveToFirst()) return null;
            return Categories.safe(cursor.getString(0));
        }
    }

    /**
     * 用户手动修正分类后累计权重。有商户记商户规则，无商户记全局规则；
     * 不覆盖历史记录，只影响后续推断。
     */
    public synchronized void learnCategory(Transaction transaction, String category) {
        requireOpen();
        if (transaction == null) return;
        String safeCategory = Categories.safe(category);
        if (Categories.NONE.equals(safeCategory)) return;
        String merchantNorm = Sanitizer.normalizeMerchant(transaction.merchant);
        long now = System.currentTimeMillis();
        String existingKind = null;
        String existingCategory = null;
        try (Cursor cursor = db.query("category_rules", new String[]{"rule_kind", "category"},
                "merchant_norm=? AND keyword=?", new String[]{merchantNorm, ""}, null, null, null, "1")) {
            if (cursor.moveToFirst()) {
                existingKind = cursor.getString(0);
                existingCategory = cursor.getString(1);
            }
        }
        // 用户预设优先，普通保存不得覆盖。
        if (CategoryRule.KIND_USER.equals(existingKind)) return;
        if (safeCategory.equals(Categories.safe(existingCategory))) return;
        ContentValues values = new ContentValues();
        values.put("category", safeCategory);
        values.put("updated_at", now);
        if (existingKind != null) {
            db.update("category_rules", values,
                    "merchant_norm=? AND keyword=?", new String[]{merchantNorm, ""});
            db.execSQL("UPDATE category_rules SET hit_count=hit_count+1"
                    + " WHERE merchant_norm=? AND keyword=?", new Object[]{merchantNorm, ""});
            return;
        }
        values.put("merchant_norm", merchantNorm);
        values.put("keyword", "");
        values.put("hit_count", 1);
        values.put("rule_kind", CategoryRule.KIND_LEARNED);
        values.put("enabled", 1);
        values.put("created_at", now);
        db.insertOrThrow("category_rules", null, values);
    }

    public synchronized List<CategoryRule> listCategoryRules() {
        requireOpen();
        List<CategoryRule> result = new ArrayList<>();
        try (Cursor cursor = db.query("category_rules", null, null, null, null, null,
                "CASE rule_kind WHEN 'USER' THEN 0 ELSE 1 END,"
                        + " CASE WHEN keyword='' THEN 0 ELSE 1 END, updated_at DESC, id DESC")) {
            while (cursor.moveToNext()) result.add(readCategoryRule(cursor));
        }
        return result;
    }

    public synchronized long upsertUserRule(String target, boolean keyword, String category) {
        requireOpen();
        String normalized = Sanitizer.normalizeMerchant(target);
        String safeCategory = Categories.safe(category);
        if (normalized.isEmpty() || Categories.NONE.equals(safeCategory)) return -1;
        String merchantNorm = keyword ? "" : normalized;
        String key = keyword ? normalized : "";
        long now = System.currentTimeMillis();
        ContentValues values = new ContentValues();
        values.put("category", safeCategory);
        values.put("rule_kind", CategoryRule.KIND_USER);
        values.put("enabled", 1);
        values.put("updated_at", now);
        int updated = db.update("category_rules", values,
                "merchant_norm=? AND keyword=?", new String[]{merchantNorm, key});
        if (updated > 0) {
            try (Cursor cursor = db.query("category_rules", new String[]{"id"},
                    "merchant_norm=? AND keyword=?", new String[]{merchantNorm, key}, null, null, null, "1")) {
                return cursor.moveToFirst() ? cursor.getLong(0) : -1;
            }
        }
        values.put("merchant_norm", merchantNorm);
        values.put("keyword", key);
        values.put("hit_count", 1);
        values.put("created_at", now);
        return db.insertOrThrow("category_rules", null, values);
    }

    public synchronized void setCategoryRuleEnabled(long id, boolean enabled) {
        requireOpen();
        ContentValues values = new ContentValues();
        values.put("enabled", enabled ? 1 : 0);
        values.put("updated_at", System.currentTimeMillis());
        db.update("category_rules", values, "id=?", new String[]{String.valueOf(id)});
    }

    public synchronized void deleteCategoryRule(long id) {
        requireOpen();
        db.delete("category_rules", "id=?", new String[]{String.valueOf(id)});
    }

    public synchronized List<AccountSourceRule> listAccountSourceRules() {
        requireOpen();
        List<AccountSourceRule> result = new ArrayList<>();
        try (Cursor cursor = db.query("account_source_rules", null, null, null,
                null, null, "package_name ASC, channel_id ASC, keyword ASC, id ASC")) {
            while (cursor.moveToNext()) result.add(readAccountSourceRule(cursor));
        }
        return result;
    }

    /** 该来源包的规则（包含禁用项，供管理页展示）；默认只返回未归档账户仍存在的规则。 */
    public synchronized List<AccountSourceRule> listAccountSourceRulesForPackage(String packageName) {
        requireOpen();
        List<AccountSourceRule> result = new ArrayList<>();
        try (Cursor cursor = db.query("account_source_rules", null, "package_name=?",
                new String[]{nullSafe(packageName)}, null, null, "id ASC")) {
            while (cursor.moveToNext()) result.add(readAccountSourceRule(cursor));
        }
        return result;
    }

    public synchronized AccountSourceRule findAccountSourceRule(long id) {
        requireOpen();
        try (Cursor cursor = db.query("account_source_rules", null, "id=?",
                new String[]{String.valueOf(id)}, null, null, null, "1")) {
            return cursor.moveToFirst() ? readAccountSourceRule(cursor) : null;
        }
    }

    public synchronized long insertAccountSourceRule(AccountSourceRule rule) {
        requireOpen();
        if (rule == null || nullSafe(rule.packageName).trim().isEmpty()) {
            throw new IllegalArgumentException("通知来源包名不能为空");
        }
        long now = System.currentTimeMillis();
        normalizeSourceRule(rule);
        if (rule.createdAt <= 0) rule.createdAt = now;
        rule.updatedAt = now;
        long id = db.insertOrThrow("account_source_rules", null, sourceRuleValues(rule, true));
        rule.id = id;
        return id;
    }

    public synchronized void updateAccountSourceRule(AccountSourceRule rule) {
        requireOpen();
        if (rule == null || rule.id <= 0) throw new IllegalArgumentException("规则不存在");
        normalizeSourceRule(rule);
        rule.updatedAt = System.currentTimeMillis();
        int rows = db.update("account_source_rules", sourceRuleValues(rule, false),
                "id=?", new String[]{String.valueOf(rule.id)});
        if (rows != 1) throw new IllegalStateException("更新通知来源规则失败，id=" + rule.id);
    }

    public synchronized void setAccountSourceRuleEnabled(long id, boolean enabled) {
        requireOpen();
        ContentValues values = new ContentValues();
        values.put("enabled", enabled ? 1 : 0);
        values.put("updated_at", System.currentTimeMillis());
        db.update("account_source_rules", values, "id=?", new String[]{String.valueOf(id)});
    }

    public synchronized void deleteAccountSourceRule(long id) {
        requireOpen();
        db.delete("account_source_rules", "id=?", new String[]{String.valueOf(id)});
    }

    private void normalizeSourceRule(AccountSourceRule rule) {
        rule.packageName = nullSafe(rule.packageName).trim();
        rule.channelId = nullSafe(rule.channelId).trim();
        rule.channelName = nullSafe(rule.channelName).trim();
        rule.keyword = nullSafe(rule.keyword).trim().toLowerCase(Locale.ROOT);
        Account account = findAccount(rule.accountId);
        if (account == null || account.archived) {
            throw new IllegalArgumentException("通知来源规则的目标账户不存在或已归档");
        }
        if (account.type == AccountType.BANK) {
            // 银行来源不保存也不匹配渠道、关键词或任何卡号信息；同一银行 App 只认一个账户。
            rule.channelId = "";
            rule.channelName = "";
            rule.keyword = "";
        }
    }

    private ContentValues sourceRuleValues(AccountSourceRule rule, boolean includeCreated) {
        ContentValues values = new ContentValues();
        values.put("package_name", rule.packageName);
        values.put("channel_id", nullSafe(rule.channelId));
        values.put("channel_name", nullSafe(rule.channelName));
        values.put("keyword", nullSafe(rule.keyword));
        values.put("account_id", rule.accountId);
        values.put("enabled", rule.enabled ? 1 : 0);
        if (includeCreated) values.put("created_at", rule.createdAt);
        values.put("updated_at", rule.updatedAt);
        return values;
    }

    private static AccountSourceRule readAccountSourceRule(Cursor cursor) {
        AccountSourceRule rule = new AccountSourceRule();
        rule.id = cursor.getLong(cursor.getColumnIndexOrThrow("id"));
        rule.packageName = cursor.getString(cursor.getColumnIndexOrThrow("package_name"));
        rule.channelId = cursor.getString(cursor.getColumnIndexOrThrow("channel_id"));
        rule.channelName = cursor.getString(cursor.getColumnIndexOrThrow("channel_name"));
        rule.keyword = cursor.getString(cursor.getColumnIndexOrThrow("keyword"));
        rule.accountId = cursor.getLong(cursor.getColumnIndexOrThrow("account_id"));
        rule.enabled = cursor.getInt(cursor.getColumnIndexOrThrow("enabled")) != 0;
        rule.createdAt = cursor.getLong(cursor.getColumnIndexOrThrow("created_at"));
        rule.updatedAt = cursor.getLong(cursor.getColumnIndexOrThrow("updated_at"));
        return rule;
    }

    private static CategoryRule readCategoryRule(Cursor cursor) {
        CategoryRule rule = new CategoryRule();
        rule.id = cursor.getLong(cursor.getColumnIndexOrThrow("id"));
        rule.merchantNorm = cursor.getString(cursor.getColumnIndexOrThrow("merchant_norm"));
        rule.keyword = cursor.getString(cursor.getColumnIndexOrThrow("keyword"));
        rule.category = Categories.safe(cursor.getString(cursor.getColumnIndexOrThrow("category")));
        rule.hitCount = cursor.getInt(cursor.getColumnIndexOrThrow("hit_count"));
        rule.kind = cursor.getString(cursor.getColumnIndexOrThrow("rule_kind"));
        rule.enabled = cursor.getInt(cursor.getColumnIndexOrThrow("enabled")) != 0;
        rule.createdAt = cursor.getLong(cursor.getColumnIndexOrThrow("created_at"));
        rule.updatedAt = cursor.getLong(cursor.getColumnIndexOrThrow("updated_at"));
        return rule;
    }

    public synchronized List<Account> listAccounts(boolean includeArchived) {
        requireOpen();
        List<Account> result = new ArrayList<>();
        String where = includeArchived ? null : "archived=0";
        try (Cursor cursor = db.query("accounts", null, where, null, null, null,
                "archived ASC, sort_order ASC, id ASC", null)) {
            while (cursor.moveToNext()) result.add(readAccount(cursor));
        }
        return result;
    }

    public synchronized Account findAccount(long id) {
        requireOpen();
        try (Cursor cursor = db.query("accounts", null, "id=?",
                new String[]{String.valueOf(id)}, null, null, null, "1")) {
            if (!cursor.moveToFirst()) return null;
            return readAccount(cursor);
        }
    }

    public synchronized long insertAccount(Account account) {
        requireOpen();
        long now = System.currentTimeMillis();
        if (account.createdAt <= 0) account.createdAt = now;
        if (account.updatedAt <= 0) account.updatedAt = now;
        if (account.openingDate <= 0) account.openingDate = now;
        long id = db.insertOrThrow("accounts", null, accountValues(account, true));
        account.id = id;
        return id;
    }

    public synchronized void updateAccount(Account account) {
        requireOpen();
        account.updatedAt = System.currentTimeMillis();
        int rows = db.update("accounts", accountValues(account, false),
                "id=?", new String[]{String.valueOf(account.id)});
        if (rows != 1) throw new IllegalStateException("更新账户失败，id=" + account.id);
    }

    public synchronized void setAccountArchived(long accountId, boolean archived) {
        requireOpen();
        Account account = findAccount(accountId);
        if (account == null) return;
        account.archived = archived;
        updateAccount(account);
    }

    public synchronized long insertAdjustment(BalanceAdjustment adjustment) {
        requireOpen();
        long now = System.currentTimeMillis();
        if (adjustment.createdAt <= 0) adjustment.createdAt = now;
        if (adjustment.adjustedAt <= 0) adjustment.adjustedAt = now;
        ContentValues values = new ContentValues();
        values.put("account_id", adjustment.accountId);
        values.put("amount_cents", adjustment.amountCents);
        values.put("reason", nullSafe(adjustment.reason));
        values.put("adjusted_at", adjustment.adjustedAt);
        values.put("created_at", adjustment.createdAt);
        long id = db.insertOrThrow("balance_adjustments", null, values);
        adjustment.id = id;
        return id;
    }

    public synchronized List<BalanceAdjustment> listAdjustments(Long accountId) {
        requireOpen();
        List<BalanceAdjustment> result = new ArrayList<>();
        String where = accountId == null ? null : "account_id=?";
        String[] args = accountId == null ? null : new String[]{String.valueOf(accountId)};
        try (Cursor cursor = db.query("balance_adjustments", null, where, args, null, null,
                "adjusted_at DESC, id DESC", null)) {
            while (cursor.moveToNext()) {
                BalanceAdjustment adjustment = new BalanceAdjustment();
                adjustment.id = cursor.getLong(cursor.getColumnIndexOrThrow("id"));
                adjustment.accountId = cursor.getLong(cursor.getColumnIndexOrThrow("account_id"));
                adjustment.amountCents = cursor.getLong(cursor.getColumnIndexOrThrow("amount_cents"));
                adjustment.reason = cursor.getString(cursor.getColumnIndexOrThrow("reason"));
                adjustment.adjustedAt = cursor.getLong(cursor.getColumnIndexOrThrow("adjusted_at"));
                adjustment.createdAt = cursor.getLong(cursor.getColumnIndexOrThrow("created_at"));
                result.add(adjustment);
            }
        }
        return result;
    }

    public synchronized void deleteAdjustment(long id) {
        requireOpen();
        db.delete("balance_adjustments", "id=?", new String[]{String.valueOf(id)});
    }

    public synchronized List<Transaction> listPending() {
        requireOpen();
        List<Transaction> result = new ArrayList<>();
        try (Cursor cursor = db.query("transactions", null, "status<>?",
                new String[]{TransactionStatus.CONFIRMED.wireName}, null, null,
                "event_time DESC, id DESC", null)) {
            while (cursor.moveToNext()) result.add(readTransaction(cursor));
        }
        return result;
    }

    public synchronized List<TransactionSource> loadSources(long transactionId) {
        requireOpen();
        List<TransactionSource> result = new ArrayList<>();
        try (Cursor cursor = db.query("transaction_sources", null, "transaction_id=?",
                new String[]{String.valueOf(transactionId)}, null, null, "created_at ASC, id ASC", null)) {
            while (cursor.moveToNext()) result.add(readSource(cursor));
        }
        return result;
    }

    /**
     * 找同 App、同金额、时间窗内的候选。返回按时间距离升序；调用方必须在数量>1 时进人工确认。
     */
    public synchronized List<Transaction> findRecentByAmount(String packageName, long amountCents,
                                                             long centerEpoch, long windowMs) {
        requireOpen();
        long from = centerEpoch - windowMs;
        long to = centerEpoch + windowMs;
        List<Transaction> result = new ArrayList<>();
        try (Cursor cursor = db.query("transactions", null,
                "package_name=? AND amount_cents=? AND event_time BETWEEN ? AND ?",
                new String[]{packageName, String.valueOf(amountCents), String.valueOf(from), String.valueOf(to)},
                null, null, "ABS(event_time - " + centerEpoch + ") ASC", "8")) {
            while (cursor.moveToNext()) result.add(readTransaction(cursor));
        }
        return result;
    }

    /** 退款候选：同商户、已确认、未退款、时间早于退款、金额不小于退款金额。 */
    public synchronized List<Transaction> findRefundCandidates(String packageName, String merchant,
                                                               long refundAmountCents,
                                                               long fromEpoch, long toEpoch) {
        requireOpen();
        return query("type=? AND status=? AND package_name=? AND merchant=?"
                        + " AND refunded=0 AND amount_cents>=? AND event_time BETWEEN ? AND ?",
                new String[]{TransactionType.EXPENSE.wireName,
                        TransactionStatus.CONFIRMED.wireName,
                        packageName == null ? "" : packageName,
                        merchant == null ? "" : merchant,
                        String.valueOf(refundAmountCents),
                        String.valueOf(fromEpoch),
                        String.valueOf(toEpoch)},
                "event_time DESC, id DESC", "20");
    }

    public synchronized List<Transaction> findSameMerchantAndAmount(String packageName, String merchant,
                                                                    long amountCents, long centerEpoch,
                                                                    long windowMs) {
        requireOpen();
        return query("package_name=? AND merchant=? AND amount_cents=? AND event_time BETWEEN ? AND ?",
                new String[]{packageName, merchant, String.valueOf(amountCents),
                        String.valueOf(centerEpoch - windowMs), String.valueOf(centerEpoch + windowMs)},
                "ABS(event_time - " + centerEpoch + ") ASC", "5");
    }

    private List<Transaction> query(String where, String[] args, String order, String limit) {
        List<Transaction> result = new ArrayList<>();
        try (Cursor cursor = db.query("transactions", null, where, args, null, null, order, limit)) {
            while (cursor.moveToNext()) result.add(readTransaction(cursor));
        }
        return result;
    }

    private Map<Long, Long> importAccountsInternal(List<Account> accounts, long now) {
        Map<Long, Long> map = new HashMap<>();
        if (accounts == null || accounts.isEmpty()) return map;
        List<Account> existing = listAccounts(true);
        for (Account account : accounts) {
            if (account == null) continue;
            Account matched = null;
            for (Account candidate : existing) {
                if (candidate.name.equals(account.name) && candidate.type == account.type) {
                    matched = candidate;
                    break;
                }
            }
            if (matched != null) {
                if (account.id > 0) map.put(account.id, matched.id);
                continue;
            }
            long oldId = account.id;
            account.id = 0;
            if (account.createdAt <= 0) account.createdAt = now;
            if (account.updatedAt <= 0) account.updatedAt = now;
            long newId = db.insertOrThrow("accounts", null, accountValues(account, true));
            account.id = newId;
            existing.add(account);
            if (oldId > 0) map.put(oldId, newId);
        }
        return map;
    }

    private void importAdjustmentsInternal(List<BalanceAdjustment> adjustments,
                                           Map<Long, Long> accountMap, long now) {
        if (adjustments == null) return;
        for (BalanceAdjustment adjustment : adjustments) {
            if (adjustment == null) continue;
            Long accountId = mapAccount(adjustment.accountId, accountMap);
            if (accountId == null) continue;
            adjustment.accountId = accountId;
            if (adjustment.createdAt <= 0) adjustment.createdAt = now;
            if (adjustment.adjustedAt <= 0) adjustment.adjustedAt = now;
            ContentValues values = new ContentValues();
            values.put("account_id", accountId);
            values.put("amount_cents", adjustment.amountCents);
            values.put("reason", nullSafe(adjustment.reason));
            values.put("adjusted_at", adjustment.adjustedAt);
            values.put("created_at", adjustment.createdAt);
            db.insertOrThrow("balance_adjustments", null, values);
        }
    }

    private Long firstAccountIdInternal() {
        try (Cursor cursor = db.query("accounts", new String[]{"id"}, null, null,
                null, null, "id ASC", "1")) {
            return cursor.moveToFirst() ? cursor.getLong(0) : null;
        }
    }

    private static Long mapAccount(Long oldId, Map<Long, Long> accountMap) {
        if (oldId == null || oldId <= 0) return null;
        Long mapped = accountMap.get(oldId);
        return mapped == null ? null : mapped;
    }

    /**
     * 批量导入：单事务写入；返回旧 id → 新 id。退款关联在第二轮按映射恢复，
     * 映射不到时降级为退款待关联，绝不指向不存在的支出。
     */
    public synchronized Map<Long, Long> importBatch(List<ImportRow> rows) {
        return importBatch(rows, Collections.emptyList(), Collections.emptyList(),
                Collections.emptyList());
    }

    public synchronized Map<Long, Long> importBatch(List<ImportRow> rows, List<Account> accounts,
                                                    List<BalanceAdjustment> adjustments) {
        return importBatch(rows, accounts, adjustments, Collections.emptyList());
    }

    public synchronized Map<Long, Long> importBatch(List<ImportRow> rows, List<Account> accounts,
                                                    List<BalanceAdjustment> adjustments,
                                                    List<CategoryRule> rules) {
        return importBatch(rows, accounts, adjustments, rules, Collections.emptyList());
    }

    public synchronized Map<Long, Long> importBatch(List<ImportRow> rows, List<Account> accounts,
                                                    List<BalanceAdjustment> adjustments,
                                                    List<CategoryRule> rules,
                                                    List<AccountSourceRule> sourceRules) {
        return importBatch(rows, accounts, adjustments, rules, sourceRules,
                Collections.emptyList());
    }

    public synchronized Map<Long, Long> importBatch(List<ImportRow> rows, List<Account> accounts,
                                                    List<BalanceAdjustment> adjustments,
                                                    List<CategoryRule> rules,
                                                    List<AccountSourceRule> sourceRules,
                                                    List<MonthlyBudget> budgets) {
        return importBatchWithMerges(rows, accounts, adjustments, rules,
                sourceRules, budgets, Collections.emptyList());
    }

    /** 合并旧记录与导入新行共用一个事务；任何一步失败都会整体回滚。 */
    public synchronized Map<Long, Long> importBatchWithMerges(List<ImportRow> rows,
                                                              List<Account> accounts,
                                                              List<BalanceAdjustment> adjustments,
                                                              List<CategoryRule> rules,
                                                              List<AccountSourceRule> sourceRules,
                                                              List<ImportMerge> merges) {
        return importBatchWithMerges(rows, accounts, adjustments, rules,
                sourceRules, Collections.emptyList(), merges);
    }

    public synchronized Map<Long, Long> importBatchWithMerges(List<ImportRow> rows,
                                                              List<Account> accounts,
                                                              List<BalanceAdjustment> adjustments,
                                                              List<CategoryRule> rules,
                                                              List<AccountSourceRule> sourceRules,
                                                              List<MonthlyBudget> budgets,
                                                              List<ImportMerge> merges) {
        return importCore(rows, accounts, adjustments, rules, sourceRules, budgets, merges,
                null);
    }

    /** 有批次号与报告的导入；一条事务内写交易、批次明细和审计。 */
    public synchronized Map<Long, Long> importStructured(ImportPreview preview) {
        return importCore(preview.rows, preview.accounts, preview.adjustments, preview.rules,
                preview.sourceRules, preview.budgets, preview.merges, preview);
    }

    private Map<Long, Long> importCore(List<ImportRow> rows, List<Account> accounts,
                                       List<BalanceAdjustment> adjustments,
                                       List<CategoryRule> rules,
                                       List<AccountSourceRule> sourceRules,
                                       List<MonthlyBudget> budgets,
                                       List<ImportMerge> merges,
                                       ImportPreview preview) {
        requireOpen();
        Map<Long, Long> idMap = new HashMap<>();
        if (rows == null) rows = Collections.emptyList();
        db.beginTransaction();
        try {
            long now = System.currentTimeMillis();
            long batchId = 0L;
            String batchNo = preview == null ? "" : preview.batchNo;
            if (preview != null && batchNo != null && !batchNo.isEmpty()) {
                ContentValues bv = new ContentValues();
                bv.put("batch_no", batchNo);
                bv.put("file_name", nullSafe(preview.fileName));
                bv.put("file_sha256", nullSafe(preview.fileSha256));
                bv.put("created_at", now);
                bv.put("status", "COMMITTED");
                bv.put("row_count", rows.size());
                bv.put("report_json", reportJson(preview));
                batchId = db.insertOrThrow("import_batches", null, bv);
                ContentValues av = new ContentValues();
                av.put("batch_id", batchId);
                av.put("action", "IMPORT");
                av.put("detail", "rows=" + rows.size());
                av.put("created_at", now);
                db.insertOrThrow("audit_log", null, av);
            }
            Map<Long, Long> accountMap = importAccountsInternal(accounts, now);
            importAdjustmentsInternal(adjustments, accountMap, now);
            importRulesInternal(rules, now);
            importSourceRulesInternal(sourceRules, accountMap, now);
            importBudgetsInternal(budgets, now);
            Long fallbackAccountId = firstAccountIdInternal();
            List<ImportRow> inserted = new ArrayList<>();
            for (ImportRow row : rows) {
                if (row == null || row.transaction == null) continue;
                Transaction transaction = row.transaction;
                long oldId = transaction.id;
                Long linkedExpense = transaction.linkedExpenseId;
                transaction.id = 0;
                transaction.linkedExpenseId = null;
                transaction.accountId = mapAccount(transaction.accountId, accountMap);
                transaction.transferFromAccountId = mapAccount(
                        transaction.transferFromAccountId, accountMap);
                transaction.transferToAccountId = mapAccount(
                        transaction.transferToAccountId, accountMap);
                if (transaction.accountId == null
                        && transaction.type != TransactionType.TRANSFER
                        && preview == null) {
                    transaction.accountId = fallbackAccountId;
                }
                transaction.importBatchId = batchId;
                if (transaction.createdAt <= 0) transaction.createdAt = now;
                if (transaction.updatedAt <= 0) transaction.updatedAt = now;
                long newId = db.insertOrThrow("transactions", null,
                        transactionValues(transaction, true));
                if (batchId > 0) {
                    ContentValues iv = new ContentValues();
                    iv.put("batch_id", batchId);
                    iv.put("transaction_id", newId);
                    iv.put("sheet_name", row.sheetName == null ? "" : row.sheetName);
                    iv.put("source_row", row.sourceRow);
                    iv.put("external_ref", row.externalRef == null ? "" : row.externalRef);
                    iv.put("outcome", row.transaction.status == null ? "IMPORTED"
                            : row.transaction.status.wireName);
                    iv.put("message", row.transaction.statsReason == null ? "" : row.transaction.statsReason);
                    iv.put("created_at", now);
                    db.insertOrThrow("import_items", null, iv);
                }
                transaction.id = newId;
                transaction.linkedExpenseId = linkedExpense;
                if (oldId > 0) idMap.put(oldId, newId);
                for (SourceSnapshot source : row.sources) {
                    insertSourceInternal(newId, source, now);
                }
                inserted.add(row);
            }
            for (ImportRow row : inserted) {
                Transaction transaction = row.transaction;
                if (transaction.linkedExpenseId == null) continue;
                Long mapped = idMap.get(transaction.linkedExpenseId);
                if (mapped == null) {
                    transaction.linkedExpenseId = null;
                    transaction.status = TransactionStatus.REFUND_UNLINKED;
                    if (!transaction.pendingReasons.contains(PendingReason.REFUND_UNLINKED)) {
                        transaction.pendingReasons.add(PendingReason.REFUND_UNLINKED);
                    }
                } else {
                    transaction.linkedExpenseId = mapped;
                }
                transaction.updatedAt = now;
                db.update("transactions", transactionValues(transaction, false),
                        "id=?", new String[]{String.valueOf(transaction.id)});
            }
            applyImportMergesInternal(merges, now);
            db.setTransactionSuccessful();
            return idMap;
        } finally {
            db.endTransaction();
        }
    }

    private static String reportJson(ImportPreview p) {
        org.json.JSONObject o = new org.json.JSONObject();
        try {
            o.put("batch_no", p.batchNo);
            o.put("file_name", p.fileName);
            o.put("parsed_rows", p.parsedRows);
            o.put("importable_rows", p.importableRows);
            o.put("duplicate_rows", p.duplicateRows);
            o.put("error_rows", p.errorRows);
            o.put("pending_breakdown", new org.json.JSONObject(p.pendingBreakdown));
            o.put("notes", new org.json.JSONArray(p.notes));
            o.put("errors", new org.json.JSONArray(p.errors));
        } catch (org.json.JSONException ignored) { }
        return o.toString();
    }

    /** 撤销整批导入；之后被人工改过的交易不会被悄悄删除。 */
    public synchronized int rollbackImportBatch(long batchId) {
        requireOpen();
        db.beginTransaction();
        try {
            List<Long> txns = new ArrayList<>();
            long createdAt = 0L;
            try (Cursor c = db.rawQuery("SELECT transaction_id, created_at FROM import_items WHERE batch_id=?",
                    new String[]{String.valueOf(batchId)})) {
                while (c.moveToNext()) {
                    if (!c.isNull(0)) txns.add(c.getLong(0));
                    createdAt = Math.max(createdAt, c.getLong(1));
                }
            }
            for (Long id : txns) {
                Transaction t = findTransaction(id);
                if (t == null) continue;
                if (t.updatedAt > createdAt) throw new IllegalStateException("批次内交易已被修改，不能整批撤销");
            }
            for (Long id : txns) {
                try (Cursor c = db.rawQuery("SELECT id FROM transactions WHERE linked_expense_id=? AND id NOT IN "
                        + "(SELECT transaction_id FROM import_items WHERE batch_id=?)",
                        new String[]{String.valueOf(id), String.valueOf(batchId)})) {
                    if (c.moveToFirst()) throw new IllegalStateException("批次外退款已关联，不能整批撤销");
                }
                db.delete("transaction_sources", "transaction_id=?", new String[]{String.valueOf(id)});
                db.delete("transactions", "id=?", new String[]{String.valueOf(id)});
            }
            ContentValues values = new ContentValues();
            values.put("status", "ROLLED_BACK");
            db.update("import_batches", values, "id=?", new String[]{String.valueOf(batchId)});
            ContentValues audit = new ContentValues();
            audit.put("batch_id", batchId);
            audit.put("action", "ROLLBACK");
            audit.put("detail", "rows=" + txns.size());
            audit.put("created_at", System.currentTimeMillis());
            db.insertOrThrow("audit_log", null, audit);
            db.setTransactionSuccessful();
            return txns.size();
        } finally {
            db.endTransaction();
        }
    }

    private void applyImportMergesInternal(List<ImportMerge> merges, long now) {
        if (merges == null) return;
        for (ImportMerge merge : merges) {
            if (merge == null || merge.row == null || merge.row.transaction == null) continue;
            Transaction existing = findTransaction(merge.existingId);
            if (existing == null) {
                throw new IllegalStateException("合并目标不存在，id=" + merge.existingId);
            }
            Transaction updated = ImportReconciler.merge(existing, merge.row);
            updated.updatedAt = now;
            int changed = db.update("transactions", transactionValues(updated, false),
                    "id=?", new String[]{String.valueOf(updated.id)});
            if (changed != 1) {
                throw new IllegalStateException("合并交易失败，id=" + updated.id);
            }
            for (SourceSnapshot source : merge.row.sources) {
                insertSourceInternal(updated.id, source, now);
            }
        }
    }

    private void importBudgetsInternal(List<MonthlyBudget> budgets, long now) {
        if (budgets == null) return;
        for (MonthlyBudget budget : budgets) {
            if (budget == null || budget.amountCents <= 0) continue;
            String month;
            try {
                month = checkedMonth(budget.month);
            } catch (RuntimeException ignored) {
                continue;
            }
            // 恢复备份不覆盖本机已经存在的月度预算。
            try (Cursor cursor = db.query("monthly_budgets", new String[]{"month"},
                    "month=?", new String[]{month}, null, null, null, "1")) {
                if (cursor.moveToFirst()) continue;
            }
            ContentValues values = new ContentValues();
            values.put("month", month);
            values.put("amount_cents", budget.amountCents);
            values.put("created_at", budget.createdAt > 0 ? budget.createdAt : now);
            values.put("updated_at", now);
            db.insertOrThrow("monthly_budgets", null, values);
        }
    }

    private void importSourceRulesInternal(List<AccountSourceRule> rules,
                                           Map<Long, Long> accountMap, long now) {
        if (rules == null) return;
        for (AccountSourceRule source : rules) {
            if (source == null || nullSafe(source.packageName).trim().isEmpty()) continue;
            Long accountId = mapAccount(source.accountId, accountMap);
            if (accountId == null) accountId = source.accountId > 0 ? null : source.accountId;
            if (accountId == null) continue;
            Account account = findAccount(accountId);
            if (account == null || account.archived) continue;
            AccountSourceRule rule = source.copy();
            rule.accountId = accountId;
            rule.packageName = rule.packageName.trim();
            if (account.type == AccountType.BANK) {
                rule.channelId = "";
                rule.channelName = "";
                rule.keyword = "";
            } else {
                rule.channelId = nullSafe(rule.channelId).trim();
                rule.channelName = nullSafe(rule.channelName).trim();
                rule.keyword = nullSafe(rule.keyword).trim().toLowerCase(Locale.ROOT);
            }
            boolean exists = false;
            try (Cursor cursor = db.query("account_source_rules", new String[]{"id"},
                    "package_name=? AND channel_id=? AND keyword=? AND account_id=?",
                    new String[]{rule.packageName, rule.channelId, rule.keyword,
                            String.valueOf(accountId)}, null, null, null, "1")) {
                exists = cursor.moveToFirst();
            }
            if (exists) continue;
            rule.id = 0L;
            if (rule.createdAt <= 0) rule.createdAt = now;
            rule.updatedAt = now;
            db.insertOrThrow("account_source_rules", null, sourceRuleValues(rule, true));
        }
    }

    private void importRulesInternal(List<CategoryRule> rules, long now) {
        if (rules == null) return;
        for (CategoryRule source : rules) {
            if (source == null) continue;
            String merchantNorm = Sanitizer.normalizeMerchant(source.merchantNorm);
            String keyword = Sanitizer.normalizeMerchant(source.keyword);
            String category = Categories.safe(source.category);
            if (Categories.NONE.equals(category)) continue;
            if (merchantNorm.isEmpty() && keyword.isEmpty()) continue;
            String importedKind = CategoryRule.KIND_USER.equals(source.kind)
                    ? CategoryRule.KIND_USER : CategoryRule.KIND_LEARNED;
            String existingKind = null;
            try (Cursor cursor = db.query("category_rules", new String[]{"rule_kind"},
                    "merchant_norm=? AND keyword=?", new String[]{merchantNorm, keyword},
                    null, null, null, "1")) {
                if (cursor.moveToFirst()) existingKind = cursor.getString(0);
            }
            // 本地用户预设优先于导入的学习规则。
            if (CategoryRule.KIND_USER.equals(existingKind)
                    && CategoryRule.KIND_LEARNED.equals(importedKind)) continue;
            ContentValues values = new ContentValues();
            values.put("category", category);
            values.put("rule_kind", importedKind);
            values.put("enabled", source.enabled ? 1 : 0);
            values.put("hit_count", Math.max(1, source.hitCount));
            values.put("updated_at", now);
            int updated = db.update("category_rules", values,
                    "merchant_norm=? AND keyword=?", new String[]{merchantNorm, keyword});
            if (updated == 0) {
                values.put("merchant_norm", merchantNorm);
                values.put("keyword", keyword);
                values.put("created_at", source.createdAt > 0 ? source.createdAt : now);
                db.insertOrThrow("category_rules", null, values);
            }
        }
    }

    public synchronized Set<String> findSourceSessionIds(Collection<String> sessionIds) {
        requireOpen();
        Set<String> result = new HashSet<>();
        List<String> values = distinctNonEmpty(sessionIds);
        for (int from = 0; from < values.size(); from += 400) {
            int to = Math.min(values.size(), from + 400);
            List<String> chunk = values.subList(from, to);
            String placeholders = TextUtils.join(",", Collections.nCopies(chunk.size(), "?"));
            try (Cursor cursor = db.rawQuery("SELECT DISTINCT session_id FROM transaction_sources"
                    + " WHERE session_id IN (" + placeholders + ")", chunk.toArray(new String[0]))) {
                while (cursor.moveToNext()) result.add(cursor.getString(0));
            }
        }
        return result;
    }

    public synchronized Set<String> findDedupFingerprints(Collection<String> fingerprints) {
        requireOpen();
        Set<String> result = new HashSet<>();
        List<String> values = distinctNonEmpty(fingerprints);
        for (int from = 0; from < values.size(); from += 400) {
            int to = Math.min(values.size(), from + 400);
            List<String> chunk = values.subList(from, to);
            String placeholders = TextUtils.join(",", Collections.nCopies(chunk.size(), "?"));
            try (Cursor cursor = db.rawQuery("SELECT DISTINCT dedup_fingerprint FROM transactions"
                    + " WHERE dedup_fingerprint IN (" + placeholders + ")", chunk.toArray(new String[0]))) {
                while (cursor.moveToNext()) result.add(cursor.getString(0));
            }
        }
        return result;
    }

    private static List<String> distinctNonEmpty(Collection<String> values) {
        List<String> result = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        if (values == null) return result;
        for (String value : values) {
            if (value == null || value.isEmpty()) continue;
            if (seen.add(value)) result.add(value);
        }
        return result;
    }

    public synchronized int countAll() {
        requireOpen();
        try (Cursor cursor = db.rawQuery("SELECT COUNT(*) FROM transactions", null)) {
            return cursor.moveToFirst() ? cursor.getInt(0) : 0;
        }
    }

    public synchronized int countPending() {
        requireOpen();
        try (Cursor cursor = db.rawQuery("SELECT COUNT(*) FROM transactions WHERE status<>?",
                new String[]{TransactionStatus.CONFIRMED.wireName})) {
            return cursor.moveToFirst() ? cursor.getInt(0) : 0;
        }
    }

    public synchronized void deleteTransaction(long id) {
        requireOpen();
        deleteTransactions(Collections.singletonList(id));
    }

    /** 批量修改；单事务写入，失败时全部回滚。 */
    public synchronized void updateTransactions(List<Transaction> transactions) {
        requireOpen();
        if (transactions == null || transactions.isEmpty()) return;
        long now = System.currentTimeMillis();
        db.beginTransaction();
        try {
            for (Transaction transaction : transactions) {
                if (transaction == null || transaction.id <= 0) {
                    throw new IllegalArgumentException("批量更新包含无效交易");
                }
                transaction.updatedAt = now;
                int rows = db.update("transactions", transactionValues(transaction, false),
                        "id=?", new String[]{String.valueOf(transaction.id)});
                if (rows != 1) throw new IllegalStateException("更新交易失败，id=" + transaction.id);
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    /**
     * 批量删除并修复退款关系：被删原支出的未删退款退回待关联；
     * 剩余原支出的 refunded 标记按仍然存在的关联退款重新计算。
     */
    public synchronized int deleteTransactions(Collection<Long> ids) {
        requireOpen();
        Set<Long> selected = new HashSet<>();
        if (ids != null) {
            for (Long id : ids) if (id != null && id > 0) selected.add(id);
        }
        if (selected.isEmpty()) return 0;
        db.beginTransaction();
        try {
            List<Transaction> all = listAllTransactions();
            List<Transaction> changed = new ArrayList<>();
            for (Transaction transaction : all) {
                if (selected.contains(transaction.id)) continue;
                if (transaction.type == TransactionType.REFUND
                        && transaction.linkedExpenseId != null
                        && selected.contains(transaction.linkedExpenseId)) {
                    transaction.linkedExpenseId = null;
                    transaction.status = TransactionStatus.REFUND_UNLINKED;
                    if (!transaction.pendingReasons.contains(PendingReason.REFUND_UNLINKED)) {
                        transaction.pendingReasons.add(PendingReason.REFUND_UNLINKED);
                    }
                    changed.add(transaction);
                }
            }
            for (Long id : selected) {
                db.delete("transaction_sources", "transaction_id=?",
                        new String[]{String.valueOf(id)});
                db.delete("transactions", "id=?", new String[]{String.valueOf(id)});
            }
            for (Transaction expense : all) {
                if (selected.contains(expense.id) || expense.type != TransactionType.EXPENSE) {
                    continue;
                }
                boolean fullRefund = false;
                for (Transaction other : all) {
                    if (selected.contains(other.id) || other.id == expense.id) continue;
                    if (other.type == TransactionType.REFUND
                            && other.linkedExpenseId != null
                            && other.linkedExpenseId == expense.id
                            && other.amountCents != null && expense.amountCents != null
                            && other.amountCents.longValue() == expense.amountCents.longValue()) {
                        fullRefund = true;
                        break;
                    }
                }
                if (expense.refunded != fullRefund) {
                    expense.refunded = fullRefund;
                    changed.add(expense);
                }
            }
            long now = System.currentTimeMillis();
            for (Transaction transaction : changed) {
                transaction.updatedAt = now;
                db.update("transactions", transactionValues(transaction, false),
                        "id=?", new String[]{String.valueOf(transaction.id)});
            }
            db.setTransactionSuccessful();
            return selected.size();
        } finally {
            db.endTransaction();
        }
    }

    /** 清空交易与来源；账户、校准、预算、分类规则、通知来源规则都保留。 */
    public synchronized int deleteAllTransactions() {
        requireOpen();
        db.beginTransaction();
        try {
            int count = countAll();
            db.delete("transaction_sources", null, null);
            db.delete("transactions", null, null);
            db.setTransactionSuccessful();
            return count;
        } finally {
            db.endTransaction();
        }
    }

    @Override
    public synchronized void close() {
        closeQuietly();
    }

    private void closeQuietly() {
        if (db != null) {
            try {
                db.close();
            } catch (Exception ignored) {
                // 关闭失败不掩盖原始错误
            }
            db = null;
        }
    }

    private void requireOpen() {
        if (db == null || !db.isOpen()) throw new IllegalStateException("账本尚未打开");
    }

    private void insertSourceInternal(long transactionId, SourceSnapshot source, long now) {
        ContentValues values = new ContentValues();
        values.put("transaction_id", transactionId);
        values.put("channel", source.channel.wireName);
        values.put("status", source.status.wireName);
        values.put("package_name", nullSafe(source.packageName));
        if (source.amountCents == null) values.putNull("amount_cents");
        else values.put("amount_cents", source.amountCents);
        values.put("merchant", nullSafe(source.merchant));
        values.put("event_time", source.eventTime);
        if (source.pageTime == null) values.putNull("page_time");
        else values.put("page_time", source.pageTime);
        values.put("confidence", source.confidence);
        values.put("raw_summary", nullSafe(source.rawSummary));
        values.put("raw_sha256", nullSafe(source.rawSha256));
        if (source.notificationPostTime == null) values.putNull("notification_post_time");
        else values.put("notification_post_time", source.notificationPostTime);
        values.put("meta_json", nullSafe(source.metaJson));
        values.put("session_id", nullSafe(source.sessionId));
        values.put("text_empty", source.textEmpty ? 1 : 0);
        values.put("created_at", now);
        db.insertOrThrow("transaction_sources", null, values);
    }

    private ContentValues accountValues(Account account, boolean includeCreated) {
        ContentValues values = new ContentValues();
        values.put("name", nullSafe(account.name));
        values.put("type", (account.type == null ? AccountType.OTHER : account.type).wireName);
        values.put("opening_balance_cents", account.openingBalanceCents);
        values.put("opening_date", account.openingDate);
        values.put("currency", nullSafe(account.currency));
        values.put("archived", account.archived ? 1 : 0);
        values.put("sort_order", account.sortOrder);
        if (includeCreated) values.put("created_at", account.createdAt);
        values.put("updated_at", account.updatedAt);
        return values;
    }

    private Account readAccount(Cursor c) {
        Account account = new Account();
        account.id = c.getLong(c.getColumnIndexOrThrow("id"));
        account.name = c.getString(c.getColumnIndexOrThrow("name"));
        account.type = AccountType.fromWire(c.getString(c.getColumnIndexOrThrow("type")));
        account.openingBalanceCents = c.getLong(c.getColumnIndexOrThrow("opening_balance_cents"));
        account.openingDate = c.getLong(c.getColumnIndexOrThrow("opening_date"));
        account.currency = c.getString(c.getColumnIndexOrThrow("currency"));
        account.archived = c.getInt(c.getColumnIndexOrThrow("archived")) != 0;
        account.sortOrder = c.getInt(c.getColumnIndexOrThrow("sort_order"));
        account.createdAt = c.getLong(c.getColumnIndexOrThrow("created_at"));
        account.updatedAt = c.getLong(c.getColumnIndexOrThrow("updated_at"));
        return account;
    }

    private ContentValues transactionValues(Transaction t, boolean includeCreated) {
        ContentValues values = new ContentValues();
        values.put("type", (t.type == null ? TransactionType.EXPENSE : t.type).wireName);
        values.put("sub_type", nullSafe(t.subType));
        if (t.amountCents == null) values.putNull("amount_cents");
        else values.put("amount_cents", t.amountCents);
        values.put("currency", nullSafe(t.currency));
        values.put("merchant", nullSafe(t.merchant));
        values.put("package_name", nullSafe(t.packageName));
        values.put("category", nullSafe(t.category));
        if (t.accountId == null) values.putNull("account_id");
        else values.put("account_id", t.accountId);
        values.put("transfer_direction", nullSafe(t.transferDirection));
        if (t.transferFromAccountId == null) values.putNull("transfer_from_account_id");
        else values.put("transfer_from_account_id", t.transferFromAccountId);
        if (t.transferToAccountId == null) values.putNull("transfer_to_account_id");
        else values.put("transfer_to_account_id", t.transferToAccountId);
        values.put("event_time", t.eventTime);
        if (t.pageTime == null) values.putNull("page_time");
        else values.put("page_time", t.pageTime);
        values.put("capture_channel", (t.captureChannel == null ? CaptureChannel.MANUAL : t.captureChannel).wireName);
        values.put("channel_status", (t.channelStatus == null ? ChannelStatus.SUCCESS : t.channelStatus).wireName);
        values.put("confidence", t.confidence);
        values.put("dedup_fingerprint", nullSafe(t.dedupFingerprint));
        values.put("source_raw", nullSafe(t.sourceRaw));
        if (t.linkedExpenseId == null) values.putNull("linked_expense_id");
        else values.put("linked_expense_id", t.linkedExpenseId);
        values.put("status", (t.status == null ? TransactionStatus.PENDING : t.status).wireName);
        values.put("pending_reasons", joinReasons(t.pendingReasons));
        values.put("refunded", t.refunded ? 1 : 0);
        values.put("exclude_from_stats", t.excludeFromStats ? 1 : 0);
        values.put("rule_version", t.ruleVersion);
        values.put("note", nullSafe(t.note));
        if (includeCreated) values.put("created_at", t.createdAt);
        values.put("updated_at", t.updatedAt);
        return values;
    }

    private Transaction readTransaction(Cursor c) {
        Transaction t = new Transaction();
        t.id = c.getLong(c.getColumnIndexOrThrow("id"));
        t.type = TransactionType.fromWire(c.getString(c.getColumnIndexOrThrow("type")));
        t.subType = c.getString(c.getColumnIndexOrThrow("sub_type"));
        int amountIndex = c.getColumnIndexOrThrow("amount_cents");
        t.amountCents = c.isNull(amountIndex) ? null : c.getLong(amountIndex);
        t.currency = c.getString(c.getColumnIndexOrThrow("currency"));
        t.merchant = c.getString(c.getColumnIndexOrThrow("merchant"));
        t.packageName = c.getString(c.getColumnIndexOrThrow("package_name"));
        t.category = c.getString(c.getColumnIndexOrThrow("category"));
        t.accountId = nullableLong(c, "account_id");
        t.transferDirection = c.getString(c.getColumnIndexOrThrow("transfer_direction"));
        t.transferFromAccountId = nullableLong(c, "transfer_from_account_id");
        t.transferToAccountId = nullableLong(c, "transfer_to_account_id");
        t.eventTime = c.getLong(c.getColumnIndexOrThrow("event_time"));
        int pageIndex = c.getColumnIndexOrThrow("page_time");
        t.pageTime = c.isNull(pageIndex) ? null : c.getLong(pageIndex);
        t.captureChannel = CaptureChannel.fromWire(c.getString(c.getColumnIndexOrThrow("capture_channel")));
        t.channelStatus = ChannelStatus.fromWire(c.getString(c.getColumnIndexOrThrow("channel_status")));
        t.confidence = c.getDouble(c.getColumnIndexOrThrow("confidence"));
        t.dedupFingerprint = c.getString(c.getColumnIndexOrThrow("dedup_fingerprint"));
        t.sourceRaw = c.getString(c.getColumnIndexOrThrow("source_raw"));
        int linkedIndex = c.getColumnIndexOrThrow("linked_expense_id");
        t.linkedExpenseId = c.isNull(linkedIndex) ? null : c.getLong(linkedIndex);
        t.status = TransactionStatus.fromWire(c.getString(c.getColumnIndexOrThrow("status")));
        t.pendingReasons = parseReasons(c.getString(c.getColumnIndexOrThrow("pending_reasons")));
        t.refunded = c.getInt(c.getColumnIndexOrThrow("refunded")) != 0;
        t.excludeFromStats = c.getInt(c.getColumnIndexOrThrow("exclude_from_stats")) != 0;
        t.ruleVersion = c.getInt(c.getColumnIndexOrThrow("rule_version"));
        t.note = c.getString(c.getColumnIndexOrThrow("note"));
        t.createdAt = c.getLong(c.getColumnIndexOrThrow("created_at"));
        t.updatedAt = c.getLong(c.getColumnIndexOrThrow("updated_at"));
        return t;
    }

    private TransactionSource readSource(Cursor c) {
        CaptureChannel channel = CaptureChannel.fromWire(c.getString(c.getColumnIndexOrThrow("channel")));
        ChannelStatus status = ChannelStatus.fromWire(c.getString(c.getColumnIndexOrThrow("status")));
        int amountIndex = c.getColumnIndexOrThrow("amount_cents");
        Long amount = c.isNull(amountIndex) ? null : c.getLong(amountIndex);
        int pageIndex = c.getColumnIndexOrThrow("page_time");
        Long page = c.isNull(pageIndex) ? null : c.getLong(pageIndex);
        int postIndex = c.getColumnIndexOrThrow("notification_post_time");
        Long post = c.isNull(postIndex) ? null : c.getLong(postIndex);
        SourceSnapshot snapshot = new SourceSnapshot(
                channel,
                status,
                c.getString(c.getColumnIndexOrThrow("package_name")),
                amount,
                c.getString(c.getColumnIndexOrThrow("merchant")),
                c.getLong(c.getColumnIndexOrThrow("event_time")),
                page,
                c.getDouble(c.getColumnIndexOrThrow("confidence")),
                c.getString(c.getColumnIndexOrThrow("raw_summary")),
                c.getString(c.getColumnIndexOrThrow("raw_sha256")),
                post,
                c.getString(c.getColumnIndexOrThrow("meta_json")),
                c.getString(c.getColumnIndexOrThrow("session_id")),
                c.getInt(c.getColumnIndexOrThrow("text_empty")) != 0);
        TransactionSource source = new TransactionSource();
        source.id = c.getLong(c.getColumnIndexOrThrow("id"));
        source.transactionId = c.getLong(c.getColumnIndexOrThrow("transaction_id"));
        source.snapshot = snapshot;
        source.createdAt = c.getLong(c.getColumnIndexOrThrow("created_at"));
        return source;
    }

    private static String joinReasons(List<PendingReason> reasons) {
        if (reasons == null || reasons.isEmpty()) return "";
        StringBuilder builder = new StringBuilder();
        for (PendingReason reason : reasons) {
            if (builder.length() > 0) builder.append('|');
            builder.append(reason.name());
        }
        return builder.toString();
    }

    private static List<PendingReason> parseReasons(String raw) {
        if (TextUtils.isEmpty(raw)) return Collections.emptyList();
        List<PendingReason> result = new ArrayList<>();
        for (String part : raw.split("\\|")) {
            try {
                result.add(PendingReason.valueOf(part));
            } catch (IllegalArgumentException ignored) {
                // 旧版本未知原因不阻塞读取
            }
        }
        return result;
    }

    private static Long nullableLong(Cursor cursor, String column) {
        int index = cursor.getColumnIndexOrThrow(column);
        return cursor.isNull(index) ? null : cursor.getLong(index);
    }

    private static String nullSafe(String value) {
        return value == null ? "" : value;
    }
}

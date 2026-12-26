package io.github.localledger.data;

/** 数据库 schema 与 v1→v2 迁移。所有 SQL 只在这里维护。 */
final class Schema {
    static final String DEFAULT_ACCOUNT_NAME = "默认账户";

    static final String[] CREATE = {
            "CREATE TABLE accounts ("
                    + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                    + "name TEXT NOT NULL,"
                    + "type TEXT NOT NULL DEFAULT 'OTHER',"
                    + "opening_balance_cents INTEGER NOT NULL DEFAULT 0,"
                    + "opening_date INTEGER NOT NULL DEFAULT 0,"
                    + "currency TEXT NOT NULL DEFAULT 'CNY',"
                    + "archived INTEGER NOT NULL DEFAULT 0,"
                    + "sort_order INTEGER NOT NULL DEFAULT 0,"
                    + "created_at INTEGER NOT NULL,"
                    + "updated_at INTEGER NOT NULL"
                    + ")",

            "CREATE TABLE balance_adjustments ("
                    + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                    + "account_id INTEGER NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,"
                    + "amount_cents INTEGER NOT NULL,"
                    + "reason TEXT NOT NULL DEFAULT '',"
                    + "adjusted_at INTEGER NOT NULL,"
                    + "created_at INTEGER NOT NULL"
                    + ")",

            "CREATE TABLE monthly_budgets ("
                    + "month TEXT PRIMARY KEY,"
                    + "amount_cents INTEGER NOT NULL,"
                    + "created_at INTEGER NOT NULL,"
                    + "updated_at INTEGER NOT NULL"
                    + ")",

            "CREATE TABLE transactions ("
                    + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                    + "type TEXT NOT NULL,"
                    + "sub_type TEXT NOT NULL DEFAULT '',"
                    + "amount_cents INTEGER,"
                    + "currency TEXT NOT NULL DEFAULT 'CNY',"
                    + "merchant TEXT NOT NULL DEFAULT '',"
                    + "package_name TEXT NOT NULL DEFAULT '',"
                    + "category TEXT NOT NULL DEFAULT '未分类',"
                    + "account_id INTEGER REFERENCES accounts(id) ON DELETE SET NULL,"
                    + "transfer_direction TEXT NOT NULL DEFAULT '',"
                    + "transfer_from_account_id INTEGER REFERENCES accounts(id) ON DELETE SET NULL,"
                    + "transfer_to_account_id INTEGER REFERENCES accounts(id) ON DELETE SET NULL,"
                    + "event_time INTEGER NOT NULL,"
                    + "page_time INTEGER,"
                    + "capture_channel TEXT NOT NULL,"
                    + "channel_status TEXT NOT NULL,"
                    + "confidence REAL NOT NULL DEFAULT 0,"
                    + "dedup_fingerprint TEXT NOT NULL DEFAULT '',"
                    + "source_raw TEXT NOT NULL DEFAULT '',"
                    + "linked_expense_id INTEGER REFERENCES transactions(id) ON DELETE SET NULL,"
                    + "status TEXT NOT NULL,"
                    + "pending_reasons TEXT NOT NULL DEFAULT '',"
                    + "refunded INTEGER NOT NULL DEFAULT 0,"
                    + "exclude_from_stats INTEGER NOT NULL DEFAULT 0,"
                    + "rule_version INTEGER NOT NULL DEFAULT 1,"
                    + "note TEXT NOT NULL DEFAULT '',"
                    + "stats_reason TEXT NOT NULL DEFAULT '',"
                    + "classification_source TEXT NOT NULL DEFAULT '',"
                    + "original_category TEXT NOT NULL DEFAULT '',"
                    + "transfer_scope TEXT NOT NULL DEFAULT '',"
                    + "pair_state TEXT NOT NULL DEFAULT '',"
                    + "refund_policy TEXT NOT NULL DEFAULT 'LINK',"
                    + "import_batch_id INTEGER NOT NULL DEFAULT 0,"
                    + "classification_rule_id INTEGER NOT NULL DEFAULT -1,"
                    + "external_txn_no TEXT NOT NULL DEFAULT '',"
                    + "account_hint TEXT NOT NULL DEFAULT '',"
                    + "from_account_hint TEXT NOT NULL DEFAULT '',"
                    + "to_account_hint TEXT NOT NULL DEFAULT '',"
                    + "created_at INTEGER NOT NULL,"
                    + "updated_at INTEGER NOT NULL"
                    + ")",

            "CREATE TABLE transaction_sources ("
                    + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                    + "transaction_id INTEGER NOT NULL REFERENCES transactions(id) ON DELETE CASCADE,"
                    + "channel TEXT NOT NULL,"
                    + "status TEXT NOT NULL,"
                    + "package_name TEXT NOT NULL DEFAULT '',"
                    + "amount_cents INTEGER,"
                    + "merchant TEXT NOT NULL DEFAULT '',"
                    + "event_time INTEGER NOT NULL,"
                    + "page_time INTEGER,"
                    + "confidence REAL NOT NULL DEFAULT 0,"
                    + "raw_summary TEXT NOT NULL DEFAULT '',"
                    + "raw_sha256 TEXT NOT NULL DEFAULT '',"
                    + "notification_post_time INTEGER,"
                    + "meta_json TEXT NOT NULL DEFAULT '',"
                    + "session_id TEXT NOT NULL DEFAULT '',"
                    + "text_empty INTEGER NOT NULL DEFAULT 0,"
                    + "created_at INTEGER NOT NULL"
                    + ")",

            "CREATE TABLE category_rules ("
                    + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                    + "merchant_norm TEXT NOT NULL DEFAULT '',"
                    + "keyword TEXT NOT NULL DEFAULT '',"
                    + "category TEXT NOT NULL,"
                    + "hit_count INTEGER NOT NULL DEFAULT 1,"
                    + "rule_kind TEXT NOT NULL DEFAULT 'LEARNED',"
                    + "enabled INTEGER NOT NULL DEFAULT 1,"
                    + "created_at INTEGER NOT NULL,"
                    + "updated_at INTEGER NOT NULL,"
                    + "UNIQUE(merchant_norm, keyword)"
                    + ")",

            "CREATE TABLE account_source_rules ("
                    + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                    + "package_name TEXT NOT NULL,"
                    + "channel_id TEXT NOT NULL DEFAULT '',"
                    + "channel_name TEXT NOT NULL DEFAULT '',"
                    + "keyword TEXT NOT NULL DEFAULT '',"
                    + "account_id INTEGER NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,"
                    + "enabled INTEGER NOT NULL DEFAULT 1,"
                    + "created_at INTEGER NOT NULL,"
                    + "updated_at INTEGER NOT NULL"
                    + ")",

            "CREATE INDEX idx_transactions_event ON transactions(event_time DESC)",
            "CREATE INDEX idx_transactions_status ON transactions(status)",
            "CREATE INDEX idx_transactions_account ON transactions(account_id, event_time)",
            "CREATE INDEX idx_transactions_fingerprint ON transactions(dedup_fingerprint)",
            "CREATE INDEX idx_transactions_merchant ON transactions(merchant, event_time)",
            "CREATE INDEX idx_sources_transaction ON transaction_sources(transaction_id)",
            "CREATE INDEX idx_sources_event ON transaction_sources(event_time)",
            "CREATE INDEX idx_adjustments_account ON balance_adjustments(account_id, adjusted_at)"
            ,"CREATE INDEX idx_source_rules_package ON account_source_rules(package_name, enabled)"
    };

    /** v1 账本升级到 v2：新表、账户列、默认账户与旧数据归属。 */
    static final String[] MIGRATE_1_TO_2 = {
            "CREATE TABLE accounts ("
                    + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                    + "name TEXT NOT NULL,"
                    + "type TEXT NOT NULL DEFAULT 'OTHER',"
                    + "opening_balance_cents INTEGER NOT NULL DEFAULT 0,"
                    + "opening_date INTEGER NOT NULL DEFAULT 0,"
                    + "currency TEXT NOT NULL DEFAULT 'CNY',"
                    + "archived INTEGER NOT NULL DEFAULT 0,"
                    + "sort_order INTEGER NOT NULL DEFAULT 0,"
                    + "created_at INTEGER NOT NULL,"
                    + "updated_at INTEGER NOT NULL"
                    + ")",

            "CREATE TABLE balance_adjustments ("
                    + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                    + "account_id INTEGER NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,"
                    + "amount_cents INTEGER NOT NULL,"
                    + "reason TEXT NOT NULL DEFAULT '',"
                    + "adjusted_at INTEGER NOT NULL,"
                    + "created_at INTEGER NOT NULL"
                    + ")",

            "ALTER TABLE transactions ADD COLUMN account_id INTEGER REFERENCES accounts(id) ON DELETE SET NULL",
            "ALTER TABLE transactions ADD COLUMN transfer_direction TEXT NOT NULL DEFAULT ''",
            "ALTER TABLE transactions ADD COLUMN transfer_from_account_id INTEGER REFERENCES accounts(id) ON DELETE SET NULL",
            "ALTER TABLE transactions ADD COLUMN transfer_to_account_id INTEGER REFERENCES accounts(id) ON DELETE SET NULL",
            "CREATE INDEX idx_transactions_account ON transactions(account_id, event_time)",
            "CREATE INDEX idx_adjustments_account ON balance_adjustments(account_id, adjusted_at)"
    };

    /** v2→v3：分类规则增加来源与启停，不触碰交易账本。 */
    static final String[] MIGRATE_2_TO_3 = {
            "ALTER TABLE category_rules ADD COLUMN rule_kind TEXT NOT NULL DEFAULT 'LEARNED'",
            "ALTER TABLE category_rules ADD COLUMN enabled INTEGER NOT NULL DEFAULT 1"
    };

    /** v3→v4：新增通知来源到账户的映射表，不触碰既有交易与分类规则。 */
    static final String[] MIGRATE_3_TO_4 = {
            "CREATE TABLE account_source_rules ("
                    + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                    + "package_name TEXT NOT NULL,"
                    + "channel_id TEXT NOT NULL DEFAULT '',"
                    + "channel_name TEXT NOT NULL DEFAULT '',"
                    + "keyword TEXT NOT NULL DEFAULT '',"
                    + "account_id INTEGER NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,"
                    + "enabled INTEGER NOT NULL DEFAULT 1,"
                    + "created_at INTEGER NOT NULL,"
                    + "updated_at INTEGER NOT NULL"
                    + ")",
            "CREATE INDEX idx_source_rules_package ON account_source_rules(package_name, enabled)"
    };

    /** v4→v5：预算表与“不计收支”展示/统计标记；既有交易默认计入。 */
    static final String[] MIGRATE_4_TO_5 = {
            "ALTER TABLE transactions ADD COLUMN exclude_from_stats INTEGER NOT NULL DEFAULT 0",
            "CREATE TABLE monthly_budgets ("
                    + "month TEXT PRIMARY KEY,"
                    + "amount_cents INTEGER NOT NULL,"
                    + "created_at INTEGER NOT NULL,"
                    + "updated_at INTEGER NOT NULL"
                    + ")"
    };

    /** v5→v6：导入审计、规则来源、明确统计选择与转账配对；原余额/退款字段保留。 */
    static final String[] MIGRATE_5_TO_6 = {
            "ALTER TABLE transactions ADD COLUMN stats_reason TEXT NOT NULL DEFAULT ''",
            "ALTER TABLE transactions ADD COLUMN classification_source TEXT NOT NULL DEFAULT ''",
            "ALTER TABLE transactions ADD COLUMN original_category TEXT NOT NULL DEFAULT ''",
            "ALTER TABLE transactions ADD COLUMN transfer_scope TEXT NOT NULL DEFAULT ''",
            "ALTER TABLE transactions ADD COLUMN pair_state TEXT NOT NULL DEFAULT ''",
            "ALTER TABLE transactions ADD COLUMN refund_policy TEXT NOT NULL DEFAULT 'LINK'",
            "ALTER TABLE transactions ADD COLUMN import_batch_id INTEGER NOT NULL DEFAULT 0",
            "ALTER TABLE transactions ADD COLUMN classification_rule_id INTEGER NOT NULL DEFAULT -1",
            "ALTER TABLE transactions ADD COLUMN external_txn_no TEXT NOT NULL DEFAULT ''",
            "ALTER TABLE transactions ADD COLUMN account_hint TEXT NOT NULL DEFAULT ''",
            "ALTER TABLE transactions ADD COLUMN from_account_hint TEXT NOT NULL DEFAULT ''",
            "ALTER TABLE transactions ADD COLUMN to_account_hint TEXT NOT NULL DEFAULT ''",
            "CREATE TABLE import_batches ("
                    + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                    + "batch_no TEXT NOT NULL UNIQUE,"
                    + "file_name TEXT NOT NULL DEFAULT '',"
                    + "file_sha256 TEXT NOT NULL DEFAULT '',"
                    + "created_at INTEGER NOT NULL,"
                    + "status TEXT NOT NULL DEFAULT 'COMMITTED',"
                    + "row_count INTEGER NOT NULL DEFAULT 0,"
                    + "report_json TEXT NOT NULL DEFAULT ''"
                    + ")",
            "CREATE TABLE import_items ("
                    + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                    + "batch_id INTEGER NOT NULL REFERENCES import_batches(id) ON DELETE CASCADE,"
                    + "transaction_id INTEGER,"
                    + "sheet_name TEXT NOT NULL DEFAULT '',"
                    + "source_row INTEGER NOT NULL DEFAULT 0,"
                    + "external_ref TEXT NOT NULL DEFAULT '',"
                    + "outcome TEXT NOT NULL DEFAULT '',"
                    + "message TEXT NOT NULL DEFAULT '',"
                    + "created_at INTEGER NOT NULL"
                    + ")",
            "CREATE TABLE import_rules ("
                    + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                    + "priority INTEGER NOT NULL DEFAULT 100,"
                    + "rule_kind TEXT NOT NULL DEFAULT '',"
                    + "pattern TEXT NOT NULL DEFAULT '',"
                    + "account_name TEXT NOT NULL DEFAULT '',"
                    + "nature TEXT NOT NULL DEFAULT '',"
                    + "category TEXT NOT NULL DEFAULT '',"
                    + "stats_excluded INTEGER NOT NULL DEFAULT 0,"
                    + "enabled INTEGER NOT NULL DEFAULT 1,"
                    + "created_at INTEGER NOT NULL,"
                    + "updated_at INTEGER NOT NULL"
                    + ")",
            "CREATE TABLE audit_log ("
                    + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                    + "batch_id INTEGER,"
                    + "transaction_id INTEGER,"
                    + "action TEXT NOT NULL,"
                    + "detail TEXT NOT NULL DEFAULT '',"
                    + "created_at INTEGER NOT NULL"
                    + ")",
            "CREATE INDEX idx_transactions_external_no ON transactions(external_txn_no)",
            "CREATE INDEX idx_transactions_import_batch ON transactions(import_batch_id)",
            "CREATE INDEX idx_import_items_batch ON import_items(batch_id)",
            "CREATE INDEX idx_audit_batch ON audit_log(batch_id)",
            // 只重分类证据明确的历史转账：内部/转入不再是支出；外部转出保持原口径。
            "UPDATE transactions SET exclude_from_stats=1, stats_reason='迁移：内部转账不计收支'"
                    + " WHERE type='TRANSFER' AND transfer_direction='INTERNAL' AND exclude_from_stats=0",
            "UPDATE transactions SET exclude_from_stats=1, stats_reason='迁移：转入不是支出'"
                    + " WHERE type='TRANSFER' AND transfer_direction='IN' AND exclude_from_stats=0"
    };

    private Schema() {
    }
}
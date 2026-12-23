package io.github.localledger.report;

import android.content.Context;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import io.github.localledger.BuildConfig;
import io.github.localledger.data.LedgerStore;
import io.github.localledger.model.Account;
import io.github.localledger.model.BalanceAdjustment;
import io.github.localledger.model.CategoryRule;
import io.github.localledger.model.MonthlyBudget;
import io.github.localledger.model.AccountSourceRule;
import io.github.localledger.model.SourceSnapshot;
import io.github.localledger.model.Transaction;
import io.github.localledger.util.TargetApps;
import io.github.localledger.util.TimeUtils;

/** 从账本收集导出数据；调用方负责 IO 线程。 */
public final class LedgerExportService {
    private LedgerExportService() {
    }

    public static ExportPayload collect(Context context, LedgerStore store, String exportedAtIso)
            throws JSONException {
        List<Transaction> transactions = store.listAllTransactions();
        List<Account> accounts = store.listAccounts(true);
        List<BalanceAdjustment> adjustments = store.listAdjustments(null);
        List<CategoryRule> rules = store.listCategoryRules();
        List<AccountSourceRule> sourceRules = store.listAccountSourceRules();
        List<MonthlyBudget> budgets = store.listBudgets();
        Map<Long, List<SourceSnapshot>> sources = new HashMap<>();
        int sourceCount = 0;
        for (Transaction transaction : transactions) {
            List<SourceSnapshot> list = new ArrayList<>();
            for (io.github.localledger.model.TransactionSource source
                    : store.loadSources(transaction.id)) {
                list.add(source.snapshot);
                sourceCount++;
            }
            sources.put(transaction.id, list);
        }

        JSONObject app = new JSONObject();
        app.put("package", BuildConfig.APPLICATION_ID);
        app.put("version_name", BuildConfig.VERSION_NAME);
        app.put("version_code", BuildConfig.VERSION_CODE);
        app.put("stage", BuildConfig.STAGE);
        app.put("rule_version", BuildConfig.RULE_VERSION);

        JSONObject device = new JSONObject();
        device.put("manufacturer", Build.MANUFACTURER);
        device.put("brand", Build.BRAND);
        device.put("model", Build.MODEL);
        device.put("android_release", Build.VERSION.RELEASE);
        device.put("sdk_int", Build.VERSION.SDK_INT);

        JSONArray targetApps = new JSONArray();
        targetApps.put(targetJson(context, TargetApps.WECHAT));
        targetApps.put(targetJson(context, TargetApps.ALIPAY));

        JSONObject privacy = new JSONObject();
        privacy.put("local_only", true);
        privacy.put("network_permission", false);
        privacy.put("raw_page_text_stored", false);
        privacy.put("screenshots_stored", false);
        privacy.put("note", "导出文件仅含脱敏摘要与结构化账本字段；请自行妥善保管");
        privacy.put("source_count", sourceCount);
        return new ExportPayload(exportedAtIso, app, device, targetApps, privacy,
                transactions, sources, accounts, adjustments, rules, sourceRules, budgets);
    }

    public static String jsonText(ExportPayload payload) {
        return LedgerExportFormatter.buildJson(payload).toString();
    }

    public static String csvText(ExportPayload payload) {
        return LedgerExportFormatter.buildTransactionsCsv(payload);
    }

    private static JSONObject targetJson(Context context, String packageName) throws JSONException {
        TargetApps.AppVersion version = TargetApps.version(context, packageName);
        JSONObject object = new JSONObject();
        object.put("package", packageName);
        object.put("name", TargetApps.displayName(packageName));
        object.put("installed", version.installed);
        object.put("version_name", version.versionName);
        object.put("version_code", version.versionCode);
        return object;
    }
}

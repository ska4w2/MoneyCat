package io.github.localledger.ui;

import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import io.github.localledger.LedgerApp;
import io.github.localledger.R;
import io.github.localledger.capture.AutoPostPolicy;
import io.github.localledger.data.LedgerStore;
import io.github.localledger.model.Account;
import io.github.localledger.model.Categories;
import io.github.localledger.model.PendingReason;
import io.github.localledger.model.Transaction;
import io.github.localledger.model.TransactionStatus;
import io.github.localledger.model.TransactionType;
import io.github.localledger.util.AmountParser;
import io.github.localledger.util.TimeUtils;

/**
 * 多选账单批量整理。所有写操作经 LedgerStore 事务落库；
 * 不提供绕过金额/账户/退款校验的确认捷径。
 */
public final class BatchManageActivity extends AppCompatActivity {
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("MM-dd HH:mm");

    private LedgerApp app;
    private LedgerStore store;
    private ListView list;
    private TextView countView;
    private TextView emptyView;
    private Button selectAllButton;
    private final List<Transaction> transactions = new ArrayList<>();
    private final List<String> labels = new ArrayList<>();
    private final Set<Long> selected = new LinkedHashSet<>();
    private ArrayAdapter<String> adapter;
    private boolean loading;
    private boolean allSelected;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_batch_manage);
        app = LedgerApp.get(this);
        countView = findViewById(R.id.batch_selected_count);
        emptyView = findViewById(R.id.batch_empty);
        CatAssets.setCompoundDrawableTop(emptyView, CatArt.HAPPY);
        list = findViewById(R.id.list_batch);
        selectAllButton = findViewById(R.id.btn_batch_all);
        adapter = new ArrayAdapter<>(this, android.R.layout.simple_list_item_multiple_choice,
                labels);
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, position, id) -> {
            if (position < 0 || position >= transactions.size()) return;
            long transactionId = transactions.get(position).id;
            if (list.isItemChecked(position)) selected.add(transactionId);
            else selected.remove(transactionId);
            updateCount();
        });
        selectAllButton.setText(R.string.batch_all);
        selectAllButton.setOnClickListener(v -> {
            if (transactions.isEmpty()) return;
            allSelected = !allSelected;
            selected.clear();
            if (allSelected) {
                for (Transaction transaction : transactions) selected.add(transaction.id);
            }
            for (int i = 0; i < transactions.size(); i++) list.setItemChecked(i, allSelected);
            selectAllButton.setText(allSelected ? "取消全选" : getString(R.string.batch_all));
            updateCount();
        });
        findViewById(R.id.btn_batch_category).setOnClickListener(v -> chooseCategory());
        findViewById(R.id.btn_batch_account).setOnClickListener(v -> chooseAccount());
        findViewById(R.id.btn_batch_confirm).setOnClickListener(v -> confirmSelected());
        findViewById(R.id.btn_batch_unconfirm).setOnClickListener(v -> unconfirmSelected());
        findViewById(R.id.btn_batch_exclude).setOnClickListener(v -> toggleExcluded());
        findViewById(R.id.btn_batch_delete).setOnClickListener(v -> deleteSelected());
        findViewById(R.id.btn_batch_clear_all).setOnClickListener(v -> clearAll());
        app.whenReady(new LedgerApp.ReadyCallback() {
            @Override
            public void onReady(LedgerStore ready) {
                store = ready;
                load();
            }

            @Override
            public void onError(String message) {
                Toast.makeText(BatchManageActivity.this, message, Toast.LENGTH_LONG).show();
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (store != null) load();
    }

    private void load() {
        if (store == null || loading) return;
        loading = true;
        app.executors().io().execute(() -> {
            List<Transaction> loaded = store.listAllTransactions();
            runOnUiThread(() -> {
                loading = false;
                transactions.clear();
                transactions.addAll(loaded);
                labels.clear();
                for (Transaction transaction : transactions) labels.add(label(transaction));
                adapter.notifyDataSetChanged();
                Set<Long> stillThere = new HashSet<>();
                for (Transaction transaction : transactions) stillThere.add(transaction.id);
                selected.retainAll(stillThere);
                allSelected = !transactions.isEmpty() && selected.size() == transactions.size();
                selectAllButton.setText(allSelected ? "取消全选" : getString(R.string.batch_all));
                for (int i = 0; i < transactions.size(); i++) {
                    list.setItemChecked(i, selected.contains(transactions.get(i).id));
                }
                emptyView.setVisibility(transactions.isEmpty() ? View.VISIBLE : View.GONE);
                list.setVisibility(transactions.isEmpty() ? View.GONE : View.VISIBLE);
                updateCount();
            });
        });
    }

    private String label(Transaction t) {
        String day = Instant.ofEpochMilli(t.eventTime).atZone(ZoneId.systemDefault())
                .format(DAY);
        String amount = t.amountCents == null ? "金额缺失"
                : "¥" + AmountParser.formatCents(t.amountCents);
        return day + " · " + t.typeDisplayName() + " " + amount + "\n"
                + (t.merchant == null || t.merchant.isEmpty() ? "未填写商户" : t.merchant)
                + " · " + (t.category == null ? Categories.NONE : t.category)
                + " · " + t.status.displayName
                + (t.excludeFromStats ? " · 不计收支" : "");
    }

    private void updateCount() {
        countView.setText(getString(R.string.batch_count, selected.size(), transactions.size()));
    }

    private List<Transaction> selectedTransactions() {
        List<Transaction> result = new ArrayList<>();
        for (Transaction transaction : transactions) {
            if (selected.contains(transaction.id)) result.add(transaction);
        }
        return result;
    }

    private boolean requireSelection() {
        if (!selected.isEmpty()) return true;
        Toast.makeText(this, R.string.batch_nothing_selected, Toast.LENGTH_SHORT).show();
        return false;
    }

    private void chooseCategory() {
        if (!requireSelection()) return;
        new AlertDialog.Builder(this)
                .setTitle(R.string.batch_choose_category)
                .setItems(Categories.ALL.toArray(new String[0]), (dialog, which) -> {
                    String category = Categories.ALL.get(which);
                    List<Transaction> picked = selectedTransactions();
                    for (Transaction transaction : picked) transaction.category = category;
                    updateBatch(picked, getString(R.string.batch_category_result, picked.size()));
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void chooseAccount() {
        if (!requireSelection() || store == null) return;
        app.executors().io().execute(() -> {
            List<Account> accounts = store.listAccounts(false);
            List<String> names = new ArrayList<>();
            for (Account account : accounts) {
                names.add(account.displayName() + " · " + account.type.displayName());
            }
            runOnUiThread(() -> {
                if (accounts.isEmpty()) {
                    Toast.makeText(this, R.string.account_required, Toast.LENGTH_SHORT).show();
                    return;
                }
                new AlertDialog.Builder(this)
                        .setTitle(R.string.batch_choose_account)
                        .setItems(names.toArray(new String[0]), (dialog, which) -> {
                            Account account = accounts.get(which);
                            List<Transaction> picked = selectedTransactions();
                            List<Transaction> changed = new ArrayList<>();
                            for (Transaction transaction : picked) {
                                if (transaction.type == TransactionType.TRANSFER) continue;
                                transaction.accountId = account.id;
                                changed.add(transaction);
                            }
                            updateBatch(changed, getString(R.string.batch_account_result,
                                    changed.size()));
                        })
                        .setNegativeButton(android.R.string.cancel, null)
                        .show();
            });
        });
    }

    private void confirmSelected() {
        if (!requireSelection()) return;
        List<Transaction> picked = selectedTransactions();
        List<Transaction> changed = new ArrayList<>();
        int skipped = 0;
        for (Transaction transaction : picked) {
            if (transaction.status == TransactionStatus.CONFIRMED) continue;
            boolean confirmed;
            if (transaction.type == TransactionType.REFUND) {
                confirmed = transaction.linkedExpenseId != null;
                if (confirmed) {
                    transaction.status = TransactionStatus.CONFIRMED;
                    transaction.pendingReasons.clear();
                }
            } else {
                confirmed = AutoPostPolicy.apply(transaction);
            }
            if (confirmed) changed.add(transaction);
            else skipped++;
        }
        updateBatch(changed, getString(R.string.batch_confirm_result, changed.size(), skipped));
    }

    private void unconfirmSelected() {
        if (!requireSelection()) return;
        List<Transaction> changed = new ArrayList<>();
        for (Transaction transaction : selectedTransactions()) {
            if (transaction.status == TransactionStatus.CONFIRMED) {
                transaction.status = TransactionStatus.PENDING;
                if (!transaction.pendingReasons.contains(PendingReason.MANUAL_REVIEW)) {
                    transaction.pendingReasons.add(PendingReason.MANUAL_REVIEW);
                }
                changed.add(transaction);
            }
        }
        updateBatch(changed, getString(R.string.batch_unconfirm_result, changed.size()));
    }

    private void toggleExcluded() {
        if (!requireSelection()) return;
        List<Transaction> changed = selectedTransactions();
        for (Transaction transaction : changed) {
            transaction.excludeFromStats = !transaction.excludeFromStats;
        }
        updateBatch(changed, getString(R.string.batch_exclude_result, changed.size()));
    }

    private void updateBatch(List<Transaction> changed, String resultMessage) {
        if (store == null || changed.isEmpty()) {
            Toast.makeText(this, resultMessage, Toast.LENGTH_LONG).show();
            return;
        }
        app.executors().io().execute(() -> {
            try {
                store.updateTransactions(changed);
                runOnUiThread(() -> {
                    Toast.makeText(this, resultMessage, Toast.LENGTH_LONG).show();
                    load();
                });
            } catch (Exception ex) {
                runOnUiThread(() -> {
                    Toast.makeText(this, getString(R.string.batch_failed, message(ex)),
                            Toast.LENGTH_LONG).show();
                    load();
                });
            }
        });
    }

    private void deleteSelected() {
        if (!requireSelection()) return;
        final List<Long> ids = new ArrayList<>();
        for (Transaction transaction : selectedTransactions()) ids.add(transaction.id);
        new AlertDialog.Builder(this)
                .setTitle(R.string.batch_delete_title)
                .setMessage(getString(R.string.batch_delete_message, ids.size()))
                .setPositiveButton(R.string.batch_delete_confirm, (dialog, which) ->
                        app.executors().io().execute(() -> {
                            try {
                                int deleted = store.deleteTransactions(ids);
                                runOnUiThread(() -> {
                                    selected.clear();
                                    Toast.makeText(this,
                                            getString(R.string.batch_deleted, deleted),
                                            Toast.LENGTH_LONG).show();
                                    load();
                                });
                            } catch (Exception ex) {
                                runOnUiThread(() -> Toast.makeText(this,
                                        getString(R.string.batch_failed, message(ex)),
                                        Toast.LENGTH_LONG).show());
                            }
                        }))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void clearAll() {
        if (store == null) return;
        new AlertDialog.Builder(this)
                .setTitle(R.string.batch_clear_title)
                .setMessage(getString(R.string.batch_clear_message, transactions.size()))
                .setPositiveButton(R.string.batch_clear_confirm, (dialog, which) ->
                        app.executors().io().execute(() -> {
                            try {
                                int deleted = store.deleteAllTransactions();
                                runOnUiThread(() -> {
                                    selected.clear();
                                    Toast.makeText(this,
                                            getString(R.string.batch_cleared, deleted),
                                            Toast.LENGTH_LONG).show();
                                    load();
                                });
                            } catch (Exception ex) {
                                runOnUiThread(() -> Toast.makeText(this,
                                        getString(R.string.batch_failed, message(ex)),
                                        Toast.LENGTH_LONG).show());
                            }
                        }))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private static String message(Exception ex) {
        return ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage();
    }
}

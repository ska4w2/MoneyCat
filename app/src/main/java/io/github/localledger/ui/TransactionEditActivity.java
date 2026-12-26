package io.github.localledger.ui;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.SwitchCompat;

import java.util.ArrayList;
import java.util.List;

import io.github.localledger.LedgerApp;
import io.github.localledger.R;
import io.github.localledger.classify.CategoryAdvisor;
import io.github.localledger.classify.PredictionQuickConfirm;
import io.github.localledger.data.LedgerStore;
import io.github.localledger.model.Account;
import io.github.localledger.model.Categories;
import io.github.localledger.model.ChannelStatus;
import io.github.localledger.model.PendingReason;
import io.github.localledger.model.SourceSnapshot;
import io.github.localledger.model.Transaction;
import io.github.localledger.model.TransactionSource;
import io.github.localledger.model.TransactionStatus;
import io.github.localledger.model.TransactionType;
import io.github.localledger.util.AmountParser;
import io.github.localledger.util.TimeUtils;

public final class TransactionEditActivity extends AppCompatActivity {
    private static final String EXTRA_ID = "transaction_id";
    private static final String EXTRA_MANUAL = "manual";
    private static final String EXTRA_PREDICTED_CATEGORY = "predicted_category";
    private static final String EXTRA_PREDICTION_REASON = "prediction_reason";
    private static final long NO_ID = -1L;

    private final List<TransactionType> types = new ArrayList<>();
    private final List<String> categories = new ArrayList<>();
    private final List<Account> accounts = new ArrayList<>();
    private final List<String> accountLabels = new ArrayList<>();
    private final List<String> transferLabels = new ArrayList<>();
    private static final String[] DIRECTIONS = {"OUT", "IN", "INTERNAL"};
    private Transaction transaction;
    private boolean manual;
    private LedgerStore store;
    private Spinner typeSpinner;
    private Spinner categorySpinner;
    private Spinner accountSpinner;
    private Spinner directionSpinner;
    private Spinner fromSpinner;
    private Spinner toSpinner;
    private android.view.View labelAccount;
    private android.view.View transferSection;
    private TextView labelFrom;
    private TextView labelTo;
    private TextView accountHint;
    private EditText amountInput;
    private EditText merchantInput;
    private EditText noteInput;
    private TextView timeText;
    private TextView reasonsText;
    private TextView predictionText;
    private SwitchCompat excludeStatsSwitch;
    private TextView linkedText;
    private TextView sourceEmpty;
    private LinearLayout sourceContainer;
    private Button linkButton;
    private Button quickConfirmButton;
    private String intentPredictedCategory;
    private String intentPredictionReason;

    public static Intent intent(Context context, long transactionId) {
        return intent(context, transactionId, null, null);
    }

    public static Intent intent(Context context, long transactionId,
                                String predictedCategory, String predictionReason) {
        return new Intent(context, TransactionEditActivity.class)
                .putExtra(EXTRA_ID, transactionId)
                .putExtra(EXTRA_PREDICTED_CATEGORY, predictedCategory)
                .putExtra(EXTRA_PREDICTION_REASON, predictionReason);
    }

    public static Intent manualIntent(Context context) {
        return new Intent(context, TransactionEditActivity.class)
                .putExtra(EXTRA_MANUAL, true);
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_transaction_edit);
        bind();
        manual = getIntent().getBooleanExtra(EXTRA_MANUAL, false) || !getIntent().hasExtra(EXTRA_ID);
        LedgerApp.get(this).whenReady(new LedgerApp.ReadyCallback() {
            @Override
            public void onReady(LedgerStore ready) {
                store = ready;
                runOnUiThread(TransactionEditActivity.this::load);
            }

            @Override
            public void onError(String message) {
                runOnUiThread(() -> {
                    Toast.makeText(TransactionEditActivity.this, message, Toast.LENGTH_LONG).show();
                    finish();
                });
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!manual && store != null && transaction != null && transaction.id > 0) {
            long id = transaction.id;
            LedgerApp.get(this).executors().io().execute(() -> {
                Transaction fresh = store.findTransaction(id);
                if (fresh != null) {
                    runOnUiThread(() -> {
                        transaction = fresh;
                        fillForm();
                    });
                }
            });
        }
    }

    private void bind() {
        typeSpinner = findViewById(R.id.spinner_type);
        categorySpinner = findViewById(R.id.spinner_category);
        accountSpinner = findViewById(R.id.spinner_account);
        directionSpinner = findViewById(R.id.spinner_transfer_direction);
        fromSpinner = findViewById(R.id.spinner_transfer_from);
        toSpinner = findViewById(R.id.spinner_transfer_to);
        labelAccount = findViewById(R.id.label_account);
        transferSection = findViewById(R.id.transfer_section);
        labelFrom = findViewById(R.id.label_transfer_from);
        labelTo = findViewById(R.id.label_transfer_to);
        accountHint = findViewById(R.id.txn_account_hint);
        amountInput = findViewById(R.id.edit_amount);
        merchantInput = findViewById(R.id.edit_merchant);
        noteInput = findViewById(R.id.edit_note);
        timeText = findViewById(R.id.edit_time);
        reasonsText = findViewById(R.id.edit_reasons);
        predictionText = findViewById(R.id.edit_prediction);
        excludeStatsSwitch = findViewById(R.id.switch_exclude_stats);
        linkedText = findViewById(R.id.edit_linked);
        sourceEmpty = findViewById(R.id.edit_source_empty);
        sourceContainer = findViewById(R.id.source_container);
        linkButton = findViewById(R.id.btn_link_refund);
        quickConfirmButton = findViewById(R.id.btn_quick_confirm);

        for (TransactionType type : TransactionType.values()) types.add(type);
        ArrayAdapter<TransactionType> typeAdapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item, types);
        typeAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        typeSpinner.setAdapter(typeAdapter);

        categories.addAll(Categories.ALL);
        ArrayAdapter<String> categoryAdapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item, categories);
        categoryAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        categorySpinner.setAdapter(categoryAdapter);

        accountLabels.add(getString(R.string.account_unassigned));
        transferLabels.add(getString(R.string.account_select));
        ArrayAdapter<String> accountAdapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item, accountLabels);
        accountAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        accountSpinner.setAdapter(accountAdapter);

        ArrayAdapter<String> directionAdapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item,
                new String[]{getString(R.string.txn_transfer_out),
                        getString(R.string.txn_transfer_in),
                        getString(R.string.txn_transfer_internal)});
        directionAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        directionSpinner.setAdapter(directionAdapter);

        ArrayAdapter<String> fromAdapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item, transferLabels);
        fromAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        fromSpinner.setAdapter(fromAdapter);
        ArrayAdapter<String> toAdapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item, transferLabels);
        toAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        toSpinner.setAdapter(toAdapter);

        typeSpinner.setOnItemSelectedListener(new SimpleItemSelected() {
            @Override
            public void onItemSelected(android.widget.AdapterView<?> parent, android.view.View view,
                                       int position, long id) {
                updateTransferUi();
            }
        });
        directionSpinner.setOnItemSelectedListener(new SimpleItemSelected() {
            @Override
            public void onItemSelected(android.widget.AdapterView<?> parent, android.view.View view,
                                       int position, long id) {
                updateTransferUi();
            }
        });

        findViewById(R.id.btn_save).setOnClickListener(v -> save(false));
        findViewById(R.id.btn_confirm).setOnClickListener(v -> save(true));
        findViewById(R.id.btn_delete).setOnClickListener(v -> confirmDelete());
        linkButton.setOnClickListener(v -> {
            if (transaction.linkedExpenseId != null) unlinkRefund();
            else startActivity(RefundLinkActivity.intent(this, transaction.id));
        });
        quickConfirmButton.setOnClickListener(v -> quickConfirm());
        findViewById(R.id.btn_edit_sources).setOnClickListener(v ->
                startActivity(new android.content.Intent(this, SourceAccountsActivity.class)));
    }

    private void load() {
        if (manual) {
            transaction = new Transaction();
            transaction.type = TransactionType.EXPENSE;
            transaction.captureChannel = io.github.localledger.model.CaptureChannel.MANUAL;
            transaction.channelStatus = ChannelStatus.SUCCESS;
            transaction.status = TransactionStatus.CONFIRMED;
            transaction.category = Categories.NONE;
            transaction.eventTime = System.currentTimeMillis();
            transaction.confidence = 1.0d;
            setTitle(R.string.edit_new_manual);
            findViewById(R.id.edit_subtitle).setVisibility(View.VISIBLE);
            ((TextView) findViewById(R.id.edit_subtitle)).setText(R.string.edit_manual_hint);
        } else {
            intentPredictedCategory = getIntent().getStringExtra(EXTRA_PREDICTED_CATEGORY);
            intentPredictionReason = getIntent().getStringExtra(EXTRA_PREDICTION_REASON);
            long id = getIntent().getLongExtra(EXTRA_ID, NO_ID);
            transaction = id == NO_ID ? null : store.findTransaction(id);
            if (transaction == null) {
                Toast.makeText(this, "记录不存在", Toast.LENGTH_SHORT).show();
                finish();
                return;
            }
            setTitle(R.string.edit_title);
        }
        loadPrediction(() -> loadAccounts(this::fillForm));
    }

    /** 从系统通知点进来时没有预装推测结果；在这一笔页内补算，之后才填充表单。 */
    private void loadPrediction(Runnable after) {
        boolean needed = !manual && transaction != null
                && transaction.status != TransactionStatus.CONFIRMED
                && Categories.NONE.equals(Categories.safe(transaction.category))
                && (intentPredictedCategory == null || intentPredictedCategory.isEmpty());
        if (!needed) {
            after.run();
            return;
        }
        LedgerApp.get(this).executors().io().execute(() -> {
            List<Transaction> history = store.listTransactionsSince(0);
            CategoryAdvisor advisor = CategoryAdvisor.from(store.listCategoryRules(), history);
            CategoryAdvisor.Advice advice = advisor.advise(transaction);
            runOnUiThread(() -> {
                if (advice != null && advice.category != null
                        && !Categories.NONE.equals(Categories.safe(advice.category))) {
                    intentPredictedCategory = advice.category;
                    intentPredictionReason = advice.reason;
                }
                after.run();
            });
        });
    }

    private void loadAccounts(Runnable after) {
        LedgerApp.get(this).executors().io().execute(() -> {
            List<Account> loaded = store.listAccounts(true);
            runOnUiThread(() -> {
                accounts.clear();
                accounts.addAll(loaded);
                accountLabels.clear();
                accountLabels.add(getString(R.string.account_unassigned));
                transferLabels.clear();
                transferLabels.add(getString(R.string.account_select));
                for (Account account : accounts) {
                    String label = account.name + " · " + account.type.displayName();
                    if (account.archived) label += " · " + getString(R.string.account_archived_badge);
                    accountLabels.add(label);
                    transferLabels.add(label);
                }
                ((ArrayAdapter<?>) accountSpinner.getAdapter()).notifyDataSetChanged();
                ((ArrayAdapter<?>) fromSpinner.getAdapter()).notifyDataSetChanged();
                ((ArrayAdapter<?>) toSpinner.getAdapter()).notifyDataSetChanged();
                after.run();
            });
        });
    }

    private void fillForm() {
        int typeIndex = types.indexOf(transaction.type);
        typeSpinner.setSelection(Math.max(0, typeIndex));
        if (transaction.amountCents != null) {
            amountInput.setText(AmountParser.formatCents(transaction.amountCents));
        }
        merchantInput.setText(transaction.merchant == null ? "" : transaction.merchant);
        noteInput.setText(transaction.note == null ? "" : transaction.note);
        timeText.setText(TimeUtils.full(transaction.eventTime));
        String category = Categories.safe(transaction.category);
        if (Categories.NONE.equals(category) && intentPredictedCategory != null
                && !intentPredictedCategory.isEmpty()) {
            category = intentPredictedCategory;
        }
        int categoryIndex = categories.indexOf(category);
        if (categoryIndex < 0) {
            categories.add(category);
            categoryIndex = categories.size() - 1;
            ((ArrayAdapter<?>) categorySpinner.getAdapter()).notifyDataSetChanged();
        }
        categorySpinner.setSelection(Math.max(0, categoryIndex));
        accountSpinner.setSelection(accountIndex(transaction.accountId));
        String direction = transaction.transferDirection == null ? "" : transaction.transferDirection;
        int directionIndex = 0;
        for (int i = 0; i < DIRECTIONS.length; i++) {
            if (DIRECTIONS[i].equals(direction)) directionIndex = i;
        }
        directionSpinner.setSelection(directionIndex);
        fromSpinner.setSelection(accountIndex(transaction.transferFromAccountId));
        toSpinner.setSelection(accountIndex(transaction.transferToAccountId));
        reasonsText.setText(reasons(transaction));
        excludeStatsSwitch.setChecked(transaction.excludeFromStats);
        updatePredictionUi();
        loadSources();
        updateRefundUi();
        updateTransferUi();
    }

    private int accountIndex(Long accountId) {
        if (accountId == null) return 0;
        for (int i = 0; i < accounts.size(); i++) {
            if (accounts.get(i).id == accountId) return i + 1;
        }
        return 0;
    }

    private Long selectedAccountId(Spinner spinner) {
        int position = spinner.getSelectedItemPosition();
        if (position <= 0 || position > accounts.size()) return null;
        return accounts.get(position - 1).id;
    }

    private void updateTransferUi() {
        if (transaction == null) return;
        boolean transfer = typeSpinner.getSelectedItem() == TransactionType.TRANSFER;
        transferSection.setVisibility(transfer ? View.VISIBLE : View.GONE);
        boolean internal = transfer && directionSpinner.getSelectedItemPosition() == 2;
        labelAccount.setVisibility(internal ? View.GONE : View.VISIBLE);
        accountSpinner.setVisibility(internal ? View.GONE : View.VISIBLE);
        accountHint.setVisibility(internal ? View.GONE : View.VISIBLE);
        labelFrom.setVisibility(internal ? View.VISIBLE : View.GONE);
        fromSpinner.setVisibility(internal ? View.VISIBLE : View.GONE);
        labelTo.setVisibility(internal ? View.VISIBLE : View.GONE);
        toSpinner.setVisibility(internal ? View.VISIBLE : View.GONE);
    }

    private void loadSources() {
        sourceContainer.removeAllViews();
        if (!manual) {
            LedgerApp.get(this).executors().io().execute(() -> {
                List<TransactionSource> sources = store.loadSources(transaction.id);
                runOnUiThread(() -> {
                    sourceContainer.removeAllViews();
                    sourceEmpty.setVisibility(sources.isEmpty() ? View.VISIBLE : View.GONE);
                    for (TransactionSource source : sources) addSourceView(source.snapshot);
                });
            });
        } else {
            sourceEmpty.setVisibility(View.VISIBLE);
        }
    }

    private void addSourceView(SourceSnapshot snapshot) {
        TextView view = new TextView(this);
        String line = getString(R.string.edit_source_line,
                snapshot.channel == null ? "未知" : snapshot.channel.displayName,
                snapshot.status == null ? "未知" : snapshot.status.displayName,
                TimeUtils.display(snapshot.eventTime));
        String raw = snapshot.rawSummary == null ? "" : snapshot.rawSummary;
        view.setText(line + (raw.isEmpty() ? "" : "\n" + getString(R.string.edit_source_raw, raw)));
        view.setTextAppearance(R.style.Text_Meta);
        view.setPadding(0, 4, 0, 4);
        sourceContainer.addView(view);
    }

    private void updatePredictionUi() {
        boolean visible = transaction != null
                && transaction.status != TransactionStatus.CONFIRMED
                && intentPredictedCategory != null
                && !intentPredictedCategory.isEmpty()
                && Categories.NONE.equals(Categories.safe(transaction.category));
        if (!visible) {
            predictionText.setVisibility(View.GONE);
            quickConfirmButton.setVisibility(View.GONE);
            return;
        }
        predictionText.setText(getString(R.string.edit_prediction,
                intentPredictedCategory,
                intentPredictionReason == null ? "自动推测" : intentPredictionReason));
        predictionText.setVisibility(View.VISIBLE);
        boolean quick = transaction.type != TransactionType.TRANSFER
                && PredictionQuickConfirm.canApply(transaction, intentPredictedCategory);
        quickConfirmButton.setVisibility(quick ? View.VISIBLE : View.GONE);
    }

    private void quickConfirm() {
        if (transaction == null || transaction.type == TransactionType.TRANSFER
                || !PredictionQuickConfirm.canApply(transaction, intentPredictedCategory)) return;
        int index = categories.indexOf(intentPredictedCategory);
        if (index < 0) return;
        categorySpinner.setSelection(index);
        save(true, true);
    }

    private void updateRefundUi() {
        boolean refund = transaction.type == TransactionType.REFUND;
        linkButton.setVisibility(refund ? View.VISIBLE : View.GONE);
        if (refund) {
            linkButton.setText(transaction.linkedExpenseId == null
                    ? R.string.edit_link_refund : R.string.edit_unlink_refund);
            if (transaction.linkedExpenseId == null) {
                linkedText.setText(R.string.edit_no_link);
            } else {
                linkedText.setText(getString(R.string.edit_linked_expense, transaction.linkedExpenseId));
            }
        } else {
            linkedText.setText("");
        }
    }

    private void save(boolean confirm) {
        save(confirm, false);
    }

    private void save(boolean confirm, boolean skipAccountRequirement) {
        TransactionType selected = (TransactionType) typeSpinner.getSelectedItem();
        if (selected == null) return;
        Long cents = AmountParser.parseCents(amountInput.getText().toString());
        if (cents == null || cents <= 0) {
            Toast.makeText(this, R.string.edit_invalid_amount, Toast.LENGTH_SHORT).show();
            amountInput.requestFocus();
            return;
        }
        Long accountId = selectedAccountId(accountSpinner);
        String direction = DIRECTIONS[Math.max(0, directionSpinner.getSelectedItemPosition())];
        Long fromId = selectedAccountId(fromSpinner);
        Long toId = selectedAccountId(toSpinner);
        if (selected == TransactionType.TRANSFER) {
            if ("INTERNAL".equals(direction)) {
                if (fromId == null || toId == null) {
                    Toast.makeText(this, R.string.txn_transfer_required, Toast.LENGTH_SHORT).show();
                    return;
                }
                if (fromId.equals(toId)) {
                    Toast.makeText(this, R.string.txn_transfer_same, Toast.LENGTH_SHORT).show();
                    return;
                }
                accountId = null;
            } else {
                if (accountId == null) {
                    Toast.makeText(this, R.string.account_required, Toast.LENGTH_SHORT).show();
                    return;
                }
                fromId = "OUT".equals(direction) ? accountId : null;
                toId = "IN".equals(direction) ? accountId : null;
            }
        } else {
            if (accountId == null && (confirm || manual) && !skipAccountRequirement) {
                Toast.makeText(this, R.string.account_required, Toast.LENGTH_SHORT).show();
                return;
            }
            direction = "";
            fromId = null;
            toId = null;
        }
        transaction.type = selected;
        transaction.amountCents = cents;
        transaction.merchant = merchantInput.getText().toString().trim();
        String pickedCategory = (String) categorySpinner.getSelectedItem();
        final String selectedCategory = pickedCategory == null ? Categories.NONE : pickedCategory;
        transaction.category = selectedCategory;
        transaction.note = noteInput.getText().toString().trim();
        transaction.excludeFromStats = excludeStatsSwitch.isChecked();
        transaction.accountId = accountId;
        transaction.transferDirection = direction;
        transaction.transferFromAccountId = fromId;
        transaction.transferToAccountId = toId;
        transaction.updatedAt = System.currentTimeMillis();
        if (transaction.type == TransactionType.TRANSFER && transaction.subType == null) {
            transaction.subType = "";
        }
        if (confirm && selected == TransactionType.REFUND
                && transaction.linkedExpenseId == null) {
            transaction.status = TransactionStatus.REFUND_UNLINKED;
            transaction.channelStatus = ChannelStatus.SUCCESS;
            if (!transaction.pendingReasons.contains(PendingReason.REFUND_UNLINKED)) {
                transaction.pendingReasons.add(PendingReason.REFUND_UNLINKED);
            }
            if (manual) {
                transaction.captureChannel = io.github.localledger.model.CaptureChannel.MANUAL;
                transaction.confidence = 1.0d;
                if (transaction.createdAt <= 0) transaction.createdAt = System.currentTimeMillis();
            }
            LedgerApp.get(this).executors().io().execute(() -> {
                if (manual && transaction.id <= 0) {
                    store.insertTransaction(transaction, new ArrayList<>());
                } else {
                    store.updateTransaction(transaction);
                }
                runOnUiThread(() -> {
                    Toast.makeText(this, "退款先保存，请选择要关联的原支出",
                            Toast.LENGTH_LONG).show();
                    startActivity(RefundLinkActivity.intent(this, transaction.id));
                    finish();
                });
            });
            return;
        }
        if (confirm) {
            transaction.status = TransactionStatus.CONFIRMED;
            transaction.pendingReasons.clear();
            transaction.channelStatus = ChannelStatus.SUCCESS;
        }
        if (manual) {
            transaction.status = TransactionStatus.CONFIRMED;
            transaction.channelStatus = ChannelStatus.SUCCESS;
            transaction.captureChannel = io.github.localledger.model.CaptureChannel.MANUAL;
            transaction.confidence = 1.0d;
            transaction.createdAt = System.currentTimeMillis();
            LedgerApp.get(this).executors().io().execute(() -> {
                store.insertTransaction(transaction, new ArrayList<>());
                if (!Categories.NONE.equals(selectedCategory)) {
                    store.learnCategory(transaction, selectedCategory);
                }
                runOnUiThread(() -> {
                    Toast.makeText(this, R.string.edit_saved, Toast.LENGTH_SHORT).show();
                    finish();
                });
            });
            return;
        }
        LedgerApp.get(this).executors().io().execute(() -> {
            store.updateTransaction(transaction);
            if (confirm && !Categories.NONE.equals(selectedCategory)) {
                store.learnCategory(transaction, selectedCategory);
            }
            runOnUiThread(() -> {
                if (skipAccountRequirement) {
                    Toast.makeText(this, R.string.pending_quick_done, Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(this, confirm ? R.string.edit_confirmed : R.string.edit_saved,
                            Toast.LENGTH_SHORT).show();
                }
                finish();
            });
        });
    }

    private void unlinkRefund() {
        Long expenseId = transaction.linkedExpenseId;
        if (expenseId == null) return;
        LedgerApp.get(this).executors().io().execute(() -> {
            Transaction expense = store.findTransaction(expenseId);
            transaction.linkedExpenseId = null;
            transaction.status = TransactionStatus.REFUND_UNLINKED;
            if (!transaction.pendingReasons.contains(PendingReason.REFUND_UNLINKED)) {
                transaction.pendingReasons.add(PendingReason.REFUND_UNLINKED);
            }
            transaction.updatedAt = System.currentTimeMillis();
            store.updateTransaction(transaction);
            if (expense != null) {
                expense.refunded = false;
                store.updateTransaction(expense);
            }
            runOnUiThread(() -> {
                updateRefundUi();
                reasonsText.setText(reasons(transaction));
                Toast.makeText(this, R.string.edit_unlink_refund, Toast.LENGTH_SHORT).show();
            });
        });
    }

    private void confirmDelete() {
        new AlertDialog.Builder(this)
                .setMessage(R.string.edit_delete_confirm)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.edit_delete, (dialog, which) -> {
                    LedgerApp.get(this).executors().io().execute(() -> {
                        store.deleteTransaction(transaction.id);
                        runOnUiThread(() -> {
                            Toast.makeText(this, R.string.edit_deleted, Toast.LENGTH_SHORT).show();
                            finish();
                        });
                    });
                }).show();
    }

    private static String reasons(Transaction transaction) {
        if (transaction.pendingReasons == null || transaction.pendingReasons.isEmpty()) return "";
        StringBuilder builder = new StringBuilder();
        for (PendingReason reason : transaction.pendingReasons) {
            if (builder.length() > 0) builder.append("、");
            builder.append(reason.displayName);
        }
        return builder.toString();
    }

    private abstract static class SimpleItemSelected
            implements android.widget.AdapterView.OnItemSelectedListener {
        @Override
        public void onNothingSelected(android.widget.AdapterView<?> parent) {
        }
    }
}

package io.github.localledger.ui;

import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.List;

import io.github.localledger.LedgerApp;
import io.github.localledger.R;
import io.github.localledger.classify.CategoryAdvisor;
import io.github.localledger.data.LedgerStore;
import io.github.localledger.model.Categories;
import io.github.localledger.model.CategoryRule;
import io.github.localledger.model.Transaction;

/** 用户可提前设置的商户/关键词分类规则，并一键应用到现有未分类账单。 */
public final class CategoryRulesActivity extends AppCompatActivity {
    private CategoryRuleAdapter adapter;
    private TextView empty;
    private LedgerStore store;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_category_rules);
        empty = findViewById(R.id.category_rules_empty);
        CatAssets.setCompoundDrawableTop(empty, CatArt.MORE);
        adapter = new CategoryRuleAdapter(new CategoryRuleAdapter.Listener() {
            @Override
            public void onClick(CategoryRule rule) {
                showEditDialog(rule);
            }

            @Override
            public void onLongClick(CategoryRule rule) {
                confirmDelete(rule);
            }
        });
        RecyclerView list = findViewById(R.id.list_category_rules);
        list.setLayoutManager(new LinearLayoutManager(this));
        list.setAdapter(adapter);
        findViewById(R.id.btn_category_add).setOnClickListener(v -> showEditDialog(null));
        findViewById(R.id.btn_category_apply_existing)
                .setOnClickListener(v -> confirmApplyExisting());
        LedgerApp.get(this).whenReady(new LedgerApp.ReadyCallback() {
            @Override
            public void onReady(LedgerStore ready) {
                store = ready;
                load();
            }

            @Override
            public void onError(String message) {
                runOnUiThread(() -> {
                    empty.setVisibility(View.VISIBLE);
                    empty.setText(message);
                });
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (store != null) load();
    }

    private void load() {
        LedgerApp.get(this).executors().io().execute(() -> {
            final List<CategoryRule> rules = store.listCategoryRules();
            runOnUiThread(() -> {
                adapter.submit(rules);
                empty.setVisibility(rules.isEmpty() ? View.VISIBLE : View.GONE);
            });
        });
    }

    private void showEditDialog(@Nullable CategoryRule existing) {
        if (store == null) return;
        float density = getResources().getDisplayMetrics().density;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding((int) (20 * density), (int) (8 * density),
                (int) (20 * density), 0);

        EditText target = new EditText(this);
        target.setHint(R.string.category_rule_target);
        target.setInputType(InputType.TYPE_CLASS_TEXT);
        if (existing != null) target.setText(existing.targetText());
        box.addView(target);

        CheckBox keyword = new CheckBox(this);
        keyword.setText(R.string.category_rule_keyword);
        if (existing != null) keyword.setChecked(existing.isKeyword());
        box.addView(keyword);

        TextView label = new TextView(this);
        label.setText(R.string.category_rule_category);
        label.setPadding(0, (int) (8 * density), 0, 0);
        box.addView(label);

        Spinner spinner = new Spinner(this);
        ArrayAdapter<String> spinnerAdapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item, Categories.ALL);
        spinnerAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(spinnerAdapter);
        if (existing != null) {
            int index = Categories.ALL.indexOf(existing.category);
            if (index >= 0) spinner.setSelection(index);
        }
        box.addView(spinner);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(existing == null ? R.string.category_add_rule
                        : R.string.category_rule_dialog_title)
                .setView(box)
                .setPositiveButton(R.string.category_rule_save, null)
                .setNegativeButton(R.string.import_cancel, null)
                .create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String value = target.getText().toString().trim();
                    if (value.isEmpty()) {
                        Toast.makeText(this, R.string.category_rule_invalid, Toast.LENGTH_SHORT).show();
                        return;
                    }
                    String category = (String) spinner.getSelectedItem();
                    final boolean keywordRule = keyword.isChecked();
                    dialog.dismiss();
                    saveRule(value, keywordRule, category);
                }));
        dialog.show();
    }

    private void saveRule(String target, boolean keyword, String category) {
        LedgerApp.get(this).executors().io().execute(() -> {
            try {
                store.upsertUserRule(target, keyword, category);
                int changed = applyPresetsToUnclassified(store);
                runOnUiThread(() -> {
                    Toast.makeText(this, getString(R.string.category_rule_saved, changed),
                            Toast.LENGTH_LONG).show();
                    load();
                });
            } catch (Exception ex) {
                runOnUiThread(() -> Toast.makeText(this, ex.getMessage(), Toast.LENGTH_LONG).show());
            }
        });
    }

    private void confirmDelete(CategoryRule rule) {
        new AlertDialog.Builder(this)
                .setTitle(R.string.category_rule_delete)
                .setMessage(R.string.category_rule_delete_confirm)
                .setPositiveButton(R.string.category_rule_delete, (dialog, which) -> {
                    LedgerApp.get(this).executors().io().execute(() -> {
                        store.deleteCategoryRule(rule.id);
                        runOnUiThread(() -> {
                            Toast.makeText(this, R.string.category_rule_deleted,
                                    Toast.LENGTH_SHORT).show();
                            load();
                        });
                    });
                })
                .setNegativeButton(R.string.import_cancel, null)
                .show();
    }

    private void confirmApplyExisting() {
        if (store == null) return;
        new AlertDialog.Builder(this)
                .setTitle(R.string.category_apply_existing)
                .setMessage(R.string.category_rule_apply_confirm)
                .setPositiveButton(R.string.category_rule_apply_positive, (dialog, which) ->
                        LedgerApp.get(this).executors().io().execute(() -> {
                            int changed = applyPresetsToUnclassified(store);
                            runOnUiThread(() -> Toast.makeText(this,
                                    changed == 0 ? getString(R.string.category_rule_apply_none)
                                            : getString(R.string.category_rule_applied, changed),
                                    Toast.LENGTH_LONG).show());
                        }))
                .setNegativeButton(R.string.import_cancel, null)
                .show();
    }

    /** 只覆盖分类仍为“未分类”的账单；已有分类（包括用户手动改过的）保持不变。 */
    private static int applyPresetsToUnclassified(LedgerStore store) {
        List<CategoryRule> rules = store.listCategoryRules();
        List<Transaction> all = store.listAllTransactions();
        CategoryAdvisor advisor = new CategoryAdvisor(rules, all);
        int changed = 0;
        long now = System.currentTimeMillis();
        for (Transaction transaction : all) {
            if (!Categories.NONE.equals(transaction.category)) continue;
            String category = advisor.presetCategory(transaction);
            if (category == null || Categories.NONE.equals(category)) continue;
            transaction.category = category;
            transaction.updatedAt = now;
            store.updateTransaction(transaction);
            changed++;
        }
        return changed;
    }
}

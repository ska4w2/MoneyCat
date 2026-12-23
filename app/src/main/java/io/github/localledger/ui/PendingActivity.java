package io.github.localledger.ui;

import android.os.Bundle;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.List;

import io.github.localledger.LedgerApp;
import io.github.localledger.R;
import io.github.localledger.classify.CategoryAdvisor;
import io.github.localledger.data.LedgerStore;
import io.github.localledger.model.ChannelStatus;
import io.github.localledger.model.Transaction;
import io.github.localledger.model.TransactionStatus;
import io.github.localledger.model.TransactionType;

public final class PendingActivity extends AppCompatActivity {
    private TransactionAdapter adapter;
    private TextView empty;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_pending);
        empty = findViewById(R.id.pending_empty);
        CatAssets.setCompoundDrawableTop(empty, CatArt.QUESTION);
        adapter = new TransactionAdapter(this::openEdit, this::quickConfirm);
        RecyclerView list = findViewById(R.id.list_pending);
        list.setLayoutManager(new LinearLayoutManager(this));
        list.setAdapter(adapter);
        findViewById(R.id.btn_pending_sources).setOnClickListener(v ->
                startActivity(new android.content.Intent(this, SourceAccountsActivity.class)));
        LedgerApp.get(this).whenReady(new LedgerApp.ReadyCallback() {
            @Override
            public void onReady(LedgerStore store) {
                load(store);
            }

            @Override
            public void onError(String message) {
                runOnUiThread(() -> empty.setVisibility(View.VISIBLE));
            }
        });
    }

    private void load(LedgerStore store) {
        LedgerApp.get(this).executors().io().execute(() -> {
            List<Transaction> pending = store.listPending();
            List<Transaction> history = store.listTransactionsSince(0);
            CategoryAdvisor advisor = CategoryAdvisor.from(
                    store.listCategoryRules(), history);
            for (Transaction transaction : pending) {
                CategoryAdvisor.Advice advice = advisor.advise(transaction);
                if (advice == null) continue;
                transaction.predictedCategory = advice.category;
                transaction.predictionReason = advice.reason;
            }
            runOnUiThread(() -> {
                adapter.submit(pending);
                empty.setVisibility(pending.isEmpty() ? View.VISIBLE : View.GONE);
            });
        });
    }

    private void openEdit(Transaction transaction) {
        startActivity(TransactionEditActivity.intent(this, transaction.id,
                transaction.predictedCategory, transaction.predictionReason));
    }

    private void quickConfirm(Transaction transaction) {
        if (transaction.predictedCategory == null || transaction.predictedCategory.isEmpty()) {
            Toast.makeText(this, R.string.pending_quick_needs_category, Toast.LENGTH_SHORT).show();
            return;
        }
        if (transaction.type == TransactionType.REFUND && transaction.linkedExpenseId == null) {
            // 退款必须先关联原支出，不能靠推测直接入账。
            openEdit(transaction);
            return;
        }
        LedgerStore store = LedgerApp.get(this).storeOrNull();
        if (store == null) return;
        Transaction copy = transaction.copy();
        copy.category = transaction.predictedCategory;
        copy.status = TransactionStatus.CONFIRMED;
        copy.channelStatus = ChannelStatus.SUCCESS;
        copy.pendingReasons.clear();
        copy.updatedAt = System.currentTimeMillis();
        LedgerApp.get(this).executors().io().execute(() -> {
            store.learnCategory(copy, copy.category);
            store.updateTransaction(copy);
            runOnUiThread(() -> {
                Toast.makeText(this, R.string.pending_quick_done, Toast.LENGTH_SHORT).show();
                load(store);
            });
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        LedgerStore store = LedgerApp.get(this).storeOrNull();
        if (store != null) load(store);
    }
}

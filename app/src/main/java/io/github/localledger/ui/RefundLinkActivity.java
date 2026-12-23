package io.github.localledger.ui;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;

import io.github.localledger.LedgerApp;
import io.github.localledger.R;
import io.github.localledger.capture.CapturePipeline;
import io.github.localledger.data.LedgerStore;
import io.github.localledger.model.Transaction;
import io.github.localledger.model.TransactionType;

public final class RefundLinkActivity extends AppCompatActivity {
    private static final String EXTRA_REFUND_ID = "refund_id";
    private TransactionAdapter adapter;
    private TextView empty;
    private LedgerStore store;
    private long refundId;

    public static Intent intent(Context context, long refundId) {
        return new Intent(context, RefundLinkActivity.class)
                .putExtra(EXTRA_REFUND_ID, refundId);
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_refund_link);
        refundId = getIntent().getLongExtra(EXTRA_REFUND_ID, -1L);
        empty = findViewById(R.id.refund_empty);
        CatAssets.setCompoundDrawableTop(empty, CatArt.QUESTION);
        adapter = new TransactionAdapter(this::link);
        RecyclerView list = findViewById(R.id.list_expenses);
        list.setLayoutManager(new LinearLayoutManager(this));
        list.setAdapter(adapter);
        LedgerApp.get(this).whenReady(new LedgerApp.ReadyCallback() {
            @Override
            public void onReady(LedgerStore ready) {
                store = ready;
                load();
            }

            @Override
            public void onError(String message) {
                runOnUiThread(() -> empty.setVisibility(View.VISIBLE));
            }
        });
    }

    private void load() {
        LedgerApp.get(this).executors().io().execute(() -> {
            List<Transaction> expenses = new ArrayList<>();
            for (Transaction transaction : store.listTransactions(300)) {
                if (transaction.type == TransactionType.EXPENSE) expenses.add(transaction);
            }
            runOnUiThread(() -> {
                adapter.submit(expenses);
                empty.setVisibility(expenses.isEmpty() ? View.VISIBLE : View.GONE);
            });
        });
    }

    private void link(Transaction expense) {
        Transaction refund = store.findTransaction(refundId);
        if (refund == null) {
            Toast.makeText(this, "退款记录不存在", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        try {
            new CapturePipeline(store).linkRefund(refund, expense.id);
            Toast.makeText(this, R.string.refund_link_linked, Toast.LENGTH_SHORT).show();
            finish();
        } catch (IllegalArgumentException ex) {
            Toast.makeText(this, ex.getMessage(), Toast.LENGTH_LONG).show();
        }
    }
}

package io.github.localledger.ui;

import android.content.Context;
import android.graphics.Color;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;

import io.github.localledger.R;
import io.github.localledger.model.PendingReason;
import io.github.localledger.model.Transaction;
import io.github.localledger.model.TransactionStatus;
import io.github.localledger.util.AmountParser;
import io.github.localledger.util.TimeUtils;

public final class TransactionAdapter extends RecyclerView.Adapter<TransactionAdapter.Holder> {
    public interface Listener {
        void onTransactionClick(Transaction transaction);
    }

    public interface QuickConfirmListener {
        void onQuickConfirm(Transaction transaction);
    }

    private final Listener listener;
    private final QuickConfirmListener quickConfirmListener;
    private final List<Transaction> items = new ArrayList<>();

    public TransactionAdapter(Listener listener) {
        this(listener, null);
    }

    public TransactionAdapter(Listener listener, QuickConfirmListener quickConfirmListener) {
        this.listener = listener;
        this.quickConfirmListener = quickConfirmListener;
    }

    public void submit(List<Transaction> transactions) {
        items.clear();
        if (transactions != null) items.addAll(transactions);
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_transaction, parent, false);
        return new Holder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        Transaction transaction = items.get(position);
        Context context = holder.itemView.getContext();
        CatAssets.load(holder.cat, CatArt.forTransaction(transaction,
                ThemeManager.isNight(context), System.currentTimeMillis()));
        holder.type.setText(transaction.typeDisplayName());
        holder.type.setTextColor(context.getColor(
                transaction.type == io.github.localledger.model.TransactionType.INCOME
                        ? R.color.green : R.color.teal));
        holder.amount.setText(amountText(transaction));
        holder.amount.setTextColor(context.getColor(amountColor(transaction)));
        holder.merchant.setText(transaction.merchant == null || transaction.merchant.isEmpty()
                ? "未填写商户" : transaction.merchant);
        holder.status.setText(transaction.status.displayName
                + (transaction.excludeFromStats
                ? " · " + context.getString(R.string.record_excluded) : ""));
        holder.status.setTextColor(context.getColor(
                transaction.status == TransactionStatus.CONFIRMED ? R.color.green : R.color.amber));
        holder.meta.setText(context.getString(R.string.record_meta,
                TimeUtils.display(transaction.eventTime),
                transaction.captureChannel == null ? "未知通道" : transaction.captureChannel.displayName,
                transaction.category == null ? "未分类" : transaction.category));
        String reasons = reasonsText(transaction);
        holder.reasons.setText(reasons);
        holder.reasons.setVisibility(reasons.isEmpty() ? View.GONE : View.VISIBLE);

        boolean pending = transaction.status != TransactionStatus.CONFIRMED;
        String prediction;
        if (!pending) {
            prediction = null;
        } else if (transaction.predictedCategory == null
                || transaction.predictedCategory.isEmpty()) {
            prediction = context.getString(R.string.pending_no_prediction);
        } else {
            prediction = context.getString(R.string.pending_prediction,
                    transaction.predictedCategory,
                    transaction.predictionReason == null ? "自动推测" : transaction.predictionReason);
        }
        holder.prediction.setText(prediction);
        holder.prediction.setVisibility(prediction == null ? View.GONE : View.VISIBLE);
        boolean quick = pending && quickConfirmListener != null
                && transaction.predictedCategory != null
                && !transaction.predictedCategory.isEmpty();
        holder.quickConfirm.setVisibility(quick ? View.VISIBLE : View.GONE);
        holder.quickConfirm.setOnClickListener(v -> {
            if (quickConfirmListener != null) quickConfirmListener.onQuickConfirm(transaction);
        });
        holder.itemView.setOnClickListener(v -> {
            if (listener != null) listener.onTransactionClick(transaction);
        });
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    private static String amountText(Transaction transaction) {
        if (transaction.amountCents == null) return "金额未提取";
        String value = AmountParser.formatCents(transaction.amountCents);
        switch (transaction.type) {
            case INCOME:
                return "+¥" + value;
            case REFUND:
                return "+¥" + value;
            case ADJUSTMENT:
                return (transaction.transferDirection != null
                        && "IN".equals(transaction.transferDirection) ? "+¥" : "-¥") + value;
            case UNKNOWN:
                return "待判定 ¥" + value;
            case TRANSFER:
                return "¥" + value + "（转账）";
            case EXPENSE:
            default:
                return "-¥" + value;
        }
    }

    private static int amountColor(Transaction transaction) {
        if (transaction.amountCents == null) return R.color.amber;
        switch (transaction.type) {
            case INCOME:
            case REFUND:
                return R.color.green;
            case TRANSFER:
            case ADJUSTMENT:
                return R.color.muted;
            case UNKNOWN:
                return R.color.amber;
            default:
                return R.color.ink;
        }
    }

    public static String reasonsText(Transaction transaction) {
        if (transaction.pendingReasons == null || transaction.pendingReasons.isEmpty()) return "";
        StringBuilder builder = new StringBuilder("待确认：");
        for (int i = 0; i < transaction.pendingReasons.size(); i++) {
            if (i > 0) builder.append("、");
            PendingReason reason = transaction.pendingReasons.get(i);
            builder.append(reason.displayName);
        }
        return builder.toString();
    }

    static final class Holder extends RecyclerView.ViewHolder {
        final ImageView cat;
        final TextView type;
        final TextView amount;
        final TextView merchant;
        final TextView meta;
        final TextView status;
        final TextView reasons;
        final TextView prediction;
        final Button quickConfirm;

        Holder(View itemView) {
            super(itemView);
            cat = itemView.findViewById(R.id.item_cat);
            type = itemView.findViewById(R.id.item_type);
            amount = itemView.findViewById(R.id.item_amount);
            merchant = itemView.findViewById(R.id.item_merchant);
            meta = itemView.findViewById(R.id.item_meta);
            status = itemView.findViewById(R.id.item_status);
            reasons = itemView.findViewById(R.id.item_reasons);
            prediction = itemView.findViewById(R.id.item_prediction);
            quickConfirm = itemView.findViewById(R.id.item_quick_confirm);
        }
    }
}
package io.github.localledger.ui;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;

import io.github.localledger.R;
import io.github.localledger.balance.AccountBalance;
import io.github.localledger.util.AmountParser;

/** 账户列表：只展示余额结果，计算逻辑在 BalanceCalculator。 */
public class AccountAdapter extends RecyclerView.Adapter<AccountAdapter.Holder> {

    public interface Listener {
        void onAccountClick(AccountBalance balance);
    }

    private final Context context;
    private final Listener listener;
    private final List<AccountBalance> items = new ArrayList<>();

    public AccountAdapter(Context context, Listener listener) {
        this.context = context;
        this.listener = listener;
    }

    public void submit(List<AccountBalance> balances) {
        items.clear();
        if (balances != null) items.addAll(balances);
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_account, parent, false);
        return new Holder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        AccountBalance row = items.get(position);
        holder.name.setText(row.account.name);
        String meta = row.account.type.displayName();
        if (row.account.archived) meta += " · " + context.getString(R.string.account_archived_badge);
        holder.meta.setText(meta);
        holder.balance.setText("¥" + AmountParser.formatCents(row.balanceCents));
        if (row.pendingCount > 0) {
            holder.pending.setVisibility(View.VISIBLE);
            holder.pending.setText(context.getString(R.string.account_pending_line,
                    "¥" + AmountParser.formatCents(row.pendingCents)));
        } else {
            holder.pending.setVisibility(View.GONE);
        }
        holder.archived.setVisibility(row.account.archived ? View.VISIBLE : View.GONE);
        holder.itemView.setOnClickListener(v -> listener.onAccountClick(row));
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class Holder extends RecyclerView.ViewHolder {
        final TextView name;
        final TextView meta;
        final TextView balance;
        final TextView pending;
        final TextView archived;

        Holder(@NonNull View itemView) {
            super(itemView);
            name = itemView.findViewById(R.id.account_name);
            meta = itemView.findViewById(R.id.account_meta);
            balance = itemView.findViewById(R.id.account_balance);
            pending = itemView.findViewById(R.id.account_pending);
            archived = itemView.findViewById(R.id.account_archived);
        }
    }
}

package io.github.localledger.ui;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;

import io.github.localledger.R;
import io.github.localledger.model.CategoryRule;

public final class CategoryRuleAdapter extends RecyclerView.Adapter<CategoryRuleAdapter.Holder> {
    public interface Listener {
        void onClick(CategoryRule rule);

        void onLongClick(CategoryRule rule);
    }

    private final Listener listener;
    private final List<CategoryRule> items = new ArrayList<>();

    public CategoryRuleAdapter(Listener listener) {
        this.listener = listener;
    }

    public void submit(List<CategoryRule> rules) {
        items.clear();
        if (rules != null) items.addAll(rules);
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_category_rule, parent, false);
        return new Holder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        CategoryRule rule = items.get(position);
        String target = rule.keyword != null && !rule.keyword.isEmpty()
                ? rule.keyword : rule.merchantNorm;
        holder.title.setText(rule.keyword != null && !rule.keyword.isEmpty()
                ? holder.itemView.getContext().getString(R.string.category_rule_keyword_title, target)
                : holder.itemView.getContext().getString(R.string.category_rule_merchant_title, target));
        String kind = holder.itemView.getContext().getString(
                rule.isUser() ? R.string.category_rule_user : R.string.category_rule_learned);
        holder.meta.setText(holder.itemView.getContext().getString(
                R.string.category_rule_meta, rule.category + " · " + kind, rule.hitCount));
        holder.itemView.setOnClickListener(v -> listener.onClick(rule));
        holder.itemView.setOnLongClickListener(v -> {
            listener.onLongClick(rule);
            return true;
        });
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static final class Holder extends RecyclerView.ViewHolder {
        final TextView title;
        final TextView meta;

        Holder(View itemView) {
            super(itemView);
            title = itemView.findViewById(R.id.category_rule_title);
            meta = itemView.findViewById(R.id.category_rule_meta);
        }
    }
}

package io.github.localledger.ui;

import android.graphics.Typeface;
import android.os.Bundle;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import io.github.localledger.LedgerApp;
import io.github.localledger.R;
import io.github.localledger.balance.BudgetSummary;
import io.github.localledger.balance.MonthlyIncomeCalculator;
import io.github.localledger.balance.SpendingStatistics;
import io.github.localledger.data.LedgerStore;
import io.github.localledger.model.MonthlyBudget;
import io.github.localledger.model.Transaction;
import io.github.localledger.util.AmountParser;

/** 像素分类圆环 + 日历热力图；金额和分类占比始终直接取现有账本。 */
public final class StatsActivity extends AppCompatActivity {
    public static final String EXTRA_YEAR = "stats_year";
    public static final String EXTRA_MONTH = "stats_month";

    private YearMonth month = YearMonth.now();
    private TextView monthTitle;
    private TextView monthTotal;
    private TextView themeLabel;
    private TextView budgetChip;
    private TextView monthIncome;
    private TextView budgetUsed;
    private TextView insightTitle;
    private TextView insightText;
    private TextView heatDays;
    private TextView peakDay;
    private ImageView insightCat;
    private ImageView statsCoin;
    private CoinView statsCoinSpin;
    private PieChartView pie;
    private CalendarHeatmapView heatmap;
    private GridLayout legend;
    private List<Transaction> allTransactions;
    private List<MonthlyBudget> budgets = new ArrayList<>();

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_stats);
        int year = getIntent().getIntExtra(EXTRA_YEAR, 0);
        int monthValue = getIntent().getIntExtra(EXTRA_MONTH, 0);
        if (year > 2000 && monthValue >= 1 && monthValue <= 12) {
            month = YearMonth.of(year, monthValue);
        }
        monthTitle = findViewById(R.id.stats_month_title);
        monthTotal = findViewById(R.id.stats_month_total);
        themeLabel = findViewById(R.id.theme_label);
        budgetChip = findViewById(R.id.stats_budget_chip);
        monthIncome = findViewById(R.id.stats_month_income);
        budgetUsed = findViewById(R.id.stats_budget_used);
        insightTitle = findViewById(R.id.stats_insight_title);
        insightText = findViewById(R.id.stats_insight_text);
        insightCat = findViewById(R.id.stats_insight_cat);
        heatDays = findViewById(R.id.stats_heat_days);
        peakDay = findViewById(R.id.stats_peak_day);
        pie = findViewById(R.id.stats_pie);
        heatmap = findViewById(R.id.stats_heatmap);
        legend = findViewById(R.id.stats_legend);
        statsCoin = findViewById(R.id.stats_coin);
        statsCoinSpin = findViewById(R.id.stats_coin_spin);
        CatAssets.load(statsCoin, "coin_shell");
        CatAssets.load(statsCoinSpin, "coin_spin");

        findViewById(R.id.btn_stats_back).setOnClickListener(v -> finish());
        findViewById(R.id.btn_theme_toggle).setOnClickListener(v ->
                ThemeManager.setNight(this, !ThemeManager.isNight(this)));
        findViewById(R.id.btn_stats_prev).setOnClickListener(v -> {
            month = month.minusMonths(1);
            render();
        });
        findViewById(R.id.btn_stats_next).setOnClickListener(v -> {
            month = month.plusMonths(1);
            render();
        });
        LedgerApp.get(this).whenReady(new LedgerApp.ReadyCallback() {
            @Override
            public void onReady(LedgerStore store) {
                LedgerApp.get(StatsActivity.this).executors().io().execute(() -> {
                    final List<Transaction> loaded = store.listAllTransactions();
                    final List<MonthlyBudget> loadedBudgets = store.listBudgets();
                    runOnUiThread(() -> {
                        allTransactions = loaded;
                        budgets = loadedBudgets;
                        render();
                    });
                });
            }

            @Override
            public void onError(String message) {
                runOnUiThread(() -> monthTotal.setText(message));
            }
        });
        updateThemeLabel();
        render();
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateThemeLabel();
        CatMotion.start(statsCoinSpin);
    }

    @Override
    protected void onPause() {
        CatMotion.stop(statsCoinSpin);
        super.onPause();
    }

    private void updateThemeLabel() {
        themeLabel.setText(ThemeManager.isNight(this) ? R.string.theme_night
                : R.string.theme_day);
    }

    private void render() {
        monthTitle.setText(String.format(Locale.CHINA, "%d年%d月",
                month.getYear(), month.getMonthValue()));
        if (allTransactions == null) {
            monthTotal.setText("¥0.00");
            pie.setData(null);
            heatmap.setData(month, null);
            return;
        }
        ZoneId zone = ZoneId.systemDefault();
        SpendingStatistics.MonthSnapshot snapshot = SpendingStatistics.month(
                allTransactions, month, zone);
        String totalDisplay = "¥" + AmountParser.formatCents(snapshot.totalCents);
        monthTotal.setText(totalDisplay);
        pie.setCenterText(getString(R.string.stats_month_total_label), totalDisplay);
        pie.setData(snapshot.categories);
        Map<Integer, Long> daily = new HashMap<>();
        for (Map.Entry<LocalDate, Long> entry : snapshot.dailyCents.entrySet()) {
            daily.put(entry.getKey().getDayOfMonth(), entry.getValue());
        }
        heatmap.setData(month, daily);
        renderLegend(snapshot);
        renderSpendingSummary(snapshot, zone);
        renderHeatSummary(daily);
        renderInsight(snapshot);
    }

    private void renderSpendingSummary(SpendingStatistics.MonthSnapshot snapshot, ZoneId zone) {
        long anchor = month.atDay(1).atTime(12, 0).atZone(zone).toInstant().toEpochMilli();
        MonthlyBudget budget = effectiveBudget(month.toString());
        BudgetSummary summary = BudgetSummary.compute(budget, allTransactions, anchor);
        long income = MonthlyIncomeCalculator.sumInMonth(allTransactions, anchor);
        monthIncome.setText((income > 0 ? "+" : "") + "¥" + AmountParser.formatCents(income));
        if (!summary.configured) {
            budgetChip.setText(R.string.stats_budget_unset);
            budgetUsed.setText("—");
        } else if (summary.isOver()) {
            budgetChip.setText(getString(R.string.stats_budget_over,
                    "¥" + AmountParser.formatCents(summary.budgetCents),
                    "¥" + AmountParser.formatCents(summary.overCents)));
            budgetUsed.setText(getString(R.string.stats_budget_used,
                    Math.round(summary.spentCents * 100.0 / summary.budgetCents)));
        } else {
            budgetChip.setText(getString(R.string.stats_budget_remaining,
                    "¥" + AmountParser.formatCents(summary.budgetCents),
                    "¥" + AmountParser.formatCents(summary.remainingCents)));
            budgetUsed.setText(getString(R.string.stats_budget_used,
                    Math.round(summary.spentCents * 100.0 / summary.budgetCents)));
        }
    }

    /** Same carry-forward rule as the home screen, without another DB read. */
    private MonthlyBudget effectiveBudget(String selectedMonth) {
        MonthlyBudget result = null;
        for (MonthlyBudget budget : budgets) {
            if (budget != null && budget.month != null
                    && budget.month.compareTo(selectedMonth) <= 0
                    && (result == null || budget.month.compareTo(result.month) > 0)) {
                result = budget;
            }
        }
        return result;
    }

    private void renderHeatSummary(Map<Integer, Long> daily) {
        int activeDays = 0;
        int peakDayNumber = 0;
        long peakAmount = 0L;
        for (Map.Entry<Integer, Long> entry : daily.entrySet()) {
            Long amount = entry.getValue();
            if (amount == null || amount <= 0L) continue;
            activeDays++;
            if (amount > peakAmount) {
                peakAmount = amount;
                peakDayNumber = entry.getKey();
            }
        }
        heatDays.setText(activeDays == 0 ? getString(R.string.stats_month_no_days)
                : getString(R.string.stats_month_days, activeDays));
        peakDay.setText(peakDayNumber == 0 ? getString(R.string.stats_peak_none)
                : getString(R.string.stats_peak_day, month.getMonthValue(), peakDayNumber,
                AmountParser.formatCents(peakAmount)));
    }

    private void renderInsight(SpendingStatistics.MonthSnapshot snapshot) {
        boolean night = ThemeManager.isNight(this);
        if (snapshot.categories.isEmpty() || snapshot.totalCents <= 0L) {
            CatAssets.load(insightCat, CatArt.HAPPY);
            insightTitle.setText(R.string.stats_insight_empty_title);
            insightText.setText(R.string.stats_insight_empty_text);
            return;
        }
        SpendingStatistics.CategoryTotal top = snapshot.categories.get(0);
        long percent = Math.round(top.amountCents * 100.0 / snapshot.totalCents);
        String amount = "¥" + AmountParser.formatCents(top.amountCents);
        if ("娱乐".equals(top.category)) {
            CatAssets.load(insightCat, night ? CatArt.HEART : CatArt.MUSIC);
            insightTitle.setText(R.string.stats_insight_ent_title);
            insightText.setText(getString(R.string.stats_insight_ent_text, amount, percent));
        } else if ("餐饮".equals(top.category)) {
            CatAssets.load(insightCat, CatArt.FISH);
            insightTitle.setText(R.string.stats_insight_food_title);
            insightText.setText(getString(R.string.stats_insight_food_text, amount, percent));
        } else {
            CatAssets.load(insightCat, night ? CatArt.HEART : CatArt.MUSIC);
            insightTitle.setText(R.string.stats_insight_other_title);
            insightText.setText(getString(R.string.stats_insight_other_text,
                    top.category, amount, percent));
        }
    }

    private void renderLegend(SpendingStatistics.MonthSnapshot snapshot) {
        legend.removeAllViews();
        if (snapshot.categories.isEmpty() || snapshot.totalCents <= 0L) {
            TextView empty = new TextView(this);
            empty.setText(R.string.stats_legend_empty);
            empty.setTextColor(getColor(R.color.muted));
            empty.setTextSize(13f);
            empty.setPadding(dp(4), dp(6), dp(4), dp(6));
            GridLayout.LayoutParams params = new GridLayout.LayoutParams();
            params.columnSpec = GridLayout.spec(0, 2, 1f);
            params.setMargins(dp(3), dp(3), dp(3), dp(3));
            legend.addView(empty, params);
            return;
        }
        for (int i = 0; i < snapshot.categories.size(); i++) {
            SpendingStatistics.CategoryTotal item = snapshot.categories.get(i);
            long percent = Math.round(item.amountCents * 100.0 / snapshot.totalCents);
            String amount = "¥" + AmountParser.formatCents(item.amountCents);
            SpannableStringBuilder text = new SpannableStringBuilder();
            int bulletStart = text.length();
            text.append("■ ");
            text.setSpan(new ForegroundColorSpan(pie.colorFor(i)),
                    bulletStart, bulletStart + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            int categoryStart = text.length();
            text.append(item.category).append("  ").append(String.valueOf(percent)).append("%\n");
            text.setSpan(new StyleSpan(Typeface.BOLD), categoryStart, text.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            text.append(amount);
            TextView row = new TextView(this);
            row.setTextSize(12f);
            row.setLineSpacing(0f, 1.12f);
            row.setText(text);
            row.setTextColor(getColor(R.color.ink));
            row.setBackgroundResource(R.drawable.bg_pill);
            row.setPadding(dp(7), dp(5), dp(7), dp(5));
            row.setGravity(Gravity.CENTER_VERTICAL);
            GridLayout.LayoutParams params = new GridLayout.LayoutParams();
            params.width = 0;
            params.height = GridLayout.LayoutParams.WRAP_CONTENT;
            params.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1, 1f);
            params.setMargins(dp(3), dp(3), dp(3), dp(3));
            legend.addView(row, params);
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}

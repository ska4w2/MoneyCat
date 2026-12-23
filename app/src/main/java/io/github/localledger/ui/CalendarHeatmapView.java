package io.github.localledger.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.Nullable;

import java.time.YearMonth;
import java.util.HashMap;
import java.util.Map;

import io.github.localledger.R;

/** 月历热力图：单元格颜色深浅代表当日支出。 */
public final class CalendarHeatmapView extends View {
    private final Paint paint = new Paint();
    private final RectF rect = new RectF();
    private final Map<Integer, Long> daily = new HashMap<>();
    private YearMonth month = YearMonth.now();
    private long maxAmount;
    private float density;
    private final int weekdayColor;
    private final int emptyCellColor;
    private final int heatLow;
    private final int heatHigh;
    private final int lightCellText;
    private final int darkCellText;

    public CalendarHeatmapView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        density = getResources().getDisplayMetrics().density;
        paint.setAntiAlias(false);
        weekdayColor = context.getColor(R.color.muted);
        emptyCellColor = context.getColor(R.color.heat_cell_empty);
        heatLow = context.getColor(R.color.heat_low);
        heatHigh = context.getColor(R.color.heat_high);
        lightCellText = context.getColor(R.color.heat_text_light);
        darkCellText = context.getColor(R.color.hero_ink);
    }

    public void setData(YearMonth value, Map<Integer, Long> dailyAmounts) {
        month = value;
        daily.clear();
        maxAmount = 0L;
        if (dailyAmounts != null) {
            daily.putAll(dailyAmounts);
            for (Long amount : dailyAmounts.values()) {
                if (amount != null && amount > maxAmount) maxAmount = amount;
            }
        }
        requestLayout();
        invalidate();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = resolveSize((int) (330 * density), widthMeasureSpec);
        float cell = (width - 2 * 4 * density) / 7f;
        int offset = month.atDay(1).getDayOfWeek().getValue() - 1;
        int rows = (int) Math.ceil((offset + month.lengthOfMonth()) / 7.0);
        int height = (int) ((24 * density) + rows * cell + 4 * density);
        setMeasuredDimension(width, resolveSize(height, heightMeasureSpec));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float pad = 4 * density;
        float cell = (getWidth() - 2 * pad) / 7f;
        paint.setStyle(Paint.Style.FILL);
        paint.setTextAlign(Paint.Align.CENTER);
        String[] weekdays = {"一", "二", "三", "四", "五", "六", "日"};
        paint.setTextSize(10 * density);
        paint.setColor(weekdayColor);
        for (int i = 0; i < 7; i++) {
            canvas.drawText(weekdays[i], pad + i * cell + cell / 2f, 14 * density, paint);
        }
        int offset = month.atDay(1).getDayOfWeek().getValue() - 1;
        for (int day = 1; day <= month.lengthOfMonth(); day++) {
            int index = offset + day - 1;
            int column = index % 7;
            int row = index / 7;
            float left = pad + column * cell;
            float top = 24 * density + row * cell;
            rect.set(left + density * 2f, top + density * 2f,
                    left + cell - density * 2f, top + cell - density * 2f);
            long amount = daily.containsKey(day) ? daily.get(day) : 0L;
            int color = emptyCellColor;
            if (amount > 0L && maxAmount > 0L) {
                double ratio = Math.max(0.18, Math.min(1.0, (double) amount / maxAmount));
                color = blend(heatLow, heatHigh, ratio);
            }
            paint.setColor(color);
            canvas.drawRoundRect(rect, 4 * density, 4 * density, paint);
            paint.setTextSize(10 * density);
            paint.setColor(amount > 0L && maxAmount > 0L
                    && (double) amount / maxAmount > 0.55 ? darkCellText : lightCellText);
            canvas.drawText(String.valueOf(day), rect.centerX(),
                    rect.centerY() + 3.5f * density, paint);
        }
    }

    private static int blend(int from, int to, double ratio) {
        int r = (int) Math.round(Color.red(from) * (1 - ratio) + Color.red(to) * ratio);
        int g = (int) Math.round(Color.green(from) * (1 - ratio) + Color.green(to) * ratio);
        int b = (int) Math.round(Color.blue(from) * (1 - ratio) + Color.blue(to) * ratio);
        return Color.rgb(r, g, b);
    }
}

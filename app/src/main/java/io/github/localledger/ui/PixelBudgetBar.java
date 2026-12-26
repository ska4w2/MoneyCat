package io.github.localledger.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.widget.ProgressBar;

import io.github.localledger.R;

/** Presentation-only, segmented budget bar. Progress still comes from BudgetSummary. */
public final class PixelBudgetBar extends ProgressBar {
    private static final int SEGMENTS = 18;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();

    public PixelBudgetBar(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    @Override
    protected synchronized void onDraw(Canvas canvas) {
        int width = getWidth();
        int height = getHeight();
        if (width <= 0 || height <= 0 || getMax() <= 0) return;
        float radius = Math.min(height / 2f, dp(5));
        paint.setColor(getContext().getColor(R.color.budget_track));
        rect.set(0, 0, width, height);
        canvas.drawRoundRect(rect, radius, radius, paint);

        float gap = dp(1.5f);
        float segment = width / (float) SEGMENTS;
        float ratio = Math.max(0f, Math.min(1f, getProgress() / (float) getMax()));
        float filled = width * ratio;
        if (filled <= 0f) return;
        paint.setColor(getContext().getColor(R.color.accent));
        int save = canvas.save();
        canvas.clipRect(0, 0, filled, height);
        for (int i = 0; i < SEGMENTS; i++) {
            float left = i * segment;
            float right = Math.min(width, left + segment - gap);
            if (right <= left) continue;
            rect.set(left, 0, right, height);
            canvas.drawRoundRect(rect, radius, radius, paint);
        }
        canvas.restoreToCount(save);
    }

    private float dp(float value) {
        return value * getResources().getDisplayMetrics().density;
    }
}

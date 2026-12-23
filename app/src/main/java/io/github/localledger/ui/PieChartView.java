package io.github.localledger.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.Nullable;
import androidx.core.content.res.ResourcesCompat;

import java.util.ArrayList;
import java.util.List;

import io.github.localledger.R;
import io.github.localledger.balance.SpendingStatistics;

/**
 * 手绘分类圆环图。占比仍由 setData 中的分类金额直接计算；这里只改变呈现：
 * 先在低分辨率画布画出圆环，再不开启过滤放大，得到像素阶梯边缘。
 */
public final class PieChartView extends View {
    private final Paint paint = new Paint();
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint valuePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pixelPaint = new Paint();
    private final RectF oval = new RectF();
    private final List<SpendingStatistics.CategoryTotal> data = new ArrayList<>();
    private long total;
    private final int emptyColor;
    private final int inkColor;
    private final int mutedColor;
    private final int holeColor;
    private Bitmap pixelBitmap;
    private Canvas pixelCanvas;
    private int pixelBlock = 8;
    private String centerLabel = "本月总支出";
    private String centerValue = "";
    private static final int[] COLOR_RES = {
            R.color.chart_1, R.color.chart_2, R.color.chart_3,
            R.color.chart_4, R.color.chart_5, R.color.chart_6,
            R.color.chart_7, R.color.chart_8, R.color.chart_9
    };

    public PieChartView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        emptyColor = context.getColor(R.color.chart_empty);
        inkColor = context.getColor(R.color.ink);
        mutedColor = context.getColor(R.color.muted);
        holeColor = context.getColor(R.color.surface);
        pixelPaint.setFilterBitmap(false);
        pixelPaint.setAntiAlias(false);
        Typeface pixel = ResourcesCompat.getFont(context, R.font.unifont);
        if (pixel != null) valuePaint.setTypeface(pixel);
        valuePaint.setColor(inkColor);
        valuePaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setColor(mutedColor);
        textPaint.setTextAlign(Paint.Align.CENTER);
    }

    public void setData(List<SpendingStatistics.CategoryTotal> totals) {
        data.clear();
        total = 0L;
        if (totals != null) {
            data.addAll(totals);
            for (SpendingStatistics.CategoryTotal item : totals) total += item.amountCents;
        }
        invalidate();
    }

    public void setCenterText(String label, String value) {
        centerLabel = label == null ? "" : label;
        centerValue = value == null ? "" : value;
        invalidate();
    }

    /**
     * 从视图所在的应用 Context 取色，不能使用 Resources.getSystem()：
     * 本应用的 R.color.chart_* 不属于系统资源包，数据非空时会抛出 NotFoundException。
     */
    public int colorFor(int index) {
        int resource = COLOR_RES[Math.floorMod(index, COLOR_RES.length)];
        return getContext().getColor(resource);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = resolveSize((int) (260 * getResources().getDisplayMetrics().density), widthMeasureSpec);
        int height = resolveSize((int) (230 * getResources().getDisplayMetrics().density), heightMeasureSpec);
        setMeasuredDimension(width, height);
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (pixelBitmap != null) {
            pixelBitmap.recycle();
            pixelBitmap = null;
            pixelCanvas = null;
        }
    }

    private void ensurePixelCanvas(int width, int height) {
        float density = getResources().getDisplayMetrics().density;
        int block = Math.max(4, Math.round(2.5f * density));
        int lowWidth = Math.max(1, (int) Math.ceil(width / (float) block));
        int lowHeight = Math.max(1, (int) Math.ceil(height / (float) block));
        if (pixelBitmap == null || pixelBitmap.getWidth() != lowWidth
                || pixelBitmap.getHeight() != lowHeight) {
            if (pixelBitmap != null) pixelBitmap.recycle();
            pixelBitmap = Bitmap.createBitmap(lowWidth, lowHeight, Bitmap.Config.ARGB_8888);
            pixelCanvas = new Canvas(pixelBitmap);
        }
        pixelBlock = block;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int width = getWidth();
        int height = getHeight();
        if (width <= 0 || height <= 0) return;
        ensurePixelCanvas(width, height);
        pixelBitmap.eraseColor(0);
        int lowWidth = pixelBitmap.getWidth();
        int lowHeight = pixelBitmap.getHeight();
        float scaleX = lowWidth / (float) width;
        float scaleY = lowHeight / (float) height;
        pixelCanvas.save();
        pixelCanvas.scale(scaleX, scaleY);

        float cx = width / 2f;
        float cy = height / 2f;
        float radius = Math.min(width, height) * 0.405f;
        oval.set(cx - radius, cy - radius, cx + radius, cy + radius);
        paint.setAntiAlias(false);
        paint.setStyle(Paint.Style.FILL);
        if (total <= 0L || data.isEmpty()) {
            paint.setColor(emptyColor);
            pixelCanvas.drawCircle(cx, cy, radius, paint);
            paint.setColor(holeColor);
            pixelCanvas.drawCircle(cx, cy, radius * 0.56f, paint);
        } else {
            float start = -90f;
            for (int i = 0; i < data.size(); i++) {
                long amount = data.get(i).amountCents;
                if (amount <= 0L) continue;
                float sweep = amount * 360f / total;
                paint.setColor(colorFor(i));
                pixelCanvas.drawArc(oval, start, sweep, true, paint);
                start += sweep;
            }
            paint.setColor(holeColor);
            pixelCanvas.drawCircle(cx, cy, radius * 0.56f, paint);
        }
        pixelCanvas.restore();
        canvas.drawBitmap(pixelBitmap, null,
                new Rect(0, 0, lowWidth * pixelBlock, lowHeight * pixelBlock), pixelPaint);

        float textBlock = radius / (getResources().getDisplayMetrics().density * 2.3f);
        if (total <= 0L || data.isEmpty()) {
            textPaint.setTypeface(Typeface.DEFAULT);
            textPaint.setTextSize(radius * 0.13f);
            textPaint.setColor(mutedColor);
            canvas.drawText("本月还没有支出", cx, cy + radius * 0.04f, textPaint);
            return;
        }
        textPaint.setTypeface(Typeface.DEFAULT);
        textPaint.setTextSize(Math.max(radius * 0.14f, textBlock));
        textPaint.setColor(mutedColor);
        canvas.drawText(centerLabel, cx, cy - radius * 0.12f, textPaint);
        valuePaint.setTextSize(Math.max(radius * 0.18f, textBlock));
        valuePaint.setColor(inkColor);
        canvas.drawText(centerValue, cx, cy + radius * 0.15f, valuePaint);
    }
}

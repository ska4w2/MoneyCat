package io.github.localledger.ui;

import android.content.Context;
import android.graphics.Camera;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.util.AttributeSet;

/** Draws only the coin layer and turns it around its own vertical centre. */
public final class CoinView extends androidx.appcompat.widget.AppCompatImageView {
    private final Camera camera = new Camera();
    private final Matrix matrix = new Matrix();
    private float spinAngle;

    public CoinView(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public float getSpinAngle() {
        return spinAngle;
    }

    public void setSpinAngle(float angle) {
        spinAngle = angle;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (spinAngle == 0f || getWidth() == 0 || getHeight() == 0) {
            super.onDraw(canvas);
            return;
        }
        float cx = getWidth() * 0.5f;
        // Both supplied sprites place the coin centre at 109/417 of the canvas height.
        float cy = getHeight() * (109f / 417f);
        camera.save();
        camera.rotateY(spinAngle);
        camera.getMatrix(matrix);
        camera.restore();
        matrix.preTranslate(-cx, -cy);
        matrix.postTranslate(cx, cy);
        int save = canvas.save();
        canvas.concat(matrix);
        super.onDraw(canvas);
        canvas.restoreToCount(save);
    }
}

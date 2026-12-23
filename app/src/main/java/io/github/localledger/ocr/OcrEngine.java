package io.github.localledger.ocr;

import android.content.Context;
import android.graphics.Bitmap;
import android.os.SystemClock;
import android.util.Log;

import com.googlecode.tesseract.android.TessBaseAPI;

import java.io.File;

import io.github.localledger.config.AppConfig;

/**
 * 单次任务 OCR：每次 init，识别后立即 recycle，满足“任务结束释放资源”。
 * 代价是每次有初始化耗时；阶段 2 再按真实样本评估是否值得常驻。
 */
public final class OcrEngine {
    private static final String TAG = "OcrEngine";
    private final Context appContext;
    private final Object lock = new Object();
    private String lastInitError;

    public OcrEngine(Context context) {
        appContext = context.getApplicationContext();
    }

    public OcrResult recognize(Bitmap bitmap) {
        if (bitmap == null || bitmap.isRecycled()) {
            return OcrResult.failure("bitmap_unavailable");
        }
        synchronized (lock) {
            TessBaseAPI tess = new TessBaseAPI();
            long start = SystemClock.elapsedRealtime();
            try {
                File dataRoot = TessDataInstaller.ensureInstalled(appContext);
                boolean ok = tess.init(dataRoot.getAbsolutePath(), AppConfig.OCR_LANGUAGES);
                if (!ok) ok = tess.init(dataRoot.getAbsolutePath(), "eng");
                if (!ok) {
                    lastInitError = "TessBaseAPI.init returned false";
                    return OcrResult.failure(lastInitError);
                }
                tess.setPageSegMode(TessBaseAPI.PageSegMode.PSM_AUTO);
                tess.setImage(bitmap);
                String text = tess.getUTF8Text();
                int confidence = tess.meanConfidence();
                long elapsed = SystemClock.elapsedRealtime() - start;
                lastInitError = null;
                return OcrResult.success(text == null ? "" : text, confidence, elapsed);
            } catch (Exception ex) {
                lastInitError = ex.getClass().getSimpleName() + ": " + ex.getMessage();
                Log.e(TAG, "OCR failed", ex);
                return OcrResult.failure(lastInitError);
            } finally {
                // 无论 init 成功与否都释放原生实例；不保留任何 OCR 引擎常驻对象。
                try {
                    tess.recycle();
                } catch (Exception ignored) {
                    // 释放失败不应覆盖识别结果
                }
            }
        }
    }

    public String lastInitError() {
        synchronized (lock) {
            return lastInitError;
        }
    }

    public static final class OcrResult {
        public final boolean success;
        public final String text;
        public final int confidence;
        public final long elapsedMs;
        public final String error;

        private OcrResult(boolean success, String text, int confidence, long elapsedMs, String error) {
            this.success = success;
            this.text = text;
            this.confidence = confidence;
            this.elapsedMs = elapsedMs;
            this.error = error;
        }

        static OcrResult success(String text, int confidence, long elapsedMs) {
            return new OcrResult(true, text, confidence, elapsedMs, null);
        }

        static OcrResult failure(String error) {
            return new OcrResult(false, "", -1, 0L, error);
        }
    }
}

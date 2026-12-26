package io.github.localledger;

import android.app.Application;

import java.util.ArrayList;
import java.util.List;

import io.github.localledger.capture.CaptureState;
import io.github.localledger.capture.CaptureTrace;
import io.github.localledger.data.DbKeyManager;
import io.github.localledger.data.LedgerStore;
import io.github.localledger.ocr.OcrEngine;
import io.github.localledger.scheduled.ReportScheduler;
import io.github.localledger.ui.ThemeManager;
import io.github.localledger.util.AppExecutors;

/**
 * 应用级依赖容器。账本在后台打开；未就绪时 UI/服务通过 whenReady 等待。
 */
public final class LedgerApp extends Application {
    public interface ReadyCallback {
        void onReady(LedgerStore store);

        void onError(String message);
    }

    private final Object lock = new Object();
    private final List<ReadyCallback> waiting = new ArrayList<>();
    private AppExecutors executors;
    private OcrEngine ocrEngine;
    private CaptureState captureState;
    private CaptureTrace captureTrace;
    private LedgerStore store;
    private String storeError;

    @Override
    public void onCreate() {
        super.onCreate();
        ThemeManager.apply(this);
        executors = new AppExecutors();
        captureState = new CaptureState(this);
        captureTrace = new CaptureTrace(this);
        captureTrace.record("APP_START", "", "",
                "version=" + BuildConfig.VERSION_NAME + ";rule="
                        + io.github.localledger.config.RuleConfig.RULE_VERSION
                        + ";sdk=" + android.os.Build.VERSION.SDK_INT);
        ocrEngine = new OcrEngine(this);
        if (isMainProcess()) ReportScheduler.ensureScheduled(this);
        executors.io().execute(this::openStore);
    }

    private void openStore() {
        try {
            String passphrase = DbKeyManager.loadOrCreate(this);
            LedgerStore opened = new LedgerStore(this, passphrase);
            opened.open();
            synchronized (lock) {
                store = opened;
                storeError = null;
                for (ReadyCallback callback : waiting) callback.onReady(opened);
                waiting.clear();
            }
        } catch (Throwable ex) {
            String message = ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage();
            synchronized (lock) {
                storeError = message;
                for (ReadyCallback callback : waiting) callback.onError(message);
                waiting.clear();
            }
        }
    }

    public void whenReady(ReadyCallback callback) {
        LedgerStore ready;
        String error;
        synchronized (lock) {
            ready = store;
            error = storeError;
            if (ready == null && error == null) {
                waiting.add(callback);
                return;
            }
        }
        if (ready != null) callback.onReady(ready);
        else callback.onError(error);
    }

    public LedgerStore storeOrNull() {
        synchronized (lock) {
            return store;
        }
    }

    public String storeError() {
        synchronized (lock) {
            return storeError;
        }
    }

    public AppExecutors executors() {
        return executors;
    }

    public OcrEngine ocrEngine() {
        return ocrEngine;
    }

    public CaptureState captureState() {
        return captureState;
    }

    public CaptureTrace captureTrace() {
        return captureTrace;
    }

    /** 采集服务在 :capture 进程，避免主界面被清后台时连带杀掉。后台进程不做周期调度。 */
    private boolean isMainProcess() {
        return getPackageName().equals(getProcessName());
    }

    public static LedgerApp get(android.content.Context context) {
        return (LedgerApp) context.getApplicationContext();
    }
}

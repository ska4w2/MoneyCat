package io.github.localledger.util;

import android.os.Handler;
import android.os.Looper;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** 单写线程 + 单 OCR 线程，避免数据库/识别并发争用。 */
public final class AppExecutors {
    private final ExecutorService io = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "ledger-io");
        thread.setPriority(Thread.NORM_PRIORITY - 1);
        return thread;
    });
    private final ExecutorService ocr = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "ledger-ocr");
        thread.setPriority(Thread.NORM_PRIORITY - 1);
        return thread;
    });
    private final Handler main = new Handler(Looper.getMainLooper());

    public ExecutorService io() {
        return io;
    }

    public ExecutorService ocr() {
        return ocr;
    }

    public Handler main() {
        return main;
    }

    public void shutdown() {
        io.shutdownNow();
        ocr.shutdownNow();
    }
}

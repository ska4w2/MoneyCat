package io.github.localledger.scheduled;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import io.github.localledger.LedgerApp;
import io.github.localledger.balance.MonthlyExpenseCalculator;
import io.github.localledger.data.LedgerStore;
import io.github.localledger.model.Transaction;

/** 在 00:05 后检查昨日/上月/上季；每次只处理每个类型最近一个已关闭周期。 */
public final class ScheduledReportWorker extends Worker {
    public ScheduledReportWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }

    @NonNull
    @Override
    public Result doWork() {
        ReportPrefs prefs = new ReportPrefs(getApplicationContext());
        if (!prefs.enabled()) return Result.success();
        LedgerApp app = LedgerApp.get(getApplicationContext());
        final CountDownLatch latch = new CountDownLatch(1);
        final AtomicReference<LedgerStore> storeRef = new AtomicReference<>();
        final AtomicReference<String> errorRef = new AtomicReference<>();
        app.whenReady(new LedgerApp.ReadyCallback() {
            @Override
            public void onReady(LedgerStore store) {
                storeRef.set(store);
                latch.countDown();
            }

            @Override
            public void onError(String message) {
                errorRef.set(message);
                latch.countDown();
            }
        });
        try {
            if (!latch.await(20, TimeUnit.SECONDS)) return Result.retry();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return Result.retry();
        }
        LedgerStore store = storeRef.get();
        if (store == null) return errorRef.get() == null ? Result.retry() : Result.failure();

        long now = System.currentTimeMillis();
        List<Transaction> all = store.listAllTransactions();
        long enabledAt = prefs.enabledAt();
        for (ReportPeriods.Period period : ReportPeriods.latestClosed(now, ZoneId.systemDefault())) {
            if (!ReportPeriods.shouldNotify(period, enabledAt, prefs.lastKey(period.type))) continue;
            long amount = MonthlyExpenseCalculator.sumBetween(all, period.startEpoch, period.endEpoch);
            ScheduledReportNotifier.notify(getApplicationContext(), period, amount);
            prefs.markDelivered(period.type, period.key);
        }
        return Result.success();
    }
}

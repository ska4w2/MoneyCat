package io.github.localledger.scheduled;

import android.content.Context;

import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;

import java.time.ZoneId;
import java.util.concurrent.TimeUnit;

/** 唯一周期任务：不依赖精确闹钟，错过时由 WorkManager 在设备可用后补跑。 */
public final class ReportScheduler {
    public static final String UNIQUE_WORK = "ledger-scheduled-reports";

    private ReportScheduler() {
    }

    public static void ensureScheduled(Context context) {
        ReportPrefs prefs = new ReportPrefs(context);
        WorkManager manager = WorkManager.getInstance(context.getApplicationContext());
        if (!prefs.enabled()) {
            manager.cancelUniqueWork(UNIQUE_WORK);
            return;
        }
        long now = System.currentTimeMillis();
        long delay = Math.max(0L,
                ReportPeriods.nextRunAt(now, ZoneId.systemDefault()) - now);
        PeriodicWorkRequest request = new PeriodicWorkRequest.Builder(
                ScheduledReportWorker.class, 24, TimeUnit.HOURS)
                .setInitialDelay(delay, TimeUnit.MILLISECONDS)
                .build();
        manager.enqueueUniquePeriodicWork(UNIQUE_WORK,
                ExistingPeriodicWorkPolicy.KEEP, request);
    }

    public static void setEnabled(Context context, boolean enabled) {
        new ReportPrefs(context).setEnabled(enabled);
        ensureScheduled(context);
    }
}

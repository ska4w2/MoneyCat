package io.github.localledger.scheduled;

import android.Manifest;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;

import androidx.core.app.NotificationCompat;

import java.util.Locale;

import io.github.localledger.R;
import io.github.localledger.ui.StatsActivity;
import io.github.localledger.util.AmountParser;

/** 日/月/季本地账单通知；点击打开对应月份的统计页。 */
public final class ScheduledReportNotifier {
    private static final String CHANNEL_ID = "scheduled_bill";
    private static final String CHANNEL_NAME = "定时账单";

    private ScheduledReportNotifier() {
    }

    public static void notify(Context context, ReportPeriods.Period period, long amountCents) {
        if (context == null || period == null) return;
        if (Build.VERSION.SDK_INT >= 33
                && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        NotificationManager manager = (NotificationManager)
                context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) return;
        NotificationChannel channel = new NotificationChannel(CHANNEL_ID, CHANNEL_NAME,
                NotificationManager.IMPORTANCE_DEFAULT);
        manager.createNotificationChannel(channel);

        String amount = "¥" + AmountParser.formatCents(Math.max(0L, amountCents));
        String body = String.format(Locale.CHINA, period.body, amount);
        Intent intent = new Intent(context, StatsActivity.class)
                .putExtra(StatsActivity.EXTRA_YEAR, period.year)
                .putExtra(StatsActivity.EXTRA_MONTH, period.month);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int requestCode = period.key.hashCode();
        PendingIntent pendingIntent = PendingIntent.getActivity(context, requestCode, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        NotificationCompat.Builder builder = new NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_app)
                .setContentTitle(period.title)
                .setContentText(body)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(body))
                .setContentIntent(pendingIntent)
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setCategory(NotificationCompat.CATEGORY_REMINDER);
        try {
            manager.notify(requestCode, builder.build());
        } catch (SecurityException ignored) {
            // 通知权限被收回时不影响定时任务继续记录周期。
        }
    }
}

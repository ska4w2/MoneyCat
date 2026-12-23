package io.github.localledger.notify;

import android.Manifest;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;

import androidx.core.app.NotificationCompat;

import io.github.localledger.R;
import io.github.localledger.model.Transaction;
import io.github.localledger.ui.MainActivity;
import io.github.localledger.ui.TransactionEditActivity;

/**
 * 交易入库后的本地提醒。没有网络、没有后台轮询；只发一条系统通知。
 * Android 13+ 未授予通知权限时静默跳过，不影响记账。
 */
public final class TransactionNotifier {
    private static final String CHANNEL_ID = "capture_result";
    private static final String CHANNEL_NAME = "记账提醒";

    private final Context context;

    public TransactionNotifier(Context context) {
        this.context = context.getApplicationContext();
    }

    public void notifyCaptured(Transaction transaction) {
        if (transaction == null) return;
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

        Intent intent = transaction.id > 0
                ? TransactionEditActivity.intent(context, transaction.id)
                : new Intent(context, MainActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int requestCode = notificationId(transaction);
        PendingIntent pendingIntent = PendingIntent.getActivity(context, requestCode, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        NotificationCompat.Builder builder = new NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_app)
                .setContentTitle(NotificationContent.title(transaction))
                .setContentText(NotificationContent.text(transaction))
                .setStyle(new NotificationCompat.BigTextStyle().bigText(NotificationContent.text(transaction)))
                .setContentIntent(pendingIntent)
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setCategory(NotificationCompat.CATEGORY_STATUS);
        try {
            manager.notify(requestCode, builder.build());
        } catch (SecurityException ignored) {
            // 权限被系统收回时静默跳过；记账结果仍已在本地入库。
        }
    }

    private static int notificationId(Transaction transaction) {
        if (transaction.id > 0) return (int) (transaction.id & 0x7fffffff);
        return (int) (transaction.eventTime & 0x7fffffff);
    }
}

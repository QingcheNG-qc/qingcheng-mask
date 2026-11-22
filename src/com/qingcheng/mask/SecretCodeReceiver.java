package com.qingcheng.mask;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.widget.Toast;

/** Dial *#*#9527#*#* or *#*#70707#*#* (7KSU-style) to toggle the fake-KSU stealth page. */
public class SecretCodeReceiver extends BroadcastReceiver {

    private static final String CHANNEL = "qingcheng_secret";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !"android.provider.Telephony.SECRET_CODE".equals(intent.getAction())) {
            return;
        }
        // Manifest intent-filter restricts the hosts, but an explicit broadcast can bypass it.
        // Re-check here so only the two real secret codes can toggle stealth.
        Uri data = intent.getData();
        String host = data == null ? null : data.getHost();
        if (!("9527".equals(host) || "70707".equals(host))) return;
        boolean now = !StealthManager.isStealth(context);
        StealthManager.setStealth(context, now);
        String msg = now ? "倾城：越狱隐身模式已开启" : "倾城：越狱隐身模式已关闭";
        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show();
        LogStore.add(context, msg + "（密令）");
        try {
            Intent open = new Intent(context, MainActivity.class);
            open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP
                    | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            context.startActivity(open);
        } catch (Exception ignored) {
            // Android 10+ silently drops background Activity starts, no exception is thrown.
        }
        // Always post a tappable notification as well: on Android 10+ the direct start above
        // is usually discarded without any exception, so the user must have a reliable way in.
        notifyOpen(context);
    }

    private void notifyOpen(Context context) {
        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        Intent open = new Intent(context, MainActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent pi = PendingIntent.getActivity(context, 9527, open, flags);
        try {
            Notification.Builder builder;
            if (Build.VERSION.SDK_INT >= 26) {
                nm.createNotificationChannel(new NotificationChannel(
                        CHANNEL, "倾城密令", NotificationManager.IMPORTANCE_HIGH));
                builder = new Notification.Builder(context, CHANNEL);
            } else {
                builder = new Notification.Builder(context);
            }
            Notification n = builder
                    .setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setContentTitle("倾城密令已触发")
                    .setContentText("点击打开倾城")
                    .setContentIntent(pi)
                    .setAutoCancel(true)
                    .build();
            nm.notify(9527, n);
        } catch (Exception ignored) {
            // POST_NOTIFICATIONS may be denied on Android 13+; the Toast still works.
        }
    }
}

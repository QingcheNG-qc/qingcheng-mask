package com.qingcheng.mask;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.widget.Toast;

/** Dial *#*#9527#*#* or *#*#70707#*#* (7KSU-style) to toggle the fake-KSU stealth page. */
public class SecretCodeReceiver extends BroadcastReceiver {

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
        }
    }
}

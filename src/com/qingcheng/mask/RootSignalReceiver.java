package com.qingcheng.mask;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/**
 * Event-driven Root signals. External escalation/manager tools can send
 * {@link RootSignalBus#ACTION_ROOT_GRANTED} explicitly to this package; USER_PRESENT and
 * BOOT_COMPLETED are the generic "state may have changed" signals used as a safety net.
 *
 * This receiver never grants Root, never writes system partitions, and stays inert while the
 * camouflage ("应用未安装") facade is active.
 */
public final class RootSignalReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null) return;
        String action = intent.getAction();
        if (action == null) return;
        // The explicit grant action is forgeable by any app. Broadcast delivery is re-dispatched
        // by system_server, so Binder.getCallingUid() is always 1000 here; the only app-side
        // sender identity is BroadcastReceiver.getSentFromUid() (API 34+, and only when the
        // sender opted in). Below 34 / no opt-in we cannot authenticate the sender, so we ignore
        // the hint instead of pretending an arbitrary app can trigger a Root recheck. Periodic
        // Root detection remains intact; this broadcast is only a hint, never an authority.
        if (RootSignalBus.ACTION_ROOT_GRANTED.equals(action)) {
            // Explicit grants are forgeable. Without API 34 sender identity we drop the hint
            // entirely instead of letting any app poke the Root probe.
            if (Build.VERSION.SDK_INT < 34) return;
            int uid = getSentFromUid();
            if (uid != 0 && uid != 2000 && uid != context.getApplicationInfo().uid) return;
        } else if (BootAutoCheck.ACTION_BOOT_ROOT_READY.equals(action)) {
            // Root-side service.sh sends this as uid 0. Below 34 it stays an untrusted hint
            // that only triggers a fresh local probe, never a grant or a write by itself.
            if (Build.VERSION.SDK_INT >= 34) {
                int uid = getSentFromUid();
                if (uid != 0 && uid != 2000 && uid != context.getApplicationInfo().uid) return;
            }
        } else if (Intent.ACTION_USER_PRESENT.equals(action)) {
            // USER_PRESENT is a system broadcast. Below 34 we cannot prove the sender, so any app
            // could poke this hint; drop it instead of letting a fake same-named action wake a
            // Root probe. It is only a safety net; BOOT_COMPLETED still covers real unlock/boot.
            if (Build.VERSION.SDK_INT < 34 || getSentFromUid() != 1000) return;
        }
        BootAutoCheck.onSignal(context.getApplicationContext(), action);
        RootSignalBus.onSignal(context.getApplicationContext(), action);
        // BootAutoModule retries until the shell sees result=1; without this the
        // "am broadcast && break" loop cannot tell whether the hint was accepted.
        setResultCode(1); // BootAutoModule greps for "result=1"
    }
}

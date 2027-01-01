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
        // Explicit grant broadcasts are forgeable by any app, and system_server re-dispatch makes
        // Binder.getCallingUid() useless here. The root-side boot service presents a secret from
        // our app-private files dir; ordinary apps cannot read it. getSentFromUid() remains only a
        // legacy fallback on API 34+ when the sender opted in. Either way this is just a hint that
        // triggers our own local probe; it never grants Root or writes system state.
        String supplied = intent.getStringExtra(RootSignalBus.EXTRA_TOKEN);
        String expected = RootSignalBus.token(context);
        // The root boot service knows the app-private secret; ordinary apps do not. This works
        // on every API level and does not depend on getSentFromUid() opt-in.
        boolean rootAuthed = supplied != null && expected.length() == 32 && expected.equals(supplied);
        if (RootSignalBus.ACTION_ROOT_GRANTED.equals(action)
                || BootAutoCheck.ACTION_BOOT_ROOT_READY.equals(action)) {
            if (!rootAuthed) {
                // Legacy path: only API 34+ can identify the sender, and only when it opted in.
                if (Build.VERSION.SDK_INT < 34) return;
                int uid = getSentFromUid();
                if (uid != 0 && uid != 2000 && uid != context.getApplicationInfo().uid) return;
            }
        } else if (Intent.ACTION_USER_PRESENT.equals(action)) {
            if (!rootAuthed && (Build.VERSION.SDK_INT < 34 || getSentFromUid() != 1000)) return;
        }
        // BOOT_COMPLETED has no readable sender identity; treat it as an untrusted hint that
        // only schedules a local probe. BootAutoCheck.schedule() rate-limits repeated pokes.
        BootAutoCheck.onSignal(context.getApplicationContext(), action);
        RootSignalBus.onSignal(context.getApplicationContext(), action);
        // BootAutoModule retries until the shell sees result=1; without this the
        // "am broadcast && break" loop cannot tell whether the hint was accepted.
        setResultCode(1); // BootAutoModule greps for "result=1"
    }
}

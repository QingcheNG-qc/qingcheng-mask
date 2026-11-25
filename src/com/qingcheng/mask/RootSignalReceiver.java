package com.qingcheng.mask;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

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
        RootSignalBus.onSignal(context.getApplicationContext(), action);
    }
}

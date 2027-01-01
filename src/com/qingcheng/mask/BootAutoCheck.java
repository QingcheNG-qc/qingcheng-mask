package com.qingcheng.mask;

import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Boot-time background work for the optional root-side start script.
 *
 * The script (installed as a tiny Magisk / KernelSU / APatch module) runs during the boot
 * animation, waits until Android can deliver a broadcast, then sends ACTION_BOOT_ROOT_READY.
 * This class never starts an Activity, never shows a notification and never touches boot images,
 * cmdline/bootconfig, AVC, maps, mounts or kprobes. It only re-reads our own root state and clears
 * pending-reboot hide markers when the detection view really shows the feature as effective.
 */
final class BootAutoCheck {

    /** Local hint sent by our root-side service.sh after Android finishes booting. */
    static final String ACTION_BOOT_ROOT_READY = "com.qingcheng.mask.action.BOOT_ROOT_READY";

    private static final String PREFS = "qingcheng_boot_auto";
    private static final String ENABLED = "enabled";
    /** Repeated boot / unlock hints must not spawn a shell storm. */
    private static final long MIN_INTERVAL_MS = 20_000L;
    /** Root daemons (ksud / apd / magiskd) may come up a moment later than the broadcast. */
    private static final long[] ROOT_WAITS_MS = {0L, 2_000L, 6_000L, 15_000L};

    private static final AtomicBoolean RUNNING = new AtomicBoolean(false);
    private static volatile long lastScheduleAt;

    private BootAutoCheck() {
    }

    static boolean enabled(Context c) {
        if (c == null) return true;
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(ENABLED, true);
    }

    static void setEnabled(Context c, boolean on) {
        if (c == null) return;
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(ENABLED, on).commit();
        LogStore.add(c, on ? "已开启开机后台自启。" : "已关闭开机后台自启。");
    }

    /** Called by RootSignalReceiver for boot / unlock / explicit root hints. */
    static void onSignal(Context c, String action) {
        if (c == null || action == null) return;
        boolean hint = Intent.ACTION_BOOT_COMPLETED.equals(action)
                || Intent.ACTION_USER_PRESENT.equals(action)
                || RootSignalBus.ACTION_ROOT_GRANTED.equals(action)
                || ACTION_BOOT_ROOT_READY.equals(action);
        if (hint) schedule(c.getApplicationContext());
    }

    static void schedule(Context c) {
        if (c == null || !enabled(c) || StealthManager.isStealth(c)) return;
        long now = SystemClock.elapsedRealtime();
        if (RUNNING.get() || now - lastScheduleAt < MIN_INTERVAL_MS) return;
        if (!RUNNING.compareAndSet(false, true)) return;
        // Only the thread that actually owns the run may consume the interval window.
        lastScheduleAt = now;
        final Context app = c.getApplicationContext();
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    runOnce(app);
                } finally {
                    RUNNING.set(false);
                }
            }
        }, "qingcheng-boot-auto").start();
    }

    private static void runOnce(Context c) {
        for (int i = 0; i < ROOT_WAITS_MS.length; i++) {
            if (!enabled(c) || StealthManager.isStealth(c)) return;
            if (ROOT_WAITS_MS[i] > 0) sleep(ROOT_WAITS_MS[i]);
            // Reuse the fresh result from the existing boot root probe when possible; a stale
            // cache is ignored and we run our own su detection instead.
            RootManager.Info info = RootSignalBus.cached();
            if (info == null || !info.granted) info = new RootManager(c).detect();
            if (info != null && info.granted) {
                recheckHidden(c, info);
                return;
            }
        }
        LogStore.add(c, "开机后台自启：等了一阵还没拿到 Root，跳过复查（可手动重新检测 Root）。");
    }

    private static void recheckHidden(Context c, RootManager.Info info) {
        if (!HideManager.pendingReboot(c)) {
            LogStore.add(c, "开机后台自启：" + safeBackend(info)
                    + " 已就绪，没有待复查的隐藏项。");
            return;
        }
        Set<String> pending = HideManager.pendingFeatures(c);
        HideManager.Status status = new HideManager(c).detect(info);
        Map<String, Boolean> effect = new HashMap<String, Boolean>();
        Set<String> done = new LinkedHashSet<String>();
        for (String feature : pending) {
            boolean ok = HideManager.featureEffective(status, feature);
            effect.put(feature, ok);
            if (ok) done.add(feature);
        }
        for (String feature : done) HideManager.removePendingFeature(c, feature);
        boolean still = HideManager.stillPendingReboot(effect, pending);
        if (!still) HideManager.setPendingReboot(c, false);
        LogStore.add(c, "开机后台自启：" + safeBackend(info) + " 就绪，隐藏复查 "
                + (pending.isEmpty() ? "无待复查项（不据此宣称生效）。"
                    : ((pending.size() - done.size()) + "/" + pending.size()
                        + (still ? " 项仍待视图层达标（延迟挂载需真机确认）。"
                                : " 项视图层判定达标，真机仍待确认。"))));
    }

    private static String safeBackend(RootManager.Info info) {
        return info == null || info.backend == null ? "root" : info.backend;
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}

package com.qingcheng.mask;

import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;

import java.lang.ref.WeakReference;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Event-driven replacement for the old 4-second Root poll.
 *
 * KSU itself does NOT emit a su-grant broadcast: it pulls its own shell state. We therefore keep
 * one documented explicit action for external tools and two generic hints (USER_PRESENT /
 * BOOT_COMPLETED), both of which only trigger a fresh detection of our own su. When the UI is
 * alive it refreshes immediately; otherwise a single background detection caches the result for
 * the next launch.
 */
final class RootSignalBus {

    /** Any tool that has just granted Root can send this explicit broadcast. */
    static final String ACTION_ROOT_GRANTED = "com.qingcheng.mask.action.ROOT_GRANTED";

    private static final long MIN_DETECT_INTERVAL_MS = 5000L;
    private static final long MIN_EXTERNAL_EVIDENCE_MS = 1000L;
    private static final long MAX_CACHE_MS = 60_000L;

    private static volatile WeakReference<MainActivity> activity = new WeakReference<MainActivity>(null);
    private static volatile long lastDetectAt;
    private static volatile long lastGenericHintAt;
    private static volatile long lastExplicitHintAt;
    private static volatile long lastExternalEvidenceAt;
    private static volatile RootManager.Info cached;
    private static volatile long cachedAt;
    private static final AtomicBoolean DETECTING = new AtomicBoolean(false);
    private static final AtomicBoolean PENDING_DETECT = new AtomicBoolean(false);

    private RootSignalBus() {
    }

    static void attach(MainActivity a) {
        activity = new WeakReference<MainActivity>(a);
    }

    static void detach(MainActivity a) {
        MainActivity current = activity.get();
        if (current == a) activity = new WeakReference<MainActivity>(null);
    }

    /** Called by the manifest receiver for whitelisted hint actions only. */
    static void onSignal(Context context, String action) {
        if (context == null || action == null || StealthManager.isStealth(context)) return;
        boolean explicit = ACTION_ROOT_GRANTED.equals(action);
        if (!explicit && !Intent.ACTION_USER_PRESENT.equals(action)
                && !Intent.ACTION_BOOT_COMPLETED.equals(action)) return;
        // Both broadcasts are forgeable by any app: generic hints are throttled at 30s and the
        // explicit grant at 1s. A real grant still gets an immediate first detection.
        long now = SystemClock.elapsedRealtime();
        boolean nudge;
        if (explicit) {
            // Throttle only the binder nudge, NOT the signal itself. A second genuine grant in
            // the same second still has to refresh state; dropping it left the mask stuck.
            nudge = now - lastExplicitHintAt >= 1_000L;
            lastExplicitHintAt = now;
        } else {
            nudge = now - lastGenericHintAt >= 30_000L;
            lastGenericHintAt = now;
            if (!nudge) return;
        }

        // A grant hint is also the right moment to ask compatible managers for their binder again;
        // this is a silent broadcast/provider probe, never a prompt.
        if (nudge) ShizukuBridge.nudge(context.getApplicationContext());

        // Never swallow a real grant because an earlier hint arrived milliseconds ago.
        // MainActivity.reloadRoot() is single-flight with a trailing re-check, so posting every
        // hint is cheap; only the background shell work is rate limited.
        MainActivity a = activity.get();
        if (a != null && a.alive()) {
            a.post(new Runnable() {
                @Override
                public void run() {
                    MainActivity live = activity.get();
                    if (live != null && live.alive() && !StealthManager.isStealth(live)) {
                        live.onRootSignal();
                    }
                }
            });
            return;
        }
        detectInBackground(context.getApplicationContext());
    }

    /**
     * A compatible manager just handed us its binder. That often arrives after the initial
     * detection, so force a fresh check instead of leaving the mask stuck on "未安装".
     */
    static void onExternalEvidence(Context context) {
        if (context == null || StealthManager.isStealth(context)) return;
        long now = SystemClock.elapsedRealtime();
        if (now - lastExternalEvidenceAt < MIN_EXTERNAL_EVIDENCE_MS) return;
        lastExternalEvidenceAt = now;
        invalidate();
        MainActivity a = activity.get();
        if (a != null && a.alive()) {
            a.post(new Runnable() {
                @Override public void run() {
                    MainActivity live = activity.get();
                    if (live != null && live.alive() && !StealthManager.isStealth(live)) {
                        live.reloadRoot();
                    }
                }
            });
        } else {
            detectInBackground(context.getApplicationContext());
        }
    }

    /** One-shot detection when no activity is around; result is used on the next launch. */
    private static void detectInBackground(final Context context) {
        long now = SystemClock.elapsedRealtime();
        if (now - lastDetectAt < MIN_DETECT_INTERVAL_MS || !DETECTING.compareAndSet(false, true)) {
            PENDING_DETECT.set(true); // trailing hint: re-run once instead of dropping the signal
            return;
        }
        lastDetectAt = now;
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    RootManager.Info info = new RootManager(context).detect();
                    cached = info;
                    cachedAt = SystemClock.elapsedRealtime();
                    LogStore.add(context, "收到提权信号，后台识别：" + info.backend);
                } catch (Exception ignored) {
                } finally {
                    DETECTING.set(false);
                    if (PENDING_DETECT.getAndSet(false)) {
                        // A grant that arrived during the previous su run still deserves a fresh
                        // check; wait out the min interval instead of leaving the flag stuck true.
                        long wait = MIN_DETECT_INTERVAL_MS
                                - (SystemClock.elapsedRealtime() - lastDetectAt);
                        if (wait > 0) {
                            try {
                                Thread.sleep(wait);
                            } catch (InterruptedException e) {
                                Thread.currentThread().interrupt();
                            }
                        }
                        detectInBackground(context);
                    }
                }
            }
        }, "qingcheng-root-signal").start();
    }

    /** Cached detection from a recent background signal; stale data is never reused. */
    static RootManager.Info cached() {
        RootManager.Info info = cached;
        if (info == null) return null;
        if (SystemClock.elapsedRealtime() - cachedAt > MAX_CACHE_MS) {
            cached = null;
            return null;
        }
        return info;
    }

    /** Discard a cached result after the user leaves camouflage or locally changes Root. */
    static void invalidate() {
        cached = null;
        cachedAt = 0L;
    }
}

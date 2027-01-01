package com.qingcheng.mask;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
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

    /**
     * Root-authenticated hint. API 34 getSentFromUid() only reveals the sender when that sender
     * opts in, which `am broadcast` cannot do. The app writes a stable secret to its own private
     * files dir (readable by root, not by other apps); the boot service reads it and sends it as
     * an Intent extra. This is a real proof that the hint came from root, without relying on
     * sender-identity opt-in.
     */
    static final String EXTRA_TOKEN = "qc_token";

    private static final String SIGNAL_PREFS = "qingcheng_root_signal";
    private static final String SIGNAL_TOKEN = "token";

    static String token(Context c) {
        if (c == null) return "";
        SharedPreferences p = c.getSharedPreferences(SIGNAL_PREFS, Context.MODE_PRIVATE);
        String s = p.getString(SIGNAL_TOKEN, "");
        if (s == null || !s.matches("[0-9a-f]{32}")) {
            byte[] b = new byte[16];
            new java.security.SecureRandom().nextBytes(b);
            StringBuilder sb = new StringBuilder();
            for (byte x : b) sb.append(String.format("%02x", x & 0xff));
            s = sb.toString();
            p.edit().putString(SIGNAL_TOKEN, s).commit();
        }
        // Plaintext copy for the root-side shell. The files dir is 0700 app-private. Write a
        // temp file then rename so the boot service can never read a half-written token.
        try {
            java.io.File dir = c.getFilesDir();
            java.io.File tmp = new java.io.File(dir, "root_signal_token.tmp");
            java.io.File f = new java.io.File(dir, "root_signal_token");
            java.io.FileOutputStream os = new java.io.FileOutputStream(tmp);
            try {
                os.write(s.getBytes("US-ASCII"));
                os.flush();
            } finally {
                os.close();
            }
            if (!tmp.renameTo(f)) {
                if (!f.delete() || !tmp.renameTo(f)) tmp.delete();
            }
        } catch (Exception ignored) {
        }
        return s;
    }

    private static final long MIN_DETECT_INTERVAL_MS = 5000L;
    private static final long MIN_EXTERNAL_EVIDENCE_MS = 1000L;
    private static final long MAX_CACHE_MS = 60_000L;

    /**
     * Persisted mode seed: after a boot-time background probe confirms Root, opening the mask
     * immediately shows that known root-capable mode instead of flashing "未安装" while su runs
     * again. This is only a provisional display hint; every launch still re-detects and corrects
     * it. Two consecutive failed probes are required to erase it so one transient su failure
     * cannot flap the mode.
     */
    private static final String SEED_PREFS = "qingcheng_root_seed";
    private static final String SEED_MODE = "mode";
    private static final String SEED_AT = "at";
    private static final String SEED_FAILS = "fails";
    private static final long SEED_TTL_MS = 12L * 60L * 60L * 1000L;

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
                    saveModeSeed(context.getApplicationContext(), info);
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

    /** Persist a confirmed root-capable mode for the next launch; clear only after 2 failures. */
    static void saveModeSeed(Context context, RootManager.Info info) {
        if (context == null) return;
        SharedPreferences sp = context.getSharedPreferences(SEED_PREFS, Context.MODE_PRIVATE);
        if (info != null && info.granted) {
            sp.edit()
                    .putInt(SEED_MODE, StealthManager.mode(context, info))
                    .putLong(SEED_AT, System.currentTimeMillis())
                    .putInt(SEED_FAILS, 0)
                    .commit();
            return;
        }
        int fails = sp.getInt(SEED_FAILS, 0) + 1;
        if (fails >= 2) {
            sp.edit().remove(SEED_MODE).remove(SEED_AT).putInt(SEED_FAILS, 0).commit();
        } else {
            sp.edit().putInt(SEED_FAILS, fails).commit();
        }
    }

    /** Fresh enough seed from a real su probe, or -1 when none is trustworthy. */
    static int seedMode(Context context) {
        if (context == null) return -1;
        SharedPreferences sp = context.getSharedPreferences(SEED_PREFS, Context.MODE_PRIVATE);
        int mode = sp.getInt(SEED_MODE, -1);
        long at = sp.getLong(SEED_AT, 0L);
        if (mode < 0 || at <= 0L || System.currentTimeMillis() - at > SEED_TTL_MS) return -1;
        return mode;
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

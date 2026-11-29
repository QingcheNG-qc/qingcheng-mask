package com.qingcheng.mask;

import android.content.Context;
import android.content.SharedPreferences;

/** Application-level camouflage state and auto-detected operating mode. */
final class StealthManager {

    /** No qualified Root yet: the mask hero stays "未安装". */
    static final int MODE_UNINSTALLED = 3;
    /** Root granted by an external manager such as Magisk / KernelSU / APatch. */
    static final int MODE_PARASITIC = 0;
    /** This app's patched image is installed and owns kernel-level Root. */
    static final int MODE_WORKING = 1;
    /**
     * LKM mode: Root comes from a dynamically loaded KernelSU module / late-load hand-off,
     * or from an external escalation tool, with no known manager driving this su session.
     */
    static final int MODE_LKM = 2;

    private static final String PREFS = "qingcheng_prefs";
    private static final String KEY_STEALTH = "stealth_enabled";
    private static final String KEY_PASSWORD = "stealth_password";
    private static final String KEY_KERNEL_INSTALLED = "kernel_root_installed";
    private static final String KEY_FAILURES = "stealth_failures";
    private static final String KEY_LOCK_UNTIL = "stealth_lock_until";
    private static final String DEFAULT_PASSWORD = "qingcheng";
    private static final int MAX_FAILURES = 5;
    private static final long LOCK_MS = 30_000L;

    private StealthManager() {
    }

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static boolean isStealth(Context c) {
        return prefs(c).getBoolean(KEY_STEALTH, false);
    }

    static void setStealth(Context c, boolean on) {
        // commit() (not apply()) so the camouflage state is already on disk before the caller
        // rebuilds the UI. If that rebuild ever fails, we must not bounce back into the fake gate.
        prefs(c).edit().putBoolean(KEY_STEALTH, on).commit();
    }

    /** Camouflage passwords are letters only; the default stays qingcheng for compatibility. */
    static boolean validPassword(String p) {
        if (p == null || p.length() == 0) return false;
        for (int i = 0; i < p.length(); i++) {
            char ch = p.charAt(i);
            if ((ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z')) continue;
            return false;
        }
        return true;
    }

    static boolean isDefaultPassword(Context c) {
        return DEFAULT_PASSWORD.equals(password(c));
    }

    static String password(Context c) {
        String p = prefs(c).getString(KEY_PASSWORD, DEFAULT_PASSWORD);
        return validPassword(p) ? p : DEFAULT_PASSWORD;
    }

    /**
     * Empty no longer silently resets to the well-known default: callers treat it as "no change".
     * commit() keeps a password change on disk before the dialog can be dismissed.
     */
    static boolean setPassword(Context c, String p) {
        if (!validPassword(p)) return false;
        return prefs(c).edit().putString(KEY_PASSWORD, p).commit();
    }

    /** A failed unlock is persisted so restarting the process cannot reset the brute-force gate. */
    static boolean locked(Context c) {
        return c != null && System.currentTimeMillis() < prefs(c).getLong(KEY_LOCK_UNTIL, 0L);
    }

    /** @return true exactly when this failure trips the long lock. */
    static boolean recordFailure(Context c) {
        if (c == null) return false;
        SharedPreferences prefs = prefs(c);
        long until = prefs.getLong(KEY_LOCK_UNTIL, 0L);
        long now = System.currentTimeMillis();
        SharedPreferences.Editor e = prefs.edit();
        if (until != 0L && now >= until) {
            e.putInt(KEY_FAILURES, 0).putLong(KEY_LOCK_UNTIL, 0L);
            until = 0L;
        }
        if (until != 0L) {
            e.commit();
            return true;
        }
        int failures = prefs.getInt(KEY_FAILURES, 0) + 1;
        if (failures >= MAX_FAILURES) {
            e.putInt(KEY_FAILURES, 0).putLong(KEY_LOCK_UNTIL, now + LOCK_MS);
            e.commit();
            return true;
        }
        e.putInt(KEY_FAILURES, failures).commit();
        return false;
    }

    static void clearFailures(Context c) {
        if (c == null) return;
        prefs(c).edit().putInt(KEY_FAILURES, 0).putLong(KEY_LOCK_UNTIL, 0L).commit();
    }

    /**
     * Derive the operating mode from the live Root state. The mode is never chosen by the user:
     * "LKM 模式" is a real detected state, while the "应用未安装" facade is an independent
     * camouflage toggle handled by {@link #isStealth(Context)}.
     */
    static int mode(Context c, RootManager.Info info) {
        if (info == null || !info.granted) return MODE_UNINSTALLED;
        // External privilege evidence always wins. A DF/GhostLock/GhostKey hand-off or a borrowed
        // Stellar/Shizuku root shell is LKM mode even when a manager app is installed, because the
        // Root in this session came from the escalation/late-load path, not from that manager.
        if (info.externalBridge || info.externalEscalation) return MODE_LKM;
        // A live `ksud debug info` report of lkm/late_load plus this session's own kernel Root,
        // with no known manager driving it, is the precise LKM signature. A flashed patched image
        // without LKM evidence stays "工作中".
        if ((info.lkm || info.lateLoad) && info.ownKernelRoot && !info.hasKnownManager()) {
            return MODE_LKM;
        }
        // "工作中" needs all three at once: our patched image was flashed into the active slot,
        // a live kernel Root version probe (ksud for 5/6 系, apd/kpimg for 4 系), and no known
        // manager app driving this su session. Dropping any one of them lets an external root
        // masquerade as our own kernel Root.
        if (kernelInstalled(c) && info.ownKernelRoot && !info.hasKnownManager()) return MODE_WORKING;
        // A hidden/renamed manager still drives an active backend; do not mislabel it as LKM just
        // because its package is not in our canonical list.
        if (!info.hasActiveBackend()) return MODE_LKM;
        return MODE_PARASITIC;
    }

    static boolean kernelInstalled(Context c) {
        return prefs(c).getBoolean(KEY_KERNEL_INSTALLED, false);
    }

    static void setKernelInstalled(Context c, boolean installed) {
        // commit() so an immediate reboot after flashing cannot lose the installation marker.
        prefs(c).edit().putBoolean(KEY_KERNEL_INSTALLED, installed).commit();
    }
}

package com.qingcheng.mask;

import android.content.Context;
import android.content.SharedPreferences;

import java.security.MessageDigest;
import java.util.Locale;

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

    /** Alphanumeric, 4-64 chars; the documented default stays qingcheng for compatibility. */
    static boolean validPassword(String p) {
        if (p == null || p.length() < 4 || p.length() > 64) return false;
        for (int i = 0; i < p.length(); i++) {
            char ch = p.charAt(i);
            if ((ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z')
                    || (ch >= '0' && ch <= '9')) continue;
            return false;
        }
        return true;
    }

    private static String digest(String p) {
        try {
            byte[] b = MessageDigest.getInstance("SHA-256").digest(p.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder("sha256$");
            for (byte x : b) sb.append(String.format(Locale.ROOT, "%02x", x & 0xff));
            return sb.toString();
        } catch (Exception e) {
            return null;
        }
    }

    /** Never store the camouflage password in cleartext in SharedPreferences. */
    static boolean setPassword(Context c, String p) {
        if (!validPassword(p)) return false;
        String d = digest(p);
        if (d == null) return false;
        return prefs(c).edit().putString(KEY_PASSWORD, d).commit();
    }

    /** Compares without exposing the stored value; migrates legacy cleartext on success. */
    static boolean checkPassword(Context c, String input) {
        if (input == null) return false;
        String stored = prefs(c).getString(KEY_PASSWORD, DEFAULT_PASSWORD);
        if (stored != null && stored.startsWith("sha256$")) {
            String d = digest(input);
            return d != null && d.equals(stored);
        }
        boolean ok = input.equals(stored == null ? DEFAULT_PASSWORD : stored);
        if (ok) setPassword(c, input);
        return ok;
    }

    static boolean isDefaultPassword(Context c) {
        return checkPassword(c, DEFAULT_PASSWORD);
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
        // External privilege evidence wins ONLY when no known manager is driving this su session.
        // DF/GhostLock/GhostKey hand-off or a borrowed Stellar/Shizuku root shell is LKM mode when
        // the Root came from the escalation/late-load path itself. Once another mask manager is
        // detected on that same session, the jailbreak state must hand off to parasitic mode.
        if (info.externalBridge || info.externalEscalation) {
            return info.hasKnownManager() ? MODE_PARASITIC : MODE_LKM;
        }
        // A live `ksud debug info` report of lkm/late_load plus this session's own kernel Root,
        // with no known manager driving it, is the precise LKM signature. A flashed patched image
        // without LKM evidence stays "工作中".
        if ((info.lkm || info.lateLoad) && info.ownKernelRoot && !info.hasKnownManager()) {
            return MODE_LKM;
        }
        // "工作中" means our own kernel-level Root is active with no known manager driving the su
        // session. The kernelInstalled marker is set by in-app flashing; auto-heal it when live
        // probes prove own kernel Root so a fastboot-flashed image or cleared app data is still
        // recognized. Do not require the marker alone, and do not claim WORKING when an external
        // escalation or known manager is present.
        if (info.ownKernelRoot && !info.hasKnownManager()) {
            if (!kernelInstalled(c)) setKernelInstalled(c, true);
            return MODE_WORKING;
        }
        // If the local marker says our image was flashed into the active slot but the live probe
        // didn't classify as ownKernelRoot (e.g. ambiguous path hints), keep WORKING only when
        // there is no active backend/manager conflict and no external escalation.
        if (kernelInstalled(c) && !info.hasKnownManager() && !info.hasActiveBackend()) {
            return MODE_WORKING;
        }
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

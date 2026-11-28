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
    /** Root granted by an external escalation tool; outranks any installed manager label. */
    static final int MODE_JAILBREAK = 2;

    private static final String PREFS = "qingcheng_prefs";
    private static final String KEY_STEALTH = "stealth_enabled";
    private static final String KEY_PASSWORD = "stealth_password";
    private static final String KEY_KERNEL_INSTALLED = "kernel_root_installed";
    private static final String DEFAULT_PASSWORD = "qingcheng";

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

    /** Camouflage passwords are letters only; the default stays qingcheng. */
    static boolean validPassword(String p) {
        if (p == null || p.length() == 0) return false;
        for (int i = 0; i < p.length(); i++) {
            char ch = p.charAt(i);
            if ((ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z')) continue;
            return false;
        }
        return true;
    }

    static String password(Context c) {
        String p = prefs(c).getString(KEY_PASSWORD, DEFAULT_PASSWORD);
        return validPassword(p) ? p : DEFAULT_PASSWORD;
    }

    static boolean setPassword(Context c, String p) {
        if (p == null || p.length() == 0) {
            prefs(c).edit().remove(KEY_PASSWORD).apply();
            return true;
        }
        if (!validPassword(p)) return false;
        prefs(c).edit().putString(KEY_PASSWORD, p).apply();
        return true;
    }

    /**
     * Derive the operating mode from the live Root state. The mode is never chosen by the user:
     * "越狱模式" is a real detected state, while the "应用未安装" facade is an independent
     * camouflage toggle handled by {@link #isStealth(Context)}.
     */
    static int mode(Context c, RootManager.Info info) {
        if (info == null || !info.granted) return MODE_UNINSTALLED;
        // External privilege evidence always wins. A DF/GhostLock/GhostKey hand-off is jailbreak
        // mode even when a KSU Next / SukiSU / Magisk app is installed, because the Root in this
        // session came from the escalation tool, not from that manager. A real Stellar/Shizuku
        // root shell is equally definitive.
        if (info.externalBridge || info.externalEscalation) return MODE_JAILBREAK;
        // "工作中" needs all three at once: our patched image was flashed into the active slot,
        // a live kernel Root version probe (ksud for 5/6 系, apd/kpimg for 4 系), and no known
        // manager app driving this su session. Dropping any one of them lets an external root
        // masquerade as our own kernel Root.
        if (kernelInstalled(c) && info.ownKernelRoot && !info.hasKnownManager()) return MODE_WORKING;
        // A hidden/renamed manager still drives an active backend; do not mislabel it as jailbreak
        // just because its package is not in our canonical list.
        if (!info.hasActiveBackend()) return MODE_JAILBREAK;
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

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
    /** Temporary Root granted by an external escalation tool, without a known manager. */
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
        prefs(c).edit().putBoolean(KEY_STEALTH, on).apply();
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
        // Root borrowed from an external privilege tool is "越狱模式". A successful binder
        // channel is definitive; a /data/local/tmp su+ksud hand-off only counts when this session
        // actually executed it and no active local manager owns the su backend, so stale files
        // cannot override a normal KernelSU/Magisk/APatch grant.
        if (info.externalBridge || (info.externalEscalation && !info.hasKnownManager()))
            return MODE_JAILBREAK;
        // "工作中" requires evidence that this app's patched image owns the active ksud and no
        // third-party Manager app is driving it. A stale flash flag alone must never mask a
        // temporary Root supplied by an external escalation tool.
        if (kernelInstalled(c) && info.ownKernelRoot) return MODE_WORKING;
        if (!info.hasKnownManager()) return MODE_JAILBREAK;
        return MODE_PARASITIC;
    }

    static boolean kernelInstalled(Context c) {
        return prefs(c).getBoolean(KEY_KERNEL_INSTALLED, false);
    }

    static void setKernelInstalled(Context c, boolean installed) {
        prefs(c).edit().putBoolean(KEY_KERNEL_INSTALLED, installed).apply();
    }
}

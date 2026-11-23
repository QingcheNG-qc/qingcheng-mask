package com.qingcheng.mask;

import android.content.Context;
import android.content.SharedPreferences;

/** Application-level "fake KSU / jailbreak" camouflage state. */
final class StealthManager {

    static final int MODE_PARASITIC = 0;
    static final int MODE_WORKING = 1;
    static final int MODE_JAILBREAK = 2;

    private static final String PREFS = "qingcheng_prefs";
    private static final String KEY_STEALTH = "stealth_enabled";
    private static final String KEY_PASSWORD = "stealth_password";
    private static final String KEY_MODE = "mask_mode";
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

    static String password(Context c) {
        String p = prefs(c).getString(KEY_PASSWORD, DEFAULT_PASSWORD);
        return p == null || p.length() == 0 ? DEFAULT_PASSWORD : p;
    }

    static void setPassword(Context c, String p) {
        if (p == null || p.length() == 0) p = DEFAULT_PASSWORD;
        prefs(c).edit().putString(KEY_PASSWORD, p).apply();
    }

    /** Selected mask operating mode: parasitic / working / jailbreak. */
    static int mode(Context c) {
        int m = prefs(c).getInt(KEY_MODE, MODE_PARASITIC);
        return (m == MODE_WORKING || m == MODE_JAILBREAK) ? m : MODE_PARASITIC;
    }

    static void setMode(Context c, int mode) {
        if (mode != MODE_PARASITIC && mode != MODE_WORKING && mode != MODE_JAILBREAK) return;
        prefs(c).edit().putInt(KEY_MODE, mode).apply();
    }
}

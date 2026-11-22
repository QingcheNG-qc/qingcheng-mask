package com.qingcheng.mask;

import android.content.Context;
import android.content.SharedPreferences;

/** Application-level "fake KSU / jailbreak" camouflage state. */
final class StealthManager {

    static final String SECRET_CODE = "9527";
    private static final String PREFS = "qingcheng_prefs";
    private static final String KEY_STEALTH = "stealth_enabled";
    private static final String KEY_PASSWORD = "stealth_password";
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
}

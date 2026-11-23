package com.qingcheng.mask;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.CompoundButton;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

/** Shared dark "Qingcheng" visual language. */
final class AppUi {

    static final int BG = 0xFF0B0B12;
    static final int SURFACE = 0xFF15151F;
    static final int SURFACE_SOFT = 0xFF1D1D29;
    static final int LINE = 0xFF2A2A3A;
    static final int TEXT = 0xFFF2F0F7;
    static final int MUTED = 0xFF9A97AA;
    static final int FAINT = 0xFF6D6A7C;
    static final int ACCENT = 0xFFC7A6FF;
    static final int ACCENT_DEEP = 0xFF8B5CF6;
    static final int ACCENT_TINT = 0xFF2A2140;
    static final int PINK = 0xFFF0A6CA;
    static final int OK = 0xFF6EE7B7;
    static final int OK_TINT = 0xFF16342B;
    static final int WARN = 0xFFFBBF24;
    static final int WARN_TINT = 0xFF3A2E14;
    static final int DANGER = 0xFFFB7185;
    static final int DANGER_TINT = 0xFF3B1B24;
    static final int RIPPLE = 0x33FFFFFF;

    private AppUi() {
    }

    static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    static int stroke(Context c) {
        return Math.max(1, Math.round(c.getResources().getDisplayMetrics().density * 0.7f));
    }

    static void applyBars(Activity a) {
        Window w = a.getWindow();
        w.setStatusBarColor(BG);
        w.setNavigationBarColor(BG);
        int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE;
        w.getDecorView().setSystemUiVisibility(flags);
    }

    static GradientDrawable solid(Context c, int color, float radius, int border) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(c, radius));
        if (border != 0) d.setStroke(stroke(c), border);
        return d;
    }

    static GradientDrawable gradient(Context c, int[] colors, float radius, int border) {
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TL_BR, colors);
        d.setCornerRadius(dp(c, radius));
        if (border != 0) d.setStroke(stroke(c), border);
        return d;
    }

    static GradientDrawable pillBg(Context c, int color, float radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(c, radius));
        return d;
    }

    static RippleDrawable ripple(Context c, int fill, float radius, int border, int rippleColor) {
        return new RippleDrawable(ColorStateList.valueOf(rippleColor),
                solid(c, fill, radius, border), null);
    }

    static TextView text(Context c, CharSequence s, float size, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        t.setLineSpacing(dp(c, 2), 1f);
        t.setTypeface(Typeface.create(bold ? "sans-serif-medium" : "sans-serif", 0));
        return t;
    }

    static TextView title(Context c, CharSequence s) {
        TextView t = text(c, s, 23f, TEXT, true);
        t.setLetterSpacing(0.01f);
        return t;
    }

    static TextView section(Context c, CharSequence s) {
        TextView t = text(c, s, 12f, MUTED, true);
        t.setLetterSpacing(0.08f);
        return t;
    }

    static TextView hint(Context c, CharSequence s) {
        return text(c, s, 12f, MUTED, false);
    }

    static TextView pill(Context c, CharSequence s, int fg, int bg) {
        TextView t = text(c, s, 10f, fg, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(c, 9), dp(c, 4), dp(c, 9), dp(c, 4));
        t.setBackground(pillBg(c, bg, 20));
        return t;
    }

    static TextView action(Context c, CharSequence s, boolean primary) {
        TextView t = text(c, s, 13f, primary ? 0xFF171020 : TEXT, true);
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(dp(c, 44));
        t.setPadding(dp(c, 16), dp(c, 5), dp(c, 16), dp(c, 5));
        t.setBackground(ripple(c, primary ? ACCENT : SURFACE_SOFT, 14,
                primary ? 0 : LINE, RIPPLE));
        t.setClickable(true);
        t.setFocusable(true);
        if (Build.VERSION.SDK_INT >= 21) t.setElevation(primary ? dp(c, 2) : 0);
        return t;
    }

    static TextView smallAction(Context c, CharSequence s, int color) {
        TextView t = text(c, s, 12f, color, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(c, 11), dp(c, 6), dp(c, 11), dp(c, 6));
        t.setBackground(ripple(c, SURFACE_SOFT, 12, LINE, RIPPLE));
        t.setClickable(true);
        t.setFocusable(true);
        return t;
    }

    static TextView ghost(Context c, CharSequence s) {
        TextView t = text(c, s, 12f, ACCENT, true);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPadding(dp(c, 2), dp(c, 7), dp(c, 2), dp(c, 7));
        t.setClickable(true);
        t.setFocusable(true);
        return t;
    }

    /** KSU-style settings row: label + description on the left, real Switch on the right. */
    static LinearLayout toggleRow(Context c, CharSequence label, CharSequence sub,
                                  boolean checked, CompoundButton.OnCheckedChangeListener listener) {
        LinearLayout row = row(c);
        row.setPadding(0, dp(c, 6), 0, dp(c, 6));
        LinearLayout col = column(c);
        col.addView(text(c, label, 13f, TEXT, true));
        if (sub != null && sub.length() > 0) {
            col.addView(text(c, sub, 10f, FAINT, false),
                    margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT, 0, dp(c, 2), 0, 0));
        }
        row.addView(col, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        Switch sw = new Switch(c);
        sw.setChecked(checked);
        sw.setClickable(true);
        sw.setOnCheckedChangeListener(listener);
        row.addView(sw, margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(c, 12), 0, 0, 0));
        return row;
    }

    static LinearLayout card(Context c) {
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(c, 17), dp(c, 16), dp(c, 17), dp(c, 16));
        box.setBackground(solid(c, SURFACE, 20, LINE));
        return box;
    }

    static LinearLayout row(Context c) {
        LinearLayout r = new LinearLayout(c);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        return r;
    }

    static LinearLayout column(Context c) {
        LinearLayout r = new LinearLayout(c);
        r.setOrientation(LinearLayout.VERTICAL);
        return r;
    }

    static View divider(Context c) {
        View v = new View(c);
        v.setBackgroundColor(LINE);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, dp(c, 0.6f)));
        p.topMargin = dp(c, 12);
        p.bottomMargin = dp(c, 12);
        v.setLayoutParams(p);
        return v;
    }

    static void spacer(LinearLayout parent, int heightDp) {
        View v = new View(parent.getContext());
        v.setLayoutParams(new LinearLayout.LayoutParams(1, dp(parent.getContext(), heightDp)));
        parent.addView(v);
    }

    static LinearLayout.LayoutParams margins(int w, int h, int l, int t, int r, int b) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.setMargins(l, t, r, b);
        return p;
    }

    static ImageView avatar(Context c, int sizeDp) {
        ImageView iv = new ImageView(c);
        iv.setImageResource(R.drawable.ic_avatar);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(c, sizeDp), dp(c, sizeDp));
        iv.setLayoutParams(p);
        iv.setBackground(solid(c, SURFACE_SOFT, sizeDp / 2f, LINE));
        iv.setClipToOutline(true);
        return iv;
    }

    static ScrollView scroll(Activity a, View child) {
        ScrollView sv = new ScrollView(a);
        sv.setFillViewport(true);
        sv.setClipToPadding(false);
        sv.setVerticalScrollBarEnabled(false);
        sv.addView(child, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));
        return sv;
    }

    static LinearLayout page(Activity a) {
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(a, 18), dp(a, 16), dp(a, 18), dp(a, 28));
        return col;
    }

    static void add(LinearLayout parent, View child, int topDp) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        p.topMargin = dp(parent.getContext(), topDp);
        parent.addView(child, p);
    }

    static int stateColor(boolean ok) {
        return ok ? OK : WARN;
    }

    static String safe(String s) {
        return s == null ? "" : s.trim();
    }
}

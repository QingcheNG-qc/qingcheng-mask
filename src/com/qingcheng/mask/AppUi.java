package com.qingcheng.mask;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.CompoundButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

/**
 * Shared light "猫羽雫" visual language: white glass cards over the supplied cat background.
 * Purple was replaced by translucent blue/pink glass so the wallpaper stays visible.
 */
final class AppUi {

    /** Light paper background; the real wallpaper is drawn by {@link #background(View)}. */
    static final int BG = 0xFFF7F4F8;
    /** Transparent white glass: enough to lift text off the wallpaper, still shows the cat. */
    static final int SURFACE = 0x8FFFFFFF;
    /** Slightly denser glass for nested rows and small controls. */
    static final int SURFACE_SOFT = 0xA6FFFFFF;
    /** Hairline blue-grey outline, not a dark divider. */
    static final int LINE = 0x2A6B7FA6;
    static final int TEXT = 0xFF241F2C;
    static final int MUTED = 0xFF4F4757;
    static final int FAINT = 0xFF6E6576;
    /** Soft cat-blue, derived from the MIUI theme's #95d1ff accent. */
    static final int ACCENT = 0xFF6288CC;
    static final int ACCENT_DEEP = 0xFF3F5FA8;
    static final int ACCENT_TINT = 0x1A6288CC;
    static final int OK = 0xFF237C66;
    static final int OK_TINT = 0x1A237C66;
    static final int WARN = 0xFFC4881F;
    static final int WARN_TINT = 0x1AC4881F;
    static final int DANGER = 0xFFDE5C72;
    static final int DANGER_TINT = 0x1ADE5C72;
    static final int RIPPLE = 0x1A3F5FA8;

    private static boolean fontTried;
    private static Typeface cuteRegular;
    private static Typeface cuteBold;
    private static boolean sassyTried;
    private static Typeface sassy;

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
        w.setStatusBarColor(Color.TRANSPARENT);
        // API 24/25 ignore LIGHT_NAVIGATION_BAR; a near-white nav bar would hide white icons.
        w.setNavigationBarColor(Build.VERSION.SDK_INT >= 26
                ? Color.TRANSPARENT : 0xFF303040);
        int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN;
        if (Build.VERSION.SDK_INT >= 23) flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
        if (Build.VERSION.SDK_INT >= 26) flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        w.getDecorView().setSystemUiVisibility(flags);
    }

    /**
     * Center-crop the bundled wallpaper behind a root view. BitmapDrawable's CLAMP tile mode draws
     * the bitmap at its intrinsic pixel size pinned to the top-left, which is exactly the tearing
     * / stretching artifact reported on tall screens; never use it for a full-screen background.
     */
    static void background(View v) {
        Resources res = v.getResources();
        Bitmap custom = BackgroundManager.bitmap(v.getContext());
        Bitmap bm = custom;
        Drawable src = null;
        if (bm == null) {
            src = res.getDrawable(R.drawable.mask_page_bg, null);
            bm = src instanceof BitmapDrawable ? ((BitmapDrawable) src).getBitmap() : null;
        }
        Drawable wallpaper = bm != null ? new CenterCropDrawable(bm) : src;
        if (wallpaper == null) return;
        // A whisper of dark scrim lowers wallpaper brightness just enough to make the glass
        // cards float; the white veil then keeps the dark light-theme text readable on every page.
        GradientDrawable dim = new GradientDrawable();
        dim.setColor(0x12000000);
        GradientDrawable veil = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x14FFFFFF, 0x0AFFFFFF, 0x1AFFFFFF});
        v.setBackground(new LayerDrawable(new Drawable[]{wallpaper, dim, veil}));
    }

    /** Cover the whole view, preserve aspect ratio, crop the overflow around the centre. */
    private static final class CenterCropDrawable extends Drawable {
        private final Bitmap bitmap;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Matrix matrix = new Matrix();

        CenterCropDrawable(Bitmap b) {
            bitmap = b;
            paint.setFilterBitmap(true);
        }

        @Override
        public void onBoundsChange(Rect bounds) {
            super.onBoundsChange(bounds);
            int w = Math.max(1, bounds.width());
            int h = Math.max(1, bounds.height());
            float scale = Math.max((float) w / bitmap.getWidth(), (float) h / bitmap.getHeight());
            matrix.setScale(scale, scale);
            matrix.postTranslate((w - bitmap.getWidth() * scale) / 2f,
                    (h - bitmap.getHeight() * scale) / 2f);
        }

        @Override
        public void draw(Canvas canvas) {
            canvas.save();
            canvas.concat(matrix);
            canvas.drawBitmap(bitmap, 0f, 0f, paint);
            canvas.restore();
        }

        @Override public void setAlpha(int alpha) {
            paint.setAlpha(alpha);
            invalidateSelf();
        }

        @Override public void setColorFilter(ColorFilter cf) {
            paint.setColorFilter(cf);
            invalidateSelf();
        }

        @Override public int getOpacity() {
            return paint.getAlpha() == 255 ? PixelFormat.OPAQUE : PixelFormat.TRANSLUCENT;
        }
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

    static GradientDrawable glass(Context c, float radius, int border) {
        return gradient(c, new int[]{0x9EFFFFFF, 0x7CD4F0FF}, radius, border);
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

    /** Rounded, slightly playful CJK face shipped in assets/fonts/qc_cute.ttf. */
    private static Typeface font(Context c, boolean bold) {
        if (!fontTried) {
            fontTried = true;
            try {
                cuteRegular = Typeface.createFromAsset(c.getAssets(), "fonts/qc_cute.ttf");
            } catch (Exception ignored) {
                cuteRegular = null;
            }
            if (cuteRegular == null) cuteRegular = Typeface.DEFAULT;
            cuteBold = Typeface.create(cuteRegular, Typeface.BOLD);
        }
        return bold ? cuteBold : cuteRegular;
    }

    /**
     * Handwritten "傲娇" face for titles, badges and buttons. Body copy keeps the rounded font so
     * long technical descriptions stay readable; the attitude lives in the short labels and tone.
     */
    static Typeface sassy(Context c) {
        if (!sassyTried) {
            sassyTried = true;
            try {
                sassy = Typeface.createFromAsset(c.getAssets(), "fonts/qc_tsundere.ttf");
            } catch (Exception ignored) {
                sassy = null;
            }
            if (sassy == null) sassy = cuteRegular != null ? cuteRegular : Typeface.DEFAULT;
        }
        return sassy;
    }

    static TextView sassyText(Context c, CharSequence s, float size, int color) {
        TextView t = text(c, s, size, color, false);
        t.setTypeface(sassy(c));
        return t;
    }

    static TextView text(Context c, CharSequence s, float size, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        t.setLineSpacing(dp(c, 3), 1f);
        t.setTypeface(font(c, bold));
        return t;
    }

    static TextView title(Context c, CharSequence s) {
        TextView t = sassyText(c, s, 26f, TEXT);
        t.setLetterSpacing(0.01f);
        return t;
    }

    static TextView section(Context c, CharSequence s) {
        TextView t = sassyText(c, s, 14f, ACCENT_DEEP);
        t.setLetterSpacing(0.04f);
        return t;
    }

    static TextView hint(Context c, CharSequence s) {
        return text(c, s, 12f, MUTED, false);
    }

    static TextView pill(Context c, CharSequence s, int fg, int bg) {
        TextView t = sassyText(c, s, 12f, fg);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(c, 10), dp(c, 4), dp(c, 10), dp(c, 4));
        t.setBackground(pillBg(c, bg, 20));
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.setMaxWidth(dp(c, 124));
        return t;
    }

    static TextView action(Context c, CharSequence s, boolean primary) {
        TextView t = sassyText(c, s, 15f, primary ? Color.WHITE : TEXT);
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(dp(c, 44));
        t.setPadding(dp(c, 16), dp(c, 5), dp(c, 16), dp(c, 5));
        t.setBackground(ripple(c, primary ? ACCENT_DEEP : SURFACE_SOFT, 14,
                primary ? 0 : LINE, RIPPLE));
        t.setClickable(true);
        t.setFocusable(true);
        if (Build.VERSION.SDK_INT >= 21) t.setElevation(primary ? dp(c, 2) : 0);
        return t;
    }

    static TextView smallAction(Context c, CharSequence s, int color) {
        // Keep small text on glass above 4.5:1; ACCENT is reserved for tinted fills/icons.
        int fg = color == ACCENT ? ACCENT_DEEP : color;
        TextView t = sassyText(c, s, 14f, fg);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(c, 11), dp(c, 6), dp(c, 11), dp(c, 6));
        t.setBackground(ripple(c, SURFACE_SOFT, 12, LINE, RIPPLE));
        t.setClickable(true);
        t.setFocusable(true);
        return t;
    }

    static TextView ghost(Context c, CharSequence s) {
        TextView t = sassyText(c, s, 14f, ACCENT_DEEP);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPadding(dp(c, 2), dp(c, 7), dp(c, 2), dp(c, 7));
        t.setClickable(true);
        t.setFocusable(true);
        return t;
    }

    /** A settings row with a leading BL-availability badge and a real Switch. */
    static LinearLayout taggedToggleRow(Context c, CharSequence label, CharSequence sub,
                                        CharSequence badge, int badgeFg, int badgeBg,
                                        boolean checked, CompoundButton.OnCheckedChangeListener listener) {
        return taggedToggleRow(c, label, sub, badge, badgeFg, badgeBg, checked, listener, false);
    }

    /** Same row, with an optionally compact switch (used by the boot/reboot-related toggle). */
    static LinearLayout taggedToggleRow(Context c, CharSequence label, CharSequence sub,
                                        CharSequence badge, int badgeFg, int badgeBg,
                                        boolean checked, CompoundButton.OnCheckedChangeListener listener,
                                        boolean compactSwitch) {
        LinearLayout row = row(c);
        row.setPadding(0, dp(c, 6), 0, dp(c, 6));
        LinearLayout col = column(c);
        LinearLayout head = row(c);
        TextView labelView = text(c, label, 13.5f, TEXT, true);
        labelView.setSingleLine(true);
        labelView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        head.addView(labelView, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        if (badge != null && badge.length() > 0) {
            head.addView(pill(c, badge, badgeFg, badgeBg),
                    margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT, dp(c, 8), 0, 0, 0));
        }
        col.addView(head);
        if (sub != null && sub.length() > 0) {
            col.addView(text(c, sub, 10.5f, MUTED, false),
                    margins(LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT, 0, dp(c, 3), 0, 0));
        }
        row.addView(col, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        final Switch sw = new Switch(c);
        sw.setChecked(checked);
        sw.setClickable(true);
        sw.setOnCheckedChangeListener(listener);
        if (compactSwitch) {
            // Scaling shrinks the Switch's own hit box too. Draw it smaller but wrap it in an
            // unscaled 44dp touch target so it is easier to read without becoming hard to tap.
            sw.setScaleX(0.82f);
            sw.setScaleY(0.82f);
            sw.setClickable(false);
            LinearLayout touch = new LinearLayout(c);
            touch.setMinimumWidth(dp(c, 44));
            touch.setMinimumHeight(dp(c, 44));
            touch.setGravity(Gravity.CENTER);
            touch.setClickable(true);
            touch.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { sw.toggle(); }
            });
            touch.addView(sw);
            row.addView(touch, margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT, dp(c, 12), 0, 0, 0));
            return row;
        }
        row.addView(sw, margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(c, 12), 0, 0, 0));
        return row;
    }

    static LinearLayout card(Context c) {
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(c, 18), dp(c, 17), dp(c, 18), dp(c, 17));
        box.setBackground(glass(c, 22, LINE));
        if (Build.VERSION.SDK_INT >= 21) box.setElevation(dp(c, 3));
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

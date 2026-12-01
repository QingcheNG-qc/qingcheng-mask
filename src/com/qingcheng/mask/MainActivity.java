package com.qingcheng.mask;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputFilter;
import android.text.InputType;
import android.text.Spanned;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.List;
import java.util.Locale;

/** Qingcheng: a manager/hide studio for existing kernel-level root backends. */
public class MainActivity extends Activity {

    private static final int REQ_ZIP = 4101;
    private static final int REQ_ICON = 4102;
    private static final int REQ_BOOT = 4103;
    private static final int REQ_KO = 4104;

    static final int TAB_MASK = 0;
    static final int TAB_MODULES = 1;
    static final int TAB_FUNCTIONS = 2;
    static final int TAB_SETTINGS = 3;
    static final int TAB_SUPERUSER = 4;
    private static final int TAB_COUNT = 5;

    /** Official Ommega Releases page. Never bundled in the cloud repo or fetched by the App. */
    static final String OMMEGA_RELEASES = "https://github.com/jiyin004-jpg/ommega/releases";

    interface Page {
        View build();

        void refresh();
    }

    interface ZipCallback {
        void onFile(File file);
    }

    /** Runtime .ko picker callback; the file is copied to app cache before any su call. */
    interface KoCallback {
        void onFile(File file);
    }

    /** File picker callback that also reports the user-visible source filename. */
    interface BootCallback {
        void onFile(File file, String sourceName);
    }

    interface ImageCallback {
        void onImage(InputStream in);
    }

    interface ProgressHandle {
        void setMessage(String message);

        void dismiss();
    }

    // Must be created after Activity.attach(): calling getApplicationContext() from a
    // field initializer happens during construction and throws NPE on mBase.
    RootManager rootManager;
    RootManager.Info rootInfo;
    boolean rootLoading;
    int currentMode = StealthManager.MODE_UNINSTALLED;
    int tab = -1;

    private FrameLayout stage;
    private LinearLayout nav;
    private View backgroundRoot;
    private final TextView[] navIcons = new TextView[TAB_COUNT];
    private final TextView[] navLabels = new TextView[TAB_COUNT];
    private final Page[] pages = new Page[TAB_COUNT];
    private final View[] pageViews = new View[TAB_COUNT];

    private ZipCallback zipCallback;
    private KoCallback koCallback;
    private BootCallback bootCallback;
    private ImageCallback imageCallback;
    private boolean installingCloud;
    private UpdateManager.Info pendingUpdate;
    private boolean fakeGate;
    private int unlockTaps;
    private long lastUnlockTap;

    private static final InputFilter[] LETTERS_ONLY = new InputFilter[]{new InputFilter() {
        @Override
        public CharSequence filter(CharSequence source, int start, int end,
                                   Spanned dest, int dstart, int dend) {
            for (int i = start; i < end; i++) {
                char ch = source.charAt(i);
                if ((ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z')) continue;
                return "";
            }
            return null;
        }
    }};

    private static final InputFilter[] ALNUM_ONLY = new InputFilter[]{new InputFilter() {
        @Override
        public CharSequence filter(CharSequence source, int start, int end,
                                   Spanned dest, int dstart, int dend) {
            for (int i = start; i < end; i++) {
                char ch = source.charAt(i);
                boolean alnum = (ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z')
                        || (ch >= '0' && ch <= '9');
                if (!alnum) return "";
            }
            return null;
        }
    }};

    private boolean modeKnown;
    private boolean rootPending;
    private long lastRootDetectAt;
    /** Stale Root detections must never overwrite a newer one (same pattern as SettingsPage). */
    private long detectGeneration;
    /** A confirmed LKM state needs two consecutive failures before it drops to "未安装". */
    private int consecutiveLostRoot;
    /** Pending-reboot rechecks are bounded: late mounts need a retry, but never a toast storm. */
    private boolean hideRecheckDone;
    private int hideRecheckAttempts;
    private long lastHideRecheckAt;

    private static final String[] NAV_ICONS = new String[]{"◆", "▤", "◈", "⚙", "盾"};
    private static final String[] NAV_LABELS = new String[]{"面具", "模块", "功能", "设置", "超级用户"};

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        rootManager = new RootManager(getApplicationContext());
        RootSignalBus.attach(this);
        AppUi.applyBars(this);
        route();
        if (!StealthManager.isStealth(this)) {
            RootManager.Info cached = RootSignalBus.cached();
            if (cached != null) {
                rootInfo = cached;
                rootLoading = false;
                lastRootDetectAt = System.currentTimeMillis();
                applyDetectedMode(cached);
                RootSignalBus.invalidate();
            }
            // Boot-time background probe already confirmed this mode. Show it immediately so
            // opening the mask never flashes "未安装" while su runs again; reloadRoot() below
            // still re-detects and corrects it, so this hint is never treated as final evidence.
            int seeded = RootSignalBus.seedMode(this);
            if (seeded >= 0 && !modeKnown) {
                currentMode = seeded;
                modeKnown = true;
                LogStore.add(this, "沿用开机后台确认的模式，正在重新核实 Root。");
            }
            reloadRoot();
            scheduleEarlyRecheck(); // alias hand-off may grant Root a moment after launch
            autoCheckUpdate(); // silent background check; only prompts when a newer release exists
            recheckPendingHide(); // verify the previous marker write against the detection view
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        // singleTask re-launch must not rebuild the UI. The cached page views are still attached
        // to the previous stage, so re-adding them throws "child already has a parent".
        boolean stealth = StealthManager.isStealth(this);
        if (stealth != fakeGate) route();
        if (!stealth) reloadRoot();
    }

    @Override
    protected void onResume() {
        super.onResume();
        RootSignalBus.attach(this);
        boolean stealth = StealthManager.isStealth(this);
        if (stealth != fakeGate) route();
        // No periodic poll: a grant arrives as a broadcast. This resume check is only a
        // safety net for tools that grant Root without emitting any signal.
        if (!stealth && (rootInfo == null || !rootInfo.granted
                || System.currentTimeMillis() - lastRootDetectAt > 60_000L)) reloadRoot();
        // Returning from the install-permission screen must resume the pending download;
        // otherwise granting permission leaves the update stuck at the dialog.
        if (!stealth && !hideRecheckDone && HideManager.pendingReboot(this)
                && rootInfo != null && rootInfo.granted) recheckPendingHide();
        if (!stealth && pendingUpdate != null
                && (android.os.Build.VERSION.SDK_INT < 26
                    || getPackageManager().canRequestPackageInstalls())) {
            UpdateManager.Info pending = pendingUpdate;
            pendingUpdate = null;
            startUpdateDownload(pending);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        RootSignalBus.detach(this);
    }

    @Override
    protected void onDestroy() {
        RootSignalBus.detach(this);
        super.onDestroy();
    }

    /** Invoked by the manifest receiver when an external tool reports a Root grant. */
    void onRootSignal() {
        if (StealthManager.isStealth(this)) return;
        LogStore.add(this, "收到提权信号，正在复检 Root 状态");
        reloadRoot();
    }

    @Override
    public void onBackPressed() {
        if (fakeGate) {
            moveTaskToBack(true);
            return;
        }
        if (tab > 0) {
            switchTab(TAB_MASK);
            return;
        }
        super.onBackPressed();
    }

    private void route() {
        if (StealthManager.isStealth(this)) {
            // Never leave a dialog floating above the fake "app not installed" gate.
            try {
                for (AlertDialog d : progressDialogs) if (d.isShowing()) d.dismiss();
                progressDialogs.clear();
                for (AlertDialog d : overlayDialogs) if (d.isShowing()) d.dismiss();
                overlayDialogs.clear();
            } catch (Exception ignored) {
            }
            updateCancelToken++; // invalidate any in-flight update download/install callback
            showFakeGate();
        } else {
            showMain();
        }
    }

    private void showMain() {
        fakeGate = false;
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setFitsSystemWindows(true);
        AppUi.background(root);
        backgroundRoot = root;

        stage = new FrameLayout(this);
        LinearLayout.LayoutParams stageLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        root.addView(stage, stageLp);

        nav = buildNav();
        LinearLayout.LayoutParams navLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, AppUi.dp(this, 62));
        navLp.setMargins(AppUi.dp(this, 12), AppUi.dp(this, 6),
                AppUi.dp(this, 12), AppUi.dp(this, 10));
        root.addView(nav, navLp);

        setContentView(root);
        if (tab < 0) tab = 0;
        switchTab(tab);
        // The first launch may have been in stealth mode, where Root detection is skipped.
        // Detect it as soon as the real UI is shown so no page stays stuck on "未授权".
        if (rootInfo == null && !rootLoading) reloadRoot();
    }

    private LinearLayout buildNav() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(AppUi.dp(this, 8), AppUi.dp(this, 6),
                AppUi.dp(this, 8), AppUi.dp(this, 6));
        // Floating 7ksu-style dock: the same translucent glass as the cards, lifted off the
        // wallpaper with margins and a stronger shadow so the base looks suspended.
        bar.setBackground(AppUi.gradient(this, new int[]{0x7AFFFFFF, 0x55D4F0FF}, 22, AppUi.LINE));
        bar.setElevation(AppUi.dp(this, 18));

        for (int i = 0; i < NAV_ICONS.length; i++) {
            final int index = i;
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER);
            item.setClickable(true);
            item.setFocusable(true);
            item.setBackground(AppUi.ripple(this, Color.TRANSPARENT, 16, 0, AppUi.RIPPLE));

            TextView icon = AppUi.text(this, NAV_ICONS[i], 17f, AppUi.FAINT, false);
            icon.setGravity(Gravity.CENTER);
            TextView label = AppUi.text(this, NAV_LABELS[i], 10f, AppUi.FAINT, true);
            label.setGravity(Gravity.CENTER);
            item.addView(icon);
            item.addView(label, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(this, 2), 0, 0));
            item.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    switchTab(index);
                }
            });
            navIcons[i] = icon;
            navLabels[i] = label;
            bar.addView(item, new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.MATCH_PARENT, 1f));
        }
        return bar;
    }

    void switchTab(int index) {
        if (index < 0 || index >= NAV_ICONS.length || stage == null) return;
        tab = index;
        for (int i = 0; i < NAV_ICONS.length; i++) {
            int color = i == index ? AppUi.ACCENT_DEEP : AppUi.FAINT;
            if (navIcons[i] != null) navIcons[i].setTextColor(color);
            if (navLabels[i] != null) navLabels[i].setTextColor(color);
        }
        Page page = pages[index];
        if (page == null) {
            page = createPage(index);
            pages[index] = page;
        }
        // Reuse the built view: rebuilding detached page roots loses in-page state such as the
        // 功能 page's selected sub-tab, and repeatedly re-parenting child views is fragile.
        View v = pageViews[index];
        if (v == null) {
            v = page.build();
            pageViews[index] = v;
        }
        // A cached root may still be attached to a previous stage (singleTask re-launch or
        // returning from the fake gate). Detach it first or addView throws IllegalStateException.
        android.view.ViewParent oldParent = v.getParent();
        if (oldParent instanceof android.view.ViewGroup) {
            ((android.view.ViewGroup) oldParent).removeView(v);
        }
        stage.removeAllViews();
        stage.addView(v, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        page.refresh();
    }

    /** Open the Functions page and select a sub-tab (0 = one-tap hide, 1 = self-check). */
    void openFunctions(int subTab) {
        switchTab(TAB_FUNCTIONS);
        Page p = pages[TAB_FUNCTIONS];
        if (p instanceof FunctionsPage) ((FunctionsPage) p).focus(subTab);
    }

    /** Trigger the existing one-tap hide configuration pipeline from the mask page. */
    void runOneTapHide() {
        switchTab(TAB_FUNCTIONS);
        Page p = pages[TAB_FUNCTIONS];
        if (p instanceof FunctionsPage) ((FunctionsPage) p).runHide();
    }

    private Page createPage(int index) {
        switch (index) {
            case TAB_MODULES:
                return new ModulesPage(this);
            case TAB_FUNCTIONS:
                return new FunctionsPage(this);
            case TAB_SETTINGS:
                return new SettingsPage(this);
            case TAB_SUPERUSER:
                return new SuperUserPage(this);
            default:
                return new MaskPage(this);
        }
    }

    /** Single-flight detection; a grant arriving mid-check schedules one trailing re-check. */
    void reloadRoot() {
        if (StealthManager.isStealth(this)) return;
        if (rootLoading) {
            rootPending = true;
            return;
        }
        final long gen = ++detectGeneration;
        rootLoading = true;
        refreshVisible();
        runBg(new Runnable() {
            @Override
            public void run() {
                final RootManager.Info info = rootManager.detect();
                RootSignalBus.saveModeSeed(getApplicationContext(), info);
                post(new Runnable() {
                    @Override
                    public void run() {
                        // A slower earlier detection must not overwrite the result of a newer one.
                        // The newer detection owns rootLoading/rootPending and will clear them.
                        if (gen != detectGeneration) return;
                        if (!alive() || StealthManager.isStealth(MainActivity.this)) {
                            rootLoading = false;
                            return;
                        }
                        rootInfo = info;
                        rootLoading = false;
                        lastRootDetectAt = System.currentTimeMillis();
                        if (info.granted) {
                            LogStore.add(MainActivity.this, "Root 检测：" + info.backend
                                    + " / su=" + info.suExec + " / 内核 "
                                    + info.kernelShort + " / " + info.kernelKmi);
                            // v1.0.23 forced umount_modules=1; correct it once in the background
                            // so "modules open" is not just a preference on upgraded devices.
                            runBg(new Runnable() {
                                @Override public void run() {
                                    String note = HideManager.reconcileKsuModulesOpen(
                                            getApplicationContext(), info);
                                    if (!note.isEmpty()) LogStore.add(MainActivity.this, note);
                                }
                            });
                        } else {
                            String why = info.error.isEmpty()
                                    ? "su 会话未返回完整结果（检查授权或 su 路径）" : info.error;
                            if (why.length() > 300) why = why.substring(0, 300);
                            LogStore.add(MainActivity.this, "Root 检测失败：su=" + info.suExec
                                    + " · " + info.suProbe + " · " + why);
                        }
                        applyDetectedMode(info);
                        refreshVisible();
                        // Root may arrive after onResume (stealth unlock, escalation broadcast).
                        // Re-arm the pending-hide recheck here so the stealth gate can't swallow it.
                        if (info.granted && HideManager.pendingReboot(MainActivity.this)) {
                            recheckPendingHide();
                        }
                        if (rootPending) {
                            rootPending = false;
                            reloadRoot(); // a signal arrived while the previous su was running
                        }
                    }
                });
            }
        });
    }

    /** An escalation tool may grant Root only after its alias launches us; retry once shortly. */
    private void scheduleEarlyRecheck() {
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(new Runnable() {
            @Override public void run() {
                if (!alive() || StealthManager.isStealth(MainActivity.this)) return;
                if (rootInfo == null || !rootInfo.granted) reloadRoot();
            }
        }, 1200L);
    }

    private void refreshVisible() {
        if (tab >= 0 && tab < pages.length && pages[tab] != null) {
            pages[tab].refresh();
        }
    }

    void refreshPage(int index) {
        if (index >= 0 && index < pages.length && pages[index] != null) {
            pages[index].refresh();
        }
    }

    RootManager.Info root() {
        return rootInfo;
    }

    boolean rootLoading() {
        return rootLoading;
    }

    /** Mode is derived from Root state, never from a user toggle. */
    int currentMaskMode() {
        return currentMode;
    }

    private void applyDetectedMode(RootManager.Info info) {
        int next = StealthManager.mode(this, info);
        // A known external manager driving this same su session is a decisive hand-off:
        // jailbreak/LKM mode must become parasitic immediately, not after a two-strike grace.
        boolean managerHandoff = next == StealthManager.MODE_PARASITIC
                && info != null && info.hasKnownManager();
        // A transient su/Binder failure right after an external grant must not immediately
        // undo a confirmed LKM state (to 未安装, 寄生 or 工作中). Require two consecutive
        // differing detections before leaving the LKM state.
        if (modeKnown && currentMode == StealthManager.MODE_LKM
                && next != StealthManager.MODE_LKM && !managerHandoff) {
            if (++consecutiveLostRoot < 2) return;
        } else {
            consecutiveLostRoot = 0;
        }
        if (modeKnown && next == currentMode) return;
        boolean firstDetection = !modeKnown;
        currentMode = next;
        modeKnown = true;
        String label = modeLabel(next);
        LogStore.add(this, "模式自动检测：" + label);
        if (!firstDetection && !StealthManager.isStealth(this) && stage != null) {
            // An external escalation tool can grant Root while the app is open. Bring the
            // mask home forward so the state change is immediately visible.
            if (tab != TAB_MASK) switchTab(TAB_MASK);
            else refreshVisible();
            toast("哼，已自动帮你切到" + label + "，别谢我。");
        } else {
            refreshVisible();
        }
    }

    private static String modeLabel(int mode) {
        if (mode == StealthManager.MODE_PARASITIC) return "你的身体可是本小姐的了哦";
        if (mode == StealthManager.MODE_WORKING) return "乖，内核已经被本小姐收服了";
        if (mode == StealthManager.MODE_LKM) return "哼，借你的内核用一用罢了";
        return "哼，还不奉上内核给本小姐";
    }

    void toast(String text) {
        if (fakeGate || StealthManager.isStealth(this)) return;
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
    }

    /** Only for the fake-gate unlock flow; normal background toasts stay hidden in camouflage. */
    private void gateToast(String text) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
    }

    void runBg(Runnable r) {
        Thread t = new Thread(r, "qingcheng-bg");
        t.setDaemon(true);
        t.start();
    }

    void post(Runnable r) {
        runOnUiThread(r);
    }

    // ------------------------------------------------------------------
    // Stealth / fake-KSU camouflage facade
    // ------------------------------------------------------------------

    private void showFakeGate() {
        fakeGate = true;
        if (stage != null) stage.removeAllViews();
        // The whole content view is replaced here. Drop cached page roots AND page objects so
        // unlocking rebuilds everything instead of re-adding children parented to the old stage.
        for (int i = 0; i < pages.length; i++) {
            pages[i] = null;
            pageViews[i] = null;
            navIcons[i] = null;
            navLabels[i] = null;
        }
        tab = -1;
        stage = null;
        nav = null;
        unlockTaps = 0;
        lastUnlockTap = 0L;

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setPadding(AppUi.dp(this, 34), AppUi.dp(this, 34),
                AppUi.dp(this, 34), AppUi.dp(this, 34));
        AppUi.background(root);
        backgroundRoot = root;

        ImageView icon = AppUi.avatar(this, 78);
        icon.setAlpha(0.66f);
        root.addView(icon);

        TextView title = AppUi.text(this, "应用未安装", 25f, AppUi.TEXT, true);
        title.setGravity(Gravity.CENTER);
        root.addView(title, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(this, 24), 0, 0));

        TextView body = AppUi.text(this,
                "此应用已被系统停用，或安装包不完整。\n请从系统设置中确认应用状态。",
                13f, AppUi.MUTED, false);
        body.setGravity(Gravity.CENTER);
        body.setLineSpacing(AppUi.dp(this, 5), 1f);
        root.addView(body, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(this, 12), 0, 0));

        TextView code = AppUi.text(this, "错误代码：INSTALL_FAILED_INVALID_APK", 10f, AppUi.FAINT, false);
        code.setGravity(Gravity.CENTER);
        root.addView(code, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(this, 30), 0, 0));

        TextView footer = AppUi.text(this, "系统组件", 9f, AppUi.FAINT, false);
        footer.setGravity(Gravity.CENTER);
        root.addView(footer, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(this, 64), 0, 0));

        View.OnClickListener listener = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                long now = System.currentTimeMillis();
                if (now - lastUnlockTap > 4000L) unlockTaps = 0;
                lastUnlockTap = now;
                unlockTaps++;
                if (unlockTaps >= 7) {
                    unlockTaps = 0;
                    askPassword();
                }
            }
        };
        root.setOnClickListener(listener);
        icon.setOnClickListener(listener);
        title.setOnClickListener(listener);
        body.setOnClickListener(listener);
        footer.setOnClickListener(listener);

        setContentView(root);
    }

    private void askPassword() {
        if (StealthManager.locked(this)) {
            gateToast("笨蛋，试太多次啦，30 秒后再说。");
            return;
        }
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(AppUi.dp(this, 22), AppUi.dp(this, 18),
                AppUi.dp(this, 22), AppUi.dp(this, 8));
        TextView hint = AppUi.hint(this, "哼，输入伪装密码才能恢复倾城。密码只有字母，想改就去设置页，笨蛋。");
        box.addView(hint);
        final EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        input.setFilters(LETTERS_ONLY);
        input.setHint("伪装密码（仅字母）");
        input.setTextColor(AppUi.TEXT);
        input.setHintTextColor(AppUi.FAINT);
        input.setBackground(AppUi.solid(this, AppUi.SURFACE_SOFT, 12, AppUi.LINE));
        input.setPadding(AppUi.dp(this, 12), AppUi.dp(this, 10),
                AppUi.dp(this, 12), AppUi.dp(this, 10));
        box.addView(input, AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(this, 14), 0, 0));

        AlertDialog d = new AlertDialog.Builder(this, R.style.QcDialog)
                .setTitle("哼，恢复倾城")
                .setView(box)
                .setNegativeButton("算了", null)
                .setPositiveButton("解锁", null)
                .create();
        d.setOnShowListener(new DialogInterface.OnShowListener() {
            @Override
            public void onShow(DialogInterface dialog) {
                final AlertDialog ad = (AlertDialog) dialog;
                ad.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        String pwd = input.getText().toString();
                        if (StealthManager.checkPassword(MainActivity.this, pwd)) {
                            StealthManager.clearFailures(MainActivity.this);
                            StealthManager.setStealth(MainActivity.this, false);
                            RootSignalBus.invalidate();
                            LogStore.add(MainActivity.this, "伪装模式已通过密码关闭");
                            ad.dismiss();
                            gateToast("哼，伪装关掉了，快谢谢本小姐。");
                            showMain();
                            if (!rootLoading) reloadRoot();
                        } else if (StealthManager.recordFailure(MainActivity.this)) {
                            ad.dismiss();
                            gateToast("笨蛋，错了太多次，30 秒后再来。");
                        } else {
                            gateToast("哼，密码错啦，笨蛋。");
                        }
                    }
                });
            }
        });
        // This dialog is intentionally allowed above the fake gate; still track it so a
        // later route/dismiss pass never leaves a stale window behind.
        trackDialog(d);
        d.show();
        try {
            d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        } catch (Exception ignored) {
        }
    }

    void enableStealth() {
        StealthManager.setStealth(this, true);
        LogStore.add(this, "伪装模式已开启（应用未安装）");
        route(); // also dismisses any dialog that could float above the fake gate
    }

    void disableStealth() {
        StealthManager.setStealth(this, false);
        RootSignalBus.invalidate();
        showMain();
        if (!rootLoading) reloadRoot();
    }

    void changeStealthPassword() {
        final EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        input.setFilters(LETTERS_ONLY);
        input.setHint("新密码（仅字母，留空不修改）");
        input.setTextColor(AppUi.TEXT);
        input.setHintTextColor(AppUi.FAINT);
        input.setBackground(AppUi.solid(this, AppUi.SURFACE_SOFT, 12, AppUi.LINE));
        input.setPadding(AppUi.dp(this, 12), AppUi.dp(this, 10),
                AppUi.dp(this, 12), AppUi.dp(this, 10));
        AlertDialog d = new AlertDialog.Builder(this, R.style.QcDialog)
                .setTitle("哼，设置伪装密码")
                .setView(input)
                .setNegativeButton("哼，算了", null)
                .setPositiveButton("哼，保存", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        String p = input.getText().toString().trim();
                        if (p.length() == 0) {
                            toast("哼，没填新密码，旧密码不变。");
                            return;
                        }
                        if (!StealthManager.setPassword(MainActivity.this, p)) {
                            toast("笨蛋，伪装密码只能用 A-Z / a-z / 0-9，且至少 4 位");
                            return;
                        }
                        toast("qingcheng".equals(p)
                                ? "哼，改好了；但默认密码太好猜，本小姐劝你换一个。"
                                : "哼，伪装密码改好了，笨蛋。");
                    }
                }).create();
        trackAndShow(d);
    }

    /** Local-only KernelPatch key override for the KPM control path. */
    void changeKpSuperKey() {
        final EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        input.setFilters(ALNUM_ONLY);
        input.setHint("KernelPatch SuperKey（8-63 位字母或数字，留空恢复默认）");
        input.setTextColor(AppUi.TEXT);
        input.setHintTextColor(AppUi.FAINT);
        input.setBackground(AppUi.solid(this, AppUi.SURFACE_SOFT, 12, AppUi.LINE));
        input.setPadding(AppUi.dp(this, 12), AppUi.dp(this, 10),
                AppUi.dp(this, 12), AppUi.dp(this, 10));
        AlertDialog d = new AlertDialog.Builder(this, R.style.QcDialog)
                .setTitle("哼，KPM SuperKey")
                .setMessage("KPM status 回读与倾城自身修补 boot 都使用这里配置的 key；"
                        + "未设置时使用内置默认值。只保存在本 App 私有目录，不回显、不上传。")
                .setView(input)
                .setNegativeButton("哼，算了", null)
                .setPositiveButton("哼，保存", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        String v = input.getText().toString().trim();
                        if (!PatchEngine.setSuperkey(MainActivity.this, v)) {
                            toast("笨蛋，SuperKey 只能是 8-63 位字母或数字");
                            return;
                        }
                        toast(v.isEmpty() ? "哼，已恢复倾城默认 SuperKey。"
                                : "哼，KPM SuperKey 已本地保存。");
                    }
                }).create();
        trackAndShow(d);
    }

    // ------------------------------------------------------------------
    // File picking and module installation
    // ------------------------------------------------------------------

    void pickModuleZip(ZipCallback cb) {
        zipCallback = cb;
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        try {
            startActivityForResult(i, REQ_ZIP);
        } catch (Exception e) {
            toast("哼，没有可用的文件选择器");
        }
    }

    /** Pick a kernel module for the LKM runtime loader. */
    void pickKo(KoCallback cb) {
        koCallback = cb;
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        try {
            startActivityForResult(i, REQ_KO);
        } catch (Exception e) {
            koCallback = null;
            toast("哼，没有可用的文件选择器");
        }
    }

    /** Pick a stock boot.img for the on-device KernelPatch engine. */
    void pickBootImg(BootCallback cb) {
        bootCallback = cb;
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        try {
            startActivityForResult(i, REQ_BOOT);
        } catch (Exception e) {
            toast("哼，没有可用的文件选择器");
        }
    }

    void pickImage(ImageCallback cb) {
        imageCallback = cb;
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("image/*");
        try {
            startActivityForResult(i, REQ_ICON);
        } catch (Exception e) {
            toast("哼，没有可用的图片选择器");
        }
    }

    void pickModuleIcon(ImageCallback cb) {
        pickImage(cb);
    }

    /** Rebind the current root so a newly picked/reset background appears immediately. */
    void refreshBackground() {
        if (backgroundRoot != null) AppUi.background(backgroundRoot);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) {
            // Clear pending callbacks on cancel too, otherwise a stale callback can fire later.
            zipCallback = null;
            koCallback = null;
            bootCallback = null;
            imageCallback = null;
            return;
        }
        final Uri uri = data.getData();
        if (requestCode == REQ_ZIP) {
            final ZipCallback cb = zipCallback;
            zipCallback = null;
            if (cb == null) return;
            final ProgressHandle ph = showProgress("准备模块", "正在读取安装包…");
            runBg(new Runnable() {
                @Override
                public void run() {
                    File f = null;
                    try {
                        f = File.createTempFile("picked_module_", ".zip", getCacheDir());
                        copyUri(uri, f);
                        ph.dismiss();
                        if (cb != null) {
                            final File file = f;
                            post(new Runnable() {
                                @Override
                                public void run() {
                                    cb.onFile(file);
                                }
                            });
                        }
                    } catch (final Exception e) {
                        if (f != null) f.delete();
                        ph.dismiss();
                        post(new Runnable() {
                            @Override
                            public void run() {
                                showText("笨蛋，读取失败", e.getMessage() == null ? "哼，读不到这个文件" : e.getMessage());
                            }
                        });
                    }
                }
            });
        } else if (requestCode == REQ_KO) {
            final KoCallback cb = koCallback;
            koCallback = null;
            if (cb == null) return;
            final String sourceName = displayName(uri);
            if (sourceName == null || !sourceName.toLowerCase(Locale.ROOT).endsWith(".ko")) {
                showText("哼，文件不对", "只接受 .ko 内核模块文件，别拿别的东西糊弄本小姐。");
                return;
            }
            final ProgressHandle ph = showProgress("准备 .ko", "正在读取 " + sourceName + "…");
            runBg(new Runnable() {
                @Override
                public void run() {
                    File f = null;
                    try {
                        f = File.createTempFile("picked_ko_", ".ko", getCacheDir());
                        copyUri(uri, f);
                        ph.dismiss();
                        final File file = f;
                        post(new Runnable() {
                            @Override public void run() { cb.onFile(file); }
                        });
                    } catch (final Exception e) {
                        if (f != null) f.delete();
                        ph.dismiss();
                        post(new Runnable() {
                            @Override public void run() {
                                showText("笨蛋，读取失败",
                                        e.getMessage() == null ? "无法读取 .ko" : e.getMessage());
                            }
                        });
                    }
                }
            });
        } else if (requestCode == REQ_BOOT) {
            final BootCallback cb = bootCallback;
            bootCallback = null;
            if (cb == null) return;
            final String sourceName = displayName(uri);
            final ProgressHandle ph = showProgress("准备镜像",
                    "正在读取 " + (sourceName == null ? "镜像" : sourceName) + "…");
            runBg(new Runnable() {
                @Override
                public void run() {
                    File f = null;
                    try {
                        f = File.createTempFile("picked_boot_", ".img", getCacheDir());
                        copyUri(uri, f);
                        ph.dismiss();
                        final File file = f;
                        post(new Runnable() {
                            @Override
                            public void run() {
                                cb.onFile(file, sourceName);
                            }
                        });
                    } catch (final Exception e) {
                        if (f != null) f.delete();
                        ph.dismiss();
                        post(new Runnable() {
                            @Override
                            public void run() {
                                showText("笨蛋，读取失败",
                                        e.getMessage() == null ? "无法读取 boot.img" : e.getMessage());
                            }
                        });
                    }
                }
            });
        } else if (requestCode == REQ_ICON) {
            final ImageCallback cb = imageCallback;
            imageCallback = null;
            if (cb == null) return;
            // A slow content provider must never block the main thread. The callback takes
            // ownership of the stream and closes it after saving.
            final Uri picked = uri;
            runBg(new Runnable() {
                @Override
                public void run() {
                    InputStream in = null;
                    try {
                        in = getContentResolver().openInputStream(picked);
                        if (in == null) throw new Exception("图片内容为空");
                        cb.onImage(in);
                    } catch (final Exception e) {
                        post(new Runnable() {
                            @Override public void run() {
                                toast("笨蛋，图片读取失败："
                                        + (e.getMessage() == null ? "未知错误" : e.getMessage()));
                            }
                        });
                    } finally {
                        if (in != null) {
                            try { in.close(); } catch (Exception ignored) { }
                        }
                    }
                }
            });
        }
    }

    /** Best-effort display name from a content Uri, used to identify boot vs init_boot. */
    private String displayName(Uri uri) {
        try {
            android.database.Cursor c = getContentResolver().query(uri, null, null, null, null);
            if (c != null) {
                try {
                    int idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME);
                    if (idx >= 0 && c.moveToFirst()) {
                        String n = c.getString(idx);
                        if (n != null && !n.isEmpty()) return n;
                    }
                } finally {
                    c.close();
                }
            }
        } catch (Exception ignored) {
        }
        // Never fabricate a trustworthy-looking name: an unknown image must be forced
        // through the partition picker instead of silently assumed to be boot.
        String last = uri.getLastPathSegment();
        return last == null || last.isEmpty() ? null : last;
    }

    /** Hard cap so a hostile/huge Uri cannot fill the cache partition. */
    private static final long MAX_URI_BYTES = 512L * 1024 * 1024;

    private void copyUri(Uri uri, File out) throws Exception {
        InputStream in = getContentResolver().openInputStream(uri);
        if (in == null) throw new Exception("无法打开文件");
        boolean ok = false;
        try {
            FileOutputStream fos = new FileOutputStream(out);
            try {
                byte[] buf = new byte[16384];
                int n;
                long total = 0L;
                while ((n = in.read(buf)) > 0) {
                    total += n;
                    if (total > MAX_URI_BYTES) {
                        throw new Exception("文件超过 512 MB 上限，已拒绝读取");
                    }
                    fos.write(buf, 0, n);
                }
                fos.flush();
                ok = true;
            } finally {
                fos.close();
            }
        } finally {
            in.close();
            if (!ok) out.delete(); // never leave a truncated image/zip behind
        }
    }

    void installModuleFile(final File file, String source) {
        if (StealthManager.isStealth(this)) {
            file.delete(); installingCloud = false; return; // never install behind the fake gate
        }
        final RootManager.Info info = rootInfo;
        if (info == null || !info.granted) {
            showText("哼，需要 Root", "安装模块需要 DF / GhostLock 直接把 Root 交给倾城，"
                    + "或由本地 Magisk / KernelSU / APatch 授权。\n\n"
                    + "倾城不内置提权漏洞，也不会绕过 Bootloader。");
            file.delete(); installingCloud = false;
            return;
        }
        // A 512 MB ZIP can take seconds to enumerate; never parse it on the main thread.
        final MainActivity.ProgressHandle ph = showProgress("正在检查", "读取模块 ZIP…");
        runBg(new Runnable() {
            @Override
            public void run() {
                final ModuleManager.ZipInfo zi = ModuleManager.inspect(file, info);
                ph.dismiss();
                post(new Runnable() {
                    @Override
                    public void run() {
                        if (!alive() || StealthManager.isStealth(MainActivity.this)) {
                            file.delete(); installingCloud = false; return;
                        }
                        if (!zi.valid) {
                            showText("哼，这不是有效模块", zi.warning);
                            file.delete(); installingCloud = false;
                            return;
                        }
                        StringBuilder msg = new StringBuilder();
                        msg.append("模块：").append(zi.name == null || zi.name.isEmpty() ? zi.id : zi.name);
                        if (!zi.version.isEmpty()) msg.append("\n版本：").append(zi.version);
                        msg.append("\nID：").append(zi.id);
                        msg.append("\n后端：").append(info.backend);
                        msg.append("\n内核：").append(info.kernelDisplay());
                        msg.append("\n\n兼容性：");
                        msg.append(zi.warning.isEmpty()
                                ? "未发现明显冲突，安装由内核后端处理。" : "⚠ " + zi.warning);
                        if (zi.customize) msg.append("\n\n包含 customize.sh，安装脚本会由后端执行。");
                        msg.append("\n\n安装完成通常需要重启才能挂载。");
                        AlertDialog d = new AlertDialog.Builder(MainActivity.this, R.style.QcDialog)
                                .setTitle("哼，安装模块")
                                .setMessage(msg.toString())
                                .setNegativeButton("哼，算了", new DialogInterface.OnClickListener() {
                                    @Override public void onClick(DialogInterface dialog, int which) {
                                        file.delete(); installingCloud = false;
                                    }
                                })
                                .setPositiveButton("哼，继续安装",
                                        new DialogInterface.OnClickListener() {
                                            @Override
                                            public void onClick(DialogInterface dialog, int which) {
                                                doInstall(file, info, zi);
                                            }
                                        })
                                .setOnCancelListener(new DialogInterface.OnCancelListener() {
                                    @Override public void onCancel(DialogInterface dialog) {
                                        file.delete(); installingCloud = false;
                                    }
                                }).create();
                        trackAndShow(d);
                    }
                });
            }
        });
    }

    private void doInstall(final File file, final RootManager.Info info, final ModuleManager.ZipInfo zi) {
        final ProgressHandle ph = showProgress("正在安装",
                "交给 " + info.backend + " 后端处理…\n模块脚本可能要执行几十秒。");
        runBg(new Runnable() {
            @Override
            public void run() {
                try {
                    final ModuleManager.InstallResult r = ModuleManager.install(MainActivity.this, info, file);
                    ph.dismiss(); // only this operation's dialog, never other active progress dialogs
                    LogStore.add(MainActivity.this, "安装模块 " + zi.id + "："
                            + (r.ok ? "成功（" + r.backend + "）" : "失败"));
                    post(new Runnable() {
                        @Override
                        public void run() {
                            showText(r.ok ? "安装完成" : "安装失败",
                                    (r.ok ? "后端：" + r.backend + "\n\n" : "") + r.log);
                            refreshPage(TAB_MODULES);
                            reloadRoot();
                        }
                    });
                } finally {
                    // The temp ZIP belongs to this install flow; never leave it in cacheDir.
                    installingCloud = false;
                    file.delete();
                }
            }
        });
    }

    void installCloud(final CloudManager.FileDef def) {
        if (installingCloud) {
            toast("哼，正在下载或安装，别催。");
            return;
        }
        if (rootInfo == null || !rootInfo.granted) {
            showText("哼，需要 Root", "请先授予倾城 Root 权限，再安装云端模块。");
            return;
        }
        installingCloud = true;
        final int token = updateCancelToken;
        final ProgressHandle ph = showProgress("云端模块", "准备下载 " + def.title + "…");
        runBg(new Runnable() {
            @Override
            public void run() {
                try {
                    File f = CloudManager.download(MainActivity.this, def, new CloudManager.Progress() {
                        @Override
                        public void progress(final String message) {
                            post(new Runnable() {
                                @Override
                                public void run() {
                                    ph.setMessage(message);
                                }
                            });
                        }
                    });
                    ph.dismiss();
                    final File file = f;
                    post(new Runnable() {
                        @Override
                        public void run() {
                            if (token != updateCancelToken || !alive()) {
                                installingCloud = false;
                                file.delete();
                                return;
                            }
                            // doInstall's finally clears installingCloud and deletes this file.
                            installModuleFile(file, "云端");
                        }
                    });
                } catch (final Exception e) {
                    ph.dismiss();
                    post(new Runnable() {
                        @Override
                        public void run() {
                            installingCloud = false;
                            if (alive()) showText("笨蛋，下载失败",
                                    e.getMessage() == null ? "未知错误" : e.getMessage()
                                            + "\n\n云端地址：" + CloudManager.base(MainActivity.this));
                        }
                    });
                }
            }
        });
    }

    void showCloudRepo() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(AppUi.dp(this, 18), AppUi.dp(this, 12),
                AppUi.dp(this, 18), AppUi.dp(this, 8));
        TextView hint = AppUi.hint(this, "哼，来源：" + CloudManager.base(this)
                + "\n可安装模块；下载后由当前内核后端执行安装脚本。");
        box.addView(hint);
        for (final CloudManager.FileDef def : CloudManager.FILES) {
            LinearLayout row = AppUi.row(this);
            row.setPadding(0, AppUi.dp(this, 9), 0, AppUi.dp(this, 9));
            LinearLayout col = AppUi.column(this);
            TextView title = AppUi.text(this, def.title, 14f, AppUi.TEXT, true);
            TextView desc = AppUi.text(this, def.desc, 11f, AppUi.MUTED, false);
            col.addView(title);
            col.addView(desc, AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(this, 3), 0, 0));
            row.addView(col, new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            TextView btn = AppUi.smallAction(this, "安装", AppUi.ACCENT);
            btn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    installCloud(def);
                }
            });
            row.addView(btn);
            box.addView(row);
        }
        AlertDialog d = new AlertDialog.Builder(this, R.style.QcDialog)
                .setTitle("哼，云端模块仓库")
                .setView(new ScrollView(this) {{
                    addView(box);
                }})
                .setNegativeButton("哼，关闭", null)
                .create();
        trackAndShow(d);
    }

    /**
     * Opens the official Ommega Releases page in the browser. The App itself never downloads,
     * installs, writes tokens or talks to a relay: the button is only a shortcut to the vendor's
     * own download page so a first-time user does not have to hunt for the URL.
     */
    void openOmmegaReleases() {
        final String url = OMMEGA_RELEASES;
        copy(url); // always copy, so a failed browser jump still leaves a pasteable link
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception e) {
            showText("哼，打不开浏览器", "自己复制这个地址到浏览器：\n" + url);
        }
    }

    /**
     * User-driven Ommega setup. The App ships NO url/token/device id — the user copies all three
     * from their own self-deployed console. We only repair the local symlink, write those exact
     * values, and re-read status through HideManager's single parser. No network, no boot edits.
     */
    void configureOmmegaDialog() {
        if (!alive() || fakeGate || StealthManager.isStealth(this)) return;
        if (root() == null || !root().granted) {
            toast("哼，先给本小姐 Root 权限啊，笨蛋。");
            return;
        }
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(AppUi.dp(this, 18), AppUi.dp(this, 12),
                AppUi.dp(this, 18), AppUi.dp(this, 8));
        box.addView(AppUi.hint(this, "这三样都从你自己的 relay 控制台拿。地址只收 https"
                + "（明文 http 会让 token 裸奔），token 原样写入、不帮你去空格。可以先点『从剪切板填入』"
                + "把控制台复制的三行导进来，或点『复制三项』主动备份。App 不内置地址 / token、不联网；"
                + "点确定后本小姐只按 key 改这四项，保留 tls_insecure 等其他配置，备份真文件后再复查。"));

        final EditText fUrl = new EditText(this);
        fUrl.setSingleLine(true);
        fUrl.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        fUrl.setHint("relay 地址  https://你的服务器");
        box.addView(fUrl);

        final EditText fToken = new EditText(this);
        fToken.setSingleLine(true);
        fToken.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        fToken.setHint("token（自己控制台生成，本页不回显）");
        box.addView(fToken, AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(this, 6), 0, 0));

        final EditText fDevice = new EditText(this);
        fDevice.setSingleLine(true);
        fDevice.setInputType(InputType.TYPE_CLASS_TEXT);
        fDevice.setHint("设备号 device_id（B 端在线的那台）");
        box.addView(fDevice, AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(this, 6), 0, 0));

        LinearLayout clipRow = AppUi.row(this);
        TextView paste = AppUi.smallAction(this, "哼，从剪切板填入", AppUi.ACCENT);
        paste.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String text = clipboardText(MainActivity.this);
                if (text.trim().isEmpty()) {
                    toast("剪切板是空的，笨蛋。");
                    return;
                }
                for (String line : text.split("\\r?\\n")) {
                    String s = line.trim();
                    if (s.regionMatches(true, 0, "url", 0, 3)) fUrl.setText(afterSep(s));
                    else if (s.regionMatches(true, 0, "token", 0, 5)) fToken.setText(afterSep(s));
                    else if (s.regionMatches(true, 0, "device_id", 0, 9)) fDevice.setText(afterSep(s));
                    else if (s.regionMatches(true, 0, "device", 0, 6)) fDevice.setText(afterSep(s));
                    else if (s.regionMatches(true, 0, "https://", 0, 8)
                            || s.regionMatches(true, 0, "http://", 0, 7)) fUrl.setText(s);
                }
                toast("哼，能认出来的都帮你填好了。");
            }
        });
        clipRow.addView(paste);
        TextView cp = AppUi.smallAction(this, "哼，复制三项", AppUi.MUTED);
        cp.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                // Token is copied byte-for-byte: writing trims nothing, so copying must not either.
                copy("url: " + fUrl.getText().toString().trim()
                        + "\ntoken: " + fToken.getText().toString()
                        + "\ndevice_id: " + fDevice.getText().toString().trim());
            }
        });
        clipRow.addView(cp, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, AppUi.dp(this, 8), 0, 0, 0));
        box.addView(clipRow, AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(this, 8), 0, 0));

        AlertDialog d = new AlertDialog.Builder(this, R.style.QcDialog)
                .setTitle("哼，自动配置 Ommega（本地）")
                .setView(new ScrollView(this) {{
                    addView(box);
                }})
                .setNegativeButton("哼，算了", null)
                .setPositiveButton("哼，写入并复查", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        final String u = fUrl.getText().toString().trim();
                        // Never trim the token: a console-generated secret may be space-sensitive.
                        final String t = fToken.getText().toString();
                        final String v = fDevice.getText().toString().trim();
                        runBg(new Runnable() {
                            @Override
                            public void run() {
                                final HideManager.StepResult r =
                                        new HideManager(MainActivity.this).configureOmmega(u, t, v);
                                post(new Runnable() {
                                    @Override
                                    public void run() {
                                        refreshPage(TAB_FUNCTIONS); // re-read status so new values show without a manual tap
                                        showText(r.ok ? "哼，配置写好啦" : "哼，没配上，笨蛋", r.log);
                                    }
                                });
                            }
                        });
                    }
                }).create();
        trackDialog(d);
        d.show();
    }

    void showDetectTargets() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(AppUi.dp(this, 18), AppUi.dp(this, 10),
                AppUi.dp(this, 18), AppUi.dp(this, 8));
        box.addView(AppUi.text(this, "固定检测 App（20；含 Key Attestation，Ruru 与 Applist 同包）",
                13f, AppUi.ACCENT_DEEP, true));
        for (final DetectCatalog.Entry e : DetectCatalog.APPS) {
            boolean installed = DetectCatalog.installed(this, e.pkg);
            LinearLayout row = AppUi.row(this);
            row.setPadding(0, AppUi.dp(this, 8), 0, AppUi.dp(this, 8));
            LinearLayout col = AppUi.column(this);
            col.addView(AppUi.text(this, e.name, 13f, AppUi.TEXT, true));
            col.addView(AppUi.text(this, e.pkg, 10f, AppUi.FAINT, false));
            row.addView(col, new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            TextView tag = AppUi.pill(this, installed ? "已安装" : "未安装",
                    installed ? AppUi.OK : AppUi.FAINT, installed ? AppUi.OK_TINT : AppUi.SURFACE_SOFT);
            tag.setMaxWidth(AppUi.dp(this, 88));
            row.addView(tag);
            if (installed) {
                row.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (!DetectCatalog.launch(MainActivity.this, e.pkg)) toast("笨蛋，启动不了");
                    }
                });
            }
            box.addView(row);
        }
        box.addView(AppUi.text(this, "内置游戏目标（20；仅环境视图一致性，不是作弊/反作弊绕过工具）",
                13f, AppUi.ACCENT_DEEP, true));
        for (final DetectCatalog.Entry e : DetectCatalog.GAMES) {
            boolean installed = DetectCatalog.installed(this, e.pkg);
            LinearLayout row = AppUi.row(this);
            row.setPadding(0, AppUi.dp(this, 8), 0, AppUi.dp(this, 8));
            LinearLayout col = AppUi.column(this);
            col.addView(AppUi.text(this, e.name, 13f, AppUi.TEXT, true));
            col.addView(AppUi.text(this, e.pkg, 10f, AppUi.FAINT, false));
            row.addView(col, new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            TextView instPill = AppUi.pill(this, installed ? "已安装" : "未安装",
                    installed ? AppUi.OK : AppUi.FAINT, installed ? AppUi.OK_TINT : AppUi.SURFACE_SOFT);
            instPill.setMaxWidth(AppUi.dp(this, 88));
            row.addView(instPill);
            box.addView(row);
        }
        AlertDialog d = new AlertDialog.Builder(this, R.style.QcDialog)
                .setTitle("哼，隐藏目标 · 检测 App + 游戏")
                .setView(new ScrollView(this) {{
                    addView(box);
                }})
                .setNegativeButton("哼，关闭", null)
                .create();
        trackAndShow(d);
    }

    void showShellDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(AppUi.dp(this, 20), AppUi.dp(this, 12),
                AppUi.dp(this, 20), AppUi.dp(this, 8));
        final EditText cmd = new EditText(this);
        cmd.setText("id");
        cmd.setTextColor(AppUi.TEXT);
        cmd.setHintTextColor(AppUi.FAINT);
        cmd.setBackground(AppUi.solid(this, AppUi.SURFACE_SOFT, 12, AppUi.LINE));
        cmd.setPadding(AppUi.dp(this, 10), AppUi.dp(this, 8),
                AppUi.dp(this, 10), AppUi.dp(this, 8));
        box.addView(cmd);
        final TextView out = AppUi.text(this, "哼，输出会显示在这里，笨蛋。", 11f, AppUi.MUTED, false);
        out.setPadding(0, AppUi.dp(this, 12), 0, AppUi.dp(this, 4));
        out.setTextIsSelectable(true);
        final boolean[] running = {false};
        box.addView(new ScrollView(this) {{
            addView(out);
        }}, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                AppUi.dp(MainActivity.this, 220)));
        final AlertDialog d = new AlertDialog.Builder(this, R.style.QcDialog)
                .setTitle("哼，Root Shell")
                .setView(box)
                .setNegativeButton("哼，关闭", null)
                .setPositiveButton("哼，执行", null)
                .create();
        d.setOnShowListener(new DialogInterface.OnShowListener() {
            @Override
            public void onShow(DialogInterface dialog) {
                d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (running[0]) {
                            toast("哼，命令还在跑，稍等");
                            return;
                        }
                        final String c = cmd.getText().toString();
                        if (c.trim().isEmpty()) {
                            toast("笨蛋，先输入命令");
                            return;
                        }
                        running[0] = true;
                        d.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
                        out.setText("执行中…");
                        runBg(new Runnable() {
                            @Override
                            public void run() {
                                final Shell.Result r = Shell.run(c, 60000L);
                                post(new Runnable() {
                                    @Override
                                    public void run() {
                                        running[0] = false;
                                        if (!alive()) return;
                                        d.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);
                                        out.setText("$ " + c + "\n\n" + (r.out == null ? "" : r.out)
                                                + "\n[exit " + r.code + "]");
                                    }
                                });
                            }
                        });
                    }
                });
            }
        });
        trackDialog(d);
        d.show();
    }

    // ------------------------------------------------------------------
    // Update check (Gitee releases)
    // ------------------------------------------------------------------

    /**
     * After a reboot, re-run the hide self-check once and tell the truth: a marker on disk is not
     * proof that the detector's view changed. No Root yet means we simply try again on resume.
     */
    private void recheckPendingHide() {
        if (!HideManager.pendingReboot(this)) return;
        // Bound retries: a late-mounting module may need one more pass, but do not nag forever.
        if (hideRecheckAttempts >= 3
                || System.currentTimeMillis() - lastHideRecheckAt < 30 * 60 * 1000L) {
            hideRecheckDone = true;
            return;
        }
        final RootManager.Info info = rootInfo;
        if (info == null || !info.granted) return;
        final java.util.Set<String> pending = HideManager.pendingFeatures(this);
        hideRecheckDone = true;
        hideRecheckAttempts++;
        lastHideRecheckAt = System.currentTimeMillis();
        runBg(new Runnable() {
            @Override public void run() {
                final HideManager.Status status = new HideManager(MainActivity.this).detect(info);
                // Clear only features that now have real detection-view evidence. One feature
                // becoming effective must not erase another feature's pending-reboot state.
                java.util.Map<String, Boolean> effect = new java.util.HashMap<String, Boolean>();
                java.util.Set<String> done = new java.util.LinkedHashSet<String>();
                for (String feature : pending) {
                    boolean ok = HideManager.featureEffective(status, feature);
                    effect.put(feature, ok);
                    if (ok) done.add(feature);
                }
                for (String feature : done) HideManager.removePendingFeature(MainActivity.this, feature);
                // Reuse the same verdict as SettingsPage: still pending only when an enabled
                // feature lacks detection-view evidence. Never clear on "any one went green".
                final boolean stillPending = HideManager.stillPendingReboot(effect, pending);
                if (!stillPending) HideManager.setPendingReboot(MainActivity.this, false);
                post(new Runnable() {
                    @Override public void run() {
                        if (!alive()) return;
                        // If a capability is still pending, allow a later resume to re-check once
                        // more (bounded by hideRecheckAttempts / 30-minute interval).
                        if (stillPending) hideRecheckDone = false;
                        toast(stillPending
                                ? "哼，上次隐藏配置还没全部视图层达标，去设置页看看状态吧。"
                                : "哼，上次隐藏配置视图层复查达标了，真机仍待确认，笨蛋。");
                    }
                });
            }
        });
    }

    /** Called once per launch; network work is off the UI thread and failures are silent. */
    void autoCheckUpdate() {
        runBg(new Runnable() {
            @Override
            public void run() {
                try {
                    final UpdateManager.Info info = UpdateManager.check();
                    if (!UpdateManager.newer(info.version)) return;
                    final SharedPreferences sp = getSharedPreferences("qingcheng_update", MODE_PRIVATE);
                    long last = sp.getLong(info.version, 0L);
                    if (System.currentTimeMillis() - last < 24L * 60 * 60 * 1000) return;
                    post(new Runnable() {
                        @Override
                        public void run() {
                            if (alive() && !StealthManager.isStealth(MainActivity.this)) {
                                // Only consume the 24h marker once the prompt is actually shown;
                                // a stealth/ending session must not silently burn the reminder.
                                sp.edit().putLong(info.version, System.currentTimeMillis()).apply();
                                UpdateManager.prompt(MainActivity.this, info);
                            }
                        }
                    });
                } catch (Exception ignored) {
                    // Offline / Gitee unavailable: never disturb normal use.
                }
            }
        });
    }

    void startUpdateDownload(final UpdateManager.Info info) {
        if (downloadingUpdate || StealthManager.isStealth(this)) return;
        if (android.os.Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
            pendingUpdate = info; // resume automatically once the user returns with permission
            AlertDialog d = new AlertDialog.Builder(this, R.style.QcDialog)
                    .setTitle("哼，需要安装未知应用权限")
                    .setMessage("笨蛋，Android 8 及以上需要允许本应用安装 APK。请在设置里开启“允许安装未知应用”后重试。")
                    .setNegativeButton("哼，算了", new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface dialog, int which) {
                            pendingUpdate = null;
                        }
                    })
                    .setPositiveButton("哼，去设置", new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface dialog, int which) {
                            try {
                                Intent i = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                        Uri.parse("package:" + getPackageName()));
                                startActivity(i);
                            } catch (Exception e) {
                                toast("笨蛋，打不开安装权限设置");
                                pendingUpdate = null;
                            }
                        }
                    }).create();
            trackDialog(d);
            d.show();
            return;
        }
        pendingUpdate = null;
        downloadingUpdate = true;
        final int token = updateCancelToken;
        final ProgressHandle ph = showUpdateProgress("下载更新", "正在连接 Gitee 发布页…");
        runBg(new Runnable() {
            @Override
            public void run() {
                try {
                    final File apk = UpdateManager.download(MainActivity.this, info,
                            new UpdateManager.Progress() {
                                @Override
                                public void onProgress(final String message) {
                                    post(new Runnable() {
                                        @Override
                                        public void run() {
                                            ph.setMessage(message);
                                        }
                                    });
                                }
                            });
                    ph.dismiss();
                    post(new Runnable() {
                        @Override
                        public void run() {
                            downloadingUpdate = false;
                            if (token == updateCancelToken && alive()
                                    && !StealthManager.isStealth(MainActivity.this)) {
                                installUpdateApk(apk);
                            }
                        }
                    });
                } catch (final Exception e) {
                    ph.dismiss();
                    post(new Runnable() {
                        @Override
                        public void run() {
                            downloadingUpdate = false;
                            if (token == updateCancelToken && alive()
                                    && !StealthManager.isStealth(MainActivity.this)) {
                                showText("哼，更新失败",
                                        e.getMessage() == null ? "下载失败" : e.getMessage());
                            }
                        }
                    });
                }
            }
        });
    }

    private void installUpdateApk(File apk) {
        if (StealthManager.isStealth(this)) return;
        if (apk == null || !apk.isFile()) {
            toast("笨蛋，更新包不见了");
            return;
        }
        if (!UpdateManager.trusted(this, apk)) {
            toast("笨蛋，更新包校验失败，已丢弃");
            if (!apk.delete()) { /* best effort; installer will not see it */ }
            return;
        }
        Uri uri = Uri.parse("content://" + ApkProvider.AUTHORITY + "/" + apk.getName());
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setDataAndType(uri, "application/vnd.android.package-archive");
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        // Pin the resolver to a system package installer; an arbitrary handler must never receive
        // the content:// read grant for our update APK.
        List<ResolveInfo> handlers = getPackageManager().queryIntentActivities(i, 0);
        String installer = null;
        if (handlers != null) {
            for (ResolveInfo h : handlers) {
                ApplicationInfo ai = h.activityInfo == null ? null : h.activityInfo.applicationInfo;
                if (ai != null && (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0) {
                    installer = ai.packageName;
                    break;
                }
            }
        }
        if (installer == null) {
            showText("笨蛋，装不上更新", "系统里找不到可信的安装器。");
            return;
        }
        i.setPackage(installer);
        try {
            startActivity(i);
        } catch (Exception e) {
            showText("笨蛋，装不上更新", e.getMessage() == null ? "系统拒绝了安装请求" : e.getMessage());
        }
    }

    // ------------------------------------------------------------------
    // Dialogs, clipboard and misc helpers
    // ------------------------------------------------------------------

    private final java.util.List<AlertDialog> progressDialogs =
            new java.util.concurrent.CopyOnWriteArrayList<AlertDialog>();
    /** Normal dialogs and update dialogs must never survive a switch into stealth mode. */
    private final java.util.List<AlertDialog> overlayDialogs =
            new java.util.concurrent.CopyOnWriteArrayList<AlertDialog>();
    private volatile int updateCancelToken;
    private boolean downloadingUpdate;

    boolean alive() {
        return !isFinishing() && !isDestroyed();
    }

    ProgressHandle showProgress(String title, String message) {
        return showProgress(title, message, true);
    }

    /** Settings toggles use this: the switch itself is the feedback, never a blocking dialog. */
    ProgressHandle silentProgress() {
        return new ProgressHandle() {
            @Override public void setMessage(String message) {
            }

            @Override public void dismiss() {
            }
        };
    }

    /** Update downloads use their own handle: other operations' global dismiss must not close it. */
    ProgressHandle showUpdateProgress(String title, String message) {
        return showProgress(title, message, false);
    }

    private ProgressHandle showProgress(String title, String message, final boolean tracked) {
        if (fakeGate) {
            // A background operation finished after stealth was enabled. Never draw a dialog
            // on top of the fake "app not installed" gate; callers still get a safe handle.
            return new ProgressHandle() {
                @Override
                public void setMessage(String message) {
                }

                @Override
                public void dismiss() {
                }
            };
        }
        final LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setPadding(AppUi.dp(this, 26), AppUi.dp(this, 20),
                AppUi.dp(this, 26), AppUi.dp(this, 18));
        ProgressBar bar = new ProgressBar(this);
        bar.setIndeterminate(true);
        box.addView(bar);
        final TextView text = AppUi.text(this, message, 12f, AppUi.MUTED, false);
        text.setGravity(Gravity.CENTER);
        box.addView(text, AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(this, 12), 0, 0));
        final AlertDialog dialog = new AlertDialog.Builder(this, R.style.QcDialog)
                .setTitle(title)
                .setView(box)
                .setCancelable(false)
                .create();
        final java.util.List<AlertDialog> owner = tracked ? progressDialogs : overlayDialogs;
        dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(DialogInterface d) {
                owner.remove(dialog);
            }
        });
        owner.add(dialog);
        dialog.show();
        return new ProgressHandle() {
            @Override
            public void setMessage(final String message) {
                post(new Runnable() {
                    @Override public void run() {
                        if (alive()) text.setText(message);
                    }
                });
            }

            @Override
            public void dismiss() {
                dismissOne(dialog);
            }
        };
    }

    private void dismissOne(final AlertDialog dialog) {
        post(new Runnable() {
            @Override public void run() {
                try {
                    if (dialog != null && dialog.isShowing()) dialog.dismiss();
                } catch (Exception ignored) {
                }
                progressDialogs.remove(dialog);
            }
        });
    }

    void dismissProgress() {
        post(new Runnable() {
            @Override public void run() {
                for (AlertDialog d : progressDialogs) {
                    try {
                        if (d.isShowing()) d.dismiss();
                    } catch (Exception ignored) {
                    }
                }
                progressDialogs.clear();
            }
        });
    }

    void showText(String title, String body) {
        if (!alive() || fakeGate || StealthManager.isStealth(this)) return;
        TextView t = AppUi.text(this, body == null ? "" : body, 12f, AppUi.TEXT, false);
        t.setTextIsSelectable(true);
        ScrollView sv = new ScrollView(this);
        sv.setPadding(AppUi.dp(this, 20), AppUi.dp(this, 8),
                AppUi.dp(this, 20), AppUi.dp(this, 8));
        sv.addView(t);
        AlertDialog d = new AlertDialog.Builder(this, R.style.QcDialog)
                .setTitle(title)
                .setView(sv)
                .setPositiveButton("关闭", null)
                .create();
        trackDialog(d);
        d.show();
    }

    void confirm(String title, String message, final Runnable yes) {
        if (!alive() || fakeGate || StealthManager.isStealth(this)) return;
        AlertDialog d = new AlertDialog.Builder(this, R.style.QcDialog)
                .setTitle(title)
                .setMessage(message)
                .setNegativeButton("哼，算了", null)
                .setPositiveButton("哼，确定", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        yes.run();
                    }
                }).create();
        trackDialog(d);
        d.show();
    }

    /** Register a normal dialog so switching into stealth can dismiss it. */
    void trackDialog(final AlertDialog dialog) {
        dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(DialogInterface d) {
                overlayDialogs.remove(dialog);
            }
        });
        overlayDialogs.add(dialog);
    }

    /** Show a regular dialog and register it for the stealth cleanup pass. */
    void trackAndShow(final AlertDialog dialog) {
        if (dialog == null || !alive()) return;
        trackDialog(dialog);
        dialog.show();
    }

    void copy(String text) {
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText("qingcheng", text));
            toast("哼，复制好了。");
        } catch (Exception e) {
            toast("笨蛋，复制失败了。");
        }
    }

    private static String clipboardText(Context c) {
        try {
            ClipboardManager cm = (ClipboardManager) c.getSystemService(Context.CLIPBOARD_SERVICE);
            ClipData cd = cm.getPrimaryClip();
            if (cd == null || cd.getItemCount() == 0) return "";
            return String.valueOf(cd.getItemAt(0).coerceToText(c));
        } catch (Exception e) {
            return "";
        }
    }

    /** Accepts `key: value`, `key=value` or a bare value from a console copy/paste. */
    private static String afterSep(String line) {
        int p = line.indexOf(':');
        if (p < 0) p = line.indexOf('=');
        return p < 0 ? line.trim() : line.substring(p + 1).trim();
    }

    void openManager() {
        RootManager.Info info = rootInfo;
        String pkg = info == null ? "" : info.managerPackage;
        if (pkg == null || pkg.isEmpty()) {
            toast("哼，没找到原生 Root 管理器");
            return;
        }
        try {
            Intent i = getPackageManager().getLaunchIntentForPackage(pkg);
            if (i != null) {
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
                return;
            }
        } catch (Exception ignored) {
        }
        try {
            Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + pkg));
            startActivity(i);
        } catch (Exception e) {
            toast("哼，打不开 " + pkg);
        }
    }

    static String oneLine(String s) {
        if (s == null) return "";
        String t = s.trim();
        int nl = t.indexOf('\n');
        if (nl >= 0) t = t.substring(0, nl).trim();
        return t;
    }

    static String tail(String s, int max) {
        if (s == null) return "";
        if (s.length() <= max) return s;
        return "…\n" + s.substring(s.length() - max);
    }
}

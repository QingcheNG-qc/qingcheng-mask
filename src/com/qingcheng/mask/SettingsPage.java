package com.qingcheng.mask;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.InputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Settings, kernel feature control, cloud endpoint and diagnostics. */
final class SettingsPage implements MainActivity.Page {

    private final MainActivity a;
    private LinearLayout col;
    private boolean checkingUpdate;
    private boolean hideStatusLoading;
    private boolean suppressSwitch;
    private Boolean selinuxHide;
    private Boolean apatchHide;
    private Boolean fpHide;
    private Boolean fpUmount;
    private Boolean fpPathHide;
    private Boolean fpSpoof;
    private Boolean kernelUmount;
    private Boolean mountHide;
    /** Desired preference: true means KSU umount_modules=0; checked = module mounts stay visible. */
    private Boolean ksuModulesOpen;
    /** Authoritative kernel readback, shown separately so a failed write cannot look like success. */
    private Boolean ksuModulesActual;
    private Boolean denyList;
    /** Stale async status loads must never overwrite a user's toggle. */
    private long statusGeneration;
    /** Per-feature command sequence: a slower older toggle cannot undo a newer one. */
    private long toggleSeq;
    private final Map<String, Long> latestToggleSeq = new HashMap<String, Long>();
    /** Detection-view result per feature: written marker alone never counts as effective. */
    private final Map<String, Boolean> effectState = new HashMap<String, Boolean>();
    private int pendingToggles;

    SettingsPage(MainActivity a) {
        this.a = a;
    }

    @Override
    public View build() {
        col = AppUi.page(a);
        ScrollView sv = AppUi.scroll(a, col);
        render();
        loadHideStatus();
        return sv;
    }

    @Override
    public void refresh() {
        if (col == null) return;
        col.removeAllViews();
        render();
        loadHideStatus();
    }

    /**
     * A toggle makes every status read started before it obsolete. Bumping the generation here (and
     * releasing the loading flag) is essential: otherwise loadHideStatus() silently returns and a
     * stale in-flight detect redraws the pre-toggle value over the switch the user just changed.
     */
    private void invalidateStatusLoad() {
        statusGeneration++;
        hideStatusLoading = false;
    }

    /** Cache the real SELinux hide state so the KSU-style switch starts in the right position. */
    private void loadHideStatus() {
        RootManager.Info info = a.root();
        // A status read started before a toggle can finish after the write; never let it redraw
        // cached pre-write values over the switch the user just changed.
        if (info == null || !info.granted || hideStatusLoading || pendingToggles > 0) return;
        hideStatusLoading = true;
        final long gen = ++statusGeneration;
        a.runBg(new Runnable() {
            @Override
            public void run() {
                final HideManager.Status status = new HideManager(a).detect(a.root());
                a.post(new Runnable() {
                    @Override
                    public void run() {
                        hideStatusLoading = false;
                        if (!a.alive() || gen != statusGeneration || pendingToggles > 0) return;
                        boolean ok = status != null && status.available;
                        selinuxHide = ok && status.selinuxHide;
                        apatchHide = ok && status.apatchHide;
                        fpHide = ok && status.fpHide;
                        fpUmount = ok && status.fpUmount;
                        fpPathHide = ok && status.fpPathHide;
                        fpSpoof = ok && status.fpSpoof;
                        kernelUmount = ok && status.kernelUmount;
                        mountHide = ok && status.mountHide;
                        boolean ksuSupported = ok && status.ksuModulesSupported;
                        // The switch follows the user's preference; the kernel readback is shown
                        // separately. On a non-KSU backend both stay unknown instead of OFF.
                        ksuModulesOpen = ksuSupported ? HideManager.ksuModulesOpen(a) : null;
                        ksuModulesActual = ksuSupported ? status.ksuModulesOpen : null;
                        denyList = ok && status.denyList;
                        effectState.clear();
                        effectState.put("selinux_hide", ok && status.selinuxHideEffective);
                        effectState.put("mount_hide", ok && status.mountHideEffective);
                        effectState.put("kernel_umount", ok && status.kernelUmountEffective);
                        effectState.put("apatch_hide", ok && status.apatchHideEffective);
                        effectState.put("fp_hide", ok && status.fpHideEffective);
                        effectState.put("fp_umount", ok && status.fpUmountEffective);
                        effectState.put("fp_pathhide", ok && status.fpPathHideEffective);
                        effectState.put("fp_spoof", ok && status.fpSpoofEffective);
                        // Shared verdict with MainActivity's reboot recheck: an enabled feature
                        // without detection-view evidence keeps the pending-reboot state alive.
                        java.util.Set<String> enabled = new java.util.HashSet<String>();
                        for (String f : effectState.keySet()) {
                            Boolean on = featureState(f);
                            if (on != null && on) enabled.add(f);
                        }
                        if (!HideManager.stillPendingReboot(effectState, enabled)) {
                            // Do not wipe non-toggle bits such as one_click_hide here.
                            HideManager.clearVerifiedPendingFeatures(a, effectState);
                        }
                        render();
                    }
                });
            }
        });
    }

    private void render() {
        if (col == null) return;
        col.removeAllViews(); // render() is also called directly after async loads; always redraw from scratch
        renderHeader();
        renderFeatureGuide();
        renderStealth();
        renderAppearance();
        renderKernelControl();
        renderCustomTargets();
        renderCloud();
        renderTools();
        renderUpdate();
        renderAbout();
    }

    private void renderHeader() {
        LinearLayout top = AppUi.row(a);
        LinearLayout titles = AppUi.column(a);
        titles.addView(AppUi.title(a, "设置"));
        TextView sub = AppUi.text(a, "功能地图 · 隐藏 · 云端 · 诊断", 10f,
                AppUi.ACCENT_DEEP, true);
        sub.setLetterSpacing(0.08f);
        titles.addView(sub, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 4), 0, 0));
        titles.addView(AppUi.sassyText(a, "哼，才不是特意给你整理的…看不懂就自己猜，笨蛋。", 10f, AppUi.MUTED),
                AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 3), 0, 0));
        top.addView(titles, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView verPill = AppUi.pill(a, "v" + UpdateManager.VERSION, AppUi.ACCENT_DEEP, AppUi.ACCENT_TINT);
        verPill.setMaxWidth(AppUi.dp(a, 96));
        top.addView(verPill);
        AppUi.add(col, top, 4);
    }

    /** Feature guide split by kernel generation, with explicit bootloader requirements. */
    private void renderFeatureGuide() {
        LinearLayout card = AppUi.card(a);
        card.addView(AppUi.text(a, "哼，功能地图 · 按内核代际", 15f, AppUi.TEXT, true));
        card.addView(AppUi.text(a, "「解 BL」= 需要刷入修补镜像；「免解 BL」= 已有 Root / 外部提权后即可配置。"
                        + "免解 BL 不代表 App 能凭空提权。看仔细点，笨蛋。",
                10.5f, AppUi.MUTED, false),
                AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 7), 0, 0));
        addScopeBlock(card, "4 系内核（3.18 / 4.x / 4.19）",
                "解 BL 可用", 0xFFFFFFFF, AppUi.OK,
                "kpimg / kptools 通用内核注入；修补镜像后刷入 boot / init_boot。4 系不伪造 insmod .ko。",
                "免解 BL 可用", 0xFFFFFFFF, AppUi.ACCENT,
                "APatch / KernelPatch / FolkPatch 标记类隐藏、Magisk DenyList、模块管理（先有 Root）。");
        card.addView(AppUi.divider(a));
        addScopeBlock(card, "5 / 6 系 GKI（5.10 / 5.15 / 6.1 / 6.6 / 6.12 / 6.18）",
                "解 BL 可用", 0xFFFFFFFF, AppUi.OK,
                "KMI 精确匹配 KSU-Next kernelsu.ko，经 ksud 注入 ramdisk；未精确匹配则 fail-closed。",
                "免解 BL 可用", 0xFFFFFFFF, AppUi.ACCENT,
                "DF / GhostLock 直投 Root、Stellar / Shizuku Binder 回退、KSU feature、隐藏开关与模块配置。");
        AppUi.add(col, card, 14);
    }

    private void addScopeBlock(LinearLayout parent, String title,
                               String unlockedBadge, int unlockedFg, int unlockedBg, String unlockedDesc,
                               String lockedBadge, int lockedFg, int lockedBg, String lockedDesc) {
        parent.addView(AppUi.section(a, title),
                AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 11), 0, 0));
        parent.addView(scopeRow(unlockedBadge, unlockedFg, unlockedBg, unlockedDesc),
                AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 7), 0, 0));
        parent.addView(scopeRow(lockedBadge, lockedFg, lockedBg, lockedDesc),
                AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 7), 0, 0));
    }

    private LinearLayout scopeRow(String badge, int fg, int bg, String desc) {
        LinearLayout row = AppUi.row(a);
        row.setPadding(0, AppUi.dp(a, 3), 0, AppUi.dp(a, 3));
        TextView badgePill = AppUi.pill(a, badge, fg, bg);
        badgePill.setMaxWidth(AppUi.dp(a, 96));
        row.addView(badgePill);
        TextView descView = AppUi.text(a, desc, 10.5f, AppUi.MUTED, false);
        LinearLayout.LayoutParams dp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        dp.leftMargin = AppUi.dp(a, 9);
        row.addView(descView, dp);
        return row;
    }

    private void renderStealth() {
        boolean stealth = StealthManager.isStealth(a);
        LinearLayout card = AppUi.card(a);
        LinearLayout top = AppUi.row(a);
        top.addView(AppUi.text(a, "哼，伪装模式（应用未安装）", 15f, AppUi.TEXT, true),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView stealthPill = AppUi.pill(a, stealth ? "已开启" : "已关闭",
                stealth ? AppUi.WARN : AppUi.OK, stealth ? AppUi.WARN_TINT : AppUi.OK_TINT);
        stealthPill.setMaxWidth(AppUi.dp(a, 88));
        top.addView(stealthPill);
        card.addView(top);

        card.addView(AppUi.text(a, "这里只控制进入应用时的伪装页，不是面具页的「哼，借你的内核用一用罢了」。\n"
                        + "哼，借你的内核用一用罢了由内核模块 / 外部提权状态自动检测，无法手动切换。\n\n"
                        + "开启后，再次进入倾城只会显示「应用未安装」伪装页；"
                        + "模块、功能页全部隐藏。桌面图标保持可见。\n\n"
                        + "恢复：在伪装页连点 7 次后输入字母密码；未改过则为发布说明中的初始密码。"
                        + "拨号盘密令已删除。",
                11f, AppUi.MUTED, false), AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 7), 0, 0));

        LinearLayout row = AppUi.row(a);
        TextView toggle = AppUi.smallAction(a, stealth ? "哼，关闭伪装" : "哼，开启伪装",
                stealth ? AppUi.OK : AppUi.WARN);
        toggle.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean on = StealthManager.isStealth(a);
                if (on) {
                    a.disableStealth();
                    a.toast("伪装模式已关闭");
                } else {
                    a.enableStealth();
                }
            }
        });
        row.addView(toggle, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView pwd = AppUi.smallAction(a, "哼，修改伪装密码", AppUi.ACCENT);
        pwd.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                a.changeStealthPassword();
            }
        });
        row.addView(pwd, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT,
                AppUi.dp(a, 8), 0, 0, 0));
        card.addView(row, AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 12), 0, 0));
        AppUi.add(col, card, 14);
    }

    /** Local-only wallpaper override; the image is copied into app-private storage. */
    private void renderAppearance() {
        LinearLayout card = AppUi.card(a);
        card.addView(AppUi.text(a, "哼，外观 · 自定义背景图", 15f, AppUi.TEXT, true));
        card.addView(AppUi.text(a, "选一张本地图片铺在界面底层；只保存在本 App 私有目录，不联网、不上传，"
                        + "也不影响任何隐藏配置。图片过大或无法解码会直接拒绝，原图不会被截断。",
                10.5f, AppUi.MUTED, false),
                AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 7), 0, 0));
        LinearLayout row = AppUi.row(a);
        TextView pick = AppUi.smallAction(a, "哼，选择图片", AppUi.ACCENT);
        pick.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                a.pickImage(new MainActivity.ImageCallback() {
                    @Override
                    public void onImage(InputStream in) {
                        final boolean ok = BackgroundManager.save(a, in);
                        a.post(new Runnable() {
                            @Override
                            public void run() {
                                a.refreshBackground();
                                render();
                                a.toast(ok ? "哼，背景换好了，别盯着看。"
                                        : "笨蛋，这张图读不了或太大，原背景没动。");
                            }
                        });
                    }
                });
            }
        });
        row.addView(pick, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView reset = AppUi.smallAction(a, "哼，恢复默认", AppUi.MUTED);
        reset.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                BackgroundManager.clear(a);
                a.refreshBackground();
                render();
                a.toast("哼，猫咪背景回来了。");
            }
        });
        row.addView(reset, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, AppUi.dp(a, 8), 0, 0, 0));
        card.addView(row, AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 10), 0, 0));
        card.addView(AppUi.text(a, BackgroundManager.enabled(a)
                        ? "当前：自定义背景（已保存到 " + BackgroundManager.file(a).getName() + "）"
                        : "当前：内置猫咪背景",
                10f, AppUi.FAINT, false),
                AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 8), 0, 0));
        AppUi.add(col, card, 14);
    }

    private void renderKernelControl() {
        RootManager.Info info = a.root();
        LinearLayout card = AppUi.card(a);
        LinearLayout top = AppUi.row(a);
        top.addView(AppUi.text(a, "哼，隐藏开关（按内核代际）", 15f, AppUi.TEXT, true),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView kernelPill = AppUi.pill(a, info == null ? "读取中" : info.kernelDisplay(),
                info != null && info.kernelSupported ? AppUi.OK : AppUi.WARN,
                info != null && info.kernelSupported ? AppUi.OK_TINT : AppUi.WARN_TINT);
        kernelPill.setMaxWidth(AppUi.dp(a, 140));
        top.addView(kernelPill);
        card.addView(top);
        card.addView(AppUi.text(a, "全部隐藏能力统一为开关，均标注「免解 BL」：KSU 系走 ksud feature；"
                        + "KernelPatch / APatch / FolkPatch 走各自标记文件；Magisk 走 DenyList。"
                        + "\n后端缺失或内核不支持时自动跳过，不会强行刷写。标记类开关重启后完整生效。"
                        + "哼，才不是怕你弄错才标得这么清楚。",
                10.5f, AppUi.MUTED, false), AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 7), 0, 0));

        // Every hide feature is a switch. No hide buttons; the two KSU feature actions live
        // in the diagnostics card below.
        card.addView(AppUi.section(a, "5 / 6 系 GKI · KERNELSU / SUKISU"),
                AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 11), 0, 0));
        addHideToggle(card, "隐藏可疑挂载（mount_hide）",
                "SukiSU / KernelSU-Next：向非 Root 进程隐藏可疑挂载项。不支持的内核自动跳过。",
                mountHide, 0, "mount_hide");
        addHideToggle(card, "隐藏 SL（SELinux hide）",
                "让内核向检测应用报告原始 SELinux 状态。不支持的内核自动跳过。",
                selinuxHide, 0, "selinux_hide");
        addHideToggle(card, "内核卸载挂载（kernel_umount）",
                "非 Root 进程的模块挂载由内核卸载。不支持的内核自动跳过。",
                kernelUmount, 0, "kernel_umount");
        addKsuModulesToggle(card);

        card.addView(AppUi.section(a, "4 系 / KERNELPATCH · APATCH / FOLKPATCH"),
                AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 13), 0, 0));
        addHideToggle(card, "APatch/KP SELinux 隐藏",
                "/data/adb/ap/selinux_hide 标记；需要内核 ≥ 4.19 与 KernelPatch 支持。",
                apatchHide, 1, "apatch_hide");
        addHideToggle(card, "FolkPatch Hide",
                "写 hide_service 标记并调用 fpd -hide，立即生效；兼容旧版 .hide_service_enable。",
                fpHide, 1, "fp_hide");
        addHideToggle(card, "FolkPatch Umount 服务",
                "写 umount_service 标记并调用 fpd -umount；路径表 /data/adb/ap/UmountPATH。",
                fpUmount, 1, "fp_umount");
        addHideToggle(card, "FolkPatch 路径隐藏",
                "按检测 App UID 隐藏 su/面具/模块路径（pathhide + uid_mode），避免全局误伤。",
                fpPathHide, 1, "fp_pathhide");
        addHideToggle(card, "FolkPatch 内核伪装",
                "UTS 伪装：自动生成 release / version / kernel 配置并写 uts_enable，重启后生效。",
                fpSpoof, 1, "fp_spoof");

        card.addView(AppUi.section(a, "4 / 6 系通用 · MAGISK"),
                AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 13), 0, 0));
        addHideToggle(card, "Magisk DenyList",
                "把固定检测目标加入 DenyList；当前后端不是 Magisk 时跳过。",
                denyList, 2, "magisk_deny");

        card.addView(AppUi.section(a, "KERNELPATCH / KPM 控制"),
                AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 13), 0, 0));
        card.addView(AppUi.text(a, "qc-hide KPM 的 status 回读与倾城自身修补 boot 都使用这里配置的 SuperKey。"
                        + "未设置时本机随机生成并持久化（已装内核 Root 的老设备沿用旧默认值）；"
                        + "外部修补若用了别的 key，也在这里填写。"
                        + "当前：" + (PatchEngine.hasCustomSuperkey(a)
                                ? "自定义 SuperKey（本地保存，不回显）"
                                : PatchEngine.LEGACY_SUPERKEY.equals(PatchEngine.superkey(a))
                                        ? "旧版默认 SuperKey（建议按实际修补值填写）"
                                        : "本机随机 SuperKey（本地保存，不回显）"),
                10.5f, AppUi.MUTED, false),
                AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 7), 0, 0));
        LinearLayout kpRow = AppUi.row(a);
        TextView setKey = AppUi.smallAction(a, "哼，设置 SuperKey", AppUi.ACCENT);
        setKey.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                a.changeKpSuperKey();
            }
        });
        kpRow.addView(setKey, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(kpRow, AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 10), 0, 0));
        AppUi.add(col, card, 14);
    }

    /**
     * Build one hide switch. kind 0 = ksud feature, 1 = 4-series marker, 2 = Magisk DenyList.
     * All of these are usable without unlocking the bootloader once Root is already available.
     * A toggle never assumes success: unsupported/managed backends revert via a full redraw.
     */
    private void addHideToggle(LinearLayout parent, String label, String sub,
                               Boolean state, int kind, String feature) {
        addHideToggle(parent, label, sub, "免解 BL", state, kind, feature);
    }

    private void addHideToggle(LinearLayout parent, String label, String sub, String badge,
                               Boolean state, final int kind, final String feature) {
        android.widget.CompoundButton.OnCheckedChangeListener listener =
                new android.widget.CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(android.widget.CompoundButton button, boolean checked) {
                        if (suppressSwitch) return;
                        if (a.root() == null || !a.root().granted) {
                            a.toast("请先授予 Root 权限，笨蛋。");
                            revertSwitch(button, !checked);
                            return;
                        }
                        final boolean want = checked;
                        // Kill any status read that began before this toggle; its old result must
                        // never be written back over the new switch position.
                        invalidateStatusLoad();
                        final long seq = ++toggleSeq;
                        latestToggleSeq.put(feature, seq);
                        pendingToggles++;
                        // Optimistic cache update keeps the switch stable if another render happens
                        // while the command is in flight; failures reload the authoritative state.
                        // The user's own click already moved the switch, so rebuilding the whole
                        // page here would reset scroll and destroy the row mid-dispatch.
                        writeHideState(kind, feature, want);
                        a.toast("哼，收到，正在下发「" + label + "」…");
                        final Runnable finish = new Runnable() {
                            @Override public void run() {
                                pendingToggles--;
                                if (!a.alive()) return;
                                if (pendingToggles == 0) {
                                    render();
                                    loadHideStatus();
                                }
                            }
                        };
                        // Only a confirmed write keeps the optimistic position; a failed or
                        // unverifiable command rolls the cached value back before the redraw.
                        Runnable ok = new Runnable() {
                            @Override public void run() {
                                if (a.alive() && Long.valueOf(seq).equals(latestToggleSeq.get(feature))) {
                                    writeHideState(kind, feature, want);
                                    a.toast(kind == 1 ? "哼，标记已写入，重启后完整生效。"
                                            : kind == 2 ? "哼，DenyList 已按回读结果更新。"
                                                    : "哼，内核特性回读一致，本小姐没骗你。");
                                }
                                finish.run();
                            }
                        };
                        Runnable no = new Runnable() {
                            @Override public void run() {
                                if (a.alive() && Long.valueOf(seq).equals(latestToggleSeq.get(feature))) {
                                    writeHideState(kind, feature, !want);
                                    a.toast("笨蛋，没改成，开关已经帮你恢复；日志里有原因。");
                                }
                                finish.run();
                            }
                        };
                        if (kind == 1) setMarker(feature, want, ok, no);
                        else if (kind == 2) setMagiskDeny(want, ok, no);
                        else setKsuFeature(feature, want ? 1 : 0, ok, no);
                    }
                };
        boolean on = state != null && state;
        String shown = kind == 2 ? sub : sub + "\n状态：" + effectLabel(feature, on);
        parent.addView(AppUi.taggedToggleRow(a, label, shown, badge,
                        AppUi.ACCENT_DEEP, AppUi.ACCENT_TINT, on, listener),
                AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 6), 0, 0));
    }

    /**
     * User-facing KSU module switch. It is inverted on purpose: checked means the global
     * umount_modules feature is OFF, so module mounts stay visible to non-root processes.
     * The write is still verified by ksud feature get before any preference or toast changes.
     */
    private void addKsuModulesToggle(LinearLayout parent) {
        final Boolean state = ksuModulesOpen;
        final Boolean actual = ksuModulesActual;
        boolean on = state != null && state;
        String prefText = state == null ? "未知（非 KSU 后端或读取中）"
                : on ? "打开（目标 umount_modules=0）" : "关闭（目标 umount_modules=1）";
        String actualText = actual == null ? "未读取"
                : actual ? "umount_modules=0" : "umount_modules=1";
        String match = state == null || actual == null ? ""
                : state.booleanValue() == actual.booleanValue() ? "（一致）" : "（不一致，待复查）";
        String shown = "KSU umount_modules=0：非 Root 进程保留模块挂载视图；"
                + "关闭则写 umount_modules=1。切换需重启，不影响游戏行为或服务端判定。\n偏好："
                + prefText + "\n内核回读：" + actualText + match;
        android.widget.CompoundButton.OnCheckedChangeListener listener =
                new android.widget.CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(android.widget.CompoundButton button, boolean checked) {
                        if (suppressSwitch) return;
                        if (a.root() == null || !a.root().granted) {
                            a.toast("请先授予 Root 权限，笨蛋。");
                            revertSwitch(button, !checked);
                            return;
                        }
                        final boolean want = checked;
                        invalidateStatusLoad();
                        final long seq = ++toggleSeq;
                        latestToggleSeq.put("ksu_modules_open", seq);
                        pendingToggles++;
                        writeHideState(3, "ksu_modules_open", want);
                        a.toast("哼，收到，正在下发「KSU 模块挂载」…");
                        final Runnable finish = new Runnable() {
                            @Override public void run() {
                                pendingToggles--;
                                if (!a.alive()) return;
                                if (pendingToggles == 0) {
                                    render();
                                    loadHideStatus();
                                }
                            }
                        };
                        Runnable ok = new Runnable() {
                            @Override public void run() {
                                if (a.alive() && Long.valueOf(seq).equals(
                                        latestToggleSeq.get("ksu_modules_open"))) {
                                    writeHideState(3, "ksu_modules_open", want);
                                    // Persist only for the newest command: a slow older shell
                                    // must never overwrite this preference or its pending bit.
                                    HideManager.setKsuModulesOpen(a, want);
                                    HideManager.markKsuModulesPending(a);
                                    a.toast("哼，KSU 模块挂载已按回读结果"
                                            + (want ? "打开" : "关闭") + "，重启后完整生效。");
                                }
                                finish.run();
                            }
                        };
                        Runnable no = new Runnable() {
                            @Override public void run() {
                                if (a.alive() && Long.valueOf(seq).equals(
                                        latestToggleSeq.get("ksu_modules_open"))) {
                                    writeHideState(3, "ksu_modules_open", !want);
                                    a.toast("笨蛋，没改成，开关已经帮你恢复；日志里有原因。");
                                }
                                finish.run();
                            }
                        };
                        setKsuFeature("umount_modules", want ? 0 : 1, ok, no);
                    }
                };
        parent.addView(AppUi.taggedToggleRow(a, "KSU 模块挂载（打开）", shown, "免解 BL",
                        AppUi.ACCENT_DEEP, AppUi.ACCENT_TINT, on, listener),
                AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 6), 0, 0));
    }

    private void writeHideState(int kind, String feature, boolean want) {
        if (kind == 1) {
            if ("apatch_hide".equals(feature)) apatchHide = want;
            else if ("fp_hide".equals(feature)) fpHide = want;
            else if ("fp_umount".equals(feature)) fpUmount = want;
            else if ("fp_pathhide".equals(feature)) fpPathHide = want;
            else if ("fp_spoof".equals(feature)) fpSpoof = want;
        } else if (kind == 2) {
            denyList = want;
        } else if (kind == 3) {
            ksuModulesOpen = want;
        } else if ("mount_hide".equals(feature)) {
            mountHide = want;
        } else if ("kernel_umount".equals(feature)) {
            kernelUmount = want;
        } else if ("selinux_hide".equals(feature)) {
            selinuxHide = want;
        }
    }

    private Boolean featureState(String feature) {
        if ("selinux_hide".equals(feature)) return selinuxHide;
        if ("mount_hide".equals(feature)) return mountHide;
        if ("kernel_umount".equals(feature)) return kernelUmount;
        if ("apatch_hide".equals(feature)) return apatchHide;
        if ("fp_hide".equals(feature)) return fpHide;
        if ("fp_umount".equals(feature)) return fpUmount;
        if ("fp_pathhide".equals(feature)) return fpPathHide;
        if ("fp_spoof".equals(feature)) return fpSpoof;
        return null;
    }

    /** Three-state label: effective / written-but-pending-reboot / not effective. */
    private String effectLabel(String feature, boolean on) {
        if (!on) return "未启用";
        Boolean effective = effectState.get(feature);
        if (Boolean.TRUE.equals(effective)) return "已生效";
        return HideManager.pendingReboot(a) ? "已写入·待重启" : "未生效";
    }

    /** Local-only detector targets; no cloud sync because module scripts execute as Root. */
    private void renderCustomTargets() {
        LinearLayout card = AppUi.card(a);
        card.addView(AppUi.text(a, "哼，本地自定义检测目标", 15f, AppUi.TEXT, true));
        card.addView(AppUi.text(a, "20 个固定目标（含 Key Attestation；Ruru 与 Applist Detector 同包去重）"
                        + " + 20 个内置游戏目标之外可自填包名，只存本机并与固定列表一起下发到"
                        + " DenyList / PathHide / HMA。"
                        + "游戏目标只用于环境视图一致性，不是作弊/反作弊绕过工具。"
                        + "Ommega 远程 TEE 转发不走这份 target.txt：它读自己的 config 软链，App 不内置 token。Native / 内核痕迹层"
                        + "（maps、SUS mount、AVC、Kprobe、zygote 探针）不在移植范围，"
                        + "4 系通用 kpimg 无法稳定对抗，本小姐不拿你的手机赌。",
                10.5f, AppUi.MUTED, false), AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 7), 0, 0));
        LinearLayout row = AppUi.row(a);
        final EditText input = new EditText(a);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setHint("com.example.detector");
        row.addView(input, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView add = AppUi.smallAction(a, "添加", AppUi.ACCENT);
        add.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                String p = input.getText().toString().trim();
                if (DetectCatalog.addCustomTarget(a, p)) {
                    a.toast("已加入本地检测目标，重新下发隐藏才会生效。");
                    render();
                } else {
                    a.toast("包名不合法或已存在，笨蛋。");
                }
            }
        });
        row.addView(add, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, AppUi.dp(a, 8), 0, 0, 0));
        card.addView(row, AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 10), 0, 0));
        List<String> custom = DetectCatalog.customTargets(a);
        if (custom.isEmpty()) {
            card.addView(AppUi.text(a, "暂无自定义目标", 11f, AppUi.FAINT, false));
        } else {
            for (final String p : custom) {
                LinearLayout item = AppUi.row(a);
                item.addView(AppUi.text(a, p, 11f, AppUi.MUTED, false),
                        new LinearLayout.LayoutParams(0,
                                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
                TextView remove = AppUi.smallAction(a, "移除", AppUi.DANGER);
                remove.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        DetectCatalog.removeCustomTarget(a, p);
                        a.toast("已移除，下次下发不再包含它。");
                        render();
                    }
                });
                item.addView(remove);
                card.addView(item);
            }
        }
        AppUi.add(col, card, 14);
    }

    private void renderCloud() {
        LinearLayout card = AppUi.card(a);
        LinearLayout top = AppUi.row(a);
        top.addView(AppUi.text(a, "哼，云端仓库地址", 15f, AppUi.TEXT, true),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView edit = AppUi.ghost(a, "修改");
        edit.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                editCloudBase();
            }
        });
        top.addView(edit);
        card.addView(top);
        TextView base = AppUi.text(a, CloudManager.base(a), 10f, AppUi.MUTED, false);
        base.setTextIsSelectable(true);
        card.addView(base, AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 7), 0, 0));
        TextView open = AppUi.smallAction(a, "哼，打开模块列表", AppUi.ACCENT);
        open.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                a.showCloudRepo();
            }
        });
        card.addView(open, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 10), 0, 0));
        AppUi.add(col, card, 14);
    }

    private void renderTools() {
        LinearLayout card = AppUi.card(a);
        card.addView(AppUi.text(a, "哼，诊断工具", 15f, AppUi.TEXT, true));
        LinearLayout feat = AppUi.row(a);
        TextView read = AppUi.smallAction(a, "哼，读取 KSU 特性", AppUi.ACCENT);
        read.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                ksuFeatures("读取 KSU 特性", "get");
            }
        });
        feat.addView(read, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView save = AppUi.smallAction(a, "哼，保存 KSU 特性", AppUi.ACCENT);
        save.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                ksuFeatures("保存 KSU 特性", "save");
            }
        });
        feat.addView(save, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, AppUi.dp(a, 8), 0, 0, 0));
        card.addView(feat, AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 8), 0, 0));

        LinearLayout r1 = AppUi.row(a);
        TextView shell = AppUi.smallAction(a, "Root Shell", AppUi.ACCENT);
        shell.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                a.showShellDialog();
            }
        });
        r1.addView(shell, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView mgr = AppUi.smallAction(a, "哼，原生管理器", AppUi.ACCENT);
        mgr.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                a.openManager();
            }
        });
        r1.addView(mgr, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT,
                AppUi.dp(a, 8), 0, 0, 0));
        card.addView(r1, AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 11), 0, 0));

        LinearLayout r2 = AppUi.row(a);
        TextView log = AppUi.smallAction(a, "哼，查看日志", AppUi.MUTED);
        log.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                a.showText("操作日志", LogStore.read(a));
            }
        });
        r2.addView(log, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView clear = AppUi.smallAction(a, "哼，清空日志", AppUi.DANGER);
        clear.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                a.confirm("清空日志", "确定要删除全部操作日志吗？", new Runnable() {
                    @Override
                    public void run() {
                        LogStore.clear(a);
                        a.toast("哼，日志清掉了，别谢我。");
                    }
                });
            }
        });
        r2.addView(clear, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT,
                AppUi.dp(a, 8), 0, 0, 0));
        card.addView(r2, AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 8), 0, 0));
        TextView recheck = AppUi.smallAction(a, "哼，重新检测 Root", AppUi.ACCENT);
        recheck.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                a.toast("哼，正在重新检测 Root，别催我。");
                a.reloadRoot();
            }
        });
        card.addView(recheck, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 10), 0, 0));

        // Root-side boot script: the only way to act during the boot animation stage, before
        // ordinary apps are allowed to run. Keeping it opt-out and local-only.
        card.addView(AppUi.taggedToggleRow(a, "哼，开机后台自启",
                "开机阶段由 root 后端脚本拉起；root 就绪后自动复查隐藏状态，"
                        + "不弹界面、不改 boot / 启动参数。",
                "免解 BL", AppUi.ACCENT_DEEP, AppUi.ACCENT_TINT,
                BootAutoCheck.enabled(a),
                new android.widget.CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(android.widget.CompoundButton button, boolean checked) {
                        if (suppressSwitch) return;
                        BootAutoCheck.setEnabled(a, checked);
                        a.toast(checked ? "哼，开机后本小姐自己干活。"
                                : "哼，关了，开机就不管了。");
                    }
                }, true),
                AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 8), 0, 0));
        TextView bootMod = AppUi.smallAction(a, "哼，安装自启模块", AppUi.ACCENT);
        bootMod.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                final RootManager.Info info = a.root();
                if (info == null || !info.granted) {
                    a.toast("请先授予 Root 权限，笨蛋。");
                    return;
                }
                final MainActivity.ProgressHandle ph = a.showProgress("哼，安装自启模块",
                        "正在把开机脚本交给 " + info.backend + " 后端…");
                a.runBg(new Runnable() {
                    @Override public void run() {
                        final BootAutoModule.Result r = BootAutoModule.install(a, info);
                        ph.dismiss();
                        LogStore.add(a, "安装开机自启模块：" + (r.ok ? "成功" : "失败"));
                        a.post(new Runnable() {
                            @Override public void run() {
                                a.showText(r.ok ? "哼，装好了" : "哼，没装上", r.log);
                            }
                        });
                    }
                });
            }
        });
        card.addView(bootMod, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 8), 0, 0));
        AppUi.add(col, card, 14);
    }

    private void renderUpdate() {
        LinearLayout card = AppUi.card(a);
        card.addView(AppUi.text(a, "哼，版本更新", 15f, AppUi.TEXT, true));
        card.addView(AppUi.text(a, "当前 v" + UpdateManager.VERSION
                        + " · 应用更新启动时检查发布页；模块更新每 6 小时最多检查一次。",
                10f, AppUi.MUTED, false), AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 7), 0, 0));
        card.addView(AppUi.taggedToggleRow(a, "哼，自动检查模块更新",
                        "按 module.prop 的 updateJson 检查 Gitee / GitHub HTTPS 地址；关闭后只保留手动检查。",
                        "本地", AppUi.ACCENT_DEEP, AppUi.ACCENT_TINT,
                        ModuleUpdateManager.autoCheck(a),
                        new android.widget.CompoundButton.OnCheckedChangeListener() {
                            @Override
                            public void onCheckedChanged(android.widget.CompoundButton button, boolean checked) {
                                if (suppressSwitch) return;
                                ModuleUpdateManager.setAutoCheck(a, checked);
                                a.toast(checked ? "哼，本小姐会悄悄看一眼模块更新。"
                                        : "哼，自动检查关了，想看自己点。");
                            }
                        }),
                AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 8), 0, 0));
        TextView check = AppUi.smallAction(a, checkingUpdate ? "哼，检查中…" : "哼，检查更新", AppUi.ACCENT);
        check.setEnabled(!checkingUpdate);
        check.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                doCheckUpdate();
            }
        });
        card.addView(check, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 10), 0, 0));
        AppUi.add(col, card, 14);
    }

    private void doCheckUpdate() {
        if (checkingUpdate) return;
        checkingUpdate = true;
        render();
        final MainActivity.ProgressHandle ph = a.showUpdateProgress("检查更新", "正在连接 Gitee 发布页…");
        a.runBg(new Runnable() {
            @Override
            public void run() {
                try {
                    final UpdateManager.Info info = UpdateManager.check();
                    ph.dismiss();
                    a.post(new Runnable() {
                        @Override
                        public void run() {
                            checkingUpdate = false;
                            render();
                            if (!a.alive() || StealthManager.isStealth(a)) return;
                            if (UpdateManager.newer(info.version)) {
                                UpdateManager.prompt(a, info);
                            } else {
                                a.showText("哼，本来就是最新的", "当前 v" + UpdateManager.VERSION
                                        + "，发布页最新版本为 " + info.version + "。");
                            }
                        }
                    });
                } catch (final Exception e) {
                    ph.dismiss();
                    a.post(new Runnable() {
                        @Override
                        public void run() {
                            checkingUpdate = false;
                            render();
                            if (!a.alive() || StealthManager.isStealth(a)) return;
                            a.showText("哼，检查失败了", e.getMessage() == null ? "无法连接发布页，笨蛋。" : e.getMessage());
                        }
                    });
                }
            }
        });
    }

    private void renderAbout() {
        LinearLayout card = AppUi.card(a);
        card.addView(AppUi.text(a, "哼，关于倾城", 15f, AppUi.TEXT, true));
        card.addView(AppUi.text(a, "包名 com.qingcheng.mask · 版本 " + UpdateManager.VERSION + "（versionCode 26）\n\n"
                        + "定位：统一管理设备上已有的内核级 Root 后端（Magisk / KernelSU / "
                        + "KernelSU Next / SukiSU / APatch / FolkPatch 等），并承接 DF / GhostLock "
                        + "直接授予的 Root，集中配置隐藏链路。\n\n"
                        + "边界：APK 不能凭空获得内核 Root，也不能独立替换 boot 或加载任意内核模块；"
                        + "4 系使用 kpimg/kptools 通用内核注入，5/6 系使用 KMI 精确匹配的 "
                        + "KSU-Next kernelsu.ko 经 ksud 注入 ramdisk；DF / GhostLock 场景 Root 直接归倾城，"
                        + "本地 KSU 场景仍由对应管理器授权。\n\n"
                        + "内核覆盖：支持 3.18-6.18；4 系全版本 kpimg/kptools 内核注入（非 insmod .ko），"
                        + "5/6 系精确 KMI：android12-5.10 / android13-5.10 / android13-5.15 / "
                        + "android14-5.15 / android14-6.1 / android15-6.6 / android16-6.12 / "
                        + "android17-6.18，未匹配则 fail-closed 回退 Boot 注入。\n\n"
                        + "隐藏：FuseHide / HMA-OSS / Zygisk Next / Ommega / KeyMint "
                        + "均依赖真实安装的模块；缺失会明确提示。Ommega 远程 TEE 转发只做本地配置/状态校验，"
                        + "App 不内置地址 / token、不联网；自动配置只写你填的值。",
                10f, AppUi.MUTED, false), AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 7), 0, 0));
        card.addView(AppUi.text(a, "哼，别误会，只是刚好什么都会一点。才没有很厉害。",
                10.5f, AppUi.MUTED, false), AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 8), 0, 0));
        TextView pwd = AppUi.text(a, "哼，恢复方式：伪装页连点 7 次后输入密码（默认密码请见发布说明），笨蛋。",
                11f, AppUi.ACCENT_DEEP, true);
        pwd.setGravity(Gravity.CENTER);
        pwd.setPadding(0, AppUi.dp(a, 8), 0, 0);
        card.addView(pwd);
        AppUi.add(col, card, 14);
    }

    private void editCloudBase() {
        final EditText input = new EditText(a);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        input.setText(CloudManager.base(a));
        input.setTextColor(AppUi.TEXT);
        input.setBackground(AppUi.solid(a, AppUi.SURFACE_SOFT, 12, AppUi.LINE));
        input.setPadding(AppUi.dp(a, 12), AppUi.dp(a, 10),
                AppUi.dp(a, 12), AppUi.dp(a, 10));
        String current = CloudManager.base(a);
        AlertDialog outer = new AlertDialog.Builder(a, R.style.QcDialog)
                .setTitle("云端仓库地址")
                .setMessage("只允许倾城官方 Gitee HTTPS 仓库（域名 gitee.com，路径以 /z20121226/ 开头，以 / 结尾）。模块脚本会以 Root 执行，其他来源一律拒绝。当前：\n" + current)
                .setView(input)
                .setNegativeButton("恢复默认", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        CloudManager.setBase(a, CloudManager.DEFAULT_BASE);
                        render();
                        a.toast("哼，地址恢复默认了。");
                    }
                })
                .setPositiveButton("保存", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        final String s0 = input.getText().toString().trim();
                        if (!s0.startsWith("https://")) {
                            a.toast("笨蛋，地址必须以 https:// 开头");
                            return;
                        }
                        final String s = s0.endsWith("/") ? s0 : s0 + "/";
                        saveCloudBase(s);
                    }
                }).create();
        a.trackAndShow(outer);
    }

    private void saveCloudBase(String s) {
        if (!CloudManager.setBase(a, s)) {
            a.toast("笨蛋，只允许倾城官方 Gitee HTTPS 仓库（/z20121226/）；模块脚本会以 Root 执行");
            return;
        }
        render();
        a.toast("哼，云端地址改好了，笨蛋。");
    }

    private void ksuFeatures(String title, String action) {
        String cmd = ""
                + "KSUD=''\n"
                + "for p in /data/adb/ksud /data/adb/ksu/bin/ksud /data/adb/sevenk/ksud; do [ -x \"$p\" ] && KSUD=\"$p\" && break; done\n"
                + "[ -z \"$KSUD\" ] && KSUD=$(command -v ksud 2>/dev/null)\n"
                + "if [ -z \"$KSUD\" ]; then echo '未检测到 KernelSU ksud'; exit 2; fi\n"
                + "echo \"后端: $KSUD\"\n";
        if ("save".equals(action)) {
            cmd += "\"$KSUD\" feature save 2>&1\n";
        } else {
            cmd += "\"$KSUD\" feature get selinux_hide 2>&1\n"
                    + "\"$KSUD\" feature get kernel_umount 2>&1\n"
                    + "\"$KSUD\" feature get mount_hide 2>&1\n"
                    + "\"$KSUD\" feature get umount_modules 2>&1\n"
                    + "\"$KSUD\" feature get su_log 2>&1\n"
                    + "\"$KSUD\" feature get adb_root 2>&1\n";
        }
        runShell(title, cmd);
    }

    /** Revert a KSU-style switch without re-entering its checked-change listener. */
    private void revertSwitch(android.widget.CompoundButton sw, boolean value) {
        if (sw == null) return;
        suppressSwitch = true;
        sw.setChecked(value);
        suppressSwitch = false;
    }

    private void setKsuFeature(final String name, final int value) {
        setKsuFeature(name, value, null, null);
    }

    private void setKsuFeature(final String name, final int value, final Runnable onSuccess,
                               final Runnable onNotApplied) {
        String cmd = ""
                + "KSUD=''\n"
                + "for p in /data/adb/ksud /data/adb/ksu/bin/ksud /data/adb/sevenk/ksud; do [ -x \"$p\" ] && KSUD=\"$p\" && break; done\n"
                + "[ -z \"$KSUD\" ] && KSUD=$(command -v ksud 2>/dev/null)\n"
                + "if [ -z \"$KSUD\" ]; then echo '未检测到 KernelSU ksud'; exit 2; fi\n"
                // Module mounts are never flipped while a game is running; exit 3 = refused.
                + ("umount_modules".equals(name) ? HideManager.ksuModulesGameGuard() : "")
                + "CHK=$(\"$KSUD\" feature check " + name + " 2>&1)\n"
                + "echo \"" + name + " check: $CHK\"\n"
                + "CHK=$(printf '%s' \"$CHK\" | tr 'A-Z' 'a-z')\n"
                + "case \"$CHK\" in\n"
                + "  *unsupported*|*not\\ supported*) echo '当前内核不支持该特性，已跳过'; exit 0 ;;\n"
                + "  *managed*) echo '该特性由模块托管，已跳过'; exit 0 ;;\n"
                + "esac\n"
                + "RC=0\n"
                + "\"$KSUD\" feature set " + name + " " + value + " 2>&1 || { echo 'feature set 失败'; RC=1; }\n"
                + "\"$KSUD\" feature save 2>&1 || { echo 'feature save 失败（重启会丢失）'; RC=1; }\n"
                + "echo '@@GET'\n"
                + "\"$KSUD\" feature get " + name + " 2>&1\n"
                + "exit $RC\n";
        runShell("设置 " + name, cmd, new ShellCallback() {
            @Override public void onResult(Shell.Result r) {
                String out = r.out == null ? "" : r.out;
                boolean skipped = out.contains("unsupported") || out.contains("managed")
                        || out.contains("不受当前内核支持") || out.contains("已跳过");
                // Only the `feature get` section carries the authoritative post-write value;
                // check/set/save lines may end in bare digits and would confuse the parser.
                String getOut = RootManager.section(out, "@@GET");
                // @@GET is authoritative; an empty section must stay UNKNOWN instead of
                // re-parsing check/set/save lines that can end in a bare digit.
                int actual = getOut.isEmpty() ? -1 : HideManager.featureState(getOut);
                boolean applied = value == 1 ? actual == 1 : actual == 0;
                LogStore.add(a, "设置内核特性 " + name + "=" + value
                        + " → " + (skipped ? "已跳过" : applied && r.ok() ? "成功"
                        : "失败(exit " + r.code + "，回读=" + actual + ")"));
                if ("umount_modules".equals(name) && r.code == 3) {
                    a.toast("游戏进程还在跑，本小姐不会在启动后切换模块挂载。");
                    if (onNotApplied != null) onNotApplied.run();
                    return;
                }
                if (skipped) {
                    a.toast("当前内核不支持或已由模块托管，已跳过。哼，才不想乱动你的内核。");
                    if (onNotApplied != null) onNotApplied.run();
                } else if (r.ok() && applied) {
                    // The module preference and its post-reboot bit are written only by the
                    // sequence-guarded callback in addKsuModulesToggle(), never here.
                    if (value == 1) HideManager.addPendingFeature(a, name);
                    else HideManager.removePendingFeature(a, name);
                    if (onSuccess != null) onSuccess.run();
                } else if (onNotApplied != null) {
                    a.toast(actual < 0 ? "哼，回读失败，去看日志啦。"
                            : "结果与请求不一致，已帮你把开关恢复，别乱猜。");
                    onNotApplied.run();
                }
            }
        }, false);
    }

    /** KernelPatch branch marker toggle. Absence of a 4-series backend is a skip, never a success. */
    private void setMarker(final String feature, final boolean want, final Runnable onSuccess,
                           final Runnable onNotApplied) {
        String cmd = markerScript(feature, want);
        runShell(markerLabel(feature) + (want ? "：开启" : "：关闭"), cmd, new ShellCallback() {
            @Override public void onResult(Shell.Result r) {
                boolean skipped = r.code == 2;
                LogStore.add(a, markerLabel(feature) + "=" + want
                        + " → " + (skipped ? "跳过" : r.ok() ? "成功" : "失败"));
                if (skipped) {
                    a.toast("哼，" + markerLabel(feature) + "条件不满足，开关已回滚，去看日志啦，笨蛋。");
                    if (onNotApplied != null) onNotApplied.run();
                } else if (r.ok()) {
                    // Marker writes take effect at next boot; record that so the UI says
                    // "待重启" instead of pretending the switch is already verified.
                    if (want) HideManager.addPendingFeature(a, feature);
                    else HideManager.removePendingFeature(a, feature);
                    if (onSuccess != null) onSuccess.run();
                } else if (onNotApplied != null) {
                    onNotApplied.run();
                }
            }
        }, false);
    }

    private static String markerLabel(String feature) {
        if ("apatch_hide".equals(feature)) return "APatch/KP selinux_hide";
        if ("fp_hide".equals(feature)) return "FolkPatch Hide";
        if ("fp_umount".equals(feature)) return "FolkPatch Umount";
        if ("fp_pathhide".equals(feature)) return "FolkPatch 路径隐藏";
        if ("fp_spoof".equals(feature)) return "FolkPatch 内核伪装";
        return feature;
    }

    /** Builds a marker-file toggle: current /data/adb/ap paths plus legacy /data/adb paths. */
    private String markerScript(String feature, boolean want) {
        String cur;
        String legacy;
        String mkdir;
        if ("apatch_hide".equals(feature)) {
            cur = "/data/adb/ap/selinux_hide";
            legacy = "";
            mkdir = "mkdir -p /data/adb/ap\n";
        } else if ("fp_hide".equals(feature)) {
            cur = "/data/adb/ap/hide_service";
            legacy = "/data/adb/.hide_service_enable";
            mkdir = "mkdir -p /data/adb/ap\n";
        } else if ("fp_umount".equals(feature)) {
            cur = "/data/adb/ap/umount_service";
            legacy = "/data/adb/.umount_service_enable";
            mkdir = "mkdir -p /data/adb/ap\n";
        } else if ("fp_pathhide".equals(feature)) {
            cur = "/data/adb/ap/pathhide/enabled";
            legacy = "/data/adb/fp/pathhide/enabled";
            mkdir = "mkdir -p /data/adb/ap/pathhide /data/adb/fp/pathhide\n";
        } else {
            cur = "/data/adb/ap/uts_enable";
            legacy = "/data/adb/.uts_spoof_enable";
            mkdir = "mkdir -p /data/adb/ap\n";
        }
        String head = ""
                + "RC=0\n"
                + "BACKEND=''\n"
                + "for x in /data/adb/apd /data/adb/ap/bin/apd /data/adb/apatch/bin/apd \\\n"
                + "         /data/adb/kernelpatch/apd /data/adb/kpatch \\\n"
                + "         /data/adb/ap/bin/fpd /data/adb/fp/bin/fpd; do\n"
                + "  [ -x \"$x\" ] && BACKEND=\"$x\" && break\n"
                + "done\n"
                + "[ -z \"$BACKEND\" ] && BACKEND=$(command -v apd 2>/dev/null)\n"
                + "[ -z \"$BACKEND\" ] && BACKEND=$(command -v fpd 2>/dev/null)\n"
                + "if [ -z \"$BACKEND\" ]; then echo '未检测到 APatch / KernelPatch / FolkPatch'; exit 2; fi\n"
                + "echo \"后端: $BACKEND\"\n"
                + mkdir;
        // FolkPatch checks marker existence only. Hide/Umount additionally run fpd immediately;
        // PathHide and UTS are applied by the kernel/daemon and need a reboot for full effect.
        String immediateFlag = "fp_hide".equals(feature) ? "-hide"
                : ("fp_umount".equals(feature) ? "-umount" : "");
        StringBuilder body = new StringBuilder();
        String[] targets = legacy.isEmpty() ? new String[]{cur} : new String[]{cur, legacy};
        if (want) {
            if ("fp_pathhide".equals(feature)) {
                body.append(DetectCatalog.pathHideConfigScript(a))
                        .append("[ \"$QC_UIDS_OK\" -eq 1 ] || { echo '未解析到检测 App UID，跳过全局路径隐藏以免误伤'; exit 2; }\n");
            }
            if ("fp_spoof".equals(feature)) {
                body.append("if [ ! -s /data/adb/ap/uts_config ] && [ ! -s /data/adb/.uts_spoof_config ]; then\n")
                        .append("  REL=$(getprop ro.build.version.release 2>/dev/null)\n")
                        .append("  INC=$(getprop ro.build.version.incremental 2>/dev/null)\n")
                        .append("  KREL=$(uname -r 2>/dev/null)\n")
                        .append("  BDATE=$(getprop ro.build.date 2>/dev/null)\n")
                        .append("  FP=$(getprop ro.build.fingerprint 2>/dev/null | sed 's/-test-keys$//')\n")
                        .append("  if [ -z \"$REL\" ] || [ -z \"$KREL\" ]; then echo '读取系统版本失败，无法生成 uts_config'; exit 2; fi\n")
                        .append("  printf 'release=%s\\nversion=%s\\nkernel=%s\\nbuild_date=%s\\nfingerprint=%s\\n' \"$REL\" \"$INC\" \"$KREL\" \"$BDATE\" \"$FP\" > /data/adb/ap/uts_config || exit 1\n")
                        .append("  chmod 600 /data/adb/ap/uts_config 2>/dev/null || true\n")
                        .append("  RP=''\n")
                        .append("  for x in /data/adb/magisk/resetprop /data/adb/ksu/bin/resetprop /data/adb/ap/bin/resetprop; do [ -x \"$x\" ] && RP=\"$x\" && break; done\n")
                        .append("  [ -z \"$RP\" ] && RP=$(command -v resetprop 2>/dev/null)\n")
                        .append("  EXP_RP=0; OK_RP=0\n")
                        .append("  [ -n \"$BDATE\" ] && EXP_RP=$((EXP_RP+1))\n")
                        .append("  [ -n \"$FP\" ] && EXP_RP=$((EXP_RP+1))\n")
                        .append("  if [ -n \"$RP\" ]; then\n")
                        .append("    [ -n \"$BDATE\" ] && \"$RP\" ro.build.date \"$BDATE\" 2>&1 && OK_RP=$((OK_RP+1))\n")
                        .append("    [ -n \"$FP\" ] && \"$RP\" ro.build.fingerprint \"$FP\" 2>&1 && OK_RP=$((OK_RP+1))\n")
                        .append("    echo \"可见值 resetprop：成功 $OK_RP / 预期 $EXP_RP\"\n")
                        .append("  fi\n")
                        .append("  if [ -n \"$RP\" ] && [ \"$EXP_RP\" -gt 0 ] && [ \"$OK_RP\" -eq \"$EXP_RP\" ]; then\n")
                        .append("    echo '可见值已伪装：ro.build.date / fingerprint；硬件证明未改'\n")
                        .append("  else\n")
                        .append("    echo '可见值未改写（无 resetprop 或执行失败）：仅写入 uts_config，需重启由后端应用；不判失败'\n")
                        .append("  fi\n")
                        .append("  echo '已自动生成 uts_config（release / version / kernel / build_date / fingerprint）'\n")
                        .append("fi\n");
            }
            for (String p : targets) {
                body.append(": > ").append(p).append(" || exit 1\n");
                body.append("chmod 600 ").append(p).append(" 2>/dev/null || true\n");
            }
            body.append("echo '已写入 ").append(markerLabel(feature)).append(" 标记'\n");
            if ("fp_umount".equals(feature)) {
                body.append(DetectCatalog.umountPathScript(a))
                        .append("echo \"UmountPATH 条目：$(grep -c . /data/adb/ap/UmountPATH 2>/dev/null || echo 0)\"\n");
            }
            if ("fp_pathhide".equals(feature)) {
                body.append("echo \"路径隐藏已按 $(grep -c . /data/adb/ap/pathhide/paths 2>/dev/null || true) 条路径 / $(grep -c . /data/adb/ap/pathhide/uids 2>/dev/null || true) 个检测 UID 下发\"\n");
            }
            if (!immediateFlag.isEmpty()) {
                body.append("FPD=''\n")
                        .append("for x in /data/adb/ap/bin/fpd /data/adb/fp/bin/fpd; do [ -x \"$x\" ] && FPD=\"$x\" && break; done\n")
                        .append("[ -z \"$FPD\" ] && FPD=$(command -v fpd 2>/dev/null)\n")
                        .append("if [ -n \"$FPD\" ]; then\n")
                        .append("  echo \"立即执行：$FPD ").append(immediateFlag).append("\"\n")
                        .append("  \"$FPD\" ").append(immediateFlag)
                        .append(" 2>&1 || { echo '立即执行失败，不能算作隐藏生效'; RC=1; }\n")
                        .append("else\n")
                        .append("  echo '未找到 fpd，标记将在下次启动时由后端应用'\n")
                        .append("fi\n");
            }
        } else {
            for (String p : targets) {
                body.append("rm -f ").append(p).append(" || exit 1\n");
            }
            body.append("echo '已移除 ").append(markerLabel(feature)).append(" 标记'\n");
        }
        body.append("echo '提示：标记类开关通常重启后完整生效'\n");
        body.append("exit $RC\n");
        return head + body.toString();
    }

    /** Magisk DenyList toggle: add targets on, remove targets off. Absence of Magisk is a skip. */
    private void setMagiskDeny(final boolean want, final Runnable onSuccess, final Runnable onNotApplied) {
        String cmd = ""
                + "MG=$(command -v magisk 2>/dev/null); [ -z \"$MG\" ] && [ -x /data/adb/magisk/magisk ] && MG=/data/adb/magisk/magisk\n"
                + "if [ -z \"$MG\" ]; then echo '未检测到 Magisk'; exit 2; fi\n"
                + (want
                    ? "\"$MG\" --denylist enable 2>&1 || exit 1\n"
                        + "OK=0; BAD=0\n"
                        + "for p in " + DetectCatalog.packageListShell(a) + "; do\n"
                        + "  if \"$MG\" --denylist add \"$p\" 2>&1; then OK=$((OK+1)); else BAD=$((BAD+1)); fi\n"
                        + "done\n"
                        + "echo \"DenyList 添加：成功 $OK / 失败 $BAD\"\n"
                        + "[ \"$BAD\" -eq 0 ] || exit 1\n"
                    : "OK=0; BAD=0\n"
                        + "for p in " + DetectCatalog.packageListShell(a) + "; do\n"
                        + "  if \"$MG\" --denylist rm \"$p\" 2>&1; then OK=$((OK+1)); else BAD=$((BAD+1)); fi\n"
                        + "done\n"
                        + "echo \"DenyList 移除：成功 $OK / 失败 $BAD\"\n"
                        + "\"$MG\" --denylist disable 2>&1 || BAD=$((BAD+1))\n"
                        + "[ \"$BAD\" -eq 0 ] || exit 1\n")
                + "echo \"DenyList 条目数: $(\"$MG\" --denylist ls 2>/dev/null | grep -c .)\"\n";
        runShell("Magisk DenyList " + (want ? "开" : "关"), cmd, new ShellCallback() {
            @Override public void onResult(Shell.Result r) {
                boolean skipped = r.code == 2;
                LogStore.add(a, "Magisk DenyList=" + want
                        + " → " + (skipped ? "跳过" : r.ok() ? "成功" : "失败"));
                if (skipped) { a.toast("未检测到 Magisk 后端，已跳过"); if (onNotApplied != null) onNotApplied.run(); }
                else if (r.ok()) { if (onSuccess != null) onSuccess.run(); }
                else if (onNotApplied != null) onNotApplied.run();
            }
        }, false);
    }

    private interface ShellCallback {
        void onResult(Shell.Result r);
    }

    private void runShell(String title, final String cmd) {
        runShell(title, cmd, null);
    }

    private void runShell(String title, final String cmd, final ShellCallback cb) {
        runShell(title, cmd, cb, true);
    }

    /**
     * Toggle commands run silently: the switch already moved, the callback prints a short toast,
     * and a modal "shell output" dialog after every switch is what made settings feel stuck.
     */
    private void runShell(String title, final String cmd, final ShellCallback cb,
                          final boolean verbose) {
        if (a.root() == null || !a.root().granted) {
            a.toast("请先授予 Root 权限，笨蛋。");
            if (cb != null) cb.onResult(new Shell.Result(-1, "无 Root 授权"));
            return;
        }
        final MainActivity.ProgressHandle ph = verbose
                ? a.showProgress(title, "正在执行内核命令…") : a.silentProgress();
        a.runBg(new Runnable() {
            @Override
            public void run() {
                final Shell.Result r = Shell.run(cmd, 90000L);
                ph.dismiss();
                a.post(new Runnable() {
                    @Override
                    public void run() {
                        if (verbose && a.alive()) a.showText(title,
                                (r.out == null || r.out.trim().isEmpty()
                                        ? "没有输出。" : r.out) + "\n\n[exit " + r.code + "]");
                        if (cb != null) cb.onResult(r);
                    }
                });
            }
        });
    }
}

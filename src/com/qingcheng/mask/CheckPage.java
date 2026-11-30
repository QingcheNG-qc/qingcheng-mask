package com.qingcheng.mask;

import android.app.AlertDialog;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** Environment self-check: backend, kernel, modules and hide-chain verification. */
final class CheckPage implements MainActivity.Page {

    private static final int OK = 0;
    private static final int WARN = 1;
    private static final int FAIL = 2;

    private final MainActivity a;
    private LinearLayout col;
    private boolean checking;
    private String report = "";
    private final List<Item> items = new ArrayList<>();
    private long checkTime;

    CheckPage(MainActivity a) {
        this.a = a;
    }

    private static final class Item {
        final String name;
        final int level;
        final String detail;

        Item(String name, int level, String detail) {
            this.name = name;
            this.level = level;
            this.detail = detail == null ? "" : detail;
        }
    }

    @Override
    public View build() {
        col = AppUi.page(a);
        ScrollView sv = AppUi.scroll(a, col);
        render();
        return sv;
    }

    @Override
    public void refresh() {
        if (col == null) return;
        col.removeAllViews();
        render();
    }

    private void render() {
        if (col == null) return;
        col.removeAllViews(); // render() is also called directly after async loads; always redraw from scratch
        renderHeader();
        renderSummary();
        renderActions();
        renderResults();
        renderTargets();
        renderLog();
    }

    private void renderHeader() {
        LinearLayout top = AppUi.row(a);
        LinearLayout titles = AppUi.column(a);
        titles.addView(AppUi.title(a, "环境自查"));
        TextView sub = AppUi.text(a, "KERNEL · BACKEND · MODULE · HIDE CHAIN", 9f,
                AppUi.ACCENT_DEEP, true);
        sub.setLetterSpacing(0.08f);
        titles.addView(sub, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 4), 0, 0));
        titles.addView(AppUi.sassyText(a, "笨蛋，光看可查不出问题，快点跑一次自查啦。", 10f, AppUi.MUTED),
                AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 3), 0, 0));
        top.addView(titles, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        RootManager.Info info = a.root();
        top.addView(AppUi.pill(a,
                info == null ? "读取中" : (info.granted ? "Root 已连接" : "未授权"),
                info != null && info.granted ? AppUi.OK : AppUi.WARN,
                info != null && info.granted ? AppUi.OK_TINT : AppUi.WARN_TINT));
        AppUi.add(col, top, 4);
    }

    private void renderSummary() {
        int ok = 0;
        int warn = 0;
        int fail = 0;
        for (Item i : items) {
            if (i.level == OK) ok++;
            else if (i.level == WARN) warn++;
            else fail++;
        }
        LinearLayout card = new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(AppUi.dp(a, 18), AppUi.dp(a, 17), AppUi.dp(a, 18), AppUi.dp(a, 17));
        card.setBackground(AppUi.glass(a, 23, AppUi.LINE));

        card.addView(AppUi.text(a, checkTime == 0 ? "哼，还没查过呢"
                : "上次自查 " + new java.text.SimpleDateFormat("MM-dd HH:mm:ss",
                java.util.Locale.US).format(new java.util.Date(checkTime)),
                10f, AppUi.MUTED, false));

        LinearLayout row = AppUi.row(a);
        row.addView(stat("正常", String.valueOf(ok), AppUi.OK), new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(stat("注意", String.valueOf(warn), AppUi.WARN), new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(stat("缺失", String.valueOf(fail), AppUi.DANGER), new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(row, AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 10), 0, 0));
        AppUi.add(col, card, 14);
    }

    private View stat(String label, String value, int color) {
        LinearLayout box = AppUi.column(a);
        box.setGravity(Gravity.CENTER);
        TextView v = AppUi.text(a, value, 22f, color, true);
        v.setGravity(Gravity.CENTER);
        box.addView(v);
        TextView l = AppUi.text(a, label, 10f, AppUi.MUTED, false);
        l.setGravity(Gravity.CENTER);
        box.addView(l);
        return box;
    }

    private void renderActions() {
        TextView run = AppUi.action(a, checking ? "哼，正在检查啦…" : "哼，跑一次完整自查", true);
        run.setEnabled(!checking);
        run.setAlpha(checking ? 0.65f : 1f);
        run.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                runCheck();
            }
        });
        AppUi.add(col, run, 14);

        LinearLayout row = AppUi.row(a);
        TextView copy = AppUi.smallAction(a, "哼，复制报告", AppUi.ACCENT);
        copy.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (report.isEmpty()) a.toast("笨蛋，先跑一次自查啦。");
                else a.copy(report);
            }
        });
        row.addView(copy, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView log = AppUi.smallAction(a, "哼，看看日志", AppUi.MUTED);
        log.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showLog();
            }
        });
        row.addView(log, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, AppUi.dp(a, 8), 0, 0, 0));
        TextView view = AppUi.smallAction(a, "哼，查看报告", AppUi.MUTED);
        view.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showReportDialog();
            }
        });
        row.addView(view, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, AppUi.dp(a, 8), 0, 0, 0));
        AppUi.add(col, row, 8);
    }

    private void renderResults() {
        AppUi.add(col, AppUi.section(a, "检查明细"), 20);
        if (items.isEmpty()) {
            LinearLayout card = AppUi.card(a);
            card.setGravity(Gravity.CENTER);
            card.addView(AppUi.sassyText(a, "哼，还没检查过呢，笨蛋。", 15f, AppUi.TEXT));
            card.addView(AppUi.text(a, "点击上方按钮开始检查；只会读取 Root 后端、内核 KMI、模块目录"
                    + "与隐藏配置，不会修改任何系统文件。", 10f, AppUi.MUTED, false),
                    AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 6), 0, 0));
            AppUi.add(col, card, 8);
            return;
        }
        for (Item i : items) {
            LinearLayout card = AppUi.card(a);
            card.setPadding(AppUi.dp(a, 14), AppUi.dp(a, 12), AppUi.dp(a, 14), AppUi.dp(a, 12));
            LinearLayout top = AppUi.row(a);
            int color = i.level == OK ? AppUi.OK : (i.level == WARN ? AppUi.WARN : AppUi.DANGER);
            top.addView(AppUi.text(a, "●", 10f, color, false));
            top.addView(AppUi.text(a, i.name, 13f, AppUi.TEXT, true),
                    AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT, AppUi.dp(a, 7), 0, 0, 0));
            top.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1f));
            String tag = i.level == OK ? "正常" : (i.level == WARN ? "注意" : "缺失");
            top.addView(AppUi.pill(a, tag, color,
                    i.level == OK ? AppUi.OK_TINT : (i.level == WARN ? AppUi.WARN_TINT : AppUi.DANGER_TINT)));
            card.addView(top);
            if (!i.detail.isEmpty()) {
                TextView d = AppUi.text(a, i.detail, 10f, AppUi.MUTED, false);
                d.setTextIsSelectable(true);
                card.addView(d, AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 6), 0, 0));
            }
            AppUi.add(col, card, 8);
        }
    }

    private void renderTargets() {
        int n = DetectCatalog.installedCount(a);
        LinearLayout card = AppUi.card(a);
        LinearLayout top = AppUi.row(a);
        top.addView(AppUi.text(a, "哼，检测目标规则", 14f, AppUi.TEXT, true),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(AppUi.pill(a, DetectCatalog.APPS.length + " / " + DetectCatalog.APPS.length,
                AppUi.OK, AppUi.OK_TINT));
        card.addView(top);
        card.addView(AppUi.text(a, "隐藏规则固定覆盖全部 " + DetectCatalog.APPS.length
                        + " 个包名，与本机是否安装无关。\n本机已安装 " + n + " / "
                        + DetectCatalog.APPS.length
                        + " 个；实际生效数量请以「功能」页回读为准。",
                10f, AppUi.MUTED, false), AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 6), 0, 0));
        TextView view = AppUi.smallAction(a, "哼，看看目标列表", AppUi.ACCENT);
        view.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                a.showDetectTargets();
            }
        });
        card.addView(view, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 10), 0, 0));
        AppUi.add(col, card, 14);
    }

    private void renderLog() {
        LinearLayout card = AppUi.card(a);
        card.addView(AppUi.text(a, "哼，最近操作", 14f, AppUi.TEXT, true));
        String log = LogStore.read(a);
        String[] lines = log.split("\\n");
        StringBuilder tail = new StringBuilder();
        int from = Math.max(0, lines.length - 6);
        for (int i = from; i < lines.length; i++) {
            if (tail.length() > 0) tail.append('\n');
            tail.append(lines[i]);
        }
        TextView t = AppUi.text(a, tail.toString(), 10f, AppUi.MUTED, false);
        t.setTextIsSelectable(true);
        card.addView(t, AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 7), 0, 0));
        AppUi.add(col, card, 12);
    }

    private void showLog() {
        a.showText("操作日志", LogStore.read(a));
    }

    private void runCheck() {
        if (checking) return;
        checking = true;
        render();
        a.runBg(new Runnable() {
            @Override
            public void run() {
                final RootManager.Info info;
                final List<Item> result;
                final String text;
                final long now;
                try {
                    // A self-check must not report a cached "granted" from minutes ago.
                    info = a.rootManager.detect();
                    result = evaluate(info);
                    text = buildReport(info, result);
                    now = System.currentTimeMillis();
                } catch (Exception e) {
                    final String error = e.getMessage() == null ? "未知错误" : e.getMessage();
                    a.post(new Runnable() {
                        @Override public void run() {
                            if (!a.alive()) return;
                            checking = false;
                            render();
                            a.showText("哼，自查异常", error);
                        }
                    });
                    return;
                }
                a.post(new Runnable() {
                    @Override
                    public void run() {
                        if (!a.alive()) return;
                        items.clear();
                        items.addAll(result);
                        report = text;
                        checkTime = now;
                        checking = false;
                        // A fresh detect here must feed the canonical mode state; otherwise the
                        // report can say "Root connected" while the mask still shows "未安装".
                        if (info.granted) a.reloadRoot();
                        LogStore.add(a, "环境自查完成：" + count(result, OK) + " 正常 / "
                                + count(result, WARN) + " 注意 / " + count(result, FAIL) + " 缺失");
                        render();
                    }
                });
            }
        });
    }

    private static int level(boolean configured, boolean effective) {
        if (!configured) return WARN;
        return effective ? OK : WARN;
    }

    private static int count(List<Item> list, int level) {
        int n = 0;
        for (Item i : list) if (i.level == level) n++;
        return n;
    }

    private List<Item> evaluate(RootManager.Info info) {
        List<Item> out = new ArrayList<>();

        out.add(new Item("Root 授权", info != null && info.granted ? OK : FAIL,
                info == null ? "未检测到 Root 环境"
                        : (info.granted ? info.backend + " · " + info.suPath
                                : "DF / GhostLock 请选择倾城为 SU 管理器；或授权 Binder / 本地 Root")));

        String kernel = info == null ? "" : info.kernel;
        String kmi = info == null ? "未知" : info.kernelKmi;
        out.add(new Item("内核兼容性", info != null && info.kernelSupported ? OK : WARN,
                KernelCompat.supportText(kernel)));

        RootManager.Info dev = info;
        String parts = dev == null ? "" : dev.bootPartitions;
        out.add(new Item("启动分区", !parts.isEmpty() ? OK : WARN,
                parts.isEmpty() ? "未能读取 /dev/block/by-name（需要 Root）"
                        : parts + (dev.slotSuffix.isEmpty() ? "" : "\n当前槽位 " + dev.slotSuffix)
                        + "\n修补前必须确认目标分区，刷回时写回同一分区；"
                        + (dev.hasInitBoot ? "本机有 init_boot（5/6 系 KSU 类增强综合版 ramdisk/insmod 注入）"
                        : "本机无 init_boot")));

        boolean legacyKernel = KernelCompat.isLegacyFamily(kernel);
        boolean modernKernel = KernelCompat.isModernFamily(kernel);
        boolean exactKmi = KernelCompat.exactKmi(kmi);
        boolean kmiOk = info != null && info.kernelSupported
                && (legacyKernel || !modernKernel || exactKmi);
        String kmiDetail = "当前 " + (info == null ? "未知" : info.kernelDisplay())
                + "；KSU kernelsu.ko 按 Android 代际 + 内核小版本精确匹配";
        if (legacyKernel) {
            kmiDetail += "\n4 系走 kpimg/kptools 内核注入，不需要 KSU KMI";
        } else if (!modernKernel) {
            kmiDetail += "\n该内核不在 3.18-6.18 支持范围内";
        } else if (!exactKmi) {
            kmiDetail += "\n该 KMI 不是 KSU-Next v3.4.2 精确支持的版本，LKM 路线将 fail-closed 回退通用 Boot 注入";
        }
        out.add(new Item("KMI 映射", kmiOk ? OK : WARN, kmiDetail));

        String selinux = info == null ? "" : info.selinux;
        out.add(new Item("SELinux", !selinux.isEmpty() && !"未知".equals(selinux) ? OK : WARN,
                selinux.isEmpty() ? "未能读取" : selinux));

        String boot = info == null ? "" : RootManager.section(info.raw, "@@BOOT").trim();
        String locked = value(boot, "locked=");
        String verified = value(boot, "verified=");
        boolean unlocked = "0".equals(locked) || "unlocked".equalsIgnoreCase(verified);
        out.add(new Item("启动状态", unlocked ? WARN : OK,
                boot.isEmpty() ? "未能读取启动属性"
                        : "locked=" + (locked.isEmpty() ? "?" : locked)
                        + " · verified=" + (verified.isEmpty() ? "?" : verified)
                        + (unlocked ? "；建议配合 TrickyStore / KeyMint 隐藏" : "")
                        + "\n启动状态只伪装可见属性，硬件 Key Attestation / Play Integrity 无法伪造"));

        out.add(new Item("后端路径", info == null ? FAIL : (info.granted ? OK : WARN),
                info == null ? "无" : "SU " + (info.suPath.isEmpty() ? "—" : info.suPath)
                        + "\nKSU " + (info.ksudPath.isEmpty() ? "—" : info.ksudPath)
                        + "\nAPatch " + (info.apdPath.isEmpty() ? "—" : info.apdPath)
                        + "\nMagisk " + (info.magiskPath.isEmpty() ? "—" : info.magiskPath)
                        + "\n自有内核 Root 探针：" + (info.ownKernelRoot ? "命中（ksud / apd）"
                        : "未命中（ksud / apd 版本探针均未跑通）")
                        + "\n管理器驱动本次 su：" + (info.hasKnownManager() ? "是"
                        : "否" + (StealthManager.kernelInstalled(a) ? "；镜像标记已装" : ""))));

        int modules = info == null ? 0 : info.moduleCount;
        out.add(new Item("已安装模块", modules > 0 ? OK : WARN,
                modules + " 个；模块目录 /data/adb/modules"
                        + (modules > 0 ? "" : "（隐藏链路需要单独安装模块）")));

        HideManager.Status hs = new HideManager(a).detect(info);
        if (info == null || !info.granted || !hs.available) {
            out.add(new Item("隐藏链路", FAIL, hs.message));
        } else {
            out.add(new Item("FuseHide", hs.fuse.configured ? OK
                            : (hs.fuse.modulePresent ? WARN : FAIL), hs.fuse.detail));
            out.add(new Item("Zygisk Next", hs.zygisk.configured ? OK
                            : (hs.zygisk.modulePresent ? WARN : FAIL), hs.zygisk.detail));
            out.add(new Item("HMA-OSS", !hs.hma.configured ? (hs.hma.modulePresent ? WARN : FAIL)
                            : (hs.hmaEffective ? OK : WARN), hs.hma.detail));
            out.add(new Item("内核级隐藏", hs.kernel.configured ? OK : WARN, hs.kernel.detail));
            out.add(new Item("qc-hide KPM", hs.kpmEffective ? OK : WARN, hs.kpmDetail));
            out.add(new Item("KSU SELinux 隐藏", level(hs.selinuxHide, hs.selinuxHideEffective),
                    hs.selinuxHideDetail));
            out.add(new Item("KSU mount_hide", level(hs.mountHide, hs.mountHideEffective),
                    hs.mountHideDetail));
            out.add(new Item("KSU kernel_umount", level(hs.kernelUmount, hs.kernelUmountEffective),
                    hs.kernelUmountDetail));
            out.add(new Item("KSU 模块挂载", hs.ksuModulesSupported
                            ? (hs.ksuModulesOpen ? OK : WARN) : WARN,
                    hs.ksuModulesOpenDetail));
            out.add(new Item("APatch/KP selinux_hide", level(hs.apatchHide, hs.apatchHideEffective),
                    hs.apatchHideDetail));
            out.add(new Item("FolkPatch Hide", level(hs.fpHide, hs.fpHideEffective), hs.fpHideDetail));
            out.add(new Item("FolkPatch Umount", level(hs.fpUmount, hs.fpUmountEffective),
                    hs.fpUmountDetail));
            out.add(new Item("路径隐藏", level(hs.fpPathHide, hs.fpPathHideEffective),
                    hs.fpPathHideDetail));
            out.add(new Item("内核伪装", level(hs.fpSpoof, hs.fpSpoofEffective), hs.fpSpoofDetail));
            // Never render a green verdict from a single lucky feature while others are still
            // written-but-unverified. Every configured feature needs detection-view evidence.
            out.add(new Item("检测视角对比",
                    hs.effectReadable && HideManager.allEffective(hs) ? OK : WARN,
                    hs.effectDetail));
            // Two keystore2 hooks running together is a hard conflict, not a yellow note. Put the
            // reason in front of every affected row so the user cannot read a stale green.
            String conflict = hs.ommegaConflict
                    ? "【互斥告警】Ommega 与 TrickyStore / TEESimulator / oh_my_keymint 同开，"
                    : "";
            // On a proven RKA route the local key modules are intentionally absent; that is not a
            // failure. Without proof, absence still means no keystore chain and stays a hard FAIL.
            boolean rkaProven = hs.ommegaConfigured;
            String rkaNote = rkaProven ? "本路线不需要（RKA 已实证） · " : "";
            out.add(new Item("TrickyStore", hs.ommegaConflict ? FAIL
                            : (hs.tricky.configured ? OK
                            : (hs.tricky.modulePresent ? WARN : (rkaProven ? WARN : FAIL))),
                    conflict + rkaNote + hs.tricky.detail));
            out.add(new Item("隐藏 BL", hs.ommegaConflict ? FAIL
                            : (hs.keymint.configured ? OK
                            : (hs.keymint.modulePresent ? WARN : (rkaProven ? WARN : FAIL))),
                    conflict + rkaNote + hs.keymint.detail));
            // Optional tactical path: absence is not a failure, but an incomplete/present-but-
            // unverified Ommega setup must never read as green.
            out.add(new Item("远程 TEE 转发", hs.ommegaConflict ? FAIL
                            : (hs.ommega.configured ? OK : WARN),
                    conflict + hs.ommega.detail));
        }

        int targets = DetectCatalog.installedCount(a);
        int games = DetectCatalog.installedGameCount(a);
        out.add(new Item("检测应用 / 游戏", targets == 0 ? OK : WARN,
                targets == 0 ? "本机未安装 " + DetectCatalog.allPackages(a).size()
                        + " 个固定检测/游戏目标"
                        : "本机已安装 " + targets + " 个（含游戏 " + games
                        + " 个），逐个启动只验证环境视图，不代表通过反作弊"));
        return out;
    }

    private static String value(String text, String key) {
        for (String line : text.split("\\n")) {
            String t = line.trim();
            if (t.startsWith(key)) return t.substring(key.length()).trim();
        }
        return "";
    }

    private String buildReport(RootManager.Info info, List<Item> result) {
        StringBuilder sb = new StringBuilder();
        sb.append("倾城 ").append(UpdateManager.VERSION).append(" · 环境自查报告\n");
        sb.append("时间：").append(new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss",
                java.util.Locale.US).format(new java.util.Date())).append('\n');
        sb.append("设备：").append(info == null ? "未知" : info.model).append('\n');
        sb.append("Android：").append(info == null ? "未知" : info.android).append('\n');
        sb.append("内核：").append(info == null ? "未知" : info.kernelDisplay()).append('\n');
        sb.append("后端：").append(info == null ? "未知" : info.backend).append('\n');
        sb.append('\n');
        for (Item i : result) {
            String tag = i.level == OK ? "[正常] " : (i.level == WARN ? "[注意] " : "[缺失] ");
            sb.append(tag).append(i.name).append("：")
                    .append(i.detail.replace('\n', ' ')).append('\n');
        }
        sb.append("\n说明：倾城不内置提权漏洞；4 系使用 kpimg/kptools 通用内核注入，"
                + "5/6 系使用 KSU 类 KMI 精确 LKM；DF / GhostLock 直接把 Root 交给倾城，"
                + "本地 KSU / Magisk / APatch 场景由对应后端授权。\n"
                + "本次改动能救：DenyList 覆盖（含自定义目标）、可见启动属性、"
                + "密钥证书链（target 命中时）；并把「已生效」判定收紧为 Root 与真实检测 UID"
                + " 双侧 /proc/mounts + /proc/self/mountinfo 都隐藏，避免假绿。\n"
                + "本次改动救不了（仍是红）：春秋 MountScanProbeService / ZygoteProbeService /"
                + " ReadFaultSourceService、Maple IsolatedRuntimeBaselineService 等"
                + " Native / 内核痕迹层；maps、SUS mount、AVC、Kprobe hook、zygote 探针未移植，"
                + "硬件 Key Attestation / Play Integrity 无法伪造。收紧判定只会把这些项从"
                + "假绿打成真红，不会把它们变绿。\n"
                + "5/6 系边界：mount_hide / selinux_hide 是内核态，对春秋 mountinfo / Maple policy"
                + " oracle 有机会改善，但 feature check 返回 unsupported 会静默跳过（看内核 config）；"
                + "SUSFS 未打包、KSU 自带 mount hide 不等于 SUSFS；KSU 管理器 APK 必须装且被 HMA 藏，"
                + "会与「乖，内核已经被本小姐收服了」要求的「无已知管理器」冲突，状态可能停在「你的身体可是本小姐的了哦」/「哼，借你的内核用一用罢了」；"
                + "KMI 不匹配回退 Boot 注入（日志标明回退）；zygote / read fault / isolated baseline /"
                + " Play Integrity 两代都不解决。\n"
                + "口径：本项目改善 Android 环境视图一致性（路径、包可见性、部分挂载/stat 视图），"
                + "不保证通过任何具体游戏反作弊。\n"
                + "腾讯 ACE / FairGuard / NProtect / Maple 的运行时完整性、反注入、硬件证明、服务端行为不覆盖。\n"
                + "PC 端 Vanguard / EAC / BattlEye 完全不适用。\n");
        return sb.toString();
    }

    private void showReportDialog() {
        AlertDialog d = new AlertDialog.Builder(a, R.style.QcDialog)
                .setTitle("哼，自查报告")
                .setMessage(report.isEmpty() ? "笨蛋，先跑一次自查啦。" : report)
                .setPositiveButton("知道啦", null)
                .create();
        a.trackAndShow(d);
    }
}

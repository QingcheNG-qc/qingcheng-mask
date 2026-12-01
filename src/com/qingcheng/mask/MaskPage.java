package com.qingcheng.mask;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.view.Gravity;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import java.io.File;

/**
 * KSU-style manager home: install state, patch/install actions and the four auto-detected modes.
 *
 * The old dial-code gate and the 7KSU patch entry are deliberately gone. Unlocking is password-only.
 */
final class MaskPage implements MainActivity.Page {

    private static final String[] PARTS = new String[]{"boot", "init_boot", "vendor_boot"};

    private final MainActivity a;
    private LinearLayout col;
    private PatchResult lastPatch;

    private static final class PatchResult {
        final File output;
        final String part;
        final String kernel;
        final String log;

        PatchResult(File output, String part, String kernel, String log) {
            this.output = output;
            this.part = part;
            this.kernel = kernel;
            this.log = log == null ? "" : log;
        }
    }

    private interface Choice {
        void onChoose(String partition, String kernel);
    }

    MaskPage(MainActivity a) {
        this.a = a;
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
        col.removeAllViews();
        renderHero();
        renderPatchResult();
        renderModes();
        renderTempRoot();
        renderDevice();
        renderFooter();
    }

    // ------------------------------------------------------------------
    // KSU-style "not installed" hero card
    // ------------------------------------------------------------------

    private void renderHero() {
        int mode = a.currentMaskMode();
        LinearLayout hero = new LinearLayout(a);
        hero.setOrientation(LinearLayout.VERTICAL);
        hero.setPadding(AppUi.dp(a, 19), AppUi.dp(a, 18), AppUi.dp(a, 19), AppUi.dp(a, 18));
        hero.setBackground(AppUi.glass(a, 23, AppUi.LINE));
        hero.setClickable(true);
        hero.setFocusable(true);

        LinearLayout top = AppUi.row(a);
        top.addView(AppUi.avatar(a, 50));
        LinearLayout titles = AppUi.column(a);
        titles.addView(AppUi.text(a, "倾城 Mask", 15f, AppUi.TEXT, true),
                AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT, AppUi.dp(a, 12), 0, 0, 0));
        TextView kernelMgr = AppUi.text(a, "KERNEL ROOT MANAGER", 9f, AppUi.ACCENT_DEEP, true);
        kernelMgr.setSingleLine(true);
        kernelMgr.setEllipsize(android.text.TextUtils.TruncateAt.END);
        titles.addView(kernelMgr,
                AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT, AppUi.dp(a, 12), AppUi.dp(a, 2), 0, 0));
        TextView sassy = AppUi.sassyText(a, "哼，才不是本小姐在等你，笨蛋……只是凑巧想黏你一下。", 10f, AppUi.MUTED);
        sassy.setMaxLines(2);
        sassy.setEllipsize(android.text.TextUtils.TruncateAt.END);
        titles.addView(sassy,
                AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT, AppUi.dp(a, 12), AppUi.dp(a, 3), 0, 0));
        top.addView(titles, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        // Reboot entry: a real 48dp tap target instead of the old tiny overflow glyph.
        TextView reboot = AppUi.text(a, "⋮", 28f, AppUi.ACCENT_DEEP, true);
        reboot.setGravity(Gravity.CENTER);
        reboot.setMinWidth(AppUi.dp(a, 48));
        reboot.setMinHeight(AppUi.dp(a, 48));
        reboot.setPadding(AppUi.dp(a, 6), AppUi.dp(a, 4),
                AppUi.dp(a, 6), AppUi.dp(a, 4));
        reboot.setBackground(AppUi.ripple(a, AppUi.ACCENT_TINT, 14, 0, AppUi.RIPPLE));
        reboot.setClickable(true);
        reboot.setFocusable(true);
        reboot.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showRebootMenu();
            }
        });
        LinearLayout.LayoutParams rebootLp = new LinearLayout.LayoutParams(
                AppUi.dp(a, 48), AppUi.dp(a, 48));
        rebootLp.setMargins(AppUi.dp(a, 8), 0, 0, 0);
        rebootLp.gravity = Gravity.CENTER;
        top.addView(reboot, rebootLp);
        hero.addView(top);

        TextView state = AppUi.text(a, modeName(mode), 30f, AppUi.TEXT, true);
        hero.addView(state, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 18), 0, 0));

        RootManager.Info info = a.root();
        String backend = a.rootLoading() ? "正在读取 Root…"
                : (info == null ? "未检测到 Root 后端" : info.backend);
        TextView heroHint = AppUi.text(a, modeHint(mode) + "\n" + backend,
                11f, AppUi.MUTED, false);
        heroHint.setGravity(Gravity.START);
        hero.addView(heroHint, AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 7), 0, 0));

        LinearLayout action = AppUi.row(a);
        action.addView(AppUi.text(a, "哼，选吧：修补 / 直装 / 装到另一槽，本小姐陪着你。", 11f, AppUi.ACCENT_DEEP, true),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView arrow = AppUi.text(a, "›", 19f, AppUi.ACCENT_DEEP, true);
        arrow.setGravity(Gravity.END);
        action.addView(arrow, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, AppUi.dp(a, 4), 0, 0, 0));
        hero.addView(action, AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 16), 0, 0));

        hero.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showPatchMenu();
            }
        });
        AppUi.add(col, hero, 2);
    }

    private static String modeName(int mode) {
        if (mode == StealthManager.MODE_PARASITIC) return "你的身体可是本小姐的了哦";
        if (mode == StealthManager.MODE_WORKING) return "乖，内核已经被本小姐收服了";
        if (mode == StealthManager.MODE_LKM) return "哼，借你的内核用一用罢了";
        return "哼，还不奉上内核给本小姐";
    }

    private static String modeHint(int mode) {
        if (mode == StealthManager.MODE_PARASITIC)
            return "你的身体可是本小姐的了哦 · 由外部管理器授予 Root";
        if (mode == StealthManager.MODE_WORKING)
            return "乖，内核已经被本小姐收服了 · 已刷入镜像的内核级 Root";
        if (mode == StealthManager.MODE_LKM)
            return "哼，借你的内核用一用罢了 · 内核模块 / 外部提权链路提供 Root，不内置漏洞";
        return "哼，还不奉上内核给本小姐 · 等待检测 Root 或选择修补 / 安装";
    }

    /** Top-right overflow: KSU-style soft reboot / reboot / reboot-to-mode actions. */
    private void showRebootMenu() {
        final AlertDialog[] holder = new AlertDialog[1];
        final boolean[] picked = new boolean[]{false};
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(AppUi.dp(a, 14), AppUi.dp(a, 8),
                AppUi.dp(a, 14), AppUi.dp(a, 8));
        RebootManager.Option[] options = RebootManager.options(a);
        for (int i = 0; i < options.length; i++) {
            final RebootManager.Option option = options[i];
            box.addView(menuRow(String.valueOf(i + 1), option.label, option.desc,
                    new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            if (picked[0]) return; // one confirmation per menu open
                            picked[0] = true;
                            v.setEnabled(false);
                            if (holder[0] != null) holder[0].dismiss();
                            RebootManager.confirmAndRun(a, option);
                        }
                    }, true));
        }
        ScrollView sv = new ScrollView(a);
        sv.addView(box);
        holder[0] = new AlertDialog.Builder(a, R.style.QcDialog)
                .setTitle("哼，重启这种小事，本小姐批准了")
                .setMessage("命令走的可是当前已授权的 su；每一项本小姐都会再问你一遍，别想糊弄过去，笨蛋。")
                .setView(sv)
                .setNegativeButton("关闭", null)
                .create();
        a.trackAndShow(holder[0]);
    }

    private void showPatchMenu() {
        final AlertDialog[] holder = new AlertDialog[1];
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(AppUi.dp(a, 14), AppUi.dp(a, 8),
                AppUi.dp(a, 14), AppUi.dp(a, 8));

        box.addView(menuRow("1", "选择并修补一个文件（本小姐亲自把关）",
                "按内核版本自动分流：4 系全版本交给 LKM【加强版】通用内核注入；5/6 系交给 KSU 类 LKM【增强综合版】。哼，才不会给你乱配模块。",
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (holder[0] != null) holder[0].dismiss();
                        startPatch();
                    }
                }));
        box.addView(menuRow("2", "直接安装（本小姐盯着）",
                "把已修补的 boot / init_boot / vendor_boot 镜像写进当前活动槽位。写坏了可别哭着找本小姐啊，笨蛋。",
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (holder[0] != null) holder[0].dismiss();
                        startFlash(false);
                    }
                }));
        box.addView(menuRow("3", "安装到其他槽位（先说好，不自动切槽）",
                "只写入非活动槽，不自动切换；需要 A/B 分区并且能读出当前槽位。嗯，本小姐可不想你半夜变砖。",
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (holder[0] != null) holder[0].dismiss();
                        startFlash(true);
                    }
                }));

        ScrollView sv = new ScrollView(a);
        sv.addView(box);
        holder[0] = new AlertDialog.Builder(a, R.style.QcDialog)
                .setTitle("哼，安装这件事，得你点头才行")
                .setMessage("点下面的选项吧。刷入前先确认镜像和目标分区对得上，笨蛋，本小姐可不会替你背锅。")
                .setView(sv)
                .setNegativeButton("关闭", null)
                .create();
        a.trackAndShow(holder[0]);
    }

    private View menuRow(String number, String title, String desc, View.OnClickListener click) {
        return menuRow(number, title, desc, click, false);
    }

    /** Compact rows are used by the reboot menu so all options fit without scrolling. */
    private View menuRow(String number, String title, String desc, View.OnClickListener click,
                         boolean compact) {
        LinearLayout row = AppUi.row(a);
        int padH = AppUi.dp(a, compact ? 8 : 12);
        int padV = AppUi.dp(a, compact ? 9 : 13);
        row.setPadding(padH, padV, padH, padV);
        row.setBackground(AppUi.ripple(a, AppUi.SURFACE_SOFT, 14, AppUi.LINE, AppUi.RIPPLE));
        row.setClickable(true);
        row.setFocusable(true);
        row.setOnClickListener(click);

        TextView num = AppUi.text(a, number, compact ? 14f : 17f,
                AppUi.ACCENT_DEEP, true);
        num.setGravity(Gravity.CENTER);
        num.setBackground(AppUi.solid(a, AppUi.ACCENT_TINT, 14, 0));
        int badge = AppUi.dp(a, compact ? 30 : 36);
        num.setWidth(badge);
        num.setHeight(badge);
        row.addView(num);

        int gap = AppUi.dp(a, compact ? 9 : 12);
        LinearLayout texts = AppUi.column(a);
        texts.addView(AppUi.text(a, title, compact ? 12f : 13f, AppUi.TEXT, true),
                AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT, gap, 0, 0, 0));
        texts.addView(AppUi.text(a, desc, compact ? 9.5f : 10f, AppUi.MUTED, false),
                AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT, gap, AppUi.dp(a, 3), 0, 0));
        row.addView(texts, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        return row;
    }

    // ------------------------------------------------------------------
    // Patch: 4.x -> FP, 5.x/6.x -> exclusive
    // ------------------------------------------------------------------

    private void startPatch() {
        // The KMI must come from the running device. A typed kernel string could select a
        // different kernelsu.ko and inject a module into the wrong kernel, so it is read-only.
        // uname/su work belongs off the UI thread: a hung shell must not freeze the page.
        final MainActivity.ProgressHandle ph = a.showProgress(
                "哼，本小姐正在读内核", "正在确认设备内核版本，别催嘛…");
        a.runBg(new Runnable() {
            @Override
            public void run() {
                final String kernel = deviceKernel();
                ph.dismiss();
                a.post(new Runnable() {
                    @Override
                    public void run() {
                        if (!a.alive()) return;
                        if (kernel.isEmpty()) {
                            a.toast("笨蛋，读不到内核版本，修补已阻断——本小姐才不会加载不匹配的模块。");
                            return;
                        }
                        askPartitionAndKernel(kernel, new Choice() {
                            @Override
                            public void onChoose(String partition, String kernelRelease) {
                                a.pickBootImg(new MainActivity.BootCallback() {
                                    @Override
                                    public void onFile(final File file, final String sourceName) {
                                        runPatch(file, sourceName, partition, kernelRelease);
                                    }
                                });
                            }
                        });
                    }
                });
            }
        });
    }

    private void runPatch(final File file, final String sourceName,
                          final String partition, final String kernelRelease) {
        String mismatch = PatchEngine.imagePartitionError(file, sourceName, partition);
        if (mismatch != null) {
            a.showText("哼，镜像和分区对不上", mismatch
                    + "\n\n本小姐拒绝给错误的分区生成修补镜像。");
            return;
        }
        if (!PatchEngine.BUSY.compareAndSet(false, true)) {
            a.toast("哼，已经有个修补任务在跑了，乖乖等一下。");
            return;
        }
        String route = KernelCompat.isLegacyFamily(kernelRelease) ? "4 系 LKM【加强版】"
                : KernelCompat.isModernFamily(kernelRelease) ? "5/6 系 KSU 类 LKM【增强综合版】"
                : "自动分流范围外";
        final MainActivity.ProgressHandle ph = a.showProgress(
                "哼，本小姐正在修补", route + "\n内核 " + kernelRelease + " → " + partition + "\n正在解包并校验镜像…");
        a.runBg(new Runnable() {
            @Override
            public void run() {
                PatchEngine.Result r;
                try {
                    if (!KernelCompat.supported(kernelRelease)) {
                        r = new PatchEngine.Result(false,
                                "[失败] 内核 " + kernelRelease
                                        + " 超出支持范围（3.18-6.18），已阻断修补，避免生成无效镜像。", null);
                    } else if (KernelCompat.isLegacyFamily(kernelRelease)) {
                        r = PatchEngine.fpPatch(a, file, partition, kernelRelease);
                    } else if (KernelCompat.isModernFamily(kernelRelease)) {
                        r = PatchEngine.exclusivePatch(a, file, partition, kernelRelease);
                    } else {
                        r = new PatchEngine.Result(false,
                                "[失败] 内核 " + kernelRelease
                                        + " 不在本流程范围：4 系全版本走 LKM【加强版】，5/6 系走 KSU 类 LKM【增强综合版】。", null);
                    }
                } catch (Exception e) {
                    r = new PatchEngine.Result(false,
                            "[失败] 修补异常：" + (e.getMessage() == null
                                    ? e.getClass().getSimpleName() : e.getMessage()), null);
                }
                final PatchEngine.Result result = r;
                PatchEngine.BUSY.set(false); // always release, even on an unexpected exception
                ph.dismiss();
                a.post(new Runnable() {
                    @Override
                    public void run() {
                        if (!a.alive()) return;
                        if (result.ok) {
                            lastPatch = new PatchResult(result.output, partition, kernelRelease, result.log);
                            LogStore.add(a, "镜像修补成功：" + partition + " / " + kernelRelease);
                        }
                        a.showText(result.ok ? "哼，修补好了啦，别太得意" : "哼，修补失败了……才不是本小姐的错。", result.log);
                        refresh();
                    }
                });
            }
        });
    }

    /** Prefer the rooted detection result; fall back to an unprivileged uname on this device. */
    private String deviceKernel() {
        RootManager.Info info = a.root();
        if (info != null && info.kernel != null && !info.kernel.trim().isEmpty()) {
            return info.kernel.trim();
        }
        Shell.Result r = Shell.runNoRoot("uname -r", 4000L);
        String s = Shell.firstLine(r.out);
        return s == null ? "" : s.trim();
    }

    private void askPartitionAndKernel(String defaultKernel, final Choice choice) {
        final EditText kernelInput = new EditText(a);
        kernelInput.setSingleLine(true);
        kernelInput.setHint("内核版本，例如 4.19.0 / 5.10.0 / 6.1.0（本小姐替你读，别乱填）");
        kernelInput.setText(defaultKernel == null ? "" : defaultKernel);
        kernelInput.setEnabled(false);
        kernelInput.setFocusable(false);
        kernelInput.setTextColor(AppUi.TEXT);
        kernelInput.setHintTextColor(AppUi.FAINT);
        kernelInput.setBackground(AppUi.solid(a, AppUi.SURFACE_SOFT, 12, AppUi.LINE));
        kernelInput.setPadding(AppUi.dp(a, 12), AppUi.dp(a, 10),
                AppUi.dp(a, 12), AppUi.dp(a, 10));

        final Spinner partSpinner = new Spinner(a);
        ArrayAdapter<String> adapter = new ArrayAdapter<String>(a,
                android.R.layout.simple_spinner_item, PARTS);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        partSpinner.setAdapter(adapter);

        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(AppUi.dp(a, 20), AppUi.dp(a, 12),
                AppUi.dp(a, 20), AppUi.dp(a, 6));
        box.addView(AppUi.hint(a, "笨蛋，目标分区必须和原镜像一致，差一个字都不行"));
        box.addView(partSpinner, AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 4), 0, AppUi.dp(a, 10)));
        box.addView(AppUi.hint(a, "哼，内核版本由设备读取，禁止手填——本小姐才不会陪你赌 KMI"));
        box.addView(kernelInput, AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 4), 0, 0));
        box.addView(AppUi.text(a,
                "4 系全版本 → LKM【加强版】（kpimg/kptools 内核注入，非 insmod .ko）。\n"
                        + "5/6 系 → KSU 类 LKM【增强综合版】（KMI 精确匹配 + ramdisk/insmod）；"
                        + "无匹配时仅对确实带 kernel 的 boot 镜像回退通用内核注入，"
                        + "init_boot / VNDRBOOT 的 vendor_boot 必须换匹配 KMI，不会假装能注入。",
                10f, AppUi.MUTED, false),
                AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 10), 0, 0));

        AlertDialog d = new AlertDialog.Builder(a, R.style.QcDialog)
                .setTitle("选择并修补一个文件（本小姐押阵）")
                .setView(box)
                .setNegativeButton("取消", null)
                .setPositiveButton("下一步", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        String k = kernelInput.getText().toString().trim();
                        if (k.isEmpty()) {
                            a.toast("笨蛋，先输入内核版本啊，本小姐还没松口呢。");
                            return;
                        }
                        choice.onChoose(PARTS[partSpinner.getSelectedItemPosition()], k);
                    }
                }).create();
        a.trackAndShow(d);
    }

    private void renderPatchResult() {
        if (lastPatch == null || lastPatch.output == null || !lastPatch.output.isFile()) return;
        LinearLayout card = AppUi.card(a);
        LinearLayout top = AppUi.row(a);
        top.addView(AppUi.text(a, "哼，上次修补结果，本小姐还留着呢", 14f, AppUi.TEXT, true),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView okPill = AppUi.pill(a, "已生成", AppUi.OK, AppUi.OK_TINT);
        okPill.setMaxWidth(AppUi.dp(a, 88));
        top.addView(okPill);
        card.addView(top);
        card.addView(AppUi.text(a,
                "分区：" + lastPatch.part + "\n内核：" + lastPatch.kernel
                        + "\n文件：" + lastPatch.output.getAbsolutePath()
                        + "\nSHA-256: " + PatchEngine.sha256(lastPatch.output),
                10f, AppUi.MUTED, false),
                AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 7), 0, 0));
        TextView log = AppUi.smallAction(a, "哼，查看修补日志（本小姐的记录）", AppUi.ACCENT);
        log.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                a.showText("修补日志", lastPatch.log);
            }
        });
        card.addView(log, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 10), 0, 0));
        AppUi.add(col, card, 12);
    }

    // ------------------------------------------------------------------
    // Direct install / other slot
    // ------------------------------------------------------------------

    private void startFlash(final boolean other) {
        RootManager.Info info = a.root();
        if (info == null || !info.granted) {
            a.showText("需要 Root，笨蛋", "直接安装会写入启动分区，需要 DF / GhostLock 直接把 Root 交给倾城（也就是本小姐），"
                    + "或由本地 Magisk / KernelSU / APatch 授权 Root。\n\n"
                    + "倾城不内置提权漏洞，也不会绕过 Bootloader。");
            return;
        }
        if (other && (info.slotSuffix == null || info.slotSuffix.isEmpty())) {
            a.showText("哼，装不了别的槽位",
                    "当前槽位未知或设备不是 A/B 分区：" + (info.slotSuffix == null ? "" : info.slotSuffix)
                            + "\n只有能明确读出 _a / _b 时才允许写非活动槽。");
            return;
        }
        askPartitionOnly(new Choice() {
            @Override
            public void onChoose(String partition, String kernel) {
                chooseImage(partition, other);
            }
        });
    }

    private void askPartitionOnly(final Choice choice) {
        final Spinner partSpinner = new Spinner(a);
        ArrayAdapter<String> adapter = new ArrayAdapter<String>(a,
                android.R.layout.simple_spinner_item, PARTS);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        partSpinner.setAdapter(adapter);
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(AppUi.dp(a, 20), AppUi.dp(a, 12),
                AppUi.dp(a, 20), AppUi.dp(a, 6));
        box.addView(AppUi.hint(a, "哼，镜像要刷回的分区（选错本小姐会皱眉）"));
        box.addView(partSpinner, AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 6), 0, 0));
        AlertDialog d = new AlertDialog.Builder(a, R.style.QcDialog)
                .setTitle("确认目标分区，笨蛋")
                .setMessage("刷错分区会无法开机。按镜像来源选 boot / init_boot / vendor_boot，嗯？")
                .setView(box)
                .setNegativeButton("取消", null)
                .setPositiveButton("下一步", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        choice.onChoose(PARTS[partSpinner.getSelectedItemPosition()], "");
                    }
                }).create();
        a.trackAndShow(d);
    }

    private void chooseImage(final String partition, final boolean other) {
        if (lastPatch != null && lastPatch.output != null && lastPatch.output.isFile()) {
            AlertDialog d = new AlertDialog.Builder(a, R.style.QcDialog)
                    .setTitle("选择镜像（本小姐帮你看着）")
                    .setMessage("上次修补的镜像：\n" + lastPatch.output.getAbsolutePath()
                            + "\n\n分区 " + lastPatch.part + "，内核 " + lastPatch.kernel)
                    .setPositiveButton("使用上次镜像", new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface dialog, int which) {
                            // The patched image is bound to its original partition. Never let a
                            // newly picked partition silently pair with the previous image.
                            confirmFlash(lastPatch.output, lastPatch.part, other);
                        }
                    })
                    .setNeutralButton("重新选择", new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface dialog, int which) {
                            pickImage(partition, other);
                        }
                    })
                    .setNegativeButton("取消", null)
                    .create();
            a.trackAndShow(d);
        } else {
            pickImage(partition, other);
        }
    }

    private void pickImage(final String partition, final boolean other) {
        a.pickBootImg(new MainActivity.BootCallback() {
            @Override
            public void onFile(File file, String sourceName) {
                String err = PatchEngine.imagePartitionError(file, sourceName, partition);
                if (err != null) {
                    a.showText("哼，镜像和分区对不上", err + "\n\n本小姐不会让它刷进去。");
                    return;
                }
                confirmFlash(file, partition, other);
            }
        });
    }

    private void confirmFlash(final File image, final String partition, final boolean other) {
        String err = PatchEngine.imagePartitionError(image, null, partition);
        if (err != null) {
            a.showText("哼，镜像和分区对不上", err + "\n\n本小姐不会让它刷进去。");
            return;
        }
        RootManager.Info info = a.root();
        // Freeze the slot that was shown in the confirmation dialog; re-reading a.root()
        // at flash time could confirm _a and write _b (or disagree with itself).
        final String slot = info == null ? "" : info.slotSuffix;
        String target = other ? "非活动槽（" + siblingSlot(slot) + "）"
                : "当前活动槽（" + (slot.isEmpty() ? "?" : slot) + "）";
        String msg = "镜像：" + image.getAbsolutePath() + "\n"
                + "目标：" + partition + " · " + target + "\n\n"
                + "写入前会完整备份原分区；不会自动重启，也不会自动切换活动槽。\n"
                + "请再次确认镜像来源与目标分区一致。";
        a.confirm(other ? "安装到其他槽位" : "直接安装", msg, new Runnable() {
            @Override
            public void run() {
                runFlash(image, partition, other, slot);
            }
        });
    }

    private static String siblingSlot(String slot) {
        if ("_a".equals(slot)) return "_b";
        if ("_b".equals(slot)) return "_a";
        return "未知";
    }

    private void runFlash(final File image, final String partition, final boolean other,
                          final String confirmedSlot) {
        final MainActivity.ProgressHandle ph = a.showProgress("哼，正在刷入，乖乖等着",
                "正在备份原分区并写入 " + partition + "…\n请勿强制关机。");
        a.runBg(new Runnable() {
            @Override
            public void run() {
                FlashManager.Result r = other
                        ? FlashManager.flashOtherSlot(image, partition, confirmedSlot)
                        : FlashManager.flashCurrent(image, partition, confirmedSlot);
                final FlashManager.Result result = r;
                ph.dismiss();
                a.post(new Runnable() {
                    @Override
                    public void run() {
                        if (!a.alive()) return;
                        if (result.ok) {
                            // Other slot is not booted: it must NOT flip "内核 Root 已安装".
                            if (other) {
                                LogStore.add(a, "镜像已写入非活动槽 " + partition
                                        + "，当前系统未切换，未标记内核 Root");
                            } else {
                                StealthManager.setKernelInstalled(a, true);
                                LogStore.add(a, "镜像已刷入当前槽 " + partition);
                                a.reloadRoot();
                            }
                        }
                        a.showText(result.ok ? "安装完成" : "安装失败", result.log);
                        refresh();
                    }
                });
            }
        });
    }

    // ------------------------------------------------------------------
    // Four mask modes + device info
    // ------------------------------------------------------------------

    private void renderModes() {
        AppUi.add(col, AppUi.section(a, "模式 · 本小姐自动替你盯着"), 20);
        final int current = a.currentMaskMode();
        addModeCard(1, modeName(StealthManager.MODE_UNINSTALLED), "还没摸到可用 Root；先把内核奉上来，本小姐才肯住进去。",
                StealthManager.MODE_UNINSTALLED, current);
        addModeCard(2, modeName(StealthManager.MODE_PARASITIC), "Magisk / KernelSU / APatch 这些外部管理器，已经把 Root 递到本小姐手心里了。",
                StealthManager.MODE_PARASITIC, current);
        addModeCard(3, modeName(StealthManager.MODE_WORKING), "倾城修补镜像已经刷好，内核级 Root 稳稳的——哼，满意了吧。",
                StealthManager.MODE_WORKING, current);
        addModeCard(4, modeName(StealthManager.MODE_LKM), "ksud 报告 lkm / late-load，或 DF / GhostLock 等外部链路把 Root 借给本小姐；记得在提权工具里选倾城当 SU 管理器哦。",
                StealthManager.MODE_LKM, current);
        AppUi.add(col, AppUi.text(a,
                "模式由 Root 状态自动判定，想手动切？本小姐不允许。\n"
                        + "“应用未安装”伪装页是另一个开关，去设置页偷偷打开吧。",
                10f, AppUi.FAINT, false), 8);
    }

    private void addModeCard(int number, String title, String desc, int mode, int current) {
        LinearLayout card = AppUi.card(a);
        LinearLayout top = AppUi.row(a);
        TextView num = AppUi.text(a, String.valueOf(number), 12f, AppUi.ACCENT_DEEP, true);
        num.setGravity(Gravity.CENTER);
        num.setBackground(AppUi.solid(a, AppUi.ACCENT_TINT, 12, 0));
        num.setWidth(AppUi.dp(a, 26));
        num.setHeight(AppUi.dp(a, 26));
        top.addView(num);
        LinearLayout.LayoutParams titleLp = AppUi.margins(0, LinearLayout.LayoutParams.WRAP_CONTENT,
                AppUi.dp(a, 10), 0, 0, 0);
        titleLp.weight = 1f;
        top.addView(AppUi.text(a, title, 14f, AppUi.TEXT, true), titleLp);
        TextView statePill = AppUi.pill(a, mode == current ? "当前" : "自动",
                mode == current ? AppUi.OK : AppUi.FAINT,
                mode == current ? AppUi.OK_TINT : AppUi.SURFACE_SOFT);
        statePill.setMaxWidth(AppUi.dp(a, 72));
        top.addView(statePill);
        card.addView(top);
        card.addView(AppUi.text(a, desc, 10f, AppUi.MUTED, false),
                AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 7), 0, 0));
        AppUi.add(col, card, 8);
    }

    /** Temporary Root shortcuts, ported from the original Qingcheng one-tap-hide app. */
    private void renderTempRoot() {
        AppUi.add(col, AppUi.section(a, "临时 Root · 本小姐的小抽屉"), 20);
        RootManager.Info info = a.root();
        LinearLayout card = AppUi.card(a);

        LinearLayout top = AppUi.row(a);
        top.addView(AppUi.text(a, "哼，外部提权后的小抽屉，凑近点看", 14f, AppUi.TEXT, true),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView rootPill = AppUi.pill(a,
                info != null && info.granted ? "已授权，哼" : "等本小姐拿到提权",
                info != null && info.granted ? AppUi.OK : AppUi.WARN,
                info != null && info.granted ? AppUi.OK_TINT : AppUi.WARN_TINT);
        rootPill.setMaxWidth(AppUi.dp(a, 112));
        top.addView(rootPill);
        card.addView(top);

        card.addView(AppUi.text(a,
                "其他提权工具拿到临时 Root 后，在这里就能直接刷入临时隐藏模块、配置隐藏链路或打开完整功能。哼，别以为本小姐离不开它们。\n"
                        + "v1.0.10 起 KSU 资产已信任倾城证书；DF / GhostLock 需选择倾城面具（com.qingcheng.mask）为 SU 管理器，否则普通 App 不能执行 /data/local/tmp/su（EACCES 13）。\n"
                        + "倾城本身不创造 Root；临时 Root 重启后可能会跑掉，别太黏它哦。",
                10f, AppUi.MUTED, false),
                AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 7), 0, 0));
        if (info != null && !info.granted && !info.grantHint.isEmpty()) {
            card.addView(AppUi.text(a, info.grantHint, 10f, AppUi.WARN, false),
                    AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 7), 0, 0));
        }

        LinearLayout row1 = AppUi.row(a);
        TextView temp = AppUi.smallAction(a, "哼，临时 root 隐藏", AppUi.ACCENT);
        temp.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                confirmHidePreset(HidePresetManager.PRESET_TEMP);
            }
        });
        row1.addView(temp, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView perm = AppUi.smallAction(a, "哼，永久 root 隐藏", AppUi.ACCENT);
        perm.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                confirmHidePreset(HidePresetManager.PRESET_PERM);
            }
        });
        row1.addView(perm, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, AppUi.dp(a, 8), 0, 0, 0));
        card.addView(row1, AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 11), 0, 0));

        LinearLayout rowCfg = AppUi.row(a);
        TextView config = AppUi.smallAction(a, "哼，一键配置隐藏，乖", AppUi.ACCENT);
        config.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                a.runOneTapHide();
            }
        });
        rowCfg.addView(config, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(rowCfg, AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 11), 0, 0));

        LinearLayout row2 = AppUi.row(a);
        TextView check = AppUi.smallAction(a, "哼，环境自查，别偷懒", AppUi.MUTED);
        check.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                a.openFunctions(1);
            }
        });
        row2.addView(check, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView more = AppUi.smallAction(a, "哼，打开功能页，跟紧本小姐", AppUi.MUTED);
        more.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                a.openFunctions(0);
            }
        });
        row2.addView(more, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, AppUi.dp(a, 8), 0, 0, 0));
        card.addView(row2, AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 8), 0, 0));

        card.addView(AppUi.text(a,
                "「临时 / 永久 root 隐藏」= 本小姐按选中路线从云端依次下载并刷入 5 个模块；"
                        + "临时路线偏轻，永久路线含 Ommega 远程 TEE 与 BL / KeyMint 伪装。"
                        + "在原生 Root 管理器删掉这五个模块就能恢复，哼。",
                10f, AppUi.FAINT, false),
                AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 9), 0, 0));
        AppUi.add(col, card, 8);
    }

    private void confirmHidePreset(final int preset) {
        RootManager.Info info = a.root();
        if (info == null || !info.granted) {
            a.showText("需要 Root，笨蛋",
                    HidePresetManager.label(preset) + "得先拿到 Root 授权，本小姐又不是变魔术的。\n\n"
                            + "先让外部提权工具完成授权，或者改用「选择并修补一个文件」刷入修补镜像。");
            return;
        }
        if (!HidePresetManager.supported()) {
            a.showText("哼，系统版本不支持，笨蛋",
                    HidePresetManager.label(preset) + "需要 Android 10 及以上，本小姐也没办法绕过 HMA-OSS 的 Zygisk 限制。");
            return;
        }
        String[] names = HidePresetManager.names(preset);
        StringBuilder steps = new StringBuilder();
        for (int i = 0; i < names.length; i++) {
            steps.append(i + 1).append(". ").append(names[i]).append('\n');
        }
        a.confirm(HidePresetManager.label(preset) + "（本小姐再确认一遍）",
                "本小姐要从云端依次下载并刷入 5 个模块：\n\n" + steps
                        + "\n自动识别 Magisk / KernelSU / APatch；重启后生效。\n"
                        + "不想用了就在原生 Root 管理器删掉这五个模块，哼。\n\n"
                        + "下载完成后模块可离线使用。凑近点，继续吗？",
                new Runnable() {
                    @Override
                    public void run() {
                        runHidePreset(preset);
                    }
                });
    }

    private void runHidePreset(final int preset) {
        final RootManager.Info info = a.root();
        if (info == null || !info.granted) return;
        final MainActivity.ProgressHandle ph = a.showProgress("哼，" + HidePresetManager.label(preset),
                "本小姐准备下载隐藏模块…");
        a.runBg(new Runnable() {
            @Override
            public void run() {
                final HidePresetManager.Result r = HidePresetManager.apply(a, info, preset,
                        new HidePresetManager.Progress() {
                            @Override
                            public void step(String line) {
                                ph.setMessage(line);
                            }
                        });
                ph.dismiss();
                a.post(new Runnable() {
                    @Override
                    public void run() {
                        if (!a.alive()) return;
                        if (r.ok) LogStore.add(a, HidePresetManager.label(preset) + "模块已刷入");
                        showPresetResult(r, preset);
                        refresh();
                    }
                });
            }
        });
    }

    private void showPresetResult(final HidePresetManager.Result r, final int preset) {
        if (!a.alive() || StealthManager.isStealth(a)) return;
        TextView body = AppUi.text(a, r.log, 11f, AppUi.TEXT, false);
        body.setTextIsSelectable(true);
        ScrollView sv = new ScrollView(a);
        sv.setPadding(AppUi.dp(a, 18), AppUi.dp(a, 8), AppUi.dp(a, 18), AppUi.dp(a, 8));
        sv.addView(body);
        AlertDialog.Builder b = new AlertDialog.Builder(a, R.style.QcDialog)
                .setTitle(r.ok ? "哼，" + HidePresetManager.label(preset) + "已提交，别慌"
                        : "哼，" + HidePresetManager.label(preset) + "失败了……才不是本小姐的错")
                .setView(sv)
                .setNegativeButton("稍后", null);
        if (r.ok) {
            b.setPositiveButton("立即重启", new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface dialog, int which) {
                    a.toast("哼，重启后这五个模块才会挂载生效，乖乖等着，别乱动。");
                    RebootManager.confirmAndRun(a, RebootManager.NORMAL_REBOOT);
                }
            });
        } else {
            b.setPositiveButton("关闭", null);
        }
        AlertDialog d = b.create();
        a.trackDialog(d);
        d.show();
    }

    private void renderDevice() {
        AppUi.add(col, AppUi.section(a, "机型信息 · 本小姐的体检单"), 20);
        RootManager.Info info = a.root();
        LinearLayout card = AppUi.card(a);
        if (a.rootLoading() || info == null) {
            card.addView(AppUi.hint(a, a.rootLoading()
                    ? "哼，本小姐正在读设备与内核信息，凑近一点等…"
                    : "还没有 Root 检测结果呢，部分字段先按系统默认值显示，别催。"));
        }
        String model = info == null || AppUi.safe(info.model).isEmpty()
                ? android.os.Build.MODEL : info.model;
        String androidVer = info == null || AppUi.safe(info.android).isEmpty()
                ? android.os.Build.VERSION.RELEASE : info.android;
        String kernel = info == null || AppUi.safe(info.kernel).isEmpty()
                ? System.getProperty("os.version", "未知") : info.kernel;
        addInfoRow(card, "机型", model);
        addInfoRow(card, "Android", androidVer);
        addInfoRow(card, "内核", kernel
                + (info == null ? "" : " · " + info.kernelKmi));
        addInfoRow(card, "Root 后端", info == null ? "未知"
                : info.granted ? info.backend + " · " + info.shortState() : "未授权");
        if (info != null) {
            addInfoRow(card, "启动分区", info.bootPartitions.isEmpty() ? "未读取到" : info.bootPartitions);
            addInfoRow(card, "当前槽位", info.slotSuffix.isEmpty() ? "非 A/B 或未知" : info.slotSuffix);
            addInfoRow(card, "内核路线",
                    KernelCompat.isLegacyFamily(info.kernel) ? "4 系全版本 · LKM【加强版】通用内核注入"
                            : KernelCompat.isModernFamily(info.kernel) ? "5/6 系 · KSU 类 LKM【增强综合版】"
                            : "超出自动分流范围");
        }
        AppUi.add(col, card, 8);
    }

    private void addInfoRow(LinearLayout card, String label, String value) {
        LinearLayout row = AppUi.row(a);
        row.addView(AppUi.text(a, label, 11f, AppUi.FAINT, false));
        TextView v = AppUi.text(a, AppUi.safe(value), 11f, AppUi.TEXT, false);
        v.setGravity(Gravity.END);
        v.setTextIsSelectable(true);
        row.addView(v, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(row, AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 7), 0, 0));
    }

    private void renderFooter() {
        LinearLayout card = AppUi.card(a);
        card.addView(AppUi.text(a, "哼，边界说明，先说好别越线", 13f, AppUi.TEXT, true));
        card.addView(AppUi.text(a,
                "• 真正的内核 Root 只来自启动镜像内核注入，或 KMI 精确匹配的 LKM/ramdisk 注入；本小姐不编故事。\n"
                        + "• 不内置提权漏洞，也不绕过 Bootloader / FRP / 企业锁，哼。\n"
                        + "• 拨号盘密令已经删掉了；伪装页只能用密码恢复，笨蛋。\n"
                        + "• 「哼，借你的内核用一用罢了」由内核模块 / 外部提权自动检测，想手动切？不允许。\n"
                        + "• 刷入前先备份原分区，刷错可能开不了机——到时可别抱着本小姐哭。",
                10f, AppUi.MUTED, false),
                AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 7), 0, 0));
        AppUi.add(col, card, 14);
    }
}

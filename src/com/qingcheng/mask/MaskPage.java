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
                AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT, AppUi.dp(a, 12), 0, 0, 0));
        titles.addView(AppUi.text(a, "KERNEL ROOT MANAGER", 9f, AppUi.ACCENT_DEEP, true),
                AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT, AppUi.dp(a, 12), AppUi.dp(a, 2), 0, 0));
        titles.addView(AppUi.sassyText(a, "哼，才不是一直在等你回来，笨蛋。", 10f, AppUi.MUTED),
                AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT, AppUi.dp(a, 12), AppUi.dp(a, 3), 0, 0));
        top.addView(titles, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(AppUi.pill(a, modeName(mode), AppUi.ACCENT_DEEP, AppUi.ACCENT_TINT));
        TextView reboot = AppUi.text(a, "⋮", 21f, AppUi.ACCENT_DEEP, true);
        reboot.setGravity(Gravity.CENTER);
        reboot.setPadding(AppUi.dp(a, 10), 0, AppUi.dp(a, 2), 0);
        reboot.setClickable(true);
        reboot.setFocusable(true);
        reboot.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showRebootMenu();
            }
        });
        top.addView(reboot, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, AppUi.dp(a, 8), 0, 0, 0));
        hero.addView(top);

        TextView state = AppUi.text(a, modeName(mode), 30f, AppUi.TEXT, true);
        hero.addView(state, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 18), 0, 0));

        RootManager.Info info = a.root();
        String backend = a.rootLoading() ? "正在读取 Root…"
                : (info == null ? "未检测到 Root 后端" : info.backend);
        hero.addView(AppUi.text(a, modeHint(mode) + "\n" + backend,
                        11f, AppUi.MUTED, false),
                AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 7), 0, 0));

        LinearLayout action = AppUi.row(a);
        action.addView(AppUi.text(a, "哼，选择并修补 / 直接安装 / 安装到其他槽位", 11f, AppUi.ACCENT_DEEP, true));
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
        if (mode == StealthManager.MODE_PARASITIC) return "寄生模式";
        if (mode == StealthManager.MODE_WORKING) return "工作中";
        if (mode == StealthManager.MODE_JAILBREAK) return "越狱模式";
        return "未安装";
    }

    private static String modeHint(int mode) {
        if (mode == StealthManager.MODE_PARASITIC)
            return "寄生模式 · 由外部管理器授予 Root";
        if (mode == StealthManager.MODE_WORKING)
            return "工作中 · 已刷入镜像的内核级 Root";
        if (mode == StealthManager.MODE_JAILBREAK)
            return "越狱模式 · 外部提权工具提供临时 Root，不内置漏洞";
        return "未安装 · 等待检测 Root 或选择修补 / 安装";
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
                    }));
        }
        ScrollView sv = new ScrollView(a);
        sv.addView(box);
        holder[0] = new AlertDialog.Builder(a, R.style.QcDialog)
                .setTitle("哼，重启")
                .setMessage("命令走当前已授权的 su；每项都会再问你一次，笨蛋。")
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

        box.addView(menuRow("1", "选择并修补一个文件",
                "按内核版本自动选择：4 系全版本走 LKM【加强版】通用内核注入；5/6 系走 KSU 类 LKM【增强综合版】。",
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (holder[0] != null) holder[0].dismiss();
                        startPatch();
                    }
                }));
        box.addView(menuRow("2", "直接安装",
                "把已修补的 boot / init_boot / vendor_boot 镜像写入当前活动槽位。",
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (holder[0] != null) holder[0].dismiss();
                        startFlash(false);
                    }
                }));
        box.addView(menuRow("3", "安装到其他槽位",
                "只写入非活动槽，不自动切换；需 A/B 分区且能读取当前槽位。",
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
                .setTitle("哼，安装")
                .setMessage("点下面的选项。刷入前确认镜像和目标分区一致啊，笨蛋。")
                .setView(sv)
                .setNegativeButton("关闭", null)
                .create();
        a.trackAndShow(holder[0]);
    }

    private View menuRow(String number, String title, String desc, View.OnClickListener click) {
        LinearLayout row = AppUi.row(a);
        row.setPadding(AppUi.dp(a, 12), AppUi.dp(a, 13),
                AppUi.dp(a, 12), AppUi.dp(a, 13));
        row.setBackground(AppUi.ripple(a, AppUi.SURFACE_SOFT, 14, AppUi.LINE, AppUi.RIPPLE));
        row.setClickable(true);
        row.setFocusable(true);
        row.setOnClickListener(click);

        TextView num = AppUi.text(a, number, 17f, AppUi.ACCENT_DEEP, true);
        num.setGravity(Gravity.CENTER);
        num.setBackground(AppUi.solid(a, AppUi.ACCENT_TINT, 14, 0));
        num.setWidth(AppUi.dp(a, 36));
        num.setHeight(AppUi.dp(a, 36));
        row.addView(num);

        LinearLayout texts = AppUi.column(a);
        texts.addView(AppUi.text(a, title, 13f, AppUi.TEXT, true),
                AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT, AppUi.dp(a, 12), 0, 0, 0));
        texts.addView(AppUi.text(a, desc, 10f, AppUi.MUTED, false),
                AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT, AppUi.dp(a, 12), AppUi.dp(a, 3), 0, 0));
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
        String kernel = deviceKernel();
        if (kernel.isEmpty()) {
            a.toast("笨蛋，读不到内核版本，修补已阻断（才不会加载不匹配的模块）。");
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

    private void runPatch(final File file, final String sourceName,
                          final String partition, final String kernelRelease) {
        if (!PatchEngine.BUSY.compareAndSet(false, true)) {
            a.toast("哼，已经有个修补任务在跑了，别急。");
            return;
        }
        String route = KernelCompat.isLegacyFamily(kernelRelease) ? "4 系 LKM【加强版】"
                : KernelCompat.isModernFamily(kernelRelease) ? "5/6 系 KSU 类 LKM【增强综合版】"
                : "自动分流范围外";
        final MainActivity.ProgressHandle ph = a.showProgress(
                "正在修补", route + "\n内核 " + kernelRelease + " → " + partition + "\n正在解包并校验镜像…");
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
                        a.showText(result.ok ? "哼，修补好了" : "哼，修补失败了", result.log);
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
        kernelInput.setHint("内核版本，例如 4.19.0 / 5.10.0 / 6.1.0");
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
        box.addView(AppUi.hint(a, "笨蛋，目标分区必须与原镜像一致"));
        box.addView(partSpinner, AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 4), 0, AppUi.dp(a, 10)));
        box.addView(AppUi.hint(a, "哼，内核版本由设备读取，禁止手填，才不会加载不匹配的模块"));
        box.addView(kernelInput, AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 4), 0, 0));
        box.addView(AppUi.text(a,
                "4 系全版本 → LKM【加强版】（kpimg/kptools 内核注入，非 insmod .ko）。\n"
                        + "5/6 系 → KSU 类 LKM【增强综合版】（KMI 精确匹配 + ramdisk/insmod）；无匹配时回退 Boot 注入。",
                10f, AppUi.MUTED, false),
                AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 10), 0, 0));

        AlertDialog d = new AlertDialog.Builder(a, R.style.QcDialog)
                .setTitle("选择并修补一个文件")
                .setView(box)
                .setNegativeButton("取消", null)
                .setPositiveButton("下一步", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        String k = kernelInput.getText().toString().trim();
                        if (k.isEmpty()) {
                            a.toast("笨蛋，先输入内核版本啊。");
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
        top.addView(AppUi.text(a, "哼，上次修补结果", 14f, AppUi.TEXT, true),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(AppUi.pill(a, "已生成", AppUi.OK, AppUi.OK_TINT));
        card.addView(top);
        card.addView(AppUi.text(a,
                "分区：" + lastPatch.part + "\n内核：" + lastPatch.kernel
                        + "\n文件：" + lastPatch.output.getAbsolutePath()
                        + "\nSHA-256：" + PatchEngine.sha256(lastPatch.output),
                10f, AppUi.MUTED, false),
                AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 7), 0, 0));
        TextView log = AppUi.smallAction(a, "哼，查看修补日志", AppUi.ACCENT);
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
            a.showText("需要 Root", "直接安装会写入启动分区，需要 DF / GhostLock 直接把 Root 交给倾城，"
                    + "或由本地 Magisk / KernelSU / APatch 授权 Root。\n\n"
                    + "倾城不内置提权漏洞，也不会绕过 Bootloader。");
            return;
        }
        if (other && (info.slotSuffix == null || info.slotSuffix.isEmpty())) {
            a.showText("无法安装到其他槽位",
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
        box.addView(AppUi.hint(a, "哼，镜像要刷回的分区"));
        box.addView(partSpinner, AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 6), 0, 0));
        AlertDialog d = new AlertDialog.Builder(a, R.style.QcDialog)
                .setTitle("确认目标分区")
                .setMessage("刷错分区会无法开机。请按镜像来源选择 boot / init_boot / vendor_boot。")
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
                    .setTitle("选择镜像")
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
                confirmFlash(file, partition, other);
            }
        });
    }

    private void confirmFlash(final File image, final String partition, final boolean other) {
        RootManager.Info info = a.root();
        String target = other ? "非活动槽（" + siblingSlot(info == null ? "" : info.slotSuffix) + "）"
                : "当前活动槽（" + (info == null ? "?" : info.slotSuffix) + "）";
        String msg = "镜像：" + image.getAbsolutePath() + "\n"
                + "目标：" + partition + " · " + target + "\n\n"
                + "写入前会完整备份原分区；不会自动重启，也不会自动切换活动槽。\n"
                + "请再次确认镜像来源与目标分区一致。";
        a.confirm(other ? "安装到其他槽位" : "直接安装", msg, new Runnable() {
            @Override
            public void run() {
                runFlash(image, partition, other);
            }
        });
    }

    private static String siblingSlot(String slot) {
        if ("_a".equals(slot)) return "_b";
        if ("_b".equals(slot)) return "_a";
        return "未知";
    }

    private void runFlash(final File image, final String partition, final boolean other) {
        final MainActivity.ProgressHandle ph = a.showProgress("正在刷入",
                "正在备份原分区并写入 " + partition + "…\n请勿强制关机。");
        a.runBg(new Runnable() {
            @Override
            public void run() {
                FlashManager.Result r = other
                        ? FlashManager.flashOtherSlot(image, partition,
                                a.root() == null ? "" : a.root().slotSuffix)
                        : FlashManager.flashCurrent(image, partition,
                                a.root() == null ? "" : a.root().slotSuffix);
                final FlashManager.Result result = r;
                ph.dismiss();
                a.post(new Runnable() {
                    @Override
                    public void run() {
                        if (!a.alive()) return;
                        if (result.ok) {
                            StealthManager.setKernelInstalled(a, true);
                            LogStore.add(a, "镜像已刷入 " + partition);
                            a.reloadRoot();
                        }
                        a.showText(result.ok ? "安装完成" : "安装失败", result.log);
                        refresh();
                    }
                });
            }
        });
    }

    // ------------------------------------------------------------------
    // Three mask modes + device info
    // ------------------------------------------------------------------

    private void renderModes() {
        AppUi.add(col, AppUi.section(a, "模式 · 自动检测"), 20);
        final int current = a.currentMaskMode();
        addModeCard(1, "未安装", "未检测到可用 Root；面具顶部保持“未安装”。",
                StealthManager.MODE_UNINSTALLED, current);
        addModeCard(2, "寄生模式", "Magisk / KernelSU / APatch 等外部管理器已授予 Root。",
                StealthManager.MODE_PARASITIC, current);
        addModeCard(3, "工作中", "已刷入倾城修补镜像并拿到内核级 Root。",
                StealthManager.MODE_WORKING, current);
        addModeCard(4, "越狱模式", "由 DF / GhostLock 等外部提权提供临时 Root；需在提权工具里选择倾城为 SU 管理器。",
                StealthManager.MODE_JAILBREAK, current);
        AppUi.add(col, AppUi.text(a,
                "模式由 Root 状态自动判定，无法手动切换。\n"
                        + "“应用未安装”伪装页属于独立开关，请在设置页开启。",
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
        top.addView(AppUi.text(a, title, 14f, AppUi.TEXT, true),
                AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT, AppUi.dp(a, 10), 0, 0, 0));
        top.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1f));
        top.addView(AppUi.pill(a, mode == current ? "当前" : "自动",
                mode == current ? AppUi.OK : AppUi.FAINT,
                mode == current ? AppUi.OK_TINT : AppUi.SURFACE_SOFT));
        card.addView(top);
        card.addView(AppUi.text(a, desc, 10f, AppUi.MUTED, false),
                AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 7), 0, 0));
        AppUi.add(col, card, 8);
    }

    /** Temporary Root shortcuts, ported from the original Qingcheng one-tap-hide app. */
    private void renderTempRoot() {
        AppUi.add(col, AppUi.section(a, "临时 Root · 越狱工具"), 20);
        RootManager.Info info = a.root();
        LinearLayout card = AppUi.card(a);

        LinearLayout top = AppUi.row(a);
        top.addView(AppUi.text(a, "哼，外部提权后的快捷工具", 14f, AppUi.TEXT, true),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(AppUi.pill(a,
                info != null && info.granted ? "已授权" : "等待提权",
                info != null && info.granted ? AppUi.OK : AppUi.WARN,
                info != null && info.granted ? AppUi.OK_TINT : AppUi.WARN_TINT));
        card.addView(top);

        card.addView(AppUi.text(a,
                "其他提权工具拿到临时 Root 后，可在这里直接刷入临时隐藏模块、配置隐藏链路或打开完整功能。\n"
                        + "v1.0.10 已让 KSU 资产信任倾城证书；DF / GhostLock 需选择倾城面具（com.qingcheng.mask）为 SU 管理器，否则普通 App 不能执行 /data/local/tmp/su（EACCES 13）。\n"
                        + "倾城本身不创造 Root；临时 Root 重启后可能失效。",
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
                confirmTempRootHide();
            }
        });
        row1.addView(temp, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView config = AppUi.smallAction(a, "哼，一键配置隐藏", AppUi.ACCENT);
        config.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                a.runOneTapHide();
            }
        });
        row1.addView(config, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, AppUi.dp(a, 8), 0, 0, 0));
        card.addView(row1, AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 11), 0, 0));

        LinearLayout row2 = AppUi.row(a);
        TextView check = AppUi.smallAction(a, "哼，环境自查", AppUi.MUTED);
        check.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                a.openFunctions(1);
            }
        });
        row2.addView(check, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView more = AppUi.smallAction(a, "哼，打开功能页", AppUi.MUTED);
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
                "「临时 root 隐藏」= 从云端下载并依次刷入 Zygisk Next、HMA-OSS、FuseHide；"
                        + "在原生 Root 管理器删除这三个模块即可恢复。",
                10f, AppUi.FAINT, false),
                AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 9), 0, 0));
        AppUi.add(col, card, 8);
    }

    private void confirmTempRootHide() {
        RootManager.Info info = a.root();
        if (info == null || !info.granted) {
            a.showText("需要 Root",
                    "临时 root 隐藏需要当前已经获得 Root 授权。\n\n"
                            + "请先让外部提权工具完成授权，或改用「选择并修补一个文件」刷入修补镜像。");
            return;
        }
        if (!TempRootManager.supported()) {
            a.showText("系统版本不支持",
                    "临时 root 隐藏需要 Android 10 及以上（HMA-OSS Zygisk 限制）。");
            return;
        }
        a.confirm("临时 root 隐藏",
                "从云端下载并依次刷入三个模块：\n\n"
                        + "1. Zygisk Next（Zygisk 环境）\n"
                        + "2. HMA-OSS（应用隐藏后端）\n"
                        + "3. Zygisk - FuseHide（/sdcard 路径隐藏）\n\n"
                        + "自动识别 Magisk / KernelSU / APatch；重启后生效。\n"
                        + "不想用时在原生 Root 管理器删除这三个模块即可恢复。\n\n"
                        + "下载完成后模块可离线使用。继续吗？",
                new Runnable() {
                    @Override
                    public void run() {
                        runTempRootHide();
                    }
                });
    }

    private void runTempRootHide() {
        final RootManager.Info info = a.root();
        if (info == null || !info.granted) return;
        final MainActivity.ProgressHandle ph = a.showProgress("临时 root 隐藏", "准备下载隐藏模块…");
        a.runBg(new Runnable() {
            @Override
            public void run() {
                final TempRootManager.Result r = TempRootManager.apply(a, info,
                        new TempRootManager.Progress() {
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
                        if (r.ok) LogStore.add(a, "临时 root 隐藏模块已刷入");
                        showTempResult(r);
                        refresh();
                    }
                });
            }
        });
    }

    private void showTempResult(final TempRootManager.Result r) {
        if (!a.alive() || StealthManager.isStealth(a)) return;
        TextView body = AppUi.text(a, r.log, 11f, AppUi.TEXT, false);
        body.setTextIsSelectable(true);
        ScrollView sv = new ScrollView(a);
        sv.setPadding(AppUi.dp(a, 18), AppUi.dp(a, 8), AppUi.dp(a, 18), AppUi.dp(a, 8));
        sv.addView(body);
        AlertDialog.Builder b = new AlertDialog.Builder(a, R.style.QcDialog)
                .setTitle(r.ok ? "临时隐藏模块已提交" : "临时隐藏失败")
                .setView(sv)
                .setNegativeButton("稍后", null);
        if (r.ok) {
            b.setPositiveButton("立即重启", new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface dialog, int which) {
                    a.toast("哼，重启后那三个模块才会挂载生效，别乱动。");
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
        AppUi.add(col, AppUi.section(a, "机型信息"), 20);
        RootManager.Info info = a.root();
        LinearLayout card = AppUi.card(a);
        if (a.rootLoading() || info == null) {
            card.addView(AppUi.hint(a, a.rootLoading()
                    ? "正在读取设备与内核信息…"
                    : "尚无 Root 检测结果，部分字段显示为系统默认值。"));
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
        card.addView(AppUi.text(a, "哼，边界说明", 13f, AppUi.TEXT, true));
        card.addView(AppUi.text(a,
                "• 真正的内核 Root 只能来自启动镜像内核注入或 KMI 精确匹配的 LKM/ramdisk 注入。\n"
                        + "• 不内置提权漏洞，不绕过 Bootloader / FRP / 企业锁。\n"
                        + "• 拨号盘密令已删除；伪装页只能用密码恢复。\n"
                        + "• 越狱模式由外部提权自动检测，不可手动切换。\n"
                        + "• 刷入前请备份原分区，刷错分区可能导致无法开机。",
                10f, AppUi.MUTED, false),
                AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 7), 0, 0));
        AppUi.add(col, card, 14);
    }
}

package com.qingcheng.mask;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.Uri;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Root flashing guide: device detection + correct fastboot command generation. */
final class FlashPage implements MainActivity.Page {

    private final MainActivity a;
    private LinearLayout col;
    private boolean loading;
    private int method; // 0 Magisk, 1 KernelSU, 2 APatch

    private static final class Device {
        String model = "";
        String brand = "";
        String android = "";
        String patch = "";
        String kernel = "";
        String slot = "";
        String locked = "";
        String verified = "";
        String dynamic = "";
        String arch = "";
        String build = "";

        boolean unlocked() {
            return "0".equals(locked) || "unlocked".equalsIgnoreCase(verified);
        }
    }

    private final Device dev = new Device();

    FlashPage(MainActivity a) {
        this.a = a;
    }

    @Override
    public View build() {
        col = AppUi.page(a);
        ScrollView sv = AppUi.scroll(a, col);
        render();
        loadInfo();
        return sv;
    }

    @Override
    public void refresh() {
        if (col == null) return;
        col.removeAllViews();
        render();
        loadInfo();
    }

    private void render() {
        if (col == null) return;
        col.removeAllViews(); // render() is also called directly after async loads; always redraw from scratch
        renderHeader();
        renderEngine();
        renderDevice();
        renderUnlock();
        renderMethod();
        renderSteps();
        renderCommands();
        renderWarnings();
    }

    private void renderHeader() {
        LinearLayout top = AppUi.row(a);
        LinearLayout titles = AppUi.column(a);
        titles.addView(AppUi.title(a, "刷 Root 向导"));
        TextView sub = AppUi.text(a, "BOOTLOADER · PATCHED IMAGE · FASTBOOT", 9f,
                AppUi.ACCENT, true);
        sub.setLetterSpacing(0.08f);
        titles.addView(sub, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 4), 0, 0));
        top.addView(titles, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(AppUi.pill(a, "电脑端刷入", AppUi.PINK, 0xFF3A2331));
        AppUi.add(col, top, 4);
    }

    // ------------------------------------------------------------------
    // On-device kernel patch engine (bundled APatch / KernelPatch tools)
    // ------------------------------------------------------------------

    private void renderEngine() {
        boolean ready = PatchEngine.available(a);
        String ko = PatchEngine.matchKo(dev.kernel);
        boolean exact = PatchEngine.koMatchesKernel(ko, dev.kernel);
        final boolean lkmOk = PatchEngine.lkmAvailable(dev.kernel);
        boolean kernelOk = KernelCompat.supported(dev.kernel);

        LinearLayout card = AppUi.card(a);
        LinearLayout top = AppUi.row(a);
        top.addView(AppUi.text(a, kernelOk ? "内核补丁引擎"
                        : (empty(dev.kernel) ? "内核补丁引擎（待确认）" : "内核补丁引擎（超出范围）"),
                16f, AppUi.TEXT, true),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        boolean ksuReady = LkmPatchEngine.available(a);
        LinearLayout.LayoutParams apatchPillLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        apatchPillLp.leftMargin = AppUi.dp(a, 6);
        top.addView(AppUi.pill(a, ready ? "APatch 就绪" : "仅 arm64",
                ready ? AppUi.OK : AppUi.WARN,
                ready ? AppUi.OK_TINT : AppUi.WARN_TINT), apatchPillLp);
        LinearLayout.LayoutParams ksuPillLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        ksuPillLp.leftMargin = AppUi.dp(a, 6);
        top.addView(AppUi.pill(a, ksuReady ? "7KSU 就绪" : "7KSU 缺失",
                ksuReady ? AppUi.OK : AppUi.WARN,
                ksuReady ? AppUi.OK_TINT : AppUi.WARN_TINT), ksuPillLp);
        card.addView(top);

        // 7KSU-style status card: kernel / KMI / boot partitions.
        LinearLayout stat = new LinearLayout(a);
        stat.setOrientation(LinearLayout.VERTICAL);
        stat.setBackground(AppUi.solid(a, AppUi.SURFACE_SOFT, 14, AppUi.LINE));
        stat.setPadding(AppUi.dp(a, 12), AppUi.dp(a, 10), AppUi.dp(a, 12), AppUi.dp(a, 10));
        AppUi.add(stat, kv("内核", empty(dev.kernel) ? "读取中…" : KernelCompat.display(dev.kernel)), 0);
        AppUi.add(stat, kv("KMI", empty(dev.kernel) ? "读取中…"
                : (!lkmOk ? KernelCompat.majorMinor(dev.kernel) + " · 无预编译 LKM"
                : (exact ? ko : ko + " · 回退"))), 6);
        RootManager.Info di = a.rootInfo;
        String parts = di == null || di.bootPartitions.isEmpty() ? "未读取（需 Root）"
                : di.bootPartitions + (di.slotSuffix.isEmpty() ? "" : " · " + di.slotSuffix);
        AppUi.add(stat, kv("分区", parts), 6);
        card.addView(stat, AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 10), 0, 0));

        card.addView(AppUi.text(a,
                "智能适配：任意选择 boot / init_boot / vendor_boot，程序先分析镜像。" +
                        "含内核→kptools 现场注入（3.18-6.12 全系，含 4.x）；" +
                        "纯 ramdisk→自动改用 LKM 注入 kernelpatch.ko（5.10 / 5.15 / 6.1 / 6.6 / 6.12）。",
                10f, AppUi.MUTED, false), AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 2), 0, 0));

        if (di != null && di.hasInitBoot) {
            card.addView(AppUi.text(a,
                    "检测到 init_boot / vendor_boot：选到这类纯 ramdisk 镜像时，" +
                            "「修补 boot」会自动切换到 LKM ramdisk 注入，并刷回同一分区，不会误刷。",
                    10f, AppUi.WARN, false), AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 8), 0, 0));
        }

        LinearLayout row = AppUi.row(a);
        TextView patchBoot = AppUi.action(a, "智能修补（自动选引擎）", true);
        patchBoot.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                askSuperkeyAndPatch();
            }
        });
        row.addView(patchBoot, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView lkmPatch = AppUi.action(a, "7KSU LKM 修补", false);
        lkmPatch.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                askLkmPatch(false);
            }
        });
        LinearLayout.LayoutParams lkmLp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        lkmLp.leftMargin = AppUi.dp(a, 8);
        row.addView(lkmPatch, lkmLp);
        card.addView(row, AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 12), 0, 0));

        LinearLayout row2 = AppUi.row(a);
        TextView ownPatch = AppUi.action(a, "倾城专属补丁（实验）", false);
        ownPatch.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                askLkmPatch(true);
            }
        });
        LinearLayout.LayoutParams ownLp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        ownLp.topMargin = AppUi.dp(a, 8);
        row2.addView(ownPatch, ownLp);
        TextView lkm = AppUi.smallAction(a, "生成 LKM 模块（需 Root）", AppUi.PINK);
        lkm.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!lkmOk) {
                    a.showText("无法生成 LKM",
                            "当前内核 " + KernelCompat.majorMinor(dev.kernel)
                                    + " 没有预编译的 kernelpatch.ko。\n"
                                    + "4.x / 3.18 内核请使用「修补 boot.img」模式，同样能获得内核 Root。");
                    return;
                }
                buildLkm();
            }
        });
        LinearLayout.LayoutParams lkm2Lp = AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, AppUi.dp(a, 8), AppUi.dp(a, 8), 0, 0);
        row2.addView(lkm, lkm2Lp);
        card.addView(row2);

        if (!ready) {
            card.addView(AppUi.text(a, "当前设备架构不支持执行 kptools；仅在 arm64 内核设备上可用。",
                    10f, AppUi.WARN, false), AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 8), 0, 0));
        }
        AppUi.add(col, card, 12);
    }

    /** SHA-256 of the generated image so the user can verify it after pulling to a PC. */
    private static String sha256(java.io.File f) {
        try (java.io.InputStream in = new java.io.FileInputStream(f)) {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
            byte[] d = md.digest();
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b & 0xff));
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    private View kv(String key, String value) {
        LinearLayout row = AppUi.row(a);
        row.addView(AppUi.text(a, key, 11f, AppUi.FAINT, false),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.2f));
        row.addView(AppUi.text(a, value, 11f, AppUi.TEXT, false),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.8f));
        return row;
    }

    private interface PartitionCallback {
        void onPartition(String part);
    }

    /**
     * Resolve the target partition. When the file picker returns an opaque document id instead of
     * a real filename we MUST ask the user: silently defaulting to "boot" can hard-brick a device
     * if the image was actually init_boot / vendor_boot.
     */
    private void resolvePartition(final String sourceName, final PartitionCallback cb) {
        String guess = LkmPatchEngine.guessPartition(sourceName);
        if (guess != null) {
            cb.onPartition(guess);
            return;
        }
        final String[] parts = new String[]{"boot", "init_boot", "vendor_boot"};
        new AlertDialog.Builder(a)
                .setTitle("确认目标分区")
                .setMessage("无法从文件名「" + (sourceName == null ? "未知" : sourceName) + "」判断这是哪个启动分区。"
                        + "\n\n刷错分区会导致设备无法启动。请选择该镜像原本所属的分区：")
                .setItems(parts, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        cb.onPartition(parts[which]);
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    /** Kernel-level LKM route: pick image, infer partition, then patch with the ksud engine. */
    private void askLkmPatch(final boolean ownKo) {
        final MainActivity a = this.a;
        final String title = ownKo ? "倾城专属内核补丁（实验）" : "7KSU LKM 修补";
        if (!LkmPatchEngine.available(a)) {
            a.showText("引擎不可用", "7KSU LKM 修补引擎需要 arm64 设备。");
            return;
        }
        String msg = ownKo
                ? "选择 stock 镜像（boot / init_boot / vendor_boot 均可）。\n\n"
                    + "会用 7KSU 的 ramdisk 注入器，把「倾城自带的 kernelpatch.ko」写进镜像，"
                    + "Root 由你的 SuperKey 控制。\n\n"
                    + "这是实验路线：ksuinit 能否加载非 KernelSU 模块取决于内核，请先看日志。"
                    + (PatchEngine.lkmAvailable(dev.kernel) ? ""
                    : "\n\n警告：当前内核没有精确匹配的 .ko，会回退到最接近版本，失败风险较高。")
                : "选择 stock 镜像（boot / init_boot / vendor_boot 均可）。\n\n"
                    + "自动按文件名判断目标分区，并用 7KSU 内置 sevenk.ko 注入 ramdisk。\n"
                    + "该模式修补的镜像需由 7KSU 管理器授权 Root。";
        AlertDialog d = new AlertDialog.Builder(a)
                .setTitle(title)
                .setMessage(msg)
                .setPositiveButton("选择镜像", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        a.pickBootImg(new MainActivity.BootCallback() {
                            @Override
                            public void onFile(final java.io.File file, String sourceName) {
                                final String name = sourceName; // null forces the partition picker
                                resolvePartition(name, new PartitionCallback() {
                                    @Override public void onPartition(final String part) {
                                        a.showProgress(title, "正在注入 " + part + "…");
                                        a.runBg(new Runnable() {
                                            @Override public void run() {
                                                final PatchEngine.Result r = ownKo
                                                        ? LkmPatchEngine.patchWithOwnKo(a, file, part, dev.kernel)
                                                        : LkmPatchEngine.patch(a, file, part, null);
                                                a.post(new Runnable() {
                                                    @Override public void run() {
                                                        a.dismissProgress();
                                                        showLkmResult(title, r, name, part);
                                                    }
                                                });
                                            }
                                        });
                                    }
                                });
                            }
                        });
                    }
                })
                .setNegativeButton("取消", null)
                .create();
        d.show();
    }

    /** Root-only direct flash actions, gated by an explicit confirmation and an automatic backup. */
    private void attachFlashButtons(LinearLayout box, final java.io.File image, final String part) {
        RootManager.Info info = a.rootInfo;
        final String slot = info == null ? "" : info.slotSuffix;
        final boolean ab = info != null && info.abPartition && !slot.isEmpty();
        if (info == null || !info.granted) {
            box.addView(AppUi.hint(a, "一键刷入需要 Root 授权；未 Root 请使用下方 fastboot 命令在电脑上刷入。"),
                    AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 10), 0, 0));
            return;
        }

        LinearLayout row = AppUi.row(a);
        TextView current = AppUi.action(a, "一键刷入当前槽", false);
        current.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                final String target = part + slot;
                a.confirm("危险：直接刷入 " + target,
                        "将以 Root 权限把修补镜像直接写入 " + target + " 的块设备。\n\n"
                                + "· 写入前自动备份当前分区到 /data/adb/qingcheng/backup/\n"
                                + "· 不自动重启、不切换槽位\n"
                                + "· 镜像与机型/分区不匹配仍可能变砖，请确认来源正确\n\n"
                                + "确定继续吗？", new Runnable() {
                            @Override
                            public void run() {
                                a.showProgress("正在刷入", "备份原分区并写入 " + target + "…");
                                a.runBg(new Runnable() {
                                    @Override
                                    public void run() {
                                        final FlashManager.Result fr =
                                                FlashManager.flashCurrent(image, part, slot);
                                        a.dismissProgress();
                                        LogStore.add(a, "一键刷入 " + target + "：" + (fr.ok ? "成功" : "失败"));
                                        a.post(new Runnable() {
                                            @Override
                                            public void run() {
                                                if (!a.alive()) return;
                                                a.showText(fr.ok ? "刷入完成" : "刷入失败",
                                                        fr.log + "\n\n尚未重启。确认无误后再重启设备。\n"
                                                                + "若启动异常，用备份在 fastboot 下恢复原分区。");
                                            }
                                        });
                                    }
                                });
                            }
                        });
            }
        });
        row.addView(current, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        if (ab) {
            final String otherSlot = "_a".equals(slot) ? "_b" : "_a";
            TextView other = AppUi.action(a, "安装到另一个槽位", false);
            other.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    a.confirm("危险：写入另一槽 " + part + otherSlot,
                            "将把修补镜像写入非活动槽 " + part + otherSlot
                                    + "，当前运行的 " + part + slot + " 不变。\n\n"
                                    + "· 写入前自动备份该槽原镜像\n"
                                    + "· 不自动切换活动槽，需你在电脑上执行 fastboot set_active "
                                    + otherSlot.substring(1) + "\n"
                                    + "· 切换后若无法开机，可切回原槽恢复\n\n"
                                    + "确定继续吗？", new Runnable() {
                                @Override
                                public void run() {
                                    a.showProgress("正在刷入", "备份并写入 " + part + otherSlot + "…");
                                    a.runBg(new Runnable() {
                                        @Override
                                        public void run() {
                                            final FlashManager.Result fr =
                                                    FlashManager.flashOtherSlot(image, part, slot);
                                            a.dismissProgress();
                                            LogStore.add(a, "写入另一槽 " + part + otherSlot + "："
                                                    + (fr.ok ? "成功" : "失败"));
                                            a.post(new Runnable() {
                                                @Override
                                                public void run() {
                                                    if (!a.alive()) return;
                                                    a.showText(fr.ok ? "已写入另一槽" : "写入失败", fr.log);
                                                }
                                            });
                                        }
                                    });
                                }
                            });
                }
            });
            row.addView(other, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT, AppUi.dp(a, 8), 0, 0, 0));
        } else {
            row.addView(AppUi.hint(a, "非 A/B 设备：无另一槽位"),
                    AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT, AppUi.dp(a, 8), 0, 0, 0));
        }
        box.addView(row, AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 10), 0, 0));
        box.addView(AppUi.hint(a, "一键刷入使用 Root + dd 直接写块设备，仅适用于已 Root 且 BL 已解锁的设备；"
                        + "全新未 Root 设备请用下方 fastboot 命令。"),
                AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 6), 0, 0));
    }

    private void showLkmResult(String title, final PatchEngine.Result r,
                               final String sourceName, final String part) {
        final MainActivity a = this.a;
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(AppUi.dp(a, 18), AppUi.dp(a, 10), AppUi.dp(a, 18), AppUi.dp(a, 8));
        StringBuilder msg = new StringBuilder();
        msg.append("源镜像：").append(sourceName).append('\n')
                .append("目标分区：").append(part).append('\n');
        if (r.output != null) {
            msg.append("输出：").append(r.output.getAbsolutePath()).append('\n');
            String hash = sha256(r.output);
            if (!hash.isEmpty()) msg.append("SHA-256：").append(hash).append('\n');
        }
        msg.append('\n').append(r.log == null ? "" : r.log);
        TextView log = AppUi.text(a, msg.toString(), 10f, AppUi.TEXT, false);
        log.setTextIsSelectable(true);
        box.addView(new ScrollView(a) {{
            addView(log);
        }}, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, AppUi.dp(a, 240)));

        if (r.ok && r.output != null) {
            final java.io.File output = r.output;
            TextView copy = AppUi.smallAction(a, "复制路径 / 命令", AppUi.ACCENT);
            copy.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    RootManager.Info info = a.rootInfo;
                    String slot = info == null ? "" : info.slotSuffix;
                    String target = part;
                    if (info != null && info.abPartition && !slot.isEmpty()
                            && ("boot".equals(part) || "init_boot".equals(part) || "vendor_boot".equals(part))) {
                        target = part + slot;
                    }
                    String hash = sha256(output);
                    String cmd = "adb push \"" + output.getAbsolutePath() + "\" .\n\n"
                            + "# 源镜像：" + sourceName + "\n"
                            + "# 必须与源镜像分区一致：" + part
                            + (info != null && info.abPartition ? "（A/B 设备当前槽位 " + slot + "）" : "") + "\n"
                            + (hash.isEmpty() ? "" : "# SHA-256：" + hash + "\n")
                            + "# 刷入前请先备份设备当前 " + part + " 分区镜像！\n"
                            + "fastboot flash " + target + " " + output.getName() + "\n"
                            + "fastboot reboot\n\n"
                            + "# 7KSU LKM 镜像由注入的 .ko 提供内核级 Root\n"
                            + "# 刷回后由对应管理器授权 Root。";
                    a.copy(cmd);
                }
            });
            box.addView(copy, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 10), 0, 0));
            attachFlashButtons(box, output, part);
        }
        new AlertDialog.Builder(a, R.style.QcDialog)
                .setTitle(title)
                .setView(box)
                .setPositiveButton("关闭", null)
                .show();
    }

    private void askSuperkeyAndPatch() {
        if (!PatchEngine.available(a)) {
            a.toast("当前架构不支持补丁工具");
            return;
        }
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(AppUi.dp(a, 20), AppUi.dp(a, 14), AppUi.dp(a, 20), AppUi.dp(a, 6));
        box.addView(AppUi.hint(a, "设置 APatch SuperKey：8-63 位字母或数字，用于解锁 Root。请牢记。"));
        final EditText input = new EditText(a);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setHint("例如 qingcheng2026");
        input.setTextColor(AppUi.TEXT);
        input.setHintTextColor(AppUi.FAINT);
        input.setBackground(AppUi.solid(a, AppUi.SURFACE_SOFT, 12, AppUi.LINE));
        input.setPadding(AppUi.dp(a, 12), AppUi.dp(a, 10), AppUi.dp(a, 12), AppUi.dp(a, 10));
        box.addView(input, AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 12), 0, 0));
        final AlertDialog d = new AlertDialog.Builder(a, R.style.QcDialog)
                .setTitle("智能修补镜像")
                .setView(box)
                .setNegativeButton("取消", null)
                .setPositiveButton("选择镜像", null)
                .create();
        d.setOnShowListener(new DialogInterface.OnShowListener() {
            @Override
            public void onShow(DialogInterface dialog) {
                d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        final String key = input.getText().toString().trim();
                        if (!PatchEngine.validSuperkey(key)) {
                            a.toast("SuperKey 需 8-63 位字母或数字");
                            return;
                        }
                        d.dismiss();
                        a.pickBootImg(new MainActivity.BootCallback() {
                            @Override
                            public void onFile(final java.io.File file, String sourceName) {
                                final String name = sourceName; // null forces the partition picker
                                // No filename-based blocking: inspect the image and route automatically.
                                // But the target partition must be explicit, never a silent default.
                                resolvePartition(name, new PartitionCallback() {
                                    @Override public void onPartition(final String part) {
                                        doPatch(file, key, name, part);
                                    }
                                });
                            }
                        });
                    }
                });
            }
        });
        d.show();
    }

    private void doPatch(final java.io.File image, final String key, final String sourceName,
                         final String part) {
        final MainActivity.ProgressHandle ph = a.showProgress("正在分析镜像",
                "目标分区：" + part + "\n检测是否含内核…\n含内核走 kptools，纯 ramdisk 自动走 LKM。");
        a.runBg(new Runnable() {
            @Override
            public void run() {
                PatchEngine.ImageInfo info = PatchEngine.inspect(a, image);
                PatchEngine.Result r;
                final String route;
                if (info.hasKernel && info.kallsyms) {
                    // Kernel present + CONFIG_KALLSYMS: direct kernel injection, works on any
                    // boot-family image that actually carries a kernel (boot or vendor_boot on some SoCs).
                    r = PatchEngine.patchBoot(a, image, key, sourceName, part);
                    route = "kptools 内核注入（无 Root 要求）";
                } else if (info.hasKernel) {
                    // Kernel present but no kallsyms: kptools cannot patch; fall back to LKM.
                    r = LkmPatchEngine.patchWithOwnKo(a, image, part, dev.kernel);
                    route = "内核缺 CONFIG_KALLSYMS，自动改用倾城 LKM 注入（SuperKey 由预编译 ko 决定，非上方输入值）";
                } else {
                    // Pure ramdisk (typical init_boot): LKM ramdisk injection is the only valid route.
                    r = LkmPatchEngine.patchWithOwnKo(a, image, part, dev.kernel);
                    route = "纯 ramdisk，自动改用倾城 LKM 注入（SuperKey 由预编译 ko 决定，非上方输入值）";
                }
                final PatchEngine.Result result = r;
                a.dismissProgress();
                LogStore.add(a, "智能修补（" + part + "）：" + (result.ok ? "成功" : "失败") + " · " + route);
                a.post(new Runnable() {
                    @Override
                    public void run() {
                        showResult(result.ok ? "修补完成" : "修补失败", result, sourceName, route, part);
                        refresh();
                    }
                });
            }
        });
    }

    private void buildLkm() {
        final MainActivity.ProgressHandle ph = a.showProgress("生成 LKM 模块",
                "正在按 KMI " + PatchEngine.matchKo(dev.kernel) + " 打包 kernelpatch.ko…");
        a.runBg(new Runnable() {
            @Override
            public void run() {
                final PatchEngine.Result r = PatchEngine.buildLkmModule(a, dev.kernel);
                a.dismissProgress();
                a.post(new Runnable() {
                    @Override
                    public void run() {
                        if (!r.ok) {
                            a.showText("生成失败", r.log);
                            return;
                        }
                        final java.io.File zip = r.output;
                        StringBuilder s = new StringBuilder(r.log);
                        s.append("\n是否立即交给内核后端安装？安装后重启即可加载 LKM。");
                        a.confirm("LKM 模块已生成", s.toString(), new Runnable() {
                            @Override
                            public void run() {
                                a.installModuleFile(zip, "本地 LKM");
                            }
                        });
                    }
                });
            }
        });
    }

    private void showResult(String title, PatchEngine.Result r, String sourceName,
                            final String route, final String part) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(AppUi.dp(a, 18), AppUi.dp(a, 10), AppUi.dp(a, 18), AppUi.dp(a, 8));
        box.addView(AppUi.text(a, "源镜像：" + sourceName + "\n目标分区：" + part
                + "\n引擎：" + route, 11f, AppUi.ACCENT, true));
        TextView log = AppUi.text(a, r.log, 10f, AppUi.TEXT, false);
        log.setTextIsSelectable(true);
        box.addView(new ScrollView(a) {{
            addView(log);
        }}, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, AppUi.dp(a, 280)));
        if (r.output != null) {
            TextView copy = AppUi.smallAction(a, "复制路径 / 命令", AppUi.ACCENT);
            copy.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    String out = r.output.getAbsolutePath();
                    RootManager.Info info = a.rootInfo;
                    String slot = info == null ? "" : info.slotSuffix;
                    String target = part;
                    boolean flashSlot = info != null && info.abPartition && !slot.isEmpty()
                            && ("boot".equals(part) || "init_boot".equals(part) || "vendor_boot".equals(part));
                    if (flashSlot) target = part + slot;
                    StringBuilder cmd = new StringBuilder();
                    cmd.append("adb pull \"").append(out).append("\" .\n\n");
                    cmd.append("# 源镜像：").append(sourceName).append("\n");
                    cmd.append("# 引擎：").append(route).append("\n");
                    cmd.append("# 必须与源镜像分区一致：").append(part)
                            .append(info != null && info.abPartition ? "（A/B 当前槽位 " + slot + "）" : "")
                            .append("\n");
                    String hash = sha256(r.output);
                    if (!hash.isEmpty()) cmd.append("# SHA-256：").append(hash).append("\n");
                    if (info != null && info.abPartition) {
                        cmd.append("# A/B 设备：先确认当前槽位（_a 或 _b）\n");
                        cmd.append("adb shell getprop ro.boot.slot_suffix\n");
                        cmd.append("fastboot getvar current-slot\n\n");
                    }
                    cmd.append("# 刷入前请先备份设备当前 ").append(part).append(" 分区镜像！\n");
                    cmd.append("fastboot flash ").append(target).append(" ").append(r.output.getName()).append("\n");
                    cmd.append("fastboot reboot\n\n");
                    cmd.append("# 必须刷回源分区 ").append(part).append("，不同分区镜像不可互换。\n");
                    a.copy(cmd.toString());
                }
            });
            box.addView(copy, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 10), 0, 0));
            if (r.ok) attachFlashButtons(box, r.output, part);
        }
        new AlertDialog.Builder(a, R.style.QcDialog)
                .setTitle(title)
                .setView(box)
                .setPositiveButton("关闭", null)
                .show();
    }

    private void renderDevice() {
        LinearLayout card = AppUi.card(a);
        LinearLayout top = AppUi.row(a);
        top.addView(AppUi.text(a, "当前设备", 15f, AppUi.TEXT, true),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView refresh = AppUi.ghost(a, loading ? "读取中…" : "刷新");
        refresh.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                loadInfo();
            }
        });
        top.addView(refresh);
        card.addView(top);

        String[][] rows = new String[][]{
                {"机型", empty(dev.model) ? "读取中…" : dev.brand + " " + dev.model},
                {"Android", empty(dev.android) ? "—" : dev.android
                        + (empty(dev.patch) ? "" : "（安全补丁 " + dev.patch + "）")},
                {"内核", empty(dev.kernel) ? "—" : KernelCompat.display(dev.kernel)},
                {"A/B 槽位", empty(dev.slot) ? "非 A/B 或未知" : "当前 " + dev.slot},
                {"动态分区", "1".equals(dev.dynamic) ? "是" : "否 / 未知"},
                {"架构", empty(dev.arch) ? "—" : dev.arch},
                {"Build", empty(dev.build) ? "—" : dev.build}
        };
        for (String[] r : rows) {
            LinearLayout row = AppUi.row(a);
            row.addView(AppUi.text(a, r[0], 11f, AppUi.FAINT, false),
                    new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.25f));
            TextView v = AppUi.text(a, r[1], 11f, AppUi.TEXT, false);
            v.setGravity(Gravity.END);
            v.setTextIsSelectable(true);
            row.addView(v, new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 0.75f));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.topMargin = AppUi.dp(a, 6);
            row.setLayoutParams(lp);
            card.addView(row);
        }
        AppUi.add(col, card, 14);
    }

    private void renderUnlock() {
        boolean unlocked = dev.unlocked();
        LinearLayout card = AppUi.card(a);
        LinearLayout top = AppUi.row(a);
        top.addView(AppUi.text(a, "Bootloader 状态", 15f, AppUi.TEXT, true),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(AppUi.pill(a, dev.locked.isEmpty() ? "读取中" : (unlocked ? "已解锁" : "已锁定"),
                unlocked ? AppUi.OK : AppUi.WARN,
                unlocked ? AppUi.OK_TINT : AppUi.WARN_TINT));
        card.addView(top);

        String text;
        if (dev.locked.isEmpty()) {
            text = "正在读取启动状态属性…";
        } else if (unlocked) {
            text = "这台设备的 Bootloader 已解锁，可以通过电脑 fastboot 刷入修补后的镜像。\n"
                    + "注意：刷入的镜像必须与当前机型的固件版本、区域和 Android 大版本完全对应。";
        } else {
            text = "Bootloader 处于锁定状态，手机上任何 App 都不能直接刷写启动分区。\n"
                    + "必须先在系统设置中解锁（部分品牌需要绑定账号并等待审核），然后再走电脑 fastboot 流程。\n\n"
                    + "倾城不会提供绕过锁定的漏洞提权，也不会内置来源不明的内核二进制。";
        }
        card.addView(AppUi.text(a, text, 11f, unlocked ? AppUi.MUTED : AppUi.WARN, false),
                AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 8), 0, 0));
        AppUi.add(col, card, 12);
    }

    private void renderMethod() {
        AppUi.add(col, AppUi.section(a, "选择 Root 方案"), 20);
        LinearLayout row = AppUi.row(a);
        String[] names = {"Magisk", "KernelSU", "APatch"};
        for (int i = 0; i < 3; i++) {
            final int index = i;
            TextView b = AppUi.smallAction(a, names[i],
                    method == i ? AppUi.ACCENT : AppUi.MUTED);
            if (method == i) {
                b.setBackground(AppUi.solid(a, AppUi.ACCENT_TINT, 12, AppUi.ACCENT));
            }
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    method = index;
                    render();
                }
            });
            row.addView(b, new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        }
        AppUi.add(col, row, 8);
    }

    private void renderSteps() {
        LinearLayout card = AppUi.card(a);
        card.addView(AppUi.text(a, "操作步骤", 15f, AppUi.TEXT, true));
        String[] steps = steps();
        for (int i = 0; i < steps.length; i++) {
            LinearLayout row = AppUi.row(a);
            TextView n = AppUi.text(a, String.valueOf(i + 1), 11f, AppUi.ACCENT, true);
            n.setGravity(Gravity.CENTER);
            n.setBackground(AppUi.solid(a, AppUi.ACCENT_TINT, 14, 0));
            n.setPadding(AppUi.dp(a, 7), AppUi.dp(a, 4), AppUi.dp(a, 7), AppUi.dp(a, 4));
            row.addView(n);
            TextView t = AppUi.text(a, steps[i], 11f, AppUi.MUTED, false);
            t.setTextIsSelectable(true);
            row.addView(t, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT, AppUi.dp(a, 10), 0, 0, 0));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.topMargin = AppUi.dp(a, 9);
            row.setLayoutParams(lp);
            card.addView(row);
        }
        AppUi.add(col, card, 14);
    }

    private String[] steps() {
        String tool = method == 0 ? "Magisk App" : (method == 1 ? "KernelSU 管理器" : "APatch 管理器");
        String image = method == 0 ? "magisk_patched-*.img"
                : (method == 1 ? "kernelsu_patched.img" : "apatch_patched.img");
        return new String[]{
                "确认这台手机的型号、系统版本与内核版本；下载与之完全对应的官方固件包。",
                "从固件包中解出 boot.img；Android 13+ 通常还需要 init_boot.img。不要用其他机型的镜像。",
                "在手机上打开" + tool + "，选择“修补镜像 / Patch image”，选中刚解出的镜像，等待生成 " + image + "。",
                "用数据线连接电脑，执行 adb pull 把修补后的镜像复制到电脑。",
                "手机进入 Fastboot 模式（关机后按住音量下 + 电源，或执行 adb reboot bootloader）。",
                "在电脑上执行下方命令。A/B 设备建议两个槽位都刷；只刷当前槽位也可以，但 OTA 后可能丢失 Root。",
                "执行 fastboot reboot 重启。首次启动可能较慢；进入系统后回到倾城，确认 Root 后端是否被识别。"
        };
    }

    private void renderCommands() {
        LinearLayout card = AppUi.card(a);
        LinearLayout top = AppUi.row(a);
        top.addView(AppUi.text(a, "电脑端命令", 15f, AppUi.TEXT, true),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView copy = AppUi.ghost(a, "复制全部");
        copy.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                a.copy(commands());
            }
        });
        top.addView(copy);
        card.addView(top);

        TextView t = AppUi.text(a, commands(), 10f, AppUi.TEXT, false);
        t.setTextIsSelectable(true);
        t.setBackground(AppUi.solid(a, AppUi.SURFACE_SOFT, 12, AppUi.LINE));
        t.setPadding(AppUi.dp(a, 11), AppUi.dp(a, 10), AppUi.dp(a, 11), AppUi.dp(a, 10));
        card.addView(t, AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 10), 0, 0));

        card.addView(AppUi.text(a, "命令只是模板：把 magisk_patched.img 换成你实际生成的文件名。"
                        + "如果不确定该刷 boot 还是 init_boot，优先看固件包里是否有 init_boot.img。",
                10f, AppUi.MUTED, false), AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 9), 0, 0));
        AppUi.add(col, card, 14);
    }

    private String commands() {
        String img = method == 0 ? "magisk_patched.img"
                : (method == 1 ? "kernelsu_patched.img" : "apatch_patched.img");
        StringBuilder sb = new StringBuilder();
        sb.append("# 1. 确认电脑能识别设备\n");
        sb.append("adb devices\n");
        sb.append("fastboot devices\n\n");
        sb.append("# 2. 查看当前槽位（A/B 设备）\n");
        sb.append("fastboot getvar current-slot\n\n");
        sb.append("# 3. 进入 Fastboot（如果当前还在系统里）\n");
        sb.append("adb reboot bootloader\n\n");
        sb.append("# 4. 刷入修补镜像：boot 分区\n");
        sb.append("fastboot flash boot_a ").append(img).append('\n');
        sb.append("fastboot flash boot_b ").append(img).append('\n');
        sb.append("fastboot flash boot ").append(img).append('\n');
        sb.append("\n# 5. Android 13+ / 部分新机还需要 init_boot\n");
        sb.append("fastboot flash init_boot_a ").append(img).append('\n');
        sb.append("fastboot flash init_boot_b ").append(img).append('\n');
        sb.append("fastboot flash init_boot ").append(img).append('\n');
        sb.append("\n# 6. 重启\n");
        sb.append("fastboot reboot\n");
        return sb.toString();
    }

    private void renderWarnings() {
        LinearLayout card = AppUi.card(a);
        card.addView(AppUi.text(a, "必须知道的风险", 14f, AppUi.DANGER, true));
        card.addView(AppUi.text(a, "• 刷错镜像、版本不匹配或槽位错误，可能直接变砖。\n"
                        + "• 解锁 Bootloader 通常会清除数据，并可能失去指纹支付 / 部分 DRM。\n"
                        + "• 企业/工作资料、开启查找设备或 FRN 锁定的机器可能无法解锁。\n"
                        + "• 倾城不会内置提权漏洞，也不会绕过厂商锁定；“越狱模式”只是管理器伪装页，不代表已获得 Root。\n"
                        + "• 刷入成功后，倾城才能作为面具管理器接管模块与隐藏配置。",
                11f, AppUi.MUTED, false), AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 8), 0, 0));

        LinearLayout links = AppUi.row(a);
        TextView magisk = AppUi.smallAction(a, "Magisk", AppUi.ACCENT);
        magisk.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                open("https://github.com/topjohnwu/Magisk/releases");
            }
        });
        links.addView(magisk, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView ksu = AppUi.smallAction(a, "KernelSU", AppUi.ACCENT);
        ksu.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                open("https://github.com/tiann/KernelSU/releases");
            }
        });
        links.addView(ksu, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT,
                AppUi.dp(a, 8), 0, 0, 0));
        TextView ap = AppUi.smallAction(a, "APatch", AppUi.ACCENT);
        ap.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                open("https://github.com/bmax121/APatch/releases");
            }
        });
        links.addView(ap, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT,
                AppUi.dp(a, 8), 0, 0, 0));
        card.addView(links, AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 12), 0, 0));
        AppUi.add(col, card, 14);
    }

    private void open(String url) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            a.startActivity(i);
        } catch (Exception e) {
            a.toast("没有可用的浏览器");
        }
    }

    private void loadInfo() {
        if (loading) return;
        loading = true;
        render();
        a.runBg(new Runnable() {
            @Override
            public void run() {
                final Shell.Result r = Shell.runNoRoot(infoScript(), 20000L);
                final String out = r.out == null ? "" : r.out;
                a.post(new Runnable() {
                    @Override
                    public void run() {
                        parse(out);
                        loading = false;
                        render();
                    }
                });
            }
        });
    }

    private void parse(String out) {
        for (String line : out.split("\\n")) {
            String t = line.trim();
            if (t.startsWith("MODEL=")) dev.model = t.substring(6).trim();
            else if (t.startsWith("BRAND=")) dev.brand = t.substring(6).trim();
            else if (t.startsWith("ANDROID=")) dev.android = t.substring(8).trim();
            else if (t.startsWith("PATCH=")) dev.patch = t.substring(6).trim();
            else if (t.startsWith("KERNEL=")) dev.kernel = t.substring(7).trim();
            else if (t.startsWith("SLOT=")) dev.slot = t.substring(5).trim();
            else if (t.startsWith("LOCKED=")) dev.locked = t.substring(7).trim();
            else if (t.startsWith("VERIFIED=")) dev.verified = t.substring(9).trim();
            else if (t.startsWith("DYNAMIC=")) dev.dynamic = t.substring(8).trim();
            else if (t.startsWith("ARCH=")) dev.arch = t.substring(5).trim();
            else if (t.startsWith("BUILD=")) dev.build = t.substring(6).trim();
        }
    }

    private static String infoScript() {
        return ""
                + "echo \"MODEL=$(getprop ro.product.model 2>/dev/null)\"\n"
                + "echo \"BRAND=$(getprop ro.product.brand 2>/dev/null)\"\n"
                + "echo \"ANDROID=$(getprop ro.build.version.release 2>/dev/null)\"\n"
                + "echo \"PATCH=$(getprop ro.build.version.security_patch 2>/dev/null)\"\n"
                + "echo \"KERNEL=$(uname -r 2>/dev/null)\"\n"
                + "echo \"SLOT=$(getprop ro.boot.slot_suffix 2>/dev/null)\"\n"
                + "echo \"LOCKED=$(getprop ro.boot.flash.locked 2>/dev/null)\"\n"
                + "echo \"VERIFIED=$(getprop ro.boot.verifiedbootstate 2>/dev/null)\"\n"
                + "echo \"DYNAMIC=$(getprop ro.boot.dynamic_partitions 2>/dev/null)\"\n"
                + "echo \"ARCH=$(uname -m 2>/dev/null)\"\n"
                + "echo \"BUILD=$(getprop ro.build.display.id 2>/dev/null)\"\n";
    }

    private static boolean empty(String s) {
        return s == null || s.trim().isEmpty();
    }
}

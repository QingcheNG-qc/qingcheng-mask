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

/** Settings, kernel feature control, cloud endpoint and diagnostics. */
final class SettingsPage implements MainActivity.Page {

    private final MainActivity a;
    private LinearLayout col;
    private boolean checkingUpdate;
    private boolean hideStatusLoading;
    private boolean suppressSwitch;
    private Boolean selinuxHide;
    /** Stale探测/开关回调不得覆盖用户的最新操作。 */
    private long featureGeneration;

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

    /** Cache the real SELinux hide state so the KSU-style switch starts in the right position. */
    private void loadHideStatus() {
        RootManager.Info info = a.root();
        if (info == null || !info.granted || hideStatusLoading) return;
        hideStatusLoading = true;
        final long gen = ++featureGeneration;
        a.runBg(new Runnable() {
            @Override
            public void run() {
                final HideManager.Status status = new HideManager(a).detect(a.root());
                a.post(new Runnable() {
                    @Override
                    public void run() {
                        hideStatusLoading = false;
                        if (!a.alive() || gen != featureGeneration) return;
                        selinuxHide = status != null && status.available && status.selinuxHide;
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
        renderStealth();
        renderKernelControl();
        renderCloud();
        renderTools();
        renderUpdate();
        renderAbout();
    }

    private void renderHeader() {
        LinearLayout top = AppUi.row(a);
        LinearLayout titles = AppUi.column(a);
        titles.addView(AppUi.title(a, "设置"));
        TextView sub = AppUi.text(a, "STEALTH · KERNEL · CLOUD · DIAGNOSTICS", 9f,
                AppUi.ACCENT, true);
        sub.setLetterSpacing(0.08f);
        titles.addView(sub, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 4), 0, 0));
        top.addView(titles, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(AppUi.pill(a, "v" + UpdateManager.VERSION, AppUi.ACCENT, AppUi.ACCENT_TINT));
        AppUi.add(col, top, 4);
    }

    private void renderStealth() {
        boolean stealth = StealthManager.isStealth(a);
        LinearLayout card = AppUi.card(a);
        LinearLayout top = AppUi.row(a);
        top.addView(AppUi.text(a, "伪装模式（应用未安装）", 15f, AppUi.TEXT, true),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(AppUi.pill(a, stealth ? "已开启" : "已关闭",
                stealth ? AppUi.WARN : AppUi.OK, stealth ? AppUi.WARN_TINT : AppUi.OK_TINT));
        card.addView(top);

        card.addView(AppUi.text(a, "这里只控制进入应用时的伪装页，不是面具页的「越狱模式」。\n"
                        + "越狱模式由外部提权状态自动检测，无法手动切换。\n\n"
                        + "开启后，再次进入倾城只会显示「应用未安装」伪装页；"
                        + "模块、功能页全部隐藏。桌面图标保持可见。\n\n"
                        + "恢复：在伪装页连点 7 次后输入字母密码（默认 qingcheng）。"
                        + "拨号盘密令已删除。",
                11f, AppUi.MUTED, false), AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 7), 0, 0));

        LinearLayout row = AppUi.row(a);
        TextView toggle = AppUi.smallAction(a, stealth ? "关闭伪装" : "开启伪装",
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
        TextView pwd = AppUi.smallAction(a, "修改伪装密码", AppUi.ACCENT);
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

    private void renderKernelControl() {
        RootManager.Info info = a.root();
        LinearLayout card = AppUi.card(a);
        LinearLayout top = AppUi.row(a);
        top.addView(AppUi.text(a, "内核特性开关", 15f, AppUi.TEXT, true),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(AppUi.pill(a, info == null ? "读取中" : info.kernelDisplay(),
                info != null && info.kernelSupported ? AppUi.OK : AppUi.WARN,
                info != null && info.kernelSupported ? AppUi.OK_TINT : AppUi.WARN_TINT));
        card.addView(top);
        card.addView(AppUi.text(a, "仅对当前内核实际支持的开关生效；KernelSU 使用 "
                        + "ksud feature check/set/save，APatch 使用 KernelPatch 标记，"
                        + "Magisk 使用 DenyList。\n不支持的开关会被明确跳过，不会强行刷写。",
                10f, AppUi.MUTED, false), AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 7), 0, 0));

        LinearLayout r1 = AppUi.row(a);
        TextView read = AppUi.smallAction(a, "读取特性", AppUi.ACCENT);
        read.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                ksuFeatures("读取 KSU 特性", "get");
            }
        });
        r1.addView(read, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView save = AppUi.smallAction(a, "保存特性", AppUi.ACCENT);
        save.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                ksuFeatures("保存 KSU 特性", "save");
            }
        });
        r1.addView(save, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, AppUi.dp(a, 8), 0, 0, 0));
        card.addView(r1, AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 10), 0, 0));

        // KSU-style switch: SELinux hide is now a real toggle, not a one-way button.
        card.addView(AppUi.toggleRow(a, "隐藏 SL（SELinux hide）",
                "开启后内核向检测应用报告原始 SELinux 状态；当前内核不支持时会自动跳过。",
                selinuxHide != null && selinuxHide,
                new android.widget.CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(android.widget.CompoundButton button, boolean checked) {
                        if (suppressSwitch) return;
                        if (a.root() == null || !a.root().granted) {
                            a.toast("请先授予 Root 权限");
                            revertSwitch(button, !checked);
                            return;
                        }
                        final boolean want = checked;
                        final long gen = ++featureGeneration;
                        setKsuFeature("selinux_hide", want ? 1 : 0, new Runnable() {
                            @Override
                            public void run() {
                                if (!a.alive() || gen != featureGeneration) return;
                                selinuxHide = want;
                                render();
                            }
                        }, new Runnable() {
                            @Override
                            public void run() {
                                if (!a.alive() || gen != featureGeneration) return;
                                render(); // authoritative redraw; never poke a detached Switch
                                loadHideStatus();
                            }
                        });
                    }
                }), AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 6), 0, 0));

        LinearLayout r2 = AppUi.row(a);
        TextView umount = AppUi.smallAction(a, "Kernel umount", AppUi.ACCENT);
        umount.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setKsuFeature("kernel_umount", 1);
            }
        });
        r2.addView(umount, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView deny = AppUi.smallAction(a, "Magisk DenyList", AppUi.MUTED);
        deny.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                runDenyList();
            }
        });
        r2.addView(deny, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, AppUi.dp(a, 8), 0, 0, 0));
        card.addView(r2, AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 10), 0, 0));

        TextView ap = AppUi.smallAction(a, "写入 APatch KernelPatch 标记", AppUi.MUTED);
        ap.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                runShell("APatch KernelPatch", "mkdir -p /data/adb/ap; "
                        + ": > /data/adb/ap/selinux_hide; chmod 600 /data/adb/ap/selinux_hide; "
                        + "echo '已写入 /data/adb/ap/selinux_hide'");
            }
        });
        card.addView(ap, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 8), 0, 0));
        AppUi.add(col, card, 14);
    }

    private void renderCloud() {
        LinearLayout card = AppUi.card(a);
        LinearLayout top = AppUi.row(a);
        top.addView(AppUi.text(a, "云端仓库地址", 15f, AppUi.TEXT, true),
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
        TextView open = AppUi.smallAction(a, "打开模块列表", AppUi.ACCENT);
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
        card.addView(AppUi.text(a, "诊断工具", 15f, AppUi.TEXT, true));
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
        TextView mgr = AppUi.smallAction(a, "原生管理器", AppUi.ACCENT);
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
        TextView log = AppUi.smallAction(a, "查看日志", AppUi.MUTED);
        log.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                a.showText("操作日志", LogStore.read(a));
            }
        });
        r2.addView(log, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView clear = AppUi.smallAction(a, "清空日志", AppUi.DANGER);
        clear.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                a.confirm("清空日志", "确定要删除全部操作日志吗？", new Runnable() {
                    @Override
                    public void run() {
                        LogStore.clear(a);
                        a.toast("日志已清空");
                    }
                });
            }
        });
        r2.addView(clear, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT,
                AppUi.dp(a, 8), 0, 0, 0));
        card.addView(r2, AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 8), 0, 0));
        TextView recheck = AppUi.smallAction(a, "重新检测 Root", AppUi.ACCENT);
        recheck.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                a.toast("正在重新检测 Root…");
                a.reloadRoot();
            }
        });
        card.addView(recheck, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 10), 0, 0));
        AppUi.add(col, card, 14);
    }

    private void renderUpdate() {
        LinearLayout card = AppUi.card(a);
        card.addView(AppUi.text(a, "版本更新", 15f, AppUi.TEXT, true));
        card.addView(AppUi.text(a, "当前 v" + UpdateManager.VERSION
                        + " · 启动时自动检查，也可手动检查 Gitee 发布页。",
                10f, AppUi.MUTED, false), AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 7), 0, 0));
        TextView check = AppUi.smallAction(a, checkingUpdate ? "检查中…" : "检查更新", AppUi.ACCENT);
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
                                a.showText("已是最新版本", "当前 v" + UpdateManager.VERSION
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
                            a.showText("检查失败", e.getMessage() == null ? "无法连接发布页" : e.getMessage());
                        }
                    });
                }
            }
        });
    }

    private void renderAbout() {
        LinearLayout card = AppUi.card(a);
        card.addView(AppUi.text(a, "关于倾城", 15f, AppUi.TEXT, true));
        card.addView(AppUi.text(a, "包名 com.qingcheng.mask · 版本 " + UpdateManager.VERSION + "（versionCode 7）\n\n"
                        + "定位：统一管理设备上已有的内核级 Root 后端（Magisk / KernelSU / "
                        + "KernelSU Next / SukiSU / APatch / FolkPatch 等），集中配置隐藏链路。\n\n"
                        + "边界：APK 不能凭空获得内核 Root，也不能独立替换 boot 或加载任意内核模块；"
                        + "4 系使用 kpimg/kptools 通用内核注入，5/6 系使用 KMI 精确匹配的 "
                        + "KSU-Next kernelsu.ko 经 ksud 注入 ramdisk，Root 授权仍归对应管理器。\n\n"
                        + "内核覆盖：支持 3.18-6.18；4 系全版本 kpimg/kptools 内核注入（非 insmod .ko），"
                        + "5/6 系精确 KMI：android12-5.10 / android13-5.10 / android13-5.15 / "
                        + "android14-5.15 / android14-6.1 / android15-6.6 / android16-6.12 / "
                        + "android17-6.18，未匹配则 fail-closed 回退 Boot 注入。\n\n"
                        + "隐藏：FuseHide / HMA-OSS / Zygisk Next / TrickyStore / KeyMint "
                        + "均依赖真实安装的模块；缺失会明确提示。",
                10f, AppUi.MUTED, false), AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 7), 0, 0));
        TextView pwd = AppUi.text(a, "恢复方式：伪装页连点 7 次后输入密码（默认密码请见发布说明）",
                11f, AppUi.ACCENT, true);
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
                .setMessage("必须以 https:// 开头并以 / 结尾（模块脚本会以 Root 执行，禁止明文传输）。当前：\n" + current)
                .setView(input)
                .setNegativeButton("恢复默认", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        CloudManager.setBase(a, CloudManager.DEFAULT_BASE);
                        render();
                        a.toast("已恢复默认地址");
                    }
                })
                .setPositiveButton("保存", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        final String s0 = input.getText().toString().trim();
                        if (!s0.startsWith("https://")) {
                            a.toast("地址必须以 https:// 开头");
                            return;
                        }
                        final String s = s0.endsWith("/") ? s0 : s0 + "/";
                        saveCloudBase(s);
                    }
                }).create();
        a.trackAndShow(outer);
    }

    private void saveCloudBase(String s) {
        CloudManager.setBase(a, s);
        render();
        a.toast("云端地址已更新");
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
                + "CHK=$(\"$KSUD\" feature check " + name + " 2>&1)\n"
                + "echo \"" + name + " check: $CHK\"\n"
                + "case \"$CHK\" in\n"
                + "  unsupported) echo '当前内核不支持该特性，已跳过'; exit 0 ;;\n"
                + "  managed) echo '该特性由模块托管，已跳过'; exit 0 ;;\n"
                + "esac\n"
                + "\"$KSUD\" feature set " + name + " " + value + " 2>&1\n"
                + "\"$KSUD\" feature save 2>&1\n"
                + "\"$KSUD\" feature get " + name + " 2>&1\n";
        runShell("设置 " + name, cmd, new ShellCallback() {
            @Override public void onResult(Shell.Result r) {
                String out = r.out == null ? "" : r.out;
                boolean skipped = out.contains("unsupported") || out.contains("managed")
                        || out.contains("不受当前内核支持") || out.contains("已跳过");
                LogStore.add(a, "设置内核特性 " + name + "=" + value
                        + " → " + (skipped ? "已跳过" : r.ok() ? "成功" : "失败(exit " + r.code + ")"));
                if (skipped) {
                    a.toast("当前内核不支持或已由模块托管，已跳过");
                    if (onNotApplied != null) onNotApplied.run();
                } else if (r.ok()) {
                    if (onSuccess != null) onSuccess.run();
                } else if (onNotApplied != null) {
                    onNotApplied.run();
                }
            }
        });
    }

    private void runDenyList() {
        String cmd = ""
                + "MG=$(command -v magisk 2>/dev/null); [ -z \"$MG\" ] && [ -x /data/adb/magisk/magisk ] && MG=/data/adb/magisk/magisk\n"
                + "if [ -z \"$MG\" ]; then echo '未检测到 Magisk'; exit 2; fi\n"
                + "\"$MG\" --denylist enable 2>&1\n"
                + "for p in " + DetectCatalog.packageListShell() + "; do \"$MG\" --denylist add \"$p\" 2>&1 || true; done\n"
                + "echo \"DenyList 条目数: $(\"$MG\" --denylist ls 2>/dev/null | grep -c .)\"\n";
        runShell("Magisk DenyList", cmd);
    }

    private interface ShellCallback {
        void onResult(Shell.Result r);
    }

    private void runShell(String title, final String cmd) {
        runShell(title, cmd, null);
    }

    private void runShell(String title, final String cmd, final ShellCallback cb) {
        if (a.root() == null || !a.root().granted) {
            a.toast("请先授予 Root 权限");
            if (cb != null) cb.onResult(new Shell.Result(-1, "无 Root 授权"));
            return;
        }
        final MainActivity.ProgressHandle ph = a.showProgress(title, "正在执行内核命令…");
        a.runBg(new Runnable() {
            @Override
            public void run() {
                final Shell.Result r = Shell.run(cmd, 90000L);
                ph.dismiss();
                a.post(new Runnable() {
                    @Override
                    public void run() {
                        if (a.alive()) a.showText(title, (r.out == null || r.out.trim().isEmpty()
                                ? "没有输出。" : r.out) + "\n\n[exit " + r.code + "]");
                        if (cb != null) cb.onResult(r);
                    }
                });
            }
        });
    }
}

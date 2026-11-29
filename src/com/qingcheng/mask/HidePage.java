package com.qingcheng.mask;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** The hide pipeline: kernel switches, Zygisk modules and attestation. */
final class HidePage implements MainActivity.Page {

    private final MainActivity a;
    private LinearLayout col;
    private HideManager.Status status;
    private boolean loading;
    private boolean applying;
    private int statusSeq;

    HidePage(MainActivity a) {
        this.a = a;
    }

    @Override
    public View build() {
        col = AppUi.page(a);
        ScrollView sv = AppUi.scroll(a, col);
        render();
        loadStatus();
        return sv;
    }

    @Override
    public void refresh() {
        if (col == null) return;
        col.removeAllViews();
        render();
        loadStatus();
    }

    private void render() {
        if (col == null) return;
        col.removeAllViews(); // render() is also called directly after async loads; always redraw from scratch
        renderHeader();
        renderOneTap();
        if (a.root() == null || !a.root().granted) {
            renderRootGate();
        } else if (loading && status == null) {
            renderLoading();
        } else {
            renderSteps();
            renderMissing();
        }
        renderTargets();
        renderPrinciples();
    }

    private void renderHeader() {
        LinearLayout top = AppUi.row(a);
        LinearLayout titles = AppUi.column(a);
        titles.addView(AppUi.title(a, "哼，隐藏中心"));
        TextView sub = AppUi.text(a, "KERNEL · ZYGISK · FUSE · ATTESTATION", 9f,
                AppUi.ACCENT_DEEP, true);
        sub.setLetterSpacing(0.08f);
        titles.addView(sub, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 4), 0, 0));
        titles.addView(AppUi.sassyText(a, "哼，才不是想帮你把痕迹擦干净，只是顺手而已。", 10f, AppUi.MUTED),
                AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 3), 0, 0));
        top.addView(titles, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(AppUi.pill(a, "20 检测 + 20 游戏", AppUi.ACCENT_DEEP, 0x1AE58AB0));
        AppUi.add(col, top, 4);
    }

    private void renderOneTap() {
        LinearLayout card = new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(AppUi.dp(a, 18), AppUi.dp(a, 17),
                AppUi.dp(a, 18), AppUi.dp(a, 17));
        card.setBackground(AppUi.glass(a, 23, AppUi.LINE));

        LinearLayout top = AppUi.row(a);
        top.addView(AppUi.text(a, "哼，一键隐藏环境", 18f, AppUi.TEXT, true),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(AppUi.pill(a, "完整链路", AppUi.ACCENT_DEEP, AppUi.ACCENT_TINT));
        card.addView(top);

        card.addView(AppUi.text(a, "内核开关 + Zygisk + FuseHide + HMA + TrickyStore + KeyMint。\n"
                        + "先检测模块，再按顺序写入配置；缺失的模块会跳过并提示。",
                11f, AppUi.MUTED, false), AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 7), 0, 0));

        TextView go = AppUi.action(a, applying ? "哼，正在配置啦…" : "哼，开始一键隐藏", true);
        go.setMinHeight(AppUi.dp(a, 50));
        go.setEnabled(!applying);
        go.setAlpha(applying ? 0.65f : 1f);
        go.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                runAll();
            }
        });
        card.addView(go, AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 14), 0, 0));
        AppUi.add(col, card, 14);
    }

    private void renderRootGate() {
        LinearLayout card = AppUi.card(a);
        card.addView(AppUi.text(a, "需要内核级 Root", 15f, AppUi.TEXT, true));
        card.addView(AppUi.text(a, "隐藏配置需要 root shell 才能写入 /data/adb、FuseHide 配置和 TrickyStore target。\n\n"
                        + "倾城不内置提权：请先由 DF / GhostLock 把 Root 直接交给倾城，"
                        + "或由本地 Magisk / KernelSU / APatch 授权；Binder 回退需先授权 API。",
                11f, AppUi.MUTED, false), AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 7), 0, 0));
        TextView retry = AppUi.action(a, "哼，重新检测 Root", true);
        retry.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                a.reloadRoot();
            }
        });
        card.addView(retry, AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 12), 0, 0));
        AppUi.add(col, card, 14);
    }

    private void renderLoading() {
        LinearLayout card = AppUi.card(a);
        card.addView(AppUi.text(a, "哼，正在检测隐藏模块…", 14f, AppUi.TEXT, true));
        card.addView(AppUi.hint(a, "哼，正在读 /data/adb/modules、FuseHide 配置、TrickyStore target，别催。"),
                AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 6), 0, 0));
        AppUi.add(col, card, 14);
    }

    private void renderSteps() {
        AppUi.add(col, AppUi.section(a, "隐藏链路"), 20);
        String[] names = {"1 · FuseHide", "2 · Zygisk Next", "3 · HMA-OSS",
                "4 · 内核级隐藏", "5 · TrickyStore", "6 · 隐藏 BL",
                "7 · 远程 TEE 转发（本地校验）", "8 · qc-hide KPM（回读 status）"};
        final boolean readFail = status != null && !status.available;
        if (readFail) {
            LinearLayout warn = AppUi.card(a);
            warn.addView(AppUi.text(a, "隐藏状态读取失败\n" + status.message,
                    11f, AppUi.DANGER, false));
            AppUi.add(col, warn, 12);
        }
        for (int i = 0; i < names.length; i++) {
            final int index = i;
            HideManager.Step s = step(i);
            LinearLayout card = AppUi.card(a);
            LinearLayout top = AppUi.row(a);
            int dot = s == null ? AppUi.FAINT
                    : (s.configured ? AppUi.OK : (s.modulePresent ? AppUi.WARN : AppUi.DANGER));
            TextView dotView = AppUi.text(a, "●", 10f, dot, false);
            top.addView(dotView);
            TextView name = AppUi.text(a, names[i], 13f, AppUi.TEXT, true);
            top.addView(name, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT, AppUi.dp(a, 7), 0, 0, 0));
            top.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1f));
            String tag;
            if (readFail) tag = "读取失败";
            else if (s == null) tag = "待检测";
            else if (i == 7) tag = s.configured ? "status 达标（视图层）"
                    : (s.modulePresent ? "status 未达标" : "未检测到 KPM");
            else tag = s.configured ? "已配置" : (s.modulePresent ? "待配置" : "未安装");
            top.addView(AppUi.pill(a, tag, dot,
                    s != null && s.configured ? AppUi.OK_TINT
                            : (s != null && s.modulePresent ? AppUi.WARN_TINT : AppUi.SURFACE_SOFT)));
            card.addView(top);

            TextView desc = AppUi.text(a, readFail ? status.message
                            : (s == null ? "读取中…" : (s.desc + "\n" + s.detail)),
                    10f, AppUi.MUTED, false);
            card.addView(desc, AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 6), 0, 0));

            if (index == 6) {
                card.addView(AppUi.hint(a, "小白照着做：① 点『官方下载页』→ 链接会自动复制好（打不开就粘到浏览器）"
                        + "→ GitHub 下最新 A 端模块 ZIP → 用 KernelSU / APatch / Magisk 安装 → 重启；"
                        + "② 点『自动配置』→ 填你自己控制台的 "
                        + "relay 地址 / token / 设备号 → 本小姐帮你写进正确位置；③ 点『校验状态』复查。"
                        + "B 端得用你自己那台 BL 已锁、TEE 正常的机子；本 App 不下载、不内置 token、不连 relay。"),
                        AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 6), 0, 0));
            }

            LinearLayout actions = AppUi.row(a);
            TextView config = AppUi.smallAction(a, index == 6 ? "哼，校验状态"
                    : (s != null && s.configured ? "哼，重新配置" : "哼，配置"),
                    AppUi.ACCENT);
            config.setEnabled(!applying); // no concurrent writes while 一键隐藏 is running
            config.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    runStep(index);
                }
            });
            actions.addView(config);
            if (index == 6) {
                TextView official = AppUi.smallAction(a, "哼，官方下载页", AppUi.ACCENT);
                official.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        a.openOmmegaReleases();
                    }
                });
                actions.addView(official, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT, AppUi.dp(a, 8), 0, 0, 0));
                TextView copyLink = AppUi.smallAction(a, "哼，复制链接", AppUi.MUTED);
                copyLink.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        a.copy(MainActivity.OMMEGA_RELEASES);
                    }
                });
                actions.addView(copyLink, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT, AppUi.dp(a, 8), 0, 0, 0));
                TextView auto = AppUi.smallAction(a, "哼，自动配置", AppUi.ACCENT_DEEP);
                auto.setEnabled(!applying);
                auto.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        a.configureOmmegaDialog();
                    }
                });
                actions.addView(auto, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT, AppUi.dp(a, 8), 0, 0, 0));
            }
            // Step 7 is local validation only: the module comes from official Releases, never the
            // cloud repo. Do not offer a fake "install" action that would pull the wrong ZIP.
            if (s != null && !s.modulePresent && index != 3 && index != 6) {
                TextView install = AppUi.smallAction(a, "哼，安装模块", AppUi.MUTED);
                install.setEnabled(!applying);
                install.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        installFor(index);
                    }
                });
                actions.addView(install, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT, AppUi.dp(a, 8), 0, 0, 0));
            }
            card.addView(actions, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 10), 0, 0));
            AppUi.add(col, card, 8);
        }
    }

    private HideManager.Step step(int i) {
        if (status == null) return null;
        switch (i) {
            case 0: return status.fuse;
            case 1: return status.zygisk;
            case 2: return status.hma;
            case 3: return status.kernel;
            case 4: return status.tricky;
            case 5: return status.keymint;
            case 6: return status.ommega;
            case 7: return status.kpm;
            default: return null;
        }
    }

    private void renderMissing() {
        if (status == null) return;
        boolean missing = !status.fuse.modulePresent || !status.zygisk.modulePresent
                || !status.hma.modulePresent || !status.tricky.modulePresent
                || !status.keymint.modulePresent;
        if (!missing) return;
        LinearLayout card = AppUi.card(a);
        card.addView(AppUi.text(a, "哼，还缺几个隐藏模块", 14f, AppUi.WARN, true));
        card.addView(AppUi.text(a, "云端仓库可以直接安装；装完重启一次，再回来一键配置。",
                10f, AppUi.MUTED, false), AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 6), 0, 0));
        TextView open = AppUi.smallAction(a, "哼，打开模块仓库", AppUi.ACCENT);
        open.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                a.showCloudRepo();
            }
        });
        card.addView(open, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 10), 0, 0));
        AppUi.add(col, card, 12);
    }

    private void renderTargets() {
        LinearLayout card = AppUi.card(a);
        LinearLayout top = AppUi.row(a);
        top.addView(AppUi.text(a, "隐藏目标", 14f, AppUi.TEXT, true),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(AppUi.pill(a, "20 检测 + 20 游戏", AppUi.ACCENT_DEEP, 0x1AE58AB0));
        card.addView(top);
        card.addView(AppUi.text(a, "覆盖 AnyCheck、Momo、Holmes、Hunter、NativeCheck、Play Integrity、"
                        + "Key Attestation，以及 Ruru（与 Applist Detector 同包去重）等；游戏目标含"
                        + "《三角洲行动》。FuseHide（固定检测 + 运行时注入游戏/自定义）、HMA 与 "
                        + "TrickyStore 共用同一目标集；Ommega 不用这份名单，"
                        + "且与 TrickyStore 互斥。游戏目标只改善环境视图，不保证通过任何反作弊。",
                10f, AppUi.MUTED, false), AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 6), 0, 0));
        TextView view = AppUi.smallAction(a, "哼，查看 / 启动检测应用", AppUi.ACCENT);
        view.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                a.showDetectTargets();
            }
        });
        card.addView(view, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 10), 0, 0));
        AppUi.add(col, card, 12);
    }

    private void renderPrinciples() {
        LinearLayout card = AppUi.card(a);
        card.addView(AppUi.text(a, "哼，各层负责什么", 14f, AppUi.TEXT, true));
        String text = "• 内核级 KSU：KernelSU selinux_hide / mount_hide / kernel_umount\n"
                + "• 内核 4 系：APatch/KernelPatch selinux_hide、FolkPatch Hide / Umount / 路径隐藏 / 内核伪装\n"
                + "• Magisk：DenyList（仅当前后端为 Magisk 时生效）\n"
                + "• Zygisk Next：仅还原挂载、匿名内存、内置链接器\n"
                + "• FuseHide：对指定 UID 隐藏 /sdcard 路径\n"
                + "• HMA-OSS：应用列表隔离\n"
                + "• TrickyStore：A 模式与 target 列表，处理完整性\n"
                + "• KeyMint / 隐藏 BL：启动状态与可见属性伪装，本机 TEE 真值不可改\n"
                + "• qc-hide KPM（可选）：回读 statx/getdents/compat/mountinfo 状态位；不计入必做链，"
                + "只改善内核环境视图，真机未实测\n"
                + "• Ommega 远程 TEE 转发（可选）：从官方 Releases 自取，读 "
                + "/data/adb/ommega/ommegadata/config（软链到 /data/misc/keystore/ommega）；"
                + "App 不内置地址 / token、不联网；自动配置只写你填的值；"
                + "B 端需 BL locked + TEE 有效；"
                + "与 TrickyStore / TEESimulator / oh_my_keymint 互斥\n\n"
                + "所有隐藏都依赖设备上真实存在的内核后端与模块；倾城不伪造内核，也不内置漏洞利用。";
        card.addView(AppUi.text(a, text, 10f, AppUi.MUTED, false),
                AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 6), 0, 0));
        AppUi.add(col, card, 14);
    }

    private void loadStatus() {
        RootManager.Info info = a.root();
        if (info == null || !info.granted) {
            statusSeq++; // invalidate any in-flight detection before it can paint stale state
            status = null;
            loading = false;
            return;
        }
        if (loading) return;
        final int seq = ++statusSeq;
        loading = true;
        a.runBg(new Runnable() {
            @Override
            public void run() {
                HideManager.Status probe;
                try {
                    probe = new HideManager(a).detect(a.root());
                } catch (Exception e) {
                    probe = null; // a failed probe must not leave the page stuck in loading
                }
                final HideManager.Status s = probe;
                a.post(new Runnable() {
                    @Override
                    public void run() {
                        if (seq != statusSeq || !a.alive()) return;
                        status = s;
                        loading = false;
                        render();
                    }
                });
            }
        });
    }

    /** Exposed so the mask page can trigger one-tap hide with a temporary Root. */
    void runAll() {
        a.confirm("一键隐藏", "将按固定目标列表配置隐藏链路，并执行已安装模块 "
                + "/data/adb/modules/oh_my_keymint/webroot/script3.sh。"
                + "该脚本内容可随模块更新并以 Root 运行；请确认来源可信。",
                new Runnable() {
                    @Override
                    public void run() {
                        startRunAll();
                    }
                });
    }

    private void startRunAll() {
        final RootManager.Info info = a.root();
        if (info == null || !info.granted) {
            a.toast("哼，先给本小姐 Root 权限啊，笨蛋。");
            return;
        }
        if (applying) return;
        applying = true;
        render();
        final MainActivity.ProgressHandle ph = a.showProgress("一键隐藏",
                "开始配置内核与 Zygisk 隐藏链路…");
        a.runBg(new Runnable() {
            @Override
            public void run() {
                final HideManager.Result result;
                try {
                    result = new HideManager(a).applyAll(new HideManager.Progress() {
                        @Override
                        public void step(final String line) {
                            a.post(new Runnable() {
                                @Override
                                public void run() {
                                    if (!a.alive()) return;
                                    ph.setMessage(line);
                                }
                            });
                        }
                    }, info);
                } catch (Exception e) {
                    ph.dismiss();
                    final String error = e.getMessage() == null ? "未知错误" : e.getMessage();
                    a.post(new Runnable() {
                        @Override public void run() {
                            if (!a.alive()) return;
                            applying = false;
                            render();
                            a.showText("哼，隐藏配置异常", error);
                        }
                    });
                    return;
                }
                ph.dismiss();
                a.post(new Runnable() {
                    @Override
                    public void run() {
                        if (!a.alive()) return;
                        applying = false; // reset on UI thread so buttons are enabled with the redraw
                        render();
                        loadStatus();
                        a.showText(result.ok ? "哼，隐藏配置搞定啦" : "哼，隐藏配置只搞定了一部分",
                                "完成 " + result.completed + "/6 步。\n\n" + result.log);
                    }
                });
            }
        });
    }

    private void runStep(final int index) {
        if (applying) return; // never write the same config files concurrently with 一键隐藏
        final RootManager.Info info = a.root();
        if (info == null || !info.granted) {
            a.toast("哼，先给本小姐 Root 权限啊，笨蛋。");
            return;
        }
        applying = true; // serialize every hide config write, not just the one-tap pipeline
        render();
        final MainActivity.ProgressHandle ph = a.showProgress("配置隐藏",
                "正在执行第 " + (index + 1) + " 步…");
        a.runBg(new Runnable() {
            @Override
            public void run() {
                final HideManager.StepResult r;
                try {
                    r = new HideManager(a).applyStep(index);
                } catch (Exception e) {
                    ph.dismiss();
                    final String error = e.getMessage() == null ? "未知错误" : e.getMessage();
                    a.post(new Runnable() {
                        @Override public void run() {
                            if (!a.alive()) return;
                            applying = false;
                            render();
                            a.showText("步骤异常", error);
                        }
                    });
                    return;
                }
                ph.dismiss();
                a.post(new Runnable() {
                    @Override
                    public void run() {
                        if (!a.alive()) return;
                        applying = false;
                        render();
                        a.showText(r.ok ? "步骤完成" : "步骤未完成",
                                (r.log == null || r.log.trim().isEmpty() ? "没有输出。" : r.log));
                        loadStatus();
                    }
                });
            }
        });
    }

    private void installFor(int step) {
        // Map by pinned asset name, not by FILES array position — reordering the cloud list must
        // never install the wrong ZIP into a hide step. Index 3 / 6 have no cloud install button.
        String file;
        switch (step) {
            case 0: file = "temp_3_fusehide.zip"; break;  // FuseHide
            case 1: file = "temp_1_zygisk.zip"; break;    // Zygisk Next
            case 2: file = "temp_2_hma.zip"; break;       // HMA-OSS
            case 4: file = "perm_3_ts.zip"; break;        // TrickyStore
            case 5: file = "perm_4_keymint.zip"; break;   // 隐藏 BL / KeyMint
            default:
                a.showText("本小姐找不到这一步的模块", "这个步骤不通过云端 ZIP 安装，请确认步骤说明。");
                return;
        }
        CloudManager.FileDef def = null;
        for (CloudManager.FileDef d : CloudManager.FILES) {
            if (file.equals(d.file)) { def = d; break; }
        }
        if (def == null) {
            a.showText("云端清单缺少模块", file + " 不在受信任清单中，已停止，绝不安装未知 ZIP。");
            return;
        }
        a.installCloud(def);
    }
}

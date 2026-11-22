package com.qingcheng.mask;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Dashboard combining the status cards of the reference masks. */
final class HomePage implements MainActivity.Page {

    private final MainActivity a;
    private LinearLayout col;

    HomePage(MainActivity a) {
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
        col.removeAllViews(); // render() is also called directly after async loads; always redraw from scratch
        renderHeader();
        renderHero();
        renderStats();
        renderQuickActions();
        renderKernel();
        renderCloud();
        renderDetect();
        renderFooter();
    }

    private void renderHeader() {
        LinearLayout row = AppUi.row(a);
        row.addView(AppUi.avatar(a, 52));
        LinearLayout titles = AppUi.column(a);
        TextView name = AppUi.text(a, "倾城", 24f, AppUi.TEXT, true);
        name.setLetterSpacing(0.06f);
        TextView sub = AppUi.text(a, "QINGCHENG · ROOT & HIDE STUDIO", 9f, AppUi.ACCENT, true);
        sub.setLetterSpacing(0.12f);
        titles.addView(name);
        titles.addView(sub, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 3), 0, 0));
        row.addView(titles, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT,
                AppUi.dp(a, 12), 0, 0, 0));
        row.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1f));
        row.addView(AppUi.pill(a, "v1.0", AppUi.ACCENT, AppUi.ACCENT_TINT));
        AppUi.add(col, row, 2);
    }

    private void renderHero() {
        RootManager.Info info = a.root();
        boolean loading = a.rootLoading();
        boolean granted = info != null && info.granted;

        LinearLayout hero = new LinearLayout(a);
        hero.setOrientation(LinearLayout.VERTICAL);
        hero.setPadding(AppUi.dp(a, 18), AppUi.dp(a, 17), AppUi.dp(a, 18), AppUi.dp(a, 17));
        hero.setBackground(AppUi.gradient(a, new int[]{0xFF2C2047, 0xFF171321, 0xFF12101B}, 24, 0xFF3A2C56));

        LinearLayout top = AppUi.row(a);
        top.addView(AppUi.section(a, "设备状态"), new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        int stateColor;
        String state;
        if (loading) {
            state = "检测中";
            stateColor = AppUi.WARN;
        } else if (granted) {
            state = "已连接内核";
            stateColor = AppUi.OK;
        } else {
            state = "未授权";
            stateColor = AppUi.DANGER;
        }
        top.addView(AppUi.pill(a, state, stateColor,
                granted ? AppUi.OK_TINT : AppUi.DANGER_TINT));
        hero.addView(top);

        TextView backend = AppUi.text(a,
                loading ? "正在连接 Root…" : (granted ? info.backend : "等待 Root 授权"),
                21f, AppUi.TEXT, true);
        hero.addView(backend, AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 10), 0, 0));

        String sub;
        if (info == null) {
            sub = "读取设备与内核信息…";
        } else {
            sub = info.model + "  ·  Android " + info.android
                    + (info.version == null || info.version.isEmpty() ? "" : "  ·  " + info.version);
        }
        TextView subTv = AppUi.text(a, sub, 11f, 0xFFC9C2DB, false);
        hero.addView(subTv, AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 3), 0, 0));

        View line = new View(a);
        line.setBackgroundColor(0x33FFFFFF);
        hero.addView(line, AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT, 1,
                0, AppUi.dp(a, 14), 0, AppUi.dp(a, 11)));

        hero.addView(infoRow("内核", info == null ? "…" : info.kernelDisplay(),
                info == null || info.kernelSupported ? AppUi.TEXT : AppUi.WARN));
        hero.addView(infoRow("SELinux", info == null ? "…" : info.selinux,
                info != null && "Enforcing".equalsIgnoreCase(info.selinux) ? AppUi.OK : AppUi.WARN));
        hero.addView(infoRow("Root 路径", info == null || info.suPath.isEmpty() ? "—" : info.suPath,
                AppUi.MUTED));

        LinearLayout actions = AppUi.row(a);
        TextView detect = AppUi.smallAction(a, loading ? "检测中…" : "重新检测", AppUi.ACCENT);
        detect.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!a.rootLoading()) a.reloadRoot();
            }
        });
        actions.addView(detect);
        TextView explain = AppUi.smallAction(a, granted ? "能力说明" : "为什么没有 Root？", AppUi.MUTED);
        explain.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showRootExplanation();
            }
        });
        actions.addView(explain, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, AppUi.dp(a, 8), 0, 0, 0));
        hero.addView(actions, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 14), 0, 0));

        AppUi.add(col, hero, 14);
    }

    private LinearLayout infoRow(String label, String value, int color) {
        LinearLayout row = AppUi.row(a);
        TextView l = AppUi.text(a, label, 11f, 0xFF9B94B3, false);
        row.addView(l, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0.28f));
        TextView v = AppUi.text(a, value == null ? "—" : value, 11f, color, false);
        v.setGravity(Gravity.END);
        row.addView(v, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0.72f));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        p.topMargin = AppUi.dp(a, 5);
        row.setLayoutParams(p);
        return row;
    }

    private void renderStats() {
        RootManager.Info info = a.root();
        int modules = info == null ? 0 : info.moduleCount;
        int installed = DetectCatalog.installedCount(a);
        LinearLayout row1 = AppUi.row(a);
        row1.addView(statCard("ROOT", info == null ? "…" : (info.granted ? "已授权" : "未授权"),
                info != null && info.granted ? AppUi.OK : AppUi.DANGER, 0), weight());
        row1.addView(statCard("模块", String.valueOf(modules), AppUi.ACCENT, 1), weight());
        AppUi.add(col, row1, 12);
        LinearLayout row2 = AppUi.row(a);
        row2.addView(statCard("隐藏", modules > 0 ? "已装 " + modules + " 个模块" : "待安装", AppUi.PINK, 2), weight());
        row2.addView(statCard("检测软件", installed + " / 20", AppUi.WARN, 3), weight());
        AppUi.add(col, row2, 8);
    }

    private LinearLayout.LayoutParams weight() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        p.rightMargin = AppUi.dp(a, 4);
        p.leftMargin = AppUi.dp(a, 4);
        return p;
    }

    private View statCard(String label, String value, int color, final int targetTab) {
        LinearLayout card = AppUi.card(a);
        card.setPadding(AppUi.dp(a, 14), AppUi.dp(a, 12),
                AppUi.dp(a, 14), AppUi.dp(a, 12));
        card.addView(AppUi.section(a, label));
        TextView v = AppUi.text(a, value, 17f, color, true);
        card.addView(v, AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 5), 0, 0));
        card.setClickable(true);
        card.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                a.switchTab(targetTab);
            }
        });
        return card;
    }

    private void renderQuickActions() {
        TextView section = AppUi.section(a, "快捷操作");
        AppUi.add(col, section, 20);

        TextView main = AppUi.action(a, "进入隐藏中心 · 一键配置", true);
        main.setMinHeight(AppUi.dp(a, 50));
        main.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                a.switchTab(2);
            }
        });
        AppUi.add(col, main, 8);

        LinearLayout row = AppUi.row(a);
        TextView modules = AppUi.action(a, "模块管理", false);
        modules.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                a.switchTab(1);
            }
        });
        row.addView(modules, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView check = AppUi.action(a, "环境自查", false);
        check.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                a.switchTab(3);
            }
        });
        row.addView(check, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT,
                AppUi.dp(a, 8), 0, 0, 0));
        TextView jail = AppUi.action(a, "越狱模式", false);
        jail.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                confirmStealth();
            }
        });
        row.addView(jail, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT,
                AppUi.dp(a, 8), 0, 0, 0));
        AppUi.add(col, row, 8);
    }

    private void renderKernel() {
        RootManager.Info info = a.root();
        LinearLayout card = AppUi.card(a);
        LinearLayout top = AppUi.row(a);
        top.addView(AppUi.text(a, "内核级能力", 15f, AppUi.TEXT, true),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        boolean ok = info != null && info.kernelSupported;
        top.addView(AppUi.pill(a, ok ? "5 / 6 系" : "待确认",
                ok ? AppUi.OK : AppUi.WARN, ok ? AppUi.OK_TINT : AppUi.WARN_TINT));
        card.addView(top);

        TextView body = AppUi.text(a, info == null
                        ? "读取内核版本与 KMI…"
                        : info.kernelSupportText(),
                11f, ok ? AppUi.MUTED : AppUi.WARN, false);
        card.addView(body, AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 7), 0, 0));

        String cap = info == null ? "…" : info.capabilityText();
        TextView capTv = AppUi.text(a, cap, 10f, AppUi.FAINT, false);
        card.addView(capTv, AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 5), 0, 0));

        LinearLayout actions = AppUi.row(a);
        TextView control = AppUi.smallAction(a, "内核控制", AppUi.ACCENT);
        control.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                a.switchTab(5);
            }
        });
        actions.addView(control);
        TextView kmi = AppUi.smallAction(a, "KMI 兼容表", AppUi.MUTED);
        kmi.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showKmiDialog();
            }
        });
        actions.addView(kmi, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, AppUi.dp(a, 8), 0, 0, 0));
        card.addView(actions, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 11), 0, 0));
        AppUi.add(col, card, 14);
    }

    private void renderCloud() {
        LinearLayout card = AppUi.card(a);
        LinearLayout top = AppUi.row(a);
        top.addView(AppUi.text(a, "模块仓库", 15f, AppUi.TEXT, true),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView all = AppUi.ghost(a, "全部 ›");
        all.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                a.showCloudRepo();
            }
        });
        top.addView(all);
        card.addView(top);
        card.addView(AppUi.text(a, "隐藏链路所需的 Zygisk / HMA / FuseHide / TrickyStore / KeyMint。",
                11f, AppUi.MUTED, false), AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 4), 0, 0));

        int[] picks = new int[]{0, 2, 3};
        for (int i : picks) {
            final CloudManager.FileDef def = CloudManager.FILES[i];
            LinearLayout row = AppUi.row(a);
            row.setPadding(0, AppUi.dp(a, 8), 0, AppUi.dp(a, 2));
            LinearLayout c = AppUi.column(a);
            c.addView(AppUi.text(a, def.title, 12f, AppUi.TEXT, true));
            c.addView(AppUi.text(a, def.tag, 9f, AppUi.ACCENT, false));
            row.addView(c, new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            TextView install = AppUi.smallAction(a, "安装", AppUi.ACCENT);
            install.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    a.installCloud(def);
                }
            });
            row.addView(install);
            card.addView(row);
        }
        AppUi.add(col, card, 14);
    }

    private void renderDetect() {
        int n = DetectCatalog.installedCount(a);
        LinearLayout card = AppUi.card(a);
        LinearLayout top = AppUi.row(a);
        top.addView(AppUi.text(a, "检测环境", 15f, AppUi.TEXT, true),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(AppUi.pill(a, n + " / 20", AppUi.WARN, AppUi.WARN_TINT));
        card.addView(top);
        card.addView(AppUi.text(a, n == 0
                        ? "本机未安装这 20 个检测软件；仍可先配置隐藏规则。"
                        : "已安装 " + n + " 个目标检测软件，点击查看并逐个启动验证。",
                11f, AppUi.MUTED, false), AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 5), 0, 0));
        TextView targets = AppUi.smallAction(a, "查看 20 个检测应用", AppUi.ACCENT);
        targets.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                a.showDetectTargets();
            }
        });
        card.addView(targets, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 11), 0, 0));
        AppUi.add(col, card, 14);
    }

    private void renderFooter() {
        TextView footer = AppUi.text(a, "倾城 · 不内置提权漏洞 · 仅管理设备已有的内核级 Root 后端\n"
                        + "参考 15 个面具的功能与 UI，隐藏链路来自 FuseHide / HMA-OSS / TrickyStore / KeyMint",
                9f, AppUi.FAINT, false);
        footer.setGravity(Gravity.CENTER);
        footer.setLineSpacing(AppUi.dp(a, 4), 1f);
        AppUi.add(col, footer, 22);
    }

    private void showRootExplanation() {
        RootManager.Info info = a.root();
        String text = "倾城不会内置内核漏洞利用，也不会凭空把未 Root 的设备变成 Root。\n\n"
                + "内核级 Root 必须由以下之一提供：\n"
                + "• Magisk（修补 boot / init_boot）\n"
                + "• KernelSU / KernelSU Next / SukiSU（GKI 5.10 - 6.12）\n"
                + "• APatch / KernelPatch（5.x / 6.x 内核）\n\n"
                + "倾城负责：统一管理模块、打开内核隐藏开关、配置 FuseHide / HMA / TrickyStore / KeyMint、检测环境。\n\n"
                + "当前状态：" + (info == null ? "读取中" : info.backend + " · "
                + (info.granted ? "已授权" : "未授权"));
        new AlertDialog.Builder(a, R.style.QcDialog)
                .setTitle("关于 Root 与内核级")
                .setMessage(text)
                .setPositiveButton("知道了", null)
                .show();
    }

    private void showKmiDialog() {
        RootManager.Info info = a.root();
        StringBuilder sb = new StringBuilder();
        sb.append("当前内核：").append(info == null ? "读取中" : info.kernelDisplay()).append("\n\n");
        sb.append("支持映射：\n");
        for (String k : KernelCompat.KMI_LIST) sb.append("• ").append(k).append('\n');
        sb.append("\nZygisk / FuseHide / HMA-OSS / TrickyStore 属于用户态或 Zygisk 模块，不直接绑定内核小版本。\n\n");
        sb.append("真正包含 .ko 的模块，安装前会读取 zip 中的 KMI 标记；不匹配时会先警告。");
        new AlertDialog.Builder(a, R.style.QcDialog)
                .setTitle("5 / 6 系内核兼容")
                .setMessage(sb.toString())
                .setPositiveButton("关闭", null)
                .show();
    }

    private void confirmStealth() {
        new AlertDialog.Builder(a, R.style.QcDialog)
                .setTitle("伪 KSU 越狱模式")
                .setMessage("开启后：\n• 再次打开倾城只显示「应用未安装」伪装页\n"
                        + "• 模块、隐藏、检测页全部不可见\n"
                        + "• 桌面图标保留，便于密令恢复\n\n"
                        + "恢复方式：\n• 拨号盘输入 *#*#9527#*#* 或 *#*#70707#*#*\n"
                        + "• 或在伪装页连点 7 次，输入越狱密码（默认 qingcheng）\n\n"
                        + "此模式只改变管理器外观，不伪造内核 Root。")
                .setNegativeButton("取消", null)
                .setPositiveButton("开启", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        a.enableStealth();
                    }
                }).show();
    }
}

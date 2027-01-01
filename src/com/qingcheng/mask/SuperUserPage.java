package com.qingcheng.mask;

import android.app.AlertDialog;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Dedicated Superuser page. Root grants and the KSU-style module-unmount exclusion list both go
 * through the current session's `ksud profile get/set -` JSON interface with readback; no binary
 * allowlist is ever hand-written. In LKM ("越狱") mode this page also exposes runtime .ko loading.
 */
final class SuperUserPage implements MainActivity.Page {

    private final MainActivity a;
    private LinearLayout col;
    private LinearLayout listBox;
    private EditText search;
    private List<KsuGrantManager.App> apps = new ArrayList<KsuGrantManager.App>();
    private boolean loading;
    private boolean loaded;
    private boolean excludeTab;
    private int loadEpoch;
    // `reachable()` launches a synchronous su/ksud probe. Cache it for the current su session so
    // neither a long app list nor build()/refresh() launches one process per row or per call.
    private boolean reachable;
    private boolean reachabilityChecked;
    private String reachabilityKey = "";
    private String query = "";

    SuperUserPage(MainActivity a) {
        this.a = a;
    }

    @Override
    public View build() {
        col = AppUi.page(a);
        ScrollView sv = AppUi.scroll(a, col);
        render();
        autoLoad();
        return sv;
    }

    @Override
    public void refresh() {
        if (col == null) return;
        col.removeAllViews();
        render();
        autoLoad();
    }

    /** Probe once per actual su session; a page rebuild must not relaunch su/ksud. */
    private boolean reachable() {
        RootManager.Info info = a.root();
        String key = info == null ? "no-root"
                : (info.granted ? "1" : "0") + "|" + (info.isKsu() ? "1" : "0") + "|"
                        + String.valueOf(info.suExec) + "|" + String.valueOf(info.ksudExec)
                        + "|" + String.valueOf(info.ksudPath);
        if (!reachabilityChecked || !key.equals(reachabilityKey)) {
            reachable = KsuGrantManager.reachable(info);
            reachabilityKey = key;
            reachabilityChecked = true;
        }
        return reachable;
    }

    private void render() {
        if (col == null) return;
        col.removeAllViews();
        renderHeader();
        renderTabs();
        RootManager.Info info = a.root();
        reachable = reachable();
        if (reachable) renderBackendCard(info);
        else renderUnavailableCard(info);
        renderList();
        if (a.currentMaskMode() == StealthManager.MODE_LKM) renderKoCard();
        else renderKoHint();
    }

    private void renderHeader() {
        LinearLayout top = AppUi.row(a);
        LinearLayout titles = AppUi.column(a);
        titles.addView(AppUi.title(a, "超级用户"));
        TextView sub = AppUi.text(a, "KSU PROFILE · GRANT / EXCLUDE / LKM", 9f,
                AppUi.ACCENT_DEEP, true);
        sub.setLetterSpacing(0.08f);
        titles.addView(sub, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 4), 0, 0));
        titles.addView(AppUi.sassyText(a, "哼，谁有资格碰内核，本小姐说了算。", 10f, AppUi.MUTED),
                AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 3), 0, 0));
        top.addView(titles, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        RootManager.Info info = a.root();
        TextView statePill = AppUi.pill(a, info != null && info.granted ? "已连接" : "未授权",
                info != null && info.granted ? AppUi.OK : AppUi.DANGER,
                info != null && info.granted ? AppUi.OK_TINT : AppUi.DANGER_TINT);
        statePill.setMaxWidth(AppUi.dp(a, 96));
        top.addView(statePill);
        AppUi.add(col, top, 4);
    }

    private void renderTabs() {
        LinearLayout tabs = AppUi.row(a);
        tabs.setPadding(AppUi.dp(a, 4), AppUi.dp(a, 4), AppUi.dp(a, 4), AppUi.dp(a, 4));
        tabs.setBackground(AppUi.solid(a, AppUi.SURFACE, 16, AppUi.LINE));
        TextView grant = tab("授权", !excludeTab);
        grant.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                excludeTab = false;
                render();
            }
        });
        tabs.addView(grant, new LinearLayout.LayoutParams(0, AppUi.dp(a, 36), 1f));
        TextView exclude = tab("排除列表", excludeTab);
        exclude.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                excludeTab = true;
                render();
            }
        });
        tabs.addView(exclude, new LinearLayout.LayoutParams(0, AppUi.dp(a, 36), 1f));
        AppUi.add(col, tabs, 14);
    }

    private TextView tab(String text, boolean selected) {
        TextView t = AppUi.text(a, text, 12f, selected ? AppUi.ACCENT_DEEP : AppUi.MUTED, true);
        t.setGravity(Gravity.CENTER);
        if (selected) t.setBackground(AppUi.solid(a, AppUi.ACCENT_TINT, 12, 0));
        else t.setBackgroundColor(android.graphics.Color.TRANSPARENT);
        return t;
    }

    private void renderBackendCard(final RootManager.Info info) {
        LinearLayout card = AppUi.card(a);
        card.addView(AppUi.text(a, "哼，后端 · " + (info == null ? "读取中" : info.backend),
                14f, AppUi.TEXT, true));
        card.addView(AppUi.text(a, "内核：" + info.kernelDisplay()
                        + "\nSU：" + (info.suPath.isEmpty() ? "—" : info.suPath)
                        + "\nksud：" + (info.ksudExec.isEmpty()
                                ? (info.ksudPath.isEmpty() ? "—" : info.ksudPath) : info.ksudExec),
                10.5f, AppUi.MUTED, false), AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 7), 0, 0));

        LinearLayout row = AppUi.row(a);
        TextView mgr = AppUi.smallAction(a, "原生管理器", AppUi.ACCENT);
        mgr.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { a.openManager(); }
        });
        row.addView(mgr, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView shell = AppUi.smallAction(a, "Root Shell", AppUi.MUTED);
        shell.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { a.showShellDialog(); }
        });
        row.addView(shell, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, AppUi.dp(a, 8), 0, 0, 0));
        card.addView(row, AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 10), 0, 0));

        if (a.currentMaskMode() == StealthManager.MODE_LKM) {
            TextView harden = AppUi.smallAction(a, "哼，逐 App 隐藏增强", AppUi.ACCENT_DEEP);
            harden.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { runLkmHarden(info); }
            });
            card.addView(harden, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 8), 0, 0));
            card.addView(AppUi.text(a, "把检测 App 的 non_root profile 设为 umount_modules=true；"
                            + "已有 Root 授权与排除列表里的 App 不会被覆盖，并逐项回读。"
                            + "当前设置要求 KSU 模块挂载打开时不会下发。",
                    10f, AppUi.FAINT, false), AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 6), 0, 0));
        }
        AppUi.add(col, card, 12);
    }

    private void renderUnavailableCard(RootManager.Info info) {
        LinearLayout card = AppUi.card(a);
        card.addView(AppUi.text(a, "哼，这个后端本小姐管不了", 14f, AppUi.TEXT, true));
        String why = info == null || !info.granted
                ? "当前还没有可用的 Root 授权。先让 Magisk / KernelSU / APatch 或外部提权工具把 Root 交给倾城。"
                : "当前不是 KernelSU 类后端，或本次 su 会话里没有可用 ksud。"
                        + "Magisk / APatch 的授权增删请用原生管理器；倾城不会手写内核二进制 allowlist。";
        card.addView(AppUi.text(a, why, 10.5f, AppUi.MUTED, false),
                AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 7), 0, 0));
        AppUi.add(col, card, 12);
    }

    private void renderList() {
        LinearLayout card = AppUi.card(a);
        LinearLayout top = AppUi.row(a);
        top.addView(AppUi.text(a, excludeTab ? "排除列表 · 模块卸载视图" : "Root 授权列表",
                        14f, AppUi.TEXT, true),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView refresh = AppUi.ghost(a, loading ? "读取中…" : "刷新");
        refresh.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { loadApps(); }
        });
        top.addView(refresh);
        card.addView(top);
        card.addView(AppUi.text(a, excludeTab
                        ? "排除 = 保持非 Root，但写入 non_root.umount_modules=false：全局内核卸载挂载时跳过它。"
                        : "开关只改你点过的那一个 App 的 profile JSON，写后回读；不会手写二进制 allowlist。",
                10f, AppUi.MUTED, false), AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 6), 0, 0));

        search = new EditText(a);
        search.setSingleLine(true);
        search.setHint("搜索应用名称 / 包名");
        search.setText(query);
        search.setHintTextColor(AppUi.FAINT);
        search.setTextColor(AppUi.TEXT);
        search.setTextSize(12f);
        search.setPadding(AppUi.dp(a, 13), AppUi.dp(a, 9), AppUi.dp(a, 13), AppUi.dp(a, 9));
        search.setBackground(AppUi.solid(a, AppUi.SURFACE_SOFT, 14, AppUi.LINE));
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int st, int c, int af) { }
            @Override public void onTextChanged(CharSequence s, int st, int b, int c) {
                query = s.toString();
                renderRows();
            }
            @Override public void afterTextChanged(Editable s) { }
        });
        card.addView(search, AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 10), 0, 0));

        listBox = AppUi.column(a);
        card.addView(listBox);
        renderRows();
        AppUi.add(col, card, 12);
    }

    private void renderRows() {
        if (listBox == null) return;
        listBox.removeAllViews();
        if (!reachable) {
            listBox.addView(emptyCard("等待 KSU profile 接口",
                    "需要 KernelSU-Next 3.4+ / SukiSU 同等 profile JSON 实现，以及本次会话可用的 ksud。"));
            return;
        }
        if (loading) {
            listBox.addView(emptyCard("正在读取 App Profile…", "每个应用单独回读，不会把未知状态画成已授权。"));
            return;
        }
        if (!loaded) {
            listBox.addView(emptyCard("还没有读取", "点右上角刷新。"));
            return;
        }
        if (apps.isEmpty()) {
            listBox.addView(emptyCard("没有可列出的应用", "系统应用与本 App 已自动跳过，避免误操作把自己锁在外面。"));
            return;
        }
        String q = query == null ? "" : query.trim().toLowerCase(Locale.US);
        int shown = 0;
        for (final KsuGrantManager.App app : apps) {
            String hay = (app.label + " " + app.pkg).toLowerCase(Locale.US);
            if (!q.isEmpty() && !hay.contains(q)) continue;
            listBox.addView(appRow(app), AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 7), 0, 0));
            shown++;
        }
        if (shown == 0) listBox.addView(emptyCard("没有匹配的应用", "换个关键词试试。"));
    }

    private View appRow(final KsuGrantManager.App app) {
        LinearLayout row = AppUi.row(a);
        LinearLayout meta = AppUi.column(a);
        TextView name = AppUi.text(a, app.label, 12.5f, AppUi.TEXT, true);
        name.setMaxLines(1);
        name.setEllipsize(TextUtils.TruncateAt.END);
        meta.addView(name);
        String state;
        if (!app.readable) state = "读取失败";
        else if (excludeTab) state = app.excluded ? "已排除模块卸载" : "默认视图";
        else state = app.allowed ? "已授权 Root" : "未授权";
        meta.addView(AppUi.text(a, app.pkg + " · " + state
                + (app.uid >= 0 ? " · UID " + app.uid : ""), 9f, AppUi.FAINT, false));
        row.addView(meta, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        final TextView action;
        if (!excludeTab) {
            action = AppUi.smallAction(a, app.allowed ? "撤销" : "授权",
                    app.allowed ? AppUi.DANGER : AppUi.ACCENT);
            action.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (!reachable) {
                        a.toast("当前不是可用的 KSU 会话，笨蛋。");
                        return;
                    }
                    setGrant(a.root(), app, !app.allowed);
                }
            });
        } else if (app.allowed) {
            action = AppUi.smallAction(a, "先撤销", AppUi.MUTED);
            action.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    a.toast("该 App 已有 Root 授权；先到授权页撤销，再设置排除。");
                }
            });
        } else {
            action = AppUi.smallAction(a, app.excluded ? "取消排除" : "排除",
                    app.excluded ? AppUi.MUTED : AppUi.ACCENT);
            action.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (!reachable) {
                        a.toast("当前不是可用的 KSU 会话，笨蛋。");
                        return;
                    }
                    setExclusion(a.root(), app, !app.excluded);
                }
            });
        }
        row.addView(action, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, AppUi.dp(a, 8), 0, 0, 0));
        return row;
    }

    private View emptyCard(String title, String sub) {
        LinearLayout card = AppUi.card(a);
        card.setPadding(AppUi.dp(a, 16), AppUi.dp(a, 20),
                AppUi.dp(a, 16), AppUi.dp(a, 20));
        TextView t = AppUi.text(a, title, 13f, AppUi.TEXT, true);
        t.setGravity(Gravity.CENTER);
        card.addView(t);
        TextView s = AppUi.text(a, sub, 10f, AppUi.MUTED, false);
        s.setGravity(Gravity.CENTER);
        card.addView(s, AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 6), 0, 0));
        return card;
    }

    private void autoLoad() {
        if (!reachable()) {
            loadEpoch++;
            loading = false;
            loaded = false;
            apps.clear();
            return;
        }
        if (!loading && !loaded) loadApps();
    }

    private void loadApps() {
        if (loading) return;
        final RootManager.Info info = a.root();
        if (!reachable()) return;
        final int epoch = ++loadEpoch;
        loading = true;
        renderRows();
        a.runBg(new Runnable() {
            @Override public void run() {
                final List<KsuGrantManager.App> list = KsuGrantManager.list(a, info);
                a.post(new Runnable() {
                    @Override public void run() {
                        if (epoch != loadEpoch || !a.alive()) return;
                        loading = false;
                        loaded = true;
                        apps = list;
                        renderRows();
                    }
                });
            }
        });
    }

    private void setGrant(final RootManager.Info info, final KsuGrantManager.App app,
                          final boolean allow) {
        final MainActivity.ProgressHandle ph = a.showProgress("哼，正在改授权", app.pkg);
        a.runBg(new Runnable() {
            @Override public void run() {
                final KsuGrantManager.Result r = KsuGrantManager.setGrant(a, info, app.pkg, allow);
                ph.dismiss();
                a.post(new Runnable() {
                    @Override public void run() {
                        if (!a.alive()) return;
                        a.toast(r.ok ? "哼，" + (allow ? "授权" : "撤销") + "成功了。"
                                : "笨蛋，没改成：" + r.message);
                        LogStore.add(a, "KSU 授权 " + app.pkg + " -> " + allow + "：" + r.message);
                        loadApps();
                    }
                });
            }
        });
    }

    private void setExclusion(final RootManager.Info info, final KsuGrantManager.App app,
                              final boolean exclude) {
        final MainActivity.ProgressHandle ph = a.showProgress("哼，正在改排除列表", app.pkg);
        a.runBg(new Runnable() {
            @Override public void run() {
                final KsuGrantManager.Result r = KsuGrantManager.setExclusion(a, info, app.pkg, exclude);
                ph.dismiss();
                a.post(new Runnable() {
                    @Override public void run() {
                        if (!a.alive()) return;
                        a.toast(r.ok ? "哼，" + (exclude ? "排除" : "取消排除") + "成功了。"
                                : "笨蛋，没改成：" + r.message);
                        LogStore.add(a, "KSU 排除 " + app.pkg + " -> " + exclude + "：" + r.message);
                        loadApps();
                    }
                });
            }
        });
    }

    private void runLkmHarden(final RootManager.Info info) {
        if (HideManager.ksuModulesOpen(a)) {
            a.showText("哼，模块挂载保持打开",
                    "当前设置要求 KSU 模块挂载打开，本小姐不会给检测 App 下发 "
                            + "non_root.umount_modules=true。若确实要逐 App 隐藏模块视图，"
                            + "请先在设置页关闭「KSU 模块挂载（打开）」。");
            return;
        }
        final MainActivity.ProgressHandle ph = a.showProgress("哼，逐 App 隐藏增强",
                "正在下发并回读 profile…");
        a.runBg(new Runnable() {
            @Override public void run() {
                final String summary = KsuGrantManager.hardenDetectors(a, info);
                ph.dismiss();
                a.post(new Runnable() {
                    @Override public void run() {
                        if (!a.alive()) return;
                        LogStore.add(a, "LKM 逐 App 隐藏增强：" + summary);
                        a.showText("哼，逐 App 隐藏增强结果", summary);
                        loadApps();
                    }
                });
            }
        });
    }

    private void renderKoCard() {
        LinearLayout card = AppUi.card(a);
        card.addView(AppUi.text(a, "哼，越狱模式 · 运行时 .ko", 14f, AppUi.TEXT, true));
        card.addView(AppUi.text(a, "走 KernelSU 的 ksud insmod <path> 路线。只接受 .ko；"
                        + "加载后必须在 /proc/modules 回读到模块名，本小姐才会说它已加载。"
                        + "不替换内核，也不保证绕过任何检测。模块 KMI 不匹配就别怪本小姐没提醒。",
                10f, AppUi.MUTED, false), AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 7), 0, 0));
        TextView load = AppUi.action(a, "选择 .ko 并加载", true);
        load.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { pickKo(); }
        });
        card.addView(load, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 11), 0, 0));
        AppUi.add(col, card, 12);
    }

    private void renderKoHint() {
        LinearLayout card = AppUi.card(a);
        card.addView(AppUi.text(a, "哼，.ko 加载去哪了？", 13f, AppUi.TEXT, true));
        card.addView(AppUi.text(a, "只有检测到「哼，借你的内核用一用罢了」才会显示 ksud insmod 入口。"
                        + "检测到其他面具管理器时会自动切到「你的身体可是本小姐的了哦」，"
                        + "本小姐不会再动它的内核模块。",
                10f, AppUi.MUTED, false), AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 6), 0, 0));
        AppUi.add(col, card, 12);
    }

    private void pickKo() {
        if (!a.alive() || StealthManager.isStealth(a)) return;
        final RootManager.Info info = a.root();
        if (info == null || !info.granted) {
            a.toast("请先授予 Root 权限，笨蛋。");
            return;
        }
        a.pickKo(new MainActivity.KoCallback() {
            @Override public void onFile(File file) {
                if (!a.alive() || StealthManager.isStealth(a)) {
                    file.delete();
                    return;
                }
                final MainActivity.ProgressHandle ph = a.showProgress("哼，正在加载 .ko",
                        "ksud insmod + /proc/modules 回读…");
                a.runBg(new Runnable() {
                    @Override public void run() {
                        KoLoadManager.Result loaded;
                        try {
                            loaded = KoLoadManager.load(a, info, file);
                        } finally {
                            // The SAF copy can be tens of MB; never leave it in app cache.
                            file.delete();
                        }
                        final KoLoadManager.Result r = loaded;
                        ph.dismiss();
                        a.post(new Runnable() {
                            @Override public void run() {
                                if (!a.alive()) return;
                                LogStore.add(a, "加载 .ko " + file.getName() + "：" + r.message);
                                a.showText(r.ok ? "哼，加载完成" : "哼，没能确认加载", r.message);
                            }
                        });
                    }
                });
            }
        });
    }
}

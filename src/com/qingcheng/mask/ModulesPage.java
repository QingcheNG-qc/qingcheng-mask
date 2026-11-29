package com.qingcheng.mask;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Module manager + native superuser/kernel controls. */
final class ModulesPage implements MainActivity.Page {

    private final MainActivity a;
    private LinearLayout col;
    private LinearLayout listBox;
    private EditText search;
    private List<ModuleInfo> modules = new ArrayList<>();
    private boolean loading;
    private boolean loaded;
    private boolean loadedGranted;
    private boolean scanFailed;
    private int loadEpoch;
    private boolean superuserTab;
    private String query = "";

    ModulesPage(MainActivity a) {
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

    private void autoLoad() {
        RootManager.Info info = a.root();
        boolean granted = info != null && info.granted;
        if (!granted) {
            // Root can be revoked and re-granted; the old latch AND any in-flight
            // callback must not survive the loss.
            loadEpoch++;
            loading = false;
            if (loaded || loadedGranted || !modules.isEmpty()) {
                modules.clear();
                loaded = false;
                loadedGranted = false;
                scanFailed = false;
                render();
            }
            return;
        }
        if (loaded && !loadedGranted) {
            loadEpoch++;
            loading = false;
            loaded = false;
            scanFailed = false;
            modules.clear();
        }
        if (!loading && !loaded) loadModules();
    }

    private void render() {
        if (col == null) return;
        col.removeAllViews(); // render() is also called directly after async loads; always redraw from scratch
        renderHeader();
        renderTabs();
        if (superuserTab) renderSuperuser();
        else renderModules();
    }

    private void renderHeader() {
        LinearLayout top = AppUi.row(a);
        LinearLayout titles = AppUi.column(a);
        titles.addView(AppUi.title(a, "模块 / 内核级"));
        TextView sub = AppUi.text(a, "MAGISK / KERNELSU / APATCH · 统一模块后端", 9f,
                AppUi.ACCENT_DEEP, true);
        sub.setLetterSpacing(0.08f);
        titles.addView(sub, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 4), 0, 0));
        titles.addView(AppUi.sassyText(a, "哼，模块都给你摆好了，别装作看不懂啊，笨蛋。", 10f, AppUi.MUTED),
                AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 3), 0, 0));
        top.addView(titles, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView install = AppUi.smallAction(a, "+ ZIP", AppUi.ACCENT);
        install.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pickZip();
            }
        });
        top.addView(install);
        AppUi.add(col, top, 4);
    }

    private void renderTabs() {
        LinearLayout tabs = AppUi.row(a);
        tabs.setPadding(AppUi.dp(a, 4), AppUi.dp(a, 4), AppUi.dp(a, 4), AppUi.dp(a, 4));
        tabs.setBackground(AppUi.solid(a, AppUi.SURFACE, 16, AppUi.LINE));
        TextView m = tab("模块", !superuserTab);
        m.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                superuserTab = false;
                render();
            }
        });
        tabs.addView(m, new LinearLayout.LayoutParams(0,
                AppUi.dp(a, 36), 1f));
        TextView s = tab("内核级", superuserTab);
        s.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                superuserTab = true;
                render();
            }
        });
        tabs.addView(s, new LinearLayout.LayoutParams(0,
                AppUi.dp(a, 36), 1f));
        AppUi.add(col, tabs, 14);
    }

    private TextView tab(String text, boolean selected) {
        TextView t = AppUi.text(a, text, 12f, selected ? AppUi.ACCENT : AppUi.MUTED, true);
        t.setGravity(Gravity.CENTER);
        if (selected) t.setBackground(AppUi.solid(a, AppUi.ACCENT_TINT, 12, 0));
        else t.setBackgroundColor(Color.TRANSPARENT);
        return t;
    }

    private void renderModules() {
        RootManager.Info info = a.root();
        LinearLayout summary = AppUi.card(a);
        LinearLayout top = AppUi.row(a);
        top.addView(AppUi.text(a, scanFailed ? "模块列表未验证（扫描超时）"
                        : "已安装 " + modules.size() + " 个模块", 14f, AppUi.TEXT, true),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView refresh = AppUi.ghost(a, loading ? "扫描中…" : "刷新");
        refresh.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                loadModules();
            }
        });
        top.addView(refresh);
        summary.addView(top);

        String backend = info == null ? "读取后端…" : info.backend;
        String kernel = info == null ? "内核…" : info.kernelDisplay();
        TextView cap = AppUi.text(a, backend + " · " + kernel + "\n"
                + (info == null ? "" : info.capabilityText())
                + "\n安装前检查 .ko / KMI / WebUI 兼容性，并自动回退到可用后端。",
                10f, AppUi.MUTED, false);
        summary.addView(cap, AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 6), 0, 0));
        AppUi.add(col, summary, 12);

        search = new EditText(a);
        search.setSingleLine(true);
        search.setHint("搜索模块名称、ID、作者…");
        search.setText(query);
        search.setHintTextColor(AppUi.FAINT);
        search.setTextColor(AppUi.TEXT);
        search.setTextSize(12f);
        search.setPadding(AppUi.dp(a, 13), AppUi.dp(a, 9), AppUi.dp(a, 13), AppUi.dp(a, 9));
        search.setBackground(AppUi.solid(a, AppUi.SURFACE, 14, AppUi.LINE));
        search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                query = s.toString();
                renderList();
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });
        AppUi.add(col, search, 10);

        listBox = AppUi.column(a);
        AppUi.add(col, listBox, 6);
        renderList();

        renderCloudCard();
    }

    private void renderList() {
        if (listBox == null) return;
        listBox.removeAllViews();
        RootManager.Info info = a.root();
        if (info == null || !info.granted) {
            if (a.rootLoading()) {
                listBox.addView(emptyCard("正在读取 Root…", "请稍候，或检查授权弹窗。"));
            } else {
                listBox.addView(emptyCard("尚未获得 Root 授权",
                        "模块目录 /data/adb/modules 需要 DF / GhostLock 直接把 Root 交给倾城，"
                                + "或由本地 Magisk / KernelSU / APatch 授权。倾城不会内置提权漏洞。"));
                TextView retry = AppUi.action(a, "哼，重新检测 Root", true);
                retry.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        a.reloadRoot();
                    }
                });
                AppUi.add(listBox, retry, 10);
            }
            return;
        }
        if (loading) {
            listBox.addView(emptyCard("正在扫描模块…", "读取 /data/adb/modules 并解析 module.prop"));
            return;
        }
        if (scanFailed) {
            listBox.addView(emptyCard("模块扫描未完成",
                    "读取 /data/adb/modules 超时或输出不完整；这不代表“没有模块”，请重试。"));
            TextView retry = AppUi.action(a, "重试扫描", true);
            retry.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    loadModules();
                }
            });
            AppUi.add(listBox, retry, 10);
            return;
        }
        if (modules.isEmpty()) {
            listBox.addView(emptyCard("还没有模块", "从本地 ZIP 或云端仓库安装；支持 Magisk / KernelSU / APatch 模块格式。"));
            TextView cloud = AppUi.action(a, "哼，打开云端模块仓库", true);
            cloud.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    a.showCloudRepo();
                }
            });
            AppUi.add(listBox, cloud, 10);
            return;
        }

        String q = query == null ? "" : query.trim().toLowerCase(Locale.US);
        int shown = 0;
        for (final ModuleInfo m : modules) {
            String hay = (m.displayName() + " " + m.id + " " + m.author + " " + m.description).toLowerCase(Locale.US);
            if (!q.isEmpty() && !hay.contains(q)) continue;
            AppUi.add(listBox, moduleCard(m), 8);
            shown++;
        }
        if (shown == 0) listBox.addView(emptyCard("没有匹配的模块", "换个关键词试试。"));
    }

    private View emptyCard(String title, String sub) {
        LinearLayout card = AppUi.card(a);
        card.setGravity(Gravity.CENTER);
        card.setPadding(AppUi.dp(a, 18), AppUi.dp(a, 26),
                AppUi.dp(a, 18), AppUi.dp(a, 26));
        TextView t = AppUi.text(a, title, 14f, AppUi.TEXT, true);
        t.setGravity(Gravity.CENTER);
        card.addView(t);
        TextView s = AppUi.text(a, sub, 11f, AppUi.MUTED, false);
        s.setGravity(Gravity.CENTER);
        card.addView(s, AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 6), 0, 0));
        return card;
    }

    /** Decode a custom module icon downsampled to the view size to avoid OOM on huge images. */
    private static Bitmap decodeIcon(java.io.File f, int targetPx) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getAbsolutePath(), bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
        int sample = 1;
        int max = Math.max(bounds.outWidth, bounds.outHeight);
        while (max / (sample * 2) >= targetPx) sample *= 2;
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sample;
        try {
            return BitmapFactory.decodeFile(f.getAbsolutePath(), opts);
        } catch (OutOfMemoryError e) {
            return null;
        }
    }

    private View moduleCard(final ModuleInfo m) {
        LinearLayout card = AppUi.card(a);
        card.setPadding(AppUi.dp(a, 13), AppUi.dp(a, 13),
                AppUi.dp(a, 13), AppUi.dp(a, 11));

        LinearLayout top = AppUi.row(a);
        ImageView icon = new ImageView(a);
        icon.setScaleType(ImageView.ScaleType.CENTER_CROP);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                AppUi.dp(a, 42), AppUi.dp(a, 42));
        icon.setLayoutParams(ilp);
        java.io.File custom = ModuleManager.iconFile(a, m.id);
        Bitmap bmp = null;
        if (custom.isFile()) bmp = decodeIcon(custom, AppUi.dp(a, 84));
        if (bmp != null) {
            icon.setImageBitmap(bmp);
            icon.setBackground(AppUi.solid(a, AppUi.SURFACE_SOFT, 11, AppUi.LINE));
        } else {
            icon.setBackground(AppUi.solid(a, AppUi.ACCENT_TINT, 11, 0));
            android.graphics.drawable.Drawable d = a.getResources().getDrawable(
                    android.R.drawable.sym_def_app_icon);
            icon.setImageDrawable(d);
            icon.setColorFilter(AppUi.ACCENT);
            icon.setPadding(AppUi.dp(a, 9), AppUi.dp(a, 9),
                    AppUi.dp(a, 9), AppUi.dp(a, 9));
        }
        top.addView(icon);

        LinearLayout titles = AppUi.column(a);
        TextView name = AppUi.text(a, m.displayName(), 13f, AppUi.TEXT, true);
        name.setMaxLines(1);
        name.setEllipsize(TextUtils.TruncateAt.END);
        titles.addView(name);
        TextView meta = AppUi.text(a, (m.version.isEmpty() ? "未知版本" : m.version)
                + (m.author.isEmpty() ? "" : "  ·  " + m.author), 9f, AppUi.FAINT, false);
        meta.setMaxLines(1);
        meta.setEllipsize(TextUtils.TruncateAt.END);
        titles.addView(meta, AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 3), 0, 0));
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        tp.setMargins(AppUi.dp(a, 10), 0, AppUi.dp(a, 8), 0);
        top.addView(titles, tp);

        int color = m.removePending ? AppUi.DANGER : (m.disabled ? AppUi.FAINT : AppUi.OK);
        int bg = m.removePending ? AppUi.DANGER_TINT : (m.disabled ? AppUi.SURFACE_SOFT : AppUi.OK_TINT);
        top.addView(AppUi.pill(a, m.stateText(), color, bg));
        card.addView(top);

        if (!m.description.isEmpty()) {
            TextView desc = AppUi.text(a, m.description, 10f, AppUi.MUTED, false);
            desc.setMaxLines(3);
            desc.setEllipsize(TextUtils.TruncateAt.END);
            card.addView(desc, AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 7), 0, 0));
        }
        String badges = m.badges();
        if (!badges.isEmpty()) {
            card.addView(AppUi.text(a, badges, 9f, AppUi.ACCENT, false),
                    AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 5), 0, 0));
        }

        LinearLayout actions = AppUi.row(a);
        TextView detail = AppUi.smallAction(a, "哼，详情", AppUi.MUTED);
        detail.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showDetails(m);
            }
        });
        actions.addView(detail);
        final boolean targetEnabled = m.disabled;
        TextView toggle = AppUi.smallAction(a, m.disabled ? "哼，启用" : "哼，禁用",
                m.disabled ? AppUi.OK : AppUi.MUTED);
        toggle.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setEnabled(m, targetEnabled);
            }
        });
        actions.addView(toggle, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, AppUi.dp(a, 7), 0, 0, 0));
        if (m.action) {
            TextView run = AppUi.smallAction(a, "Action", AppUi.ACCENT);
            run.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    runAction(m);
                }
            });
            actions.addView(run, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT, AppUi.dp(a, 7), 0, 0, 0));
        }
        card.addView(actions, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 9), 0, 0));

        if (m.disabled) card.setAlpha(0.78f);
        card.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showDetails(m);
            }
        });
        return card;
    }

    private void renderCloudCard() {
        LinearLayout card = AppUi.card(a);
        LinearLayout top = AppUi.row(a);
        top.addView(AppUi.text(a, "哼，云端模块仓库", 14f, AppUi.TEXT, true),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView all = AppUi.ghost(a, "管理 ›");
        all.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                a.showCloudRepo();
            }
        });
        top.addView(all);
        card.addView(top);
        card.addView(AppUi.text(a, "Gitee 直链下载，安装前自动做 ZIP / KMI 检查。",
                10f, AppUi.MUTED, false), AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 4), 0, 0));
        AppUi.add(col, card, 14);
    }

    private void renderSuperuser() {
        RootManager.Info info = a.root();
        LinearLayout card = AppUi.card(a);
        LinearLayout top = AppUi.row(a);
        top.addView(AppUi.text(a, "哼，内核级授权", 15f, AppUi.TEXT, true),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(AppUi.pill(a, info != null && info.granted ? "已连接" : "未授权",
                info != null && info.granted ? AppUi.OK : AppUi.DANGER,
                info != null && info.granted ? AppUi.OK_TINT : AppUi.DANGER_TINT));
        card.addView(top);
        card.addView(AppUi.text(a, info == null ? "读取中…" :
                        "后端：" + info.backend + "\n内核：" + info.kernelDisplay()
                                + "\nSU 路径：" + (info.suPath.isEmpty() ? "—" : info.suPath)
                                + "\nSELinux：" + info.selinux,
                11f, AppUi.MUTED, false), AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 7), 0, 0));

        LinearLayout actions = AppUi.row(a);
        TextView manager = AppUi.smallAction(a, "哼，打开原生管理器", AppUi.ACCENT);
        manager.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                a.openManager();
            }
        });
        actions.addView(manager);
        TextView shell = AppUi.smallAction(a, "Root Shell", AppUi.MUTED);
        shell.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                a.showShellDialog();
            }
        });
        actions.addView(shell, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, AppUi.dp(a, 8), 0, 0, 0));
        card.addView(actions, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 12), 0, 0));
        AppUi.add(col, card, 12);

        renderKsuGrant(info);

        LinearLayout note = AppUi.card(a);
        note.addView(AppUi.text(a, "哼，授权列表与 App Profile", 14f, AppUi.TEXT, true));
        note.addView(AppUi.text(a, "KernelSU / APatch 的二进制 allowlist 存在内核中，倾城绝不手写它；"
                        + "上方的 KSU 授权走本会话 ksud 的 profile JSON 接口，写后回读。\n\n"
                        + "Magisk / APatch 的授权增删仍请使用原生管理器，避免把内核策略写坏。",
                11f, AppUi.MUTED, false), AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 7), 0, 0));
        TextView magisk = AppUi.smallAction(a, "哼，读取 Magisk 授权记录", AppUi.ACCENT);
        magisk.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                readMagiskPolicies();
            }
        });
        note.addView(magisk, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 11), 0, 0));
        AppUi.add(col, note, 12);

        LinearLayout kernel = AppUi.card(a);
        kernel.addView(AppUi.text(a, "哼，内核能力", 14f, AppUi.TEXT, true));
        kernel.addView(AppUi.text(a, "SELinux hide · Kernel umount · SU log · ADB Root · SU compatibility\n"
                        + "这些开关由 KernelSU / APatch 内核执行，倾城只负责统一下发与状态展示。",
                11f, AppUi.MUTED, false), AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 7), 0, 0));
        TextView go = AppUi.smallAction(a, "哼，打开内核控制", AppUi.ACCENT);
        go.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                a.switchTab(3);
            }
        });
        kernel.addView(go, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 11), 0, 0));
        AppUi.add(col, kernel, 12);
    }

    /** KernelSU-style Superuser sheet: read the kernel profile and toggle it through ksud. */
    private void renderKsuGrant(final RootManager.Info info) {
        if (!KsuGrantManager.reachable(info)) return;
        LinearLayout card = AppUi.card(a);
        card.addView(AppUi.text(a, "哼，KSU 超级用户授权", 14f, AppUi.TEXT, true));
        card.addView(AppUi.text(a, "像 KernelSU 的 Superuser 一样列出已安装应用；开关走本会话 ksud 的 "
                + "profile JSON 接口，写后回读，不会手写二进制 allowlist。",
                10f, AppUi.MUTED, false), AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 6), 0, 0));
        TextView open = AppUi.action(a, "哼，打开授权列表", true);
        open.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openKsuGrant(info);
            }
        });
        card.addView(open, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 11), 0, 0));
        if (a.currentMaskMode() == StealthManager.MODE_LKM) {
            TextView harden = AppUi.smallAction(a, "哼，LKM 逐 App 隐藏增强", AppUi.ACCENT_DEEP);
            harden.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    runLkmHarden(info);
                }
            });
            card.addView(harden, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 8), 0, 0));
            card.addView(AppUi.text(a, "把检测 App 的 non_root profile 设为 umount_modules=true，"
                    + "有 Root 授权的应用保持不变；下发后会逐项回读。",
                    10f, AppUi.FAINT, false), AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 6), 0, 0));
        }
        card.addView(AppUi.text(a, "需要 KernelSU-Next 3.4+ / SukiSU 同等 profile JSON 实现；"
                + "不支持时本小姐只提示，不会手写二进制 allowlist。", 10f, AppUi.FAINT, false),
                AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 8), 0, 0));
        AppUi.add(col, card, 12);
    }

    private void runLkmHarden(final RootManager.Info info) {
        final MainActivity.ProgressHandle ph = a.showProgress("哼，LKM 隐藏增强", "正在逐 App 下发并回读 profile…");
        a.runBg(new Runnable() {
            @Override
            public void run() {
                final String summary = KsuGrantManager.hardenDetectors(a, info);
                ph.dismiss();
                a.post(new Runnable() {
                    @Override
                    public void run() {
                        if (!a.alive()) return;
                        LogStore.add(a, "LKM 隐藏增强：" + summary);
                        a.showText("哼，LKM 隐藏增强结果", summary);
                    }
                });
            }
        });
    }

    private void openKsuGrant(final RootManager.Info info) {
        final MainActivity.ProgressHandle ph = a.showProgress("哼，读取授权列表", "正在向 ksud 询问 App Profile…");
        a.runBg(new Runnable() {
            @Override
            public void run() {
                final List<KsuGrantManager.App> apps = KsuGrantManager.list(a, info);
                ph.dismiss();
                a.post(new Runnable() {
                    @Override
                    public void run() {
                        if (a.alive()) showKsuGrantDialog(info, apps);
                    }
                });
            }
        });
    }

    private void showKsuGrantDialog(final RootManager.Info info, final List<KsuGrantManager.App> apps) {
        if (apps.isEmpty()) {
            a.showText("哼，没有可授权的应用",
                    "还没有已安装的第三方应用，或者本次 ksud 会话读不到 profile。先去 KSU 管理器确认后端。");
            return;
        }
        final LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(AppUi.dp(a, 14), AppUi.dp(a, 6), AppUi.dp(a, 14), AppUi.dp(a, 6));
        for (final KsuGrantManager.App app : apps) {
            LinearLayout row = AppUi.row(a);
            LinearLayout meta = AppUi.column(a);
            TextView name = AppUi.text(a, app.label, 12f, AppUi.TEXT, true);
            name.setMaxLines(1);
            name.setEllipsize(TextUtils.TruncateAt.END);
            meta.addView(name);
            String state = !app.readable ? "读取失败" : (app.allowed ? "已授权 Root" : "未授权");
            meta.addView(AppUi.text(a, app.pkg + " · " + state
                    + (app.uid >= 0 ? " · UID " + app.uid : ""), 9f, AppUi.FAINT, false));
            row.addView(meta, new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            TextView toggle = AppUi.smallAction(a, app.allowed ? "撤销" : "授权",
                    app.allowed ? AppUi.DANGER : AppUi.ACCENT);
            toggle.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    toggleGrant(info, app.pkg, !app.allowed);
                }
            });
            row.addView(toggle, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT, AppUi.dp(a, 8), 0, 0, 0));
            box.addView(row, AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 6), 0, 0));
        }
        ScrollView sv = new ScrollView(a);
        sv.addView(box);
        AlertDialog d = new AlertDialog.Builder(a, R.style.QcDialog)
                .setTitle("哼，KSU Superuser")
                .setMessage("只改你点过的那一个 App；授权后需要那个 App 重新启动 su 才会拿到 Root。")
                .setView(sv)
                .setNegativeButton("关闭", null)
                .create();
        a.trackDialog(d);
        d.show();
    }

    private void toggleGrant(final RootManager.Info info, final String pkg, final boolean allow) {
        final MainActivity.ProgressHandle ph = a.showProgress("哼，正在改授权", pkg);
        a.runBg(new Runnable() {
            @Override
            public void run() {
                final KsuGrantManager.Result r = KsuGrantManager.setGrant(a, info, pkg, allow);
                ph.dismiss();
                a.post(new Runnable() {
                    @Override
                    public void run() {
                        if (!a.alive()) return;
                        a.toast(r.ok ? "哼，" + (allow ? "授权" : "撤销") + "成功了。"
                                : "笨蛋，授权没改成：" + r.message);
                        LogStore.add(a, "KSU 授权 " + pkg + " -> " + allow + "：" + r.message);
                        openKsuGrant(info);
                    }
                });
            }
        });
    }

    private void pickZip() {
        a.pickModuleZip(new MainActivity.ZipCallback() {
            @Override
            public void onFile(java.io.File file) {
                a.installModuleFile(file, "本地");
            }
        });
    }

    private void loadModules() {
        if (loading) return;
        RootManager.Info info = a.root();
        if (info == null || !info.granted) {
            // Do NOT latch loaded here: once Root is granted a later refresh must auto-load.
            loadEpoch++;
            loading = false;
            loaded = false;
            loadedGranted = false;
            scanFailed = false;
            modules.clear();
            render();
            return;
        }
        final int epoch = ++loadEpoch;
        loading = true;
        scanFailed = false;
        render();
        a.runBg(new Runnable() {
            @Override
            public void run() {
                final List<ModuleInfo> list = ModuleManager.scan();
                final boolean ok = ModuleManager.lastScanOk();
                a.post(new Runnable() {
                    @Override
                    public void run() {
                        // A callback from a revoked/re-granted Root session must not
                        // latch a stale module list into the new session.
                        if (epoch != loadEpoch) return;
                        loading = false;
                        RootManager.Info cur = a.root();
                        if (cur == null || !cur.granted) {
                            modules.clear();
                            loaded = false;
                            loadedGranted = false;
                            scanFailed = false;
                            render();
                            return;
                        }
                        if (!ok) {
                            // Timeout / partial output is UNVERIFIED, not "no modules".
                            modules.clear();
                            loaded = false;
                            loadedGranted = false;
                            scanFailed = true;
                            render();
                            return;
                        }
                        modules = list;
                        loaded = true;
                        loadedGranted = true;
                        scanFailed = false;
                        render();
                    }
                });
            }
        });
    }

    private void setEnabled(final ModuleInfo m, final boolean enabled) {
        a.runBg(new Runnable() {
            @Override
            public void run() {
                final boolean ok = ModuleManager.setEnabled(m, enabled);
                a.post(new Runnable() {
                    @Override
                    public void run() {
                        a.toast(ok ? (enabled ? "哼，启用了，重启后生效。" : "哼，禁用了，重启后生效。") : "笨蛋，操作失败了。");
                        if (ok) LogStore.add(a, (enabled ? "启用" : "禁用") + "模块 " + m.id + " 成功");
                        else LogStore.add(a, (enabled ? "启用" : "禁用") + "模块 " + m.id + " 失败");
                        loadModules();
                    }
                });
            }
        });
    }

    private void runAction(final ModuleInfo m) {
        final MainActivity.ProgressHandle ph = a.showProgress("运行 Action",
                "执行 " + m.id + " 的 action.sh…");
        a.runBg(new Runnable() {
            @Override
            public void run() {
                final Shell.Result r = ModuleManager.runAction(m);
                ph.dismiss();
                LogStore.add(a, "运行 Action " + m.id + "，退出码 " + r.code);
                a.post(new Runnable() {
                    @Override
                    public void run() {
                        a.showText("Action 输出", (r.out == null ? "" : r.out)
                                + "\n\n[exit " + r.code + "]");
                    }
                });
            }
        });
    }

    private void showDetails(final ModuleInfo m) {
        final AlertDialog[] holder = new AlertDialog[1];
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(AppUi.dp(a, 20), AppUi.dp(a, 8),
                AppUi.dp(a, 20), AppUi.dp(a, 6));

        TextView desc = AppUi.text(a, m.description.isEmpty() ? "哼，这家伙懒得写描述" : m.description,
                12f, AppUi.TEXT, false);
        desc.setTextIsSelectable(true);
        box.addView(desc);

        StringBuilder info = new StringBuilder();
        info.append("\nID：").append(m.id);
        info.append("\n版本：").append(m.version.isEmpty() ? "未知" : m.version);
        info.append("\n作者：").append(m.author.isEmpty() ? "未知" : m.author);
        info.append("\n状态：").append(m.stateText());
        info.append("\n路径：").append(m.dir);
        if (!m.badges().isEmpty()) info.append("\n标记：").append(m.badges());
        TextView meta = AppUi.text(a, info.toString(), 10f, AppUi.MUTED, false);
        meta.setTextIsSelectable(true);
        box.addView(meta);

        LinearLayout one = AppUi.row(a);
        TextView toggle = AppUi.smallAction(a, m.disabled ? "哼，启用" : "哼，禁用", AppUi.ACCENT);
        toggle.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setEnabled(m, m.disabled);
                if (holder[0] != null) holder[0].dismiss();
            }
        });
        one.addView(toggle);
        if (m.action) {
            TextView action = AppUi.smallAction(a, "哼，运行 Action", AppUi.ACCENT);
            action.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    runAction(m);
                }
            });
            one.addView(action, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT, AppUi.dp(a, 8), 0, 0, 0));
        }
        box.addView(one, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 12), 0, 0));

        LinearLayout two = AppUi.row(a);
        TextView icon = AppUi.smallAction(a, "哼，更换图标", AppUi.MUTED);
        icon.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                a.pickModuleIcon(new MainActivity.ImageCallback() {
                    @Override
                    public void onImage(InputStream in) {
                        final boolean ok = ModuleManager.saveIcon(a, m.id, in);
                        a.post(new Runnable() {
                            @Override public void run() {
                                if (!a.alive()) return;
                                a.toast(ok ? "哼，模块图标换好了。" : "笨蛋，图标没保存成功。");
                                refresh();
                            }
                        });
                    }
                });
            }
        });
        two.addView(icon);
        TextView remove = AppUi.smallAction(a, "哼，标记卸载", AppUi.DANGER);
        remove.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                a.confirm("卸载模块", "模块 " + m.displayName()
                        + " 将被标记为 remove，重启后由内核卸载。", new Runnable() {
                    @Override
                    public void run() {
                        a.runBg(new Runnable() {
                            @Override
                            public void run() {
                                final boolean ok = ModuleManager.markRemove(m);
                                a.post(new Runnable() {
                                    @Override
                                    public void run() {
                                        a.toast(ok ? "哼，标记好了，重启后删掉。" : "笨蛋，标记失败。");
                                        LogStore.add(a, "标记卸载模块 " + m.id + (ok ? " 成功" : " 失败"));
                                        loadModules();
                                    }
                                });
                            }
                        });
                    }
                });
            }
        });
        two.addView(remove, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, AppUi.dp(a, 8), 0, 0, 0));
        box.addView(two, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 8), 0, 0));

        if (m.webroot) {
            TextView web = AppUi.smallAction(a, "哼，WebUI 说明", AppUi.ACCENT);
            web.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    a.showText("WebUI 模块", "该模块包含 webroot/。\n\n"
                            + "KernelSU / APatch 需使用 WebUI X 或管理器内置 WebUI 打开；"
                            + "Magisk 本身不提供 WebUI 容器。\n\n路径：" + m.dir + "/webroot");
                }
            });
            box.addView(web, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 8), 0, 0));
        }

        TextView path = AppUi.hint(a, "哼，长按路径可复制；安装 / 启停后通常要重启内核挂载，笨蛋。");
        path.setPadding(0, AppUi.dp(a, 10), 0, 0);
        box.addView(path);

        holder[0] = new AlertDialog.Builder(a, R.style.QcDialog)
                .setTitle(m.displayName())
                .setView(new ScrollView(a) {{
                    addView(box);
                }})
                .setNegativeButton("关闭", null)
                .create();
        a.trackDialog(holder[0]);
        holder[0].show();
    }

    private void readMagiskPolicies() {
        final MainActivity.ProgressHandle ph = a.showProgress("Magisk 授权", "读取 magisk.db…");
        a.runBg(new Runnable() {
            @Override
            public void run() {
                String cmd = "MG=$(command -v magisk 2>/dev/null); "
                        + "[ -z \"$MG\" ] && [ -x /data/adb/magisk/magisk ] && MG=/data/adb/magisk/magisk; "
                        + "if [ -z \"$MG\" ]; then echo '未检测到 Magisk'; exit 1; fi; "
                        + "\"$MG\" --sqlite \"SELECT uid,policy,until FROM policies\" 2>&1";
                final Shell.Result r = Shell.run(cmd, 20000L);
                ph.dismiss();
                a.post(new Runnable() {
                    @Override
                    public void run() {
                        a.showText("Magisk 授权记录",
                                (r.out == null || r.out.trim().isEmpty() ? "没有记录或当前不是 Magisk。" : r.out)
                                        + "\n\n[exit " + r.code + "]");
                    }
                });
            }
        });
    }
}

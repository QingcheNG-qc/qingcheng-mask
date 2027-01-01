package com.qingcheng.mask;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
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
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Module manager. Superuser grants, exclusions and LKM loading live in {@link SuperUserPage}. */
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
    private String query = "";

    private final Map<String, ModuleUpdateManager.Update> updates =
            new HashMap<String, ModuleUpdateManager.Update>();
    private final List<String> updateErrors = new ArrayList<String>();
    private boolean checkingUpdates;
    private boolean updateCheckScheduled;
    private long lastUpdateCheckAt;
    private int updateEpoch;
    private static final long AUTO_UPDATE_INTERVAL = 6L * 60L * 60L * 1000L;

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
            // A stale update card is just as misleading as a stale module list: drop both and
            // invalidate any in-flight update check when Root goes away.
            updateEpoch++;
            checkingUpdates = false;
            updateCheckScheduled = false;
            updates.clear();
            updateErrors.clear();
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
            updateEpoch++;
            checkingUpdates = false;
            updateCheckScheduled = false;
            updates.clear();
            updateErrors.clear();
        }
        if (!loading && !loaded) loadModules();
    }

    private void render() {
        if (col == null) return;
        col.removeAllViews(); // render() is also called directly after async loads; always redraw from scratch
        renderHeader();
        renderModules();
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
        install.setSingleLine(true);
        top.addView(install, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, AppUi.dp(a, 8), 0, 0, 0));
        AppUi.add(col, top, 4);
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

        renderUpdateCard();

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

    /** KSU-style module updates driven by module.prop updateJson; auto-check is a setting. */
    private void renderUpdateCard() {
        LinearLayout card = AppUi.card(a);
        LinearLayout top = AppUi.row(a);
        top.addView(AppUi.text(a, "哼，模块更新", 14f, AppUi.TEXT, true),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView updPill = AppUi.pill(a, updates.isEmpty() ? "暂无更新"
                : "发现 " + updates.size() + " 个", AppUi.ACCENT_DEEP, AppUi.ACCENT_TINT);
        updPill.setMaxWidth(AppUi.dp(a, 112));
        top.addView(updPill);
        card.addView(top);
        card.addView(AppUi.text(a, "读取 module.prop 的 updateJson（KSU 同款字段）；"
                        + "只访问 Gitee / GitHub 的 HTTPS 地址，下载前会显示确切 URL，"
                        + "有 sha256 时强制校验。自动检查可在设置页关闭。",
                10f, AppUi.MUTED, false), AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 6), 0, 0));

        LinearLayout row = AppUi.row(a);
        TextView check = AppUi.smallAction(a, checkingUpdates ? "哼，检查中…" : "检查模块更新", AppUi.ACCENT);
        check.setEnabled(!checkingUpdates);
        check.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { checkUpdates(true); }
        });
        row.addView(check, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView auto = AppUi.smallAction(a, ModuleUpdateManager.autoCheck(a)
                ? "自动检查：开" : "自动检查：关", AppUi.MUTED);
        auto.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                a.switchTab(MainActivity.TAB_SETTINGS);
                a.toast("去设置页的「版本更新」里改自动检查开关。");
            }
        });
        row.addView(auto, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, AppUi.dp(a, 8), 0, 0, 0));
        card.addView(row, AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 10), 0, 0));

        for (final ModuleUpdateManager.Update u : updates.values()) {
            LinearLayout item = AppUi.row(a);
            LinearLayout meta = AppUi.column(a);
            meta.addView(AppUi.text(a, u.title() + " · v" + u.version, 11.5f, AppUi.TEXT, true));
            meta.addView(AppUi.text(a, u.zipUrl, 9f, AppUi.FAINT, false));
            item.addView(meta, new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            TextView get = AppUi.smallAction(a, "更新", AppUi.ACCENT);
            get.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { installUpdate(u); }
            });
            item.addView(get, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT, AppUi.dp(a, 8), 0, 0, 0));
            card.addView(item, AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 8), 0, 0));
        }
        if (!updateErrors.isEmpty()) {
            StringBuilder sb = new StringBuilder();
            for (String e : updateErrors) sb.append("· ").append(e).append('\n');
            card.addView(AppUi.text(a, "检查失败：" + sb.toString().trim(),
                    9.5f, AppUi.WARN, false), AppUi.margins(LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 0, AppUi.dp(a, 8), 0, 0));
        }
        AppUi.add(col, card, 12);
    }

    private void maybeAutoCheckUpdates() {
        if (!ModuleUpdateManager.autoCheck(a) || checkingUpdates || updateCheckScheduled) return;
        long last = Math.max(lastUpdateCheckAt, ModuleUpdateManager.lastCheck(a));
        if (last > 0 && System.currentTimeMillis() - last < AUTO_UPDATE_INTERVAL) return;
        checkUpdates(false);
    }

    private void checkUpdates(final boolean manual) {
        if (checkingUpdates || updateCheckScheduled) {
            if (manual) a.toast("哼，上一次检查还没结束，别催我。");
            return;
        }
        final RootManager.Info info = a.root();
        if (info == null || !info.granted) {
            updateCheckScheduled = false;
            return;
        }
        if (modules.isEmpty()) {
            updateCheckScheduled = false;
            if (manual) a.toast("还没有模块列表，先扫描一次。");
            return;
        }
        checkingUpdates = true;
        // Set only after every guard has passed; an early return must never strand the latch.
        updateCheckScheduled = true;
        final int epoch = ++updateEpoch;
        final List<ModuleInfo> snapshot = new ArrayList<ModuleInfo>(modules);
        render();
        a.runBg(new Runnable() {
            @Override public void run() {
                final List<ModuleUpdateManager.Update> found =
                        new ArrayList<ModuleUpdateManager.Update>();
                final List<String> errors = new ArrayList<String>();
                int checked = 0;
                for (ModuleInfo m : snapshot) {
                    if (m == null || m.disabled || m.removePending || m.updatePending
                            || m.updateJson == null || m.updateJson.trim().isEmpty()
                            || ModuleUpdateManager.validateUrl(m.updateJson.trim()) != null) continue;
                    checked++;
                    try {
                        ModuleUpdateManager.Update u = ModuleUpdateManager.check(m);
                        if (u != null) found.add(u);
                    } catch (Exception e) {
                        String msg = e.getMessage() == null ? "未知错误" : e.getMessage();
                        errors.add(m.displayName() + "：" + msg);
                    }
                }
                final int checkedCount = checked;
                ModuleUpdateManager.markChecked(a);
                a.post(new Runnable() {
                    @Override public void run() {
                        if (epoch != updateEpoch || !a.alive()) return;
                        checkingUpdates = false;
                        updateCheckScheduled = false;
                        updates.clear();
                        for (ModuleUpdateManager.Update u : found) {
                            if (u.module != null && u.module.id != null) updates.put(u.module.id, u);
                        }
                        updateErrors.clear();
                        updateErrors.addAll(errors);
                        render();
                        if (!a.alive() || StealthManager.isStealth(a)) return;
                        if (manual) {
                            StringBuilder sb = new StringBuilder("检查了 ")
                                    .append(checkedCount).append(" 个带 updateJson 的模块，发现 ")
                                    .append(found.size()).append(" 个更新。");
                            for (ModuleUpdateManager.Update u : found) {
                                sb.append("\n· ").append(u.title()).append(" v").append(u.version);
                            }
                            for (String e : errors) sb.append("\n· 失败 ").append(e);
                            a.showText("哼，模块更新检查结果", sb.toString());
                        } else if (!found.isEmpty()) {
                            a.toast("哼，发现 " + found.size() + " 个模块更新，去模块页看一眼。");
                        }
                    }
                });
            }
        });
    }

    private void installUpdate(final ModuleUpdateManager.Update u) {
        final RootManager.Info info = a.root();
        if (info == null || !info.granted) {
            a.toast("请先授予 Root 权限，笨蛋。");
            return;
        }
        final MainActivity.ProgressHandle ph = a.showProgress("哼，下载模块更新",
                "正在连接更新地址…");
        a.runBg(new Runnable() {
            @Override public void run() {
                java.io.File zip = null;
                try {
                    zip = ModuleUpdateManager.download(a, u, new ModuleUpdateManager.Progress() {
                        @Override public void onProgress(String message) { ph.setMessage(message); }
                    });
                    // Updates must pass the same offline KMI/.ko/WebUI inspection as local ZIPs.
                    final ModuleManager.ZipInfo zi = ModuleManager.inspect(zip, info);
                    final java.io.File downloaded = zip;
                    ph.dismiss();
                    a.post(new Runnable() {
                        @Override public void run() {
                            if (!a.alive() || StealthManager.isStealth(a)) {
                                downloaded.delete();
                                return;
                            }
                            if (!zi.valid) {
                                a.showText("哼，这不是有效模块", zi.warning);
                                downloaded.delete();
                                return;
                            }
                            String changelog = u.changelog == null ? "" : u.changelog.trim();
                            if (changelog.length() > 400) changelog = changelog.substring(0, 400) + "…";
                            StringBuilder msg = new StringBuilder()
                                    .append("模块：").append(u.title())
                                    .append("\n版本：v").append(u.version)
                                    .append("\n下载地址：").append(u.zipUrl)
                                    .append("\nSHA-256：")
                                    .append(u.sha256 == null ? "更新说明未提供" : u.sha256)
                                    .append("\n兼容性：")
                                    .append(zi.warning.isEmpty() ? "未发现明显冲突" : "⚠ " + zi.warning);
                            if (!changelog.isEmpty()) msg.append("\n更新说明：").append(changelog);
                            msg.append("\n\n模块脚本会以 Root 执行，确认来源后再继续。");
                            AlertDialog d = new AlertDialog.Builder(a, R.style.QcDialog)
                                    .setTitle("安装模块更新")
                                    .setMessage(msg.toString())
                                    .setNegativeButton("哼，算了", new DialogInterface.OnClickListener() {
                                        @Override public void onClick(DialogInterface dialog, int which) {
                                            downloaded.delete();
                                        }
                                    })
                                    .setPositiveButton("哼，继续安装", new DialogInterface.OnClickListener() {
                                        @Override public void onClick(DialogInterface dialog, int which) {
                                            installDownloadedUpdate(downloaded, info, u, zi);
                                        }
                                    })
                                    .setOnCancelListener(new DialogInterface.OnCancelListener() {
                                        @Override public void onCancel(DialogInterface dialog) {
                                            downloaded.delete();
                                        }
                                    }).create();
                            a.trackAndShow(d);
                        }
                    });
                } catch (final Exception e) {
                    if (zip != null) zip.delete();
                    ph.dismiss();
                    a.post(new Runnable() {
                        @Override public void run() {
                            if (!a.alive()) return;
                            String msg = e.getMessage() == null ? "下载失败" : e.getMessage();
                            LogStore.add(a, "下载模块更新失败：" + msg);
                            a.showText("哼，更新中止了", msg);
                        }
                    });
                }
            }
        });
    }

    private void installDownloadedUpdate(final java.io.File zip, final RootManager.Info info,
                                         final ModuleUpdateManager.Update u,
                                         final ModuleManager.ZipInfo zi) {
        final MainActivity.ProgressHandle ph = a.showProgress("哼，正在安装模块更新",
                "交给 " + info.backend + " 后端处理…");
        a.runBg(new Runnable() {
            @Override public void run() {
                try {
                    final ModuleManager.InstallResult r = ModuleUpdateManager.install(a, info, zip);
                    ph.dismiss();
                    LogStore.add(a, "安装模块更新 " + u.title() + "："
                            + (r.ok ? "成功" : "失败") + "\n" + r.log);
                    a.post(new Runnable() {
                        @Override public void run() {
                            if (!a.alive()) return;
                            a.showText(r.ok ? "哼，更新装好了" : "哼，更新没装上", r.log);
                            if (u.module != null && u.module.id != null) updates.remove(u.module.id);
                            loadModules();
                        }
                    });
                } catch (final Exception e) {
                    ph.dismiss();
                    a.post(new Runnable() {
                        @Override public void run() {
                            if (!a.alive()) return;
                            String msg = e.getMessage() == null ? "安装失败" : e.getMessage();
                            LogStore.add(a, "安装模块更新失败：" + msg);
                            a.showText("哼，更新没装上", msg);
                        }
                    });
                } finally {
                    zip.delete();
                }
            }
        });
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
        TextView statePill = AppUi.pill(a, m.stateText(), color, bg);
        statePill.setMaxWidth(AppUi.dp(a, 96));
        top.addView(statePill);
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
        final ModuleUpdateManager.Update update = updates.get(m.id);
        if (update != null) {
            TextView upgrade = AppUi.smallAction(a, "更新 v" + update.version, AppUi.ACCENT_DEEP);
            upgrade.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { installUpdate(update); }
            });
            actions.addView(upgrade, AppUi.margins(LinearLayout.LayoutParams.WRAP_CONTENT,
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
                        maybeAutoCheckUpdates();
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
        if (!m.updateJson.isEmpty()) info.append("\nupdateJson：已配置（自动检查可在设置页关闭）");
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

package com.qingcheng.mask;

import android.content.Context;
import android.os.Build;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Two user-selectable hide presets built from the original Qingcheng one-tap-hide modules.
 *
 * Both routes download five pinned Gitee assets and install them in order. Removing those five
 * modules in the native Root manager restores the original state. This class never creates Root:
 * it requires an already authorized Magisk / KernelSU / APatch backend (including LKM hand-off).
 */
final class HidePresetManager {

    interface Progress {
        void step(String line);
    }

    static final class Result {
        final boolean ok;
        final String log;

        Result(boolean ok, String log) {
            this.ok = ok;
            this.log = log == null ? "" : log;
        }
    }

    static final int PRESET_TEMP = 0;
    static final int PRESET_PERM = 1;

    private static final String[][] FILES = new String[][]{
            {"temp_1_zygisk.zip", "temp_2_hma.zip", "temp_3_fusehide.zip",
                    "temp_4_uidfake.zip", "temp_5_assistant.zip"},
            {"perm_1_zygisk.zip", "perm_2_hma.zip", "perm_3_ts.zip",
                    "perm_4_keymint.zip", "perm_5_assistant.zip"}
    };
    private static final String[][] NAMES = new String[][]{
            {"Zygisk Next", "HMA-OSS", "Zygisk - FuseHide", "HMA UID Fake", "Zygisk Assistant"},
            {"Zygisk Next", "HMA-OSS", "TrickyStore++", "隐藏 BL / KeyMint", "Zygisk Assistant"}
    };

    private HidePresetManager() {
    }

    static boolean supported() {
        // HMA-OSS Zygisk requires Android 10+; both presets include it.
        return Build.VERSION.SDK_INT >= 29;
    }

    static String label(int preset) {
        return preset == PRESET_PERM ? "永久 root 隐藏" : "临时 root 隐藏";
    }

    static String[] names(int preset) {
        return NAMES[preset == PRESET_PERM ? 1 : 0];
    }

    static Result apply(Context c, RootManager.Info info, int preset, Progress progress) {
        int which = preset == PRESET_PERM ? 1 : 0;
        if (!supported()) {
            return new Result(false, "笨蛋，" + label(which) + "需要 Android 10 及以上（HMA-OSS 限制）。");
        }
        if (info == null || !info.granted) {
            return new Result(false, "笨蛋，还没拿到 Root 授权，先让提权工具或本地管理器授权。");
        }
        String[] files = FILES[which];
        String[] names = NAMES[which];
        StringBuilder log = new StringBuilder();
        log.append("[路线] ").append(label(which)).append(" · ");
        for (int i = 0; i < names.length; i++) {
            if (i > 0) log.append(" → ");
            log.append(names[i]);
        }
        log.append('\n');
        log.append("[后端] 自动识别 Magisk / KernelSU / APatch；不改动 boot 分区。\n");
        log.append("[恢复] 在原生 Root 管理器删除这五个模块即可恢复。\n\n");

        File[] staged = new File[files.length];
        List<String> installed = new ArrayList<>();
        try {
            for (int i = 0; i < files.length; i++) {
                final String name = names[i];
                final int index = i;
                CloudManager.FileDef def = find(files[i]);
                if (def == null) {
                    throw new IllegalStateException("云端模块清单缺少 " + files[i]);
                }
                step(progress, "哼，正在下载 " + name + "… (" + (i + 1) + "/" + files.length + ")");
                staged[index] = CloudManager.download(c, def, new CloudManager.Progress() {
                    @Override
                    public void progress(String message) {
                        step(progress, "下载 " + name + "：" + message);
                    }
                });
                step(progress, "哼，正在校验 " + name + "…");
                ModuleManager.ZipInfo zip = ModuleManager.inspect(staged[index], info);
                if (!zip.valid) throw new IllegalStateException(name + " 不是有效模块：" + zip.warning);
                log.append("[").append(name).append("] ")
                        .append(zip.name.isEmpty() ? name : zip.name)
                        .append(" · ").append(zip.version.isEmpty() ? "未知版本" : zip.version)
                        .append('\n');
                if (!zip.warning.isEmpty()) log.append("  提示：").append(zip.warning).append('\n');
                if (zip.blocking) {
                    throw new IllegalStateException(name + " 与当前内核不兼容，已阻断：" + zip.warning);
                }
                step(progress, "哼，正在刷入 " + name + "…");
                ModuleManager.InstallResult r = ModuleManager.install(c, info, staged[index]);
                log.append(r.log);
                if (!log.toString().endsWith("\n")) log.append('\n');
                if (!r.ok) {
                    log.append("\n隐藏在 ").append(name).append(" 失败，后续模块未刷入。\n");
                    rollback(installed, log);
                    return new Result(false, log.toString());
                }
                if (zip.id != null && !zip.id.isEmpty()) installed.add(zip.id);
                log.append("[完成] ").append(name).append(" 已交给 ").append(r.backend).append("。\n\n");
            }
            log.append("五个模块均已提交，重启后生效。可在 Root 管理器删除它们恢复。\n");
            return new Result(true, log.toString());
        } catch (Exception e) {
            log.append("\n错误：").append(e.getMessage() == null ? e.toString() : e.getMessage()).append('\n');
            rollback(installed, log);
            return new Result(false, log.toString());
        } finally {
            for (File f : staged) {
                if (f != null && f.exists() && !f.delete()) f.deleteOnExit();
            }
        }
    }

    private static void rollback(List<String> installed, StringBuilder log) {
        for (String id : installed) {
            boolean ok = ModuleManager.markRemoveById(id);
            log.append("[回滚] ").append(id)
                    .append(ok ? " 已标记 remove，重启后卸载" : " 标记失败，请在 Root 管理器手动删除")
                    .append('\n');
        }
    }

    private static void step(Progress progress, String line) {
        if (progress != null) progress.step(line);
    }

    private static CloudManager.FileDef find(String file) {
        for (CloudManager.FileDef def : CloudManager.FILES) {
            if (file.equals(def.file)) return def;
        }
        return null;
    }
}

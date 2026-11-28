package com.qingcheng.mask;

import android.content.Context;
import android.os.Build;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Port of the "temporary root hide" route from the original Qingcheng one-tap-hide app.
 *
 * It downloads and installs three Zygisk modules in order:
 * Zygisk Next -> HMA-OSS -> FuseHide. Removing those three modules in the native root manager
 * restores the original state. This does not create Root by itself: it requires an already
 * authorized Magisk / KernelSU / APatch backend (including temporary Root from a jailbreak tool).
 */
final class TempRootManager {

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

    private static final String[] FILES = new String[]{
            "temp_1_zygisk.zip", "temp_2_hma.zip", "temp_3_fusehide.zip"
    };
    private static final String[] NAMES = new String[]{
            "Zygisk Next", "HMA-OSS", "Zygisk - FuseHide"
    };

    private TempRootManager() {
    }

    /** HMA-OSS Zygisk requires Android 10+. */
    static boolean supported() {
        return Build.VERSION.SDK_INT >= 29;
    }

    static Result apply(Context c, RootManager.Info info, Progress progress) {
        if (!supported()) {
            return new Result(false, "笨蛋，临时 root 隐藏需要 Android 10 及以上（HMA-OSS 限制）。");
        }
        if (info == null || !info.granted) {
            return new Result(false, "笨蛋，还没拿到 Root 授权，先让外部工具授权，或改用修补镜像。");
        }

        StringBuilder log = new StringBuilder();
        log.append("[路线] 临时 root 隐藏 · Zygisk Next → HMA-OSS → FuseHide\n");
        log.append("[后端] 自动识别 Magisk / KernelSU / APatch；不改动 boot 分区。\n");
        log.append("[恢复] 在原生 Root 管理器删除这三个模块即可恢复。\n\n");

        File[] files = new File[FILES.length];
        List<String> installed = new ArrayList<>();
        try {
            for (int i = 0; i < FILES.length; i++) {
                final String name = NAMES[i];
                final int index = i;
                CloudManager.FileDef def = find(FILES[i]);
                if (def == null) {
                    throw new IllegalStateException("云端模块清单缺少 " + FILES[i]);
                }

                step(progress, "哼，正在下载 " + name + "… (" + (index + 1) + "/" + FILES.length + ")");
                files[index] = CloudManager.download(c, def, new CloudManager.Progress() {
                    @Override
                    public void progress(String message) {
                        step(progress, "下载 " + name + "：" + message);
                    }
                });

                step(progress, "哼，正在校验 " + name + "…");
                ModuleManager.ZipInfo zip = ModuleManager.inspect(files[index], info);
                if (!zip.valid) {
                    throw new IllegalStateException(name + " 不是有效模块：" + zip.warning);
                }
                log.append("[").append(name).append("] ")
                        .append(zip.name.isEmpty() ? name : zip.name)
                        .append(" · ").append(zip.version.isEmpty() ? "未知版本" : zip.version)
                        .append('\n');
                if (!zip.warning.isEmpty()) {
                    log.append("  提示：").append(zip.warning).append('\n');
                }
                if (zip.blocking) {
                    throw new IllegalStateException(name + " 与当前内核不兼容，已阻断：" + zip.warning);
                }

                step(progress, "哼，正在刷入 " + name + "…");
                ModuleManager.InstallResult r = ModuleManager.install(c, info, files[index]);
                log.append(r.log);
                if (!log.toString().endsWith("\n")) log.append('\n');
                if (!r.ok) {
                    log.append("\n临时隐藏在 ").append(name).append(" 失败，后续模块未刷入。\n");
                    rollback(installed, log);
                    return new Result(false, log.toString());
                }
                if (zip.id != null && !zip.id.isEmpty()) installed.add(zip.id);
                log.append("[完成] ").append(name).append(" 已交给 ").append(r.backend).append("。\n\n");
            }
            log.append("三个模块均已提交，重启后生效。可在 Root 管理器删除它们恢复。\n");
            return new Result(true, log.toString());
        } catch (Exception e) {
            log.append("\n错误：").append(e.getMessage() == null ? e.toString() : e.getMessage()).append('\n');
            rollback(installed, log);
            return new Result(false, log.toString());
        } finally {
            for (File f : files) {
                if (f != null && f.exists() && !f.delete()) {
                    // Best-effort cleanup only; cache files are overwritten on the next run.
                    f.deleteOnExit();
                }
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

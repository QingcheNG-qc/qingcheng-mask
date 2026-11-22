package com.qingcheng.mask;

import android.content.Context;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Kernel-level LKM patch engine extracted from the supplied 7KSU / 7kimisu APK.
 *
 * The bundled libksud.so is the real ARM64 ksud CLI (KernelSU user-space, Rust boot-patch code).
 * Its offline command can inject either its embedded sevenk.ko or a caller-supplied .ko into
 * boot / init_boot / vendor_boot ramdisks:
 *
 *   ksud kernel boot-patch -b <image> -o <dir> --partition <part> [--kmi <kmi>] [--lkm <ko>]
 *
 * Two modes are exposed:
 *   1) 7KSU embedded mode: compatible with boot / init_boot / vendor_boot, but root is granted by
 *      the 7KSU manager package.
 *   2) Qingcheng hybrid mode: pass our own KMI-matched kernelpatch.ko via --lkm, so root is
 *      unlocked by our own SuperKey. Experimental: whether the 7KSU ksuinit bootstrap will load a
 *      non-KernelSU module depends on the device/kernel; the log reports the exact result.
 */
final class LkmPatchEngine {

    static final String[] KMIS = new String[]{
            "android12-5.10", "android13-5.10", "android13-5.15", "android14-5.15",
            "android14-6.1", "android15-6.6", "android16-6.12", "android17-6.18"
    };

    private LkmPatchEngine() {
    }

    static File ksud(Context c) {
        try {
            File f = new File(c.getApplicationInfo().nativeLibraryDir, "libksud.so");
            return f.exists() ? f : null;
        } catch (Exception e) {
            return null;
        }
    }

    static boolean available(Context c) {
        File f = ksud(c);
        return f != null && f.length() > 0;
    }

    static File workDir(Context c) {
        File d = new File(c.getFilesDir(), "lkm_patch");
        if (!d.isDirectory()) d.mkdirs();
        return d;
    }

    /**
     * Guess partition from a *trustworthy* filename. Returns null when the name is opaque so the
     * caller MUST ask the user instead of silently defaulting to "boot" (flashing the wrong
     * partition can hard-brick the device).
     */
    static String guessPartition(String sourceName) {
        String n = sourceName == null ? "" : sourceName.toLowerCase(Locale.ROOT);
        if (n.contains("init_boot") || n.contains("init-boot")) return "init_boot";
        if (n.contains("vendor_boot") || n.contains("vendor-boot")) return "vendor_boot";
        // Only an unambiguous exact name is trusted; "something.img" or any name that
        // merely contains "boot" must go through the partition picker (hard-brick risk).
        if (n.equals("boot.img") || n.equals("boot")) return "boot";
        return null;
    }

    /** 7KSU embedded LKM (sevenk.ko) mode. */
    static PatchEngine.Result patch(Context c, File image, String partition, String kmi) {
        return patchInternal(c, image, partition, kmi, null, "qingcheng_7ksu");
    }

    /** Qingcheng hybrid: inject our own kernelpatch.ko with the 7KSU bootstrap. */
    static PatchEngine.Result patchWithOwnKo(Context c, File image, String partition,
                                             String kernelRelease) {
        String ko = PatchEngine.matchKo(kernelRelease);
        if (ko == null) {
            return new PatchEngine.Result(false,
                    "未找到与当前内核 " + (kernelRelease == null ? "未知" : kernelRelease)
                            + " 匹配的 kernelpatch.ko。LKM 路线需要 KMI 对应的模块，请改用 Boot 修补。", null);
        }
        File koFile = new File(workDir(c), ko);
        StringBuilder log = new StringBuilder();
        try {
            copyAsset(c, "patch/kernelpatch/" + ko, koFile);
            log.append("[准备] 使用倾城自带的 ").append(ko).append('\n');
        } catch (IOException e) {
            return new PatchEngine.Result(false, "无法解压 " + ko + "：" + e.getMessage(), null);
        }
        // Let ksud auto-detect the KMI from the boot image; its accepted format differs between
        // builds and a wrong --kmi value would abort patching. The .ko is already KMI-matched here.
        return patchInternal(c, image, partition, null, koFile, "qingcheng_kernelpatch");
    }

    private static PatchEngine.Result patchInternal(Context c, File image, String partition,
                                                    String kmi, File ownKo, String prefix) {
        File exe = ksud(c);
        if (exe == null) return new PatchEngine.Result(false, "缺少 7KSU LKM 引擎（需要 arm64 设备）", null);
        if (image == null || !image.exists()) return new PatchEngine.Result(false, "镜像不存在", null);
        if (partition == null || partition.trim().isEmpty())
            return new PatchEngine.Result(false, "未确认目标分区，禁止修补（请显式选择 boot / init_boot / vendor_boot）", null);

        File w = workDir(c);
        File out = new File(w, "out");
        StringBuilder log = new StringBuilder();
        try {
            if (looksPatched(image))
                return new PatchEngine.Result(false,
                        "该镜像已被 Root 方案修补（检测到 sevenk.ko / kernelsu.ko / init.real / kernelpatch 标记），"
                                + "拒绝叠加以免无法开机。请改用对应机型的 stock 镜像。", null);

            String part = partition.trim();
            File src = new File(w, "source.img");
            copy(image, src);

            // Try the nested "kernel" subcommand first, then the flat form used by older docs.
            boolean[][] nested = new boolean[][]{{true}, {false}};
            for (boolean[] withKernel : nested) {
                deleteDir(out);
                if (!out.isDirectory() && !out.mkdirs())
                    return new PatchEngine.Result(false, "无法创建输出目录", null);
                List<String> argv = new ArrayList<String>();
                argv.add(exe.getAbsolutePath());
                if (withKernel[0]) argv.add("kernel");
                argv.add("boot-patch");
                argv.add("-b");
                argv.add(src.getAbsolutePath());
                argv.add("-o");
                argv.add(out.getAbsolutePath());
                argv.add("--partition");
                argv.add(part);
                if (kmi != null && !kmi.trim().isEmpty()) {
                    argv.add("--kmi");
                    argv.add(kmi.trim());
                }
                if (ownKo != null) {
                    argv.add("--lkm");
                    argv.add(ownKo.getAbsolutePath());
                }
                String[] cmd = argv.toArray(new String[argv.size()]);

                log.append("\n$ ").append(exe.getName());
                for (int i = 1; i < cmd.length; i++) {
                    String v = cmd[i];
                    log.append(' ').append(v.contains(" ") || v.contains("/") ? "'" + v + "'" : v);
                }
                log.append('\n');
                Shell.Result r = Shell.execAt(cmd, w, 300000L);
                log.append("[exit=").append(r.code).append("]\n").append(r.out).append('\n');
                // Never accept an output from a failed command: ksud may leave a log or a partial file.
                if (!r.ok()) continue;

                File patched = findOutput(out, src);
                if (patched == null) continue;

                File dir = c.getExternalFilesDir(null);
                if (dir == null) dir = c.getFilesDir();
                File finalOut = new File(dir, prefix + "_" + part + ".img");
                copy(patched, finalOut);
                log.append("\n[完成] 镜像：").append(finalOut.getAbsolutePath()).append('\n');
                log.append("目标分区：").append(part).append("（必须刷回同一分区）\n");
                if (ownKo == null) {
                    log.append("该镜像注入 7KSU sevenk.ko，Root 授权由 7KSU 管理器控制。\n");
                } else {
                    log.append("该镜像注入 ").append(ownKo.getName())
                            .append("，Root 授权由倾城 SuperKey 控制。\n");
                }
                return new PatchEngine.Result(true, log.toString(), finalOut);
            }
            return fail(log, "修补失败：ksud 未成功执行或输出目录未生成有效镜像。请查看上方日志确认分区/KMI 参数。");
        } catch (Exception e) {
            return fail(log, "异常：" + e.getMessage());
        }
    }

    /**
     * Cheap ASCII marker scan to refuse stacking on an already-patched image.
     * Returns false ONLY when the whole image was read successfully and no marker was found.
     * An IO error is propagated so the caller refuses to continue (fail-closed).
     */
    private static boolean looksPatched(File image) throws IOException {
        String[] marks = new String[]{"sevenk.ko", "kernelsu.ko", "init.real", "kernelpatch"};
        InputStream is = new FileInputStream(image);
        try {
            byte[] buf = new byte[65536];
            StringBuilder sb = new StringBuilder();
            int n;
            while ((n = is.read(buf)) > 0) {
                for (int i = 0; i < n; i++) {
                    byte b = buf[i];
                    sb.append(b >= 32 && b < 127 ? (char) b : ' ');
                }
                for (String mark : marks) if (sb.indexOf(mark) >= 0) return true;
                if (sb.length() > (1 << 20)) sb.delete(0, sb.length() - (1 << 20));
            }
            return false;
        } finally {
            is.close();
        }
    }

    /** Only accept a real Android boot-family image with a valid magic, newest first. */
    private static File findOutput(File dir, File src) {
        File[] files = dir.listFiles();
        if (files == null) return null;
        File best = null;
        for (File f : files) {
            if (!f.isFile() || f.getName().equals(src.getName())) continue;
            if (!f.getName().toLowerCase(Locale.ROOT).endsWith(".img")) continue;
            if (!isBootImage(f)) continue;
            if (best == null || f.lastModified() > best.lastModified()) best = f;
        }
        return best;
    }

    private static boolean isBootImage(File f) {
        InputStream is = null;
        try {
            is = new FileInputStream(f);
            byte[] m = new byte[8];
            int n = 0;
            while (n < m.length) {
                int r = is.read(m, n, m.length - n);
                if (r < 0) break;
                n += r;
            }
            if (n < 8) return false;
            String magic = new String(m, 0, 8, "US-ASCII");
            return magic.equals("ANDROID!") || magic.startsWith("ANDROID")
                    || magic.equals("VENDORBOOT");
        } catch (Exception e) {
            return false;
        } finally {
            if (is != null) {
                try { is.close(); } catch (Exception ignored) { }
            }
        }
    }

    private static PatchEngine.Result fail(StringBuilder log, String msg) {
        log.append("\n[失败] ").append(msg).append('\n');
        return new PatchEngine.Result(false, log.toString(), null);
    }

    private static void copyAsset(Context c, String asset, File out) throws IOException {
        InputStream is = c.getAssets().open(asset);
        try {
            OutputStream os = new FileOutputStream(out);
            try {
                byte[] b = new byte[16384];
                int n;
                while ((n = is.read(b)) > 0) os.write(b, 0, n);
                os.flush();
            } finally {
                os.close();
            }
        } finally {
            is.close();
        }
    }

    private static void copy(File in, File out) throws IOException {
        InputStream is = new FileInputStream(in);
        try {
            OutputStream os = new FileOutputStream(out);
            try {
                byte[] b = new byte[16384];
                int n;
                while ((n = is.read(b)) > 0) os.write(b, 0, n);
                os.flush();
            } finally {
                os.close();
            }
        } finally {
            is.close();
        }
    }

    private static void deleteDir(File d) {
        if (!d.isDirectory()) return;
        File[] files = d.listFiles();
        if (files != null) {
            for (File f : files) {
                if (f.isDirectory()) deleteDir(f);
                else f.delete();
            }
        }
        d.delete();
    }
}

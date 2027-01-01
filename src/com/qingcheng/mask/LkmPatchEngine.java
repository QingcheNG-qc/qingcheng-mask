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
 * ARM64 ramdisk injector for the 5/6-series KSU-class LKM route.
 *
 * The bundled libksud.so is the KernelSU-Next v3.4.2 ARM64 CLI. Its offline boot-patch command
 * injects a caller-supplied KMI-exact kernelsu.ko into boot / init_boot / vendor_boot ramdisks:
 *
 *   ksud boot-patch -b <image> -m <kernelsu.ko> -o <dir>
 *       --kmi <kmi> --out-name <name>
 *
 * The partition is validated and recorded by Qingcheng but is not passed to --partition: with
 * -b supplied, ksud patches only that file and --partition would not select a device partition.
 *
 * Root authorization belongs to the KernelSU manager; Qingcheng only injects the KMI-matched LKM.
 * The embedded KSU manager APK is not installed here and no foreign su chain is manufactured.
 */
final class LkmPatchEngine {

    static final String[] KMIS = KernelCompat.KMI_LIST;

    /** Qingcheng-certificate-patched KernelSU-Next v3.4.2 digests; fail closed if an asset was altered. */
    private static final String[][] KO_HASHES = new String[][]{
            {"aarch64_android12-5.10_kernelsu.ko", "bbc984b3a1be99dc21d2acc024bcb1eb2c1fb437fe70bc15e7d8364cd77ed397"},
            {"aarch64_android13-5.10_kernelsu.ko", "9177f08b610af064199d8df7add047132755baffc6189d0e52c40f57db5f7635"},
            {"aarch64_android13-5.15_kernelsu.ko", "0ca105224e6d5204fbe21ea4e065436d8fcb9b0eb6c74d262c4885a44160fb83"},
            {"aarch64_android14-5.15_kernelsu.ko", "4babd20c681679585dfca303c523583167906053b4d642955e6a83d66449da2a"},
            {"aarch64_android14-6.1_kernelsu.ko", "f4a1531cf055f75e651bb734b45cecf231fdae4cd6a53e76b0e9b7571be2e7be"},
            {"aarch64_android15-6.6_kernelsu.ko", "eade1bcf54a479fbe391c49ad653fb92ffb8f09ae6d47e1bfc5a4fb9a17a69ce"},
            {"aarch64_android16-6.12_kernelsu.ko", "025c7be570f8de111d690804f84f7e617f95c0ef04fd3970acf57d20888dcd12"},
            {"aarch64_android17-6.18_kernelsu.ko", "82866a29e1fe1a9156111c8aa6c5bada51a620ba72d7405acfe38ec933936a1f"}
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

    /** KSU-class enhanced patch: inject a KMI-exact kernelsu.ko into the chosen ramdisk. */
    static PatchEngine.Result patchWithKsuKo(Context c, File image, String partition,
                                             String kernelRelease) {
        String ko = PatchEngine.matchKo(kernelRelease);
        String kmi = KernelCompat.kmi(kernelRelease);
        if (ko == null || !KernelCompat.exactKmi(kmi)) {
            return new PatchEngine.Result(false,
                    "未找到与当前内核 " + (kernelRelease == null ? "未知" : kernelRelease)
                            + " 精确匹配的 KernelSU-Next kernelsu.ko（KMI："
                            + (kmi == null ? "未知" : kmi)
                            + "）。已阻断 LKM 路线，不加载不匹配模块；请改用通用 Boot 内核注入。", null);
        }
        return patchInternal(c, image, partition, ko, kmi);
    }

    private static PatchEngine.Result patchInternal(Context c, File image, String partition,
                                                    String koName, String kmi) {
        File exe = ksud(c);
        if (exe == null) return new PatchEngine.Result(false, "缺少 ARM64 ramdisk 注入引擎（需要 arm64 设备）", null);
        if (image == null || !image.exists()) return new PatchEngine.Result(false, "镜像不存在", null);
        if (partition == null || partition.trim().isEmpty() || !validPartition(partition.trim()))
            return new PatchEngine.Result(false, "目标分区必须是 boot / init_boot / vendor_boot 之一，禁止修补；ksud 不会替你猜分区。", null);

        StringBuilder log = new StringBuilder();
        String part = partition.trim();
        // ksud owns the ramdisk injection; kptools cannot read VNDRBOOT and its unpack result is
        // irrelevant here. Never block a stock image because this pre-check cannot parse it.
        PatchEngine.PatchCheck check = PatchEngine.checkPatched(c, image, part, false);
        if (check.blocked) return new PatchEngine.Result(false, check.detail, null);
        log.append("[校验] ").append(check.unknown ? "[工具不适用，非阻断] " : "")
                .append(check.detail).append('\n');
        synchronized (PatchEngine.WORK_LOCK) {
        File w = workDir(c);
        File out = new File(w, "out");
        File koFile = new File(w, koName);
        try {
            copyAsset(c, "patch/kernelsu/" + koName, koFile);
            if (!validKo(koFile, koName)) {
                return fail(log, "内置 " + koName + " 的 SHA-256 与倾城证书修补后的预期值不一致，"
                        + "已阻断注入，禁止加载被篡改的模块。");
            }
            String outName = "qingcheng_kernelsu_" + safeName(kmi) + "_" + safeName(part) + ".img";
            File src = new File(w, "source.img");
            copy(image, src);
            deleteDir(out);
            if (!out.isDirectory() && !out.mkdirs())
                return new PatchEngine.Result(false, "无法创建输出目录", null);

            List<String> argv = new ArrayList<String>();
            argv.add(exe.getAbsolutePath());
            argv.add("boot-patch");
            argv.add("-b");
            argv.add(src.getAbsolutePath());
            argv.add("-m");
            argv.add(koFile.getAbsolutePath());
            argv.add("-o");
            argv.add(out.getAbsolutePath());
            // With -b supplied, ksud patches only this file. --partition is deliberately omitted:
            // it would not select a device partition here and could be misread as authoritative.
            argv.add("--kmi");
            argv.add(kmi);
            argv.add("--out-name");
            argv.add(outName);

            String[] cmd = argv.toArray(new String[argv.size()]);
            log.append("\n$ ").append(exe.getName());
            for (int i = 1; i < cmd.length; i++) {
                String v = cmd[i];
                log.append(' ').append(v.contains(" ") || v.contains("/") ? "'" + v + "'" : v);
            }
            log.append('\n');
            log.append("[引擎] KSU 类 LKM【增强综合版】 · KMI ").append(kmi).append(" 精确匹配\n");
            log.append("[分区] ").append(part).append("（仅记录目标；ksud 只修补所选文件，不会自行选择分区）\n");
            log.append("[模块] ").append(koName).append("（已校验倾城证书 SHA-256，ramdisk/insmod 注入）\n");
            log.append("[授权] DF / GhostLock 场景 Root 直接授予倾城；本地 KSU 场景由管理器授权；倾城不创建另一套提权链。\n");

            Shell.Result r = Shell.execAt(cmd, w, 300000L);
            log.append("[exit=").append(r.code).append("]\n").append(r.out).append('\n');
            // Never accept an output from a failed command: ksud may leave a log or a partial file.
            if (!r.ok()) {
                return fail(log, "ksud boot-patch 执行失败。请确认镜像、分区与 KMI "
                        + kmi + " 是否匹配当前设备。");
            }

            File patched = new File(out, outName);
            if (!patched.isFile()) patched = findOutput(out, src);
            if (patched == null) {
                return fail(log, "ksud 未生成新的镜像文件，已阻断刷入。");
            }
            if (!PatchEngine.validPatchedImage(src, patched, part, log)) {
                return fail(log, "输出镜像校验失败，已阻断刷入。");
            }

            File dir = c.getExternalFilesDir(null);
            if (dir == null) dir = c.getFilesDir();
            File finalOut = new File(dir, "qingcheng_ksu_" + part + ".img");
            copy(patched, finalOut);
            if (!PatchEngine.writeBinding(finalOut, image, part)) {
                finalOut.delete();
                return fail(log, "修补镜像无法写入分区绑定，已删除半成品，禁止刷入");
            }
            log.append("\n[完成] 镜像：").append(finalOut.getAbsolutePath()).append('\n');
            log.append("目标分区：").append(part).append("（必须刷回同一分区）\n");
            log.append("该镜像注入 ").append(koName)
                    .append("；刷入后由 KSU 管理器完成加载与授权。\n");
            return new PatchEngine.Result(true, log.toString(), finalOut);
        } catch (Exception e) {
            return fail(log, "异常：" + e.getMessage());
        }
        }
    }

    /** Remove characters that are unsafe in an output filename. KMI and partition are already constrained. */
    private static String safeName(String value) {
        if (value == null) return "unknown";
        return value.replaceAll("[^A-Za-z0-9._-]", "_");
    }

    /** Never let ksud fall back to boot silently: only these three partitions are writable here. */
    private static boolean validPartition(String part) {
        return "boot".equals(part) || "init_boot".equals(part) || "vendor_boot".equals(part);
    }

    /** Shared fail-closed KO digest check, also used by the latent LKM module builder. */
    static boolean validKo(File f, String koName) {
        String expected = null;
        for (String[] pair : KO_HASHES) {
            if (pair[0].equals(koName)) {
                expected = pair[1];
                break;
            }
        }
        if (expected == null) return false;
        String actual = PatchEngine.sha256(f);
        return actual.equalsIgnoreCase(expected);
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
            byte[] m = new byte[16];
            int n = 0;
            while (n < m.length) {
                int r = is.read(m, n, m.length - n);
                if (r < 0) break;
                n += r;
            }
            if (n < 8) return false;
            String magic = new String(m, 0, n, "US-ASCII");
            return magic.startsWith("ANDROID!") || magic.startsWith("VNDRBOOT");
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

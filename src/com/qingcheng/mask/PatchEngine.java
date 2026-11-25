package com.qingcheng.mask;

import android.content.Context;
import android.content.res.AssetManager;
import android.os.Build;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * On-device kernel patch engine built from the bundled APatch / KernelPatch toolchain
 * (kptools + kpimg + per-KMI kernelpatch.ko).
 *
 * Boot mode: kptools unpack -> -p -S superkey -k kpimg -> repack => new-boot.img.
 *   This resolves kernel symbols at runtime, so one kpimg works across 5.x / 6.x (KMI-agnostic).
 * LKM mode: build a flashable Magisk/KernelSU/APatch module carrying the KMI-matched
 *   kernelpatch.ko and insmod it at post-fs-data, installed via the existing module chain.
 */
final class PatchEngine {

    static final class Result {
        final boolean ok;
        final String log;
        final File output;

        Result(boolean ok, String log, File output) {
            this.ok = ok;
            this.log = log == null ? "" : log;
            this.output = output;
        }
    }

    /** Default SuperKey used by the fixed FP / exclusive boot-injection routes. */
    static final String DEFAULT_SUPERKEY = "qingcheng123";

    /** Only one patch job may own the shared work directory at a time. */
    static final Object WORK_LOCK = new Object();
    static final AtomicBoolean BUSY = new AtomicBoolean(false);

    private static final String[] KO_ASSETS = new String[]{
            "android12-5.10_kernelpatch.ko",
            "android13-5.10_kernelpatch.ko",
            "android13-5.15_kernelpatch.ko",
            "android14-5.15_kernelpatch.ko",
            "android14-6.1_kernelpatch.ko",
            "android15-6.6_kernelpatch.ko",
            "android16-6.12_kernelpatch.ko"
    };

    private PatchEngine() {
    }

    static File workDir(Context c) {
        File d = new File(c.getFilesDir(), "patch");
        if (!d.isDirectory()) d.mkdirs();
        return d;
    }

    /** The packaged kptools executable lives in nativeLibraryDir after extraction. */
    static File kptools(Context c) {
        try {
            String dir = c.getApplicationInfo().nativeLibraryDir;
            File f = new File(dir, "libkptools.so");
            return f.exists() ? f : null;
        } catch (Exception e) {
            return null;
        }
    }

    static boolean available(Context c) {
        File f = kptools(c);
        return f != null && f.length() > 0;
    }

    static boolean validSuperkey(String s) {
        if (s == null) return false;
        String k = s.trim();
        return k.length() >= 8 && k.length() <= 63 && k.matches("[A-Za-z0-9]+");
    }

    /** True when the bundle contains a prebuilt kernelpatch.ko for this kernel minor. */
    static boolean lkmAvailable(String kernelRelease) {
        String ver = KernelCompat.majorMinor(kernelRelease);
        if (ver.isEmpty()) return false;
        for (String k : KO_ASSETS) if (k.contains("-" + ver + "_")) return true;
        return false;
    }

    private static String androidName() {
        int sdk = Build.VERSION.SDK_INT;
        if (sdk >= 36) return "android16";
        if (sdk >= 35) return "android15";
        if (sdk >= 34) return "android14";
        if (sdk >= 33) return "android13";
        if (sdk >= 31) return "android12";
        return "android12";
    }

    private static int androidLevel(String name) {
        if (name == null || !name.startsWith("android")) return -1;
        try {
            return Integer.parseInt(name.substring(7));
        } catch (Exception e) {
            return -1;
        }
    }

    /**
     * Match a bundled kernelpatch.ko to the current kernel/Android release.
     * Fail closed: only an exact Android-generation + kernel-minor match is accepted. A same-minor
     * ko from an older Android generation must not be silently loaded; callers fall back to Boot
     * injection instead. Covered minors are 5.10 / 5.15 / 6.1 / 6.6 / 6.12 (see KO_ASSETS).
     */
    static String matchKo(String kernelRelease) {
        String ver = KernelCompat.majorMinor(kernelRelease);
        if (ver.isEmpty()) return null;
        String exact = androidName() + "-" + ver + "_kernelpatch.ko";
        for (String k : KO_ASSETS) {
            if (k.equals(exact)) return k;
        }
        return null;
    }

    /** Exact KMI match: both Android generation and kernel minor must agree. */
    static boolean koMatchesKernel(String ko, String kernelRelease) {
        if (ko == null) return false;
        String ver = KernelCompat.majorMinor(kernelRelease);
        if (ver.isEmpty()) return false;
        return ko.equals(androidName() + "-" + ver + "_kernelpatch.ko");
    }

    /** Result of inspecting a picked image to decide which patch route fits it. */
    static final class ImageInfo {
        final boolean hasKernel;      // image carries a Linux kernel that kptools can patch
        final boolean kallsyms;       // that kernel exposes CONFIG_KALLSYMS=y
        final String detail;

        ImageInfo(boolean hasKernel, boolean kallsyms, String detail) {
            this.hasKernel = hasKernel;
            this.kallsyms = kallsyms;
            this.detail = detail == null ? "" : detail;
        }
    }

    /**
     * Inspect any Android boot-family image (boot / init_boot / vendor_boot) in an isolated dir.
     * kptools unpack only yields a kernel when the image actually contains one; init_boot is a
     * pure ramdisk and will report hasKernel=false, in which case the caller must use LKM injection.
     */
    static ImageInfo inspect(Context c, File image) {
        File kt = kptools(c);
        if (kt == null) return new ImageInfo(false, false, "缺少 kptools 原生组件（需要 arm64 设备）");
        if (image == null || !image.exists()) return new ImageInfo(false, false, "镜像不存在");
        StringBuilder log = new StringBuilder();
        synchronized (WORK_LOCK) {
        File w = new File(workDir(c), "probe");
        String kp = kt.getAbsolutePath();
        try {
            if (!w.isDirectory() && !w.mkdirs()) return new ImageInfo(false, false, "无法创建探测目录");
            deleteContents(w);
            copy(image, new File(w, "image.img"));
            Shell.Result r = Shell.execAt(new String[]{kp, "unpack", "image.img"}, w, 120000L);
            log.append(r.out).append('\n');
            File kernel = new File(w, "kernel");
            if (!kernel.exists() || kernel.length() == 0)
                return new ImageInfo(false, false,
                        "该镜像没有可注入的 Linux 内核（init_boot / vendor_boot 多为纯 ramdisk）。"
                                + "将自动改用 ramdisk 注入路线。\n" + log);
            r = Shell.execAt(new String[]{kp, "-i", "kernel", "-f"}, w, 60000L);
            log.append(r.out).append('\n');
            boolean ks = r.out != null && r.out.contains("CONFIG_KALLSYMS=y");
            return new ImageInfo(true, ks, log.toString());
        } catch (Exception e) {
            return new ImageInfo(false, false, "探测异常：" + e.getMessage());
        }
        }
    }

    /** Full on-device image patch. Works on any boot-family image that carries a kernel. */
    static Result patchBoot(Context c, File image, String superkey, String sourceName) {
        return patchBoot(c, image, superkey, sourceName,
                LkmPatchEngine.guessPartition(sourceName));
    }

    /** Same as above but with an explicitly confirmed target partition (never a silent default). */
    static Result patchBoot(Context c, File image, String superkey, String sourceName,
                            String partition) {
        File kt = kptools(c);
        if (kt == null) return new Result(false, "缺少 kptools 原生组件（需要 arm64 设备）", null);
        if (image == null || !image.exists()) return new Result(false, "镜像不存在", null);
        if (!validSuperkey(superkey))
            return new Result(false, "SuperKey 需 8-63 位，仅字母或数字", null);
        if (partition == null || partition.trim().isEmpty())
            return new Result(false, "未确认目标分区，禁止修补（请选择 boot / init_boot / vendor_boot）", null);
        String part = partition.trim();

        StringBuilder log = new StringBuilder();
        synchronized (WORK_LOCK) {
        File w = workDir(c);
        String kp = kt.getAbsolutePath();
        try {
            delete(new File(w, "kernel"));
            delete(new File(w, "kernel.ori"));
            delete(new File(w, "kernel-origin"));
            delete(new File(w, "boot.img"));
            delete(new File(w, "kpimg"));
            delete(new File(w, "new-boot.img"));

            copy(image, new File(w, "boot.img"));
            extract(c, "patch/kpimg", new File(w, "kpimg"));

            log.append("$ kptools unpack ").append(sourceName).append('\n');
            Shell.Result r = Shell.execAt(new String[]{kp, "unpack", "boot.img"}, w, 180000L);
            log.append(r.out).append('\n');
            File kernel = new File(w, "kernel");
            if (!kernel.exists() || kernel.length() == 0)
                return fail(log, "该镜像（" + part + "）解包后没有 kernel，内核注入不适用；"
                        + "请改用 LKM ramdisk 注入路线");

            log.append("$ kptools -i kernel -f\n");
            r = Shell.execAt(new String[]{kp, "-i", "kernel", "-f"}, w, 60000L);
            log.append(r.out).append('\n');
            if (!r.out.contains("CONFIG_KALLSYMS=y"))
                return fail(log, "内核未开启 CONFIG_KALLSYMS，APatch 无法修补");

            copy(kernel, new File(w, "kernel.ori"));
            log.append("$ kptools -p -i kernel.ori -S <superkey> -k kpimg -o kernel\n");
            r = Shell.execAt(new String[]{kp, "-p", "-i", "kernel.ori", "-S", superkey.trim(),
                    "-k", "kpimg", "-o", "kernel"}, w, 240000L);
            log.append(r.out).append('\n');
            if (!r.ok() || !r.out.contains("patch done"))
                return fail(log, "内核注入失败，请查看上方日志");

            log.append("$ kptools repack boot.img\n");
            r = Shell.execAt(new String[]{kp, "repack", "boot.img"}, w, 180000L);
            log.append(r.out).append('\n');
            File patched = new File(w, "new-boot.img");
            if (!patched.exists()) return fail(log, "重打包失败：未生成 new-boot.img");

            File outDir = c.getExternalFilesDir(null);
            if (outDir == null) outDir = c.getFilesDir();
            File out = new File(outDir, "qingcheng_patched_" + part + ".img");
            copy(patched, out);
            log.append("\n[完成] 专属内核补丁：").append(out.getAbsolutePath()).append('\n');
            log.append("目标分区：").append(part).append("（必须刷回同一分区）\n");
            log.append("kptools 运行时解析符号，单个 kpimg 适配 3.18-6.12 全系内核。\n");
            return new Result(true, log.toString(), out);
        } catch (Exception e) {
            return fail(log, "异常：" + e.getMessage());
        }
        }
    }

    /** FP route for 4.x and older kernels: kptools kernel injection + repack. */
    static Result fpPatch(Context c, File image, String partition, String kernelRelease) {
        StringBuilder log = new StringBuilder();
        log.append("[引擎] FP 修补方式 · 4 系及以下内核\n");
        log.append("[内核] ")
                .append(kernelRelease == null || kernelRelease.isEmpty() ? "未知" : kernelRelease)
                .append(" · ").append(KernelCompat.kmi(kernelRelease)).append('\n');
        log.append("[授权] 使用倾城固定 SuperKey。\n");
        synchronized (WORK_LOCK) {
        Result r = patchBoot(c, image, DEFAULT_SUPERKEY,
                image == null ? "image" : image.getName(), partition);
        log.append(r.log == null ? "" : r.log).append('\n');
        if (!r.ok || !validPatchedImage(image, r.output, log)) {
            return fail(log, "FP 修补未生成有效镜像，请查看上方日志。");
        }
        return new Result(true, log.toString(), r.output);
        }
    }

    /**
     * Qingcheng exclusive patch for 5.x / 6.x kernels.
     *
     * Upgraded route: pick a KMI-matched kernelpatch.ko, inject it into the chosen boot-family
     * image with the bundled ARM64 ramdisk injector, then verify the output magic, size and
     * SHA-256 before the result is accepted. The SuperKey is the one compiled into the .ko.
     */
    static Result exclusivePatch(Context c, File image, String partition, String kernelRelease) {
        StringBuilder log = new StringBuilder();
        int major = KernelCompat.major(kernelRelease);
        if (!(major >= 5 && major <= 6)) {
            return fail(log, "独家补丁仅适用于 5.x / 6.x 内核（当前："
                    + (kernelRelease == null || kernelRelease.isEmpty() ? "未知" : kernelRelease)
                    + "）。4.x 及更低内核请使用 FP 修补方式。");
        }
        String ko = matchKo(kernelRelease);
        log.append("[引擎] 倾城独家补丁【进行大升级】 · 5/6 系\n");
        log.append("[内核] ").append(kernelRelease).append(" · ").append(KernelCompat.kmi(kernelRelease)).append('\n');

        synchronized (WORK_LOCK) {
        Result r;
        if (ko != null && lkmAvailable(kernelRelease) && koMatchesKernel(ko, kernelRelease)) {
            boolean exact = true;
            log.append("[路线] 独家 KMI LKM 注入\n");
            log.append("[模块] ").append(ko)
                    .append(exact ? "（精确匹配）" : "（未精确匹配，已阻断）").append('\n');
            log.append("[授权] SuperKey 来自预编译 kernelpatch.ko，不是界面输入值。\n");
            r = LkmPatchEngine.patchWithOwnKo(c, image, partition, kernelRelease);
        } else {
            // 5.x / 6.x kernels without a bundled KMI .ko still belong to the exclusive route.
            // Fall back to boot injection instead of loading an unrelated module.
            log.append("[路线] 无匹配预编译 .ko，改用独家 Boot 注入（不加载不匹配模块）\n");
            log.append("[授权] 使用倾城固定 SuperKey。\n");
            r = patchBoot(c, image, DEFAULT_SUPERKEY,
                    image == null ? "image" : image.getName(), partition);
        }
        log.append(r.log == null ? "" : r.log).append('\n');
        if (!r.ok || !validPatchedImage(image, r.output, log)) {
            return fail(log, "独家补丁未生成有效镜像，请查看上方注入器日志。");
        }
        log.append("[完成] 请刷回源分区 ").append(partition)
                .append("；刷入前务必备份原分区。\n");
        return new Result(true, log.toString(), r.output);
        }
    }

    /** SHA-256 of a file, empty string on IO/algorithm failure. */
    static String sha256(File f) {
        if (f == null || !f.isFile()) return "";
        try (InputStream in = new FileInputStream(f)) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
            byte[] d = md.digest();
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b & 0xff));
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    /** Boot-family magic prefix. VENDORBOOT is 10 bytes, so read more than the 8-byte ANDROID!. */
    static String bootMagic(File f) {
        if (f == null || !f.isFile()) return "";
        try (InputStream in = new FileInputStream(f)) {
            byte[] m = new byte[16];
            int n = 0;
            while (n < m.length) {
                int r = in.read(m, n, m.length - n);
                if (r < 0) break;
                n += r;
            }
            if (n < 8) return "";
            return new String(m, 0, n, "US-ASCII");
        } catch (Exception e) {
            return "";
        }
    }

    /** Reject truncated/foreign output: magic, minimum size, rough source-size ratio and SHA-256. */
    static boolean validPatchedImage(File src, File out, StringBuilder log) {
        if (out == null || !out.isFile()) {
            log.append("\n[失败] 修补未生成镜像文件。\n");
            return false;
        }
        if (out.length() < 1024 * 1024L) {
            log.append("\n[失败] 输出镜像过小（").append(out.length())
                    .append(" 字节），疑似截断，已阻断刷入。\n");
            return false;
        }
        if (src != null && src.isFile() && src.length() > 0
                && out.length() < src.length() / 2) {
            log.append("\n[失败] 输出镜像不足源镜像一半（").append(out.length())
                    .append(" / ").append(src.length()).append(" 字节），已阻断刷入。\n");
            return false;
        }
        String magic = bootMagic(out);
        if (!(magic.startsWith("ANDROID!") || magic.startsWith("VENDORBOOT"))) {
            log.append("\n[失败] 输出文件魔数无效（")
                    .append(magic.isEmpty() ? "空" : magic).append("），已阻断，禁止刷入。\n");
            return false;
        }
        String hash = sha256(out);
        if (hash.isEmpty()) {
            log.append("\n[失败] 无法计算输出镜像 SHA-256，已阻断刷入。\n");
            return false;
        }
        log.append("[校验] 镜像魔数 ").append(magic).append("，大小 ")
                .append(out.length()).append(" 字节\n");
        log.append("[校验] SHA-256 ").append(hash).append('\n');
        return true;
    }

    /**
     * Build a flashable LKM module carrying the KMI-matched kernelpatch.ko.
     * The returned zip is installed through the normal backend install chain.
     */
    static Result buildLkmModule(Context c, String kernelRelease) {
        StringBuilder log = new StringBuilder();
        String ko = matchKo(kernelRelease);
        if (ko == null) {
            return fail(log, "内核版本未知或没有匹配的 kernelpatch.ko（内核："
                    + (kernelRelease == null ? "未知" : kernelRelease)
                    + "）。为避免加载错误模块，已阻断 LKM 路线；请改用 Boot 修补。");
        }
        boolean exact = koMatchesKernel(ko, kernelRelease);
        if (!exact) {
            return fail(log, "未找到精确匹配 Android 代际与内核小版本的 kernelpatch.ko，"
                    + "已阻断 LKM 路线；请改用 Boot 修补。");
        }
        synchronized (WORK_LOCK) {
        File w = workDir(c);
        try {
            File koFile = new File(w, ko);
            extract(c, "patch/kernelpatch/" + ko, koFile);
            File out = new File(w, "qingcheng_lkm.zip");
            writeLkmZip(out, ko, koFile, kernelRelease);

            log.append("KMI 匹配：").append(exact ? "精确" : "回退（内核版本与 ko 不完全一致）").append('\n');
            log.append("内核：").append(kernelRelease == null ? "未知" : kernelRelease).append('\n');
            log.append("模块：").append(ko).append('\n');
            log.append("\n[完成] LKM 模块：").append(out.getAbsolutePath()).append('\n');
            log.append("安装后由 post-fs-data 在开机早期 insmod；重启生效。\n");
            if (!exact) log.append("⚠ 未找到完全匹配的内核小版本，可能加载失败，请使用对应固件。\n");
            return new Result(true, log.toString(), out);
        } catch (Exception e) {
            return fail(log, "异常：" + e.getMessage());
        }
        }
    }

    private static void writeLkmZip(File out, String ko, File koFile, String kernel) throws IOException {
        final String id = "qingcheng_lkm";
        ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(out));
        try {
            put(zos, "module.prop",
                    "id=" + id + "\n"
                            + "name=倾城内核补丁 (LKM)\n"
                            + "version=1.0\n"
                            + "versionCode=1\n"
                            + "author=Qingcheng\n"
                            + "description=KMI-matched KernelPatch LKM for kernel "
                            + (kernel == null ? "unknown" : kernel) + "\n");
            put(zos, "post-fs-data.sh",
                    "#!/system/bin/sh\n"
                            + "MODDIR=${0%/*}\n"
                            + "KO=\"$MODDIR/" + ko + "\"\n"
                            + "chmod 0644 \"$KO\"\n"
                            + "insmod \"$KO\" 2>/dev/null\n"
                            + "if [ $? -ne 0 ]; then\n"
                            + "  cp \"$KO\" /data/adb/" + ko + " 2>/dev/null\n"
                            + "  chmod 0644 /data/adb/" + ko + " 2>/dev/null\n"
                            + "  insmod /data/adb/" + ko + " 2>/dev/null\n"
                            + "fi\n"
                            + "exit 0\n");
            put(zos, "uninstall.sh", "#!/system/bin/sh\nrm -f /data/adb/" + ko + "\nexit 0\n");
            ZipEntry e = new ZipEntry(ko);
            zos.putNextEntry(e);
            FileInputStream in = new FileInputStream(koFile);
            try {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) zos.write(buf, 0, n);
            } finally {
                in.close();
            }
            zos.closeEntry();
        } finally {
            zos.close();
        }
    }

    private static void put(ZipOutputStream zos, String name, String content) throws IOException {
        ZipEntry e = new ZipEntry(name);
        zos.putNextEntry(e);
        byte[] b = content.getBytes("UTF-8");
        zos.write(b, 0, b.length);
        zos.closeEntry();
    }

    private static Result fail(StringBuilder log, String msg) {
        log.append("\n[失败] ").append(msg).append('\n');
        return new Result(false, log.toString(), null);
    }

    private static void extract(Context c, String asset, File out) throws IOException {
        AssetManager am = c.getAssets();
        InputStream in = am.open(asset);
        try {
            OutputStream os = new FileOutputStream(out);
            try {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
                os.flush();
            } finally {
                os.close();
            }
        } finally {
            in.close();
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

    private static void delete(File f) {
        if (f.exists()) f.delete();
    }

    /** Recursively clear a work directory (kptools unpack leaves ramdisk/ subdirectories). */
    private static void deleteContents(File dir) {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f.isDirectory()) deleteContents(f);
            f.delete();
        }
    }
}

package com.qingcheng.mask;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.AssetManager;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * On-device image patch engine for the two enhanced routes.
 *
 * 4.x and older: LKM【加强版】, a generic kernel-injection route using kptools + kpimg.
 *   This resolves kernel symbols at runtime, so it is not an insmod .ko and is not limited
 *   by a per-KMI prebuilt module.
 * 5.x / 6.x: KSU 类 LKM【增强综合版】, a KMI-exact kernelsu.ko injected into the ramdisk
 *   by the bundled ARM64 ksud CLI. An unmatched KMI falls back to generic Boot injection.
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

    /**
     * Result of the "is this image already patched?" pre-check.
     * blocked = clear evidence of an existing patch (or a genuine read failure): stop.
     * unknown = the checker cannot interpret this format: do NOT stop; the authoritative
     *           injector (kptools -p / ksud) and output validation decide the outcome.
     */
    static final class PatchCheck {
        final boolean blocked;
        final boolean unknown;
        final String detail;

        PatchCheck(boolean blocked, boolean unknown, String detail) {
            this.blocked = blocked;
            this.unknown = unknown;
            this.detail = detail == null ? "" : detail;
        }
    }

    /**
     * Markers left in a boot-family ramdisk/kernel by KSU, SevenKSU and KernelPatch. The last one
     * is also used by our own kpimg/kptools injection. A raw ASCII scan alone misses them because
     * the ramdisk is normally gzip/lz4 compressed, so callers must use {@link #checkPatched}.
     */
    private static final String[] PATCH_MARKS = new String[]{
            "sevenk.ko", "kernelsu.ko", "init.real", "kernelpatch", "ksu_config"
    };

    /** Kept only for installs that already flashed a boot image with the old shared key. */
    static final String LEGACY_SUPERKEY = "qingcheng123";

    private static final String KP_KEY_PREFS = "qingcheng_kp_key";
    private static final String KP_KEY_PREF = "superkey";
    private static final String KP_AUTO_KEY_PREF = "auto_superkey";

    /**
     * Configured SuperKey shared by the KPM control path and our own boot-patch routes.
     * New installs get a locally generated key so the credential is not shared fleet-wide;
     * installs that already patched boot with the legacy key keep it until the user changes it.
     */
    static String superkey(Context c) {
        SharedPreferences p = c.getSharedPreferences(KP_KEY_PREFS, Context.MODE_PRIVATE);
        String s = p.getString(KP_KEY_PREF, "");
        if (validSuperkey(s)) return s;
        if (StealthManager.kernelInstalled(c)) return LEGACY_SUPERKEY;
        String auto = p.getString(KP_AUTO_KEY_PREF, "");
        if (validSuperkey(auto)) return auto;
        byte[] raw = new byte[12];
        new SecureRandom().nextBytes(raw);
        StringBuilder sb = new StringBuilder("qc");
        for (byte b : raw) sb.append(String.format(Locale.ROOT, "%02x", b & 0xff));
        auto = sb.toString();
        p.edit().putString(KP_AUTO_KEY_PREF, auto).commit();
        return auto;
    }

    static boolean hasCustomSuperkey(Context c) {
        SharedPreferences p = c.getSharedPreferences(KP_KEY_PREFS, Context.MODE_PRIVATE);
        return validSuperkey(p.getString(KP_KEY_PREF, ""));
    }

    /** Empty input restores the built-in default; malformed keys are rejected without writing. */
    static boolean setSuperkey(Context c, String value) {
        String v = value == null ? "" : value.trim();
        SharedPreferences.Editor e = c.getSharedPreferences(KP_KEY_PREFS, Context.MODE_PRIVATE).edit();
        if (v.isEmpty()) {
            e.remove(KP_KEY_PREF);
            return e.commit();
        }
        if (!validSuperkey(v)) return false;
        e.putString(KP_KEY_PREF, v);
        return e.commit();
    }

    /** Only one patch job may own the shared work directory at a time. */
    static final Object WORK_LOCK = new Object();
    static final AtomicBoolean BUSY = new AtomicBoolean(false);

    /** KernelSU-Next v3.4.2 aarch64 LKM assets used by the 5/6-series enhanced route. */
    private static final String[] KSU_KO_ASSETS = new String[]{
            "aarch64_android12-5.10_kernelsu.ko",
            "aarch64_android13-5.10_kernelsu.ko",
            "aarch64_android13-5.15_kernelsu.ko",
            "aarch64_android14-5.15_kernelsu.ko",
            "aarch64_android14-6.1_kernelsu.ko",
            "aarch64_android15-6.6_kernelsu.ko",
            "aarch64_android16-6.12_kernelsu.ko",
            "aarch64_android17-6.18_kernelsu.ko"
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

    /**
     * Three-outcome pre-check. Only CLEAR evidence stops the patch: exact markers, or kptools'
     * authoritative patched=true. "The checker cannot read this format" is UNKNOWN and must not
     * be disguised as "already patched" — that mistake blocked every stock image.
     * The 4.x kptools route uses the same query as assets/patch/boot_patch.sh:62
     * (kptools -i kernel -l); the KSU/ksud route never consults kptools here.
     */
    static PatchCheck checkPatched(Context c, File image, String partition, boolean kptoolsRoute) {
        if (image == null || !image.isFile()) return block("镜像不存在，无法确认是否已被修补");

        // Exact contiguous byte markers only. Never substitute non-printable bytes with spaces:
        // that made every large binary randomly contain "init.real" and blocked stock images.
        String rawHit;
        try {
            rawHit = fileMark(image, "原始镜像");
        } catch (IOException e) {
            return block("读取镜像失败：" + e.getMessage());
        }
        if (rawHit != null) return patched(rawHit);

        String magic = bootMagic(image);
        if (!kptoolsRoute || "vendor_boot".equals(partition) || magic.startsWith("VNDRBOOT")) {
            return new PatchCheck(false, true,
                    "VNDRBOOT / KSU 路线：kptools 前置检查不适用，已跳过；"
                            + "由 ksud 与输出 magic / SHA-256 校验兜底。");
        }

        File kt = kptools(c);
        if (kt == null) return block("缺少 kptools 原生组件，无法确认镜像是否已被修补");

        File w = new File(workDir(c), "patchcheck");
        synchronized (WORK_LOCK) {
            try {
                if (!w.isDirectory() && !w.mkdirs()) return block("无法创建镜像校验目录");
                deleteContents(w);
                copy(image, new File(w, "image.img"));

                String kp = kt.getAbsolutePath();
                Shell.Result r = Shell.execAt(
                        new String[]{kp, "unpack", "image.img"}, w, 180000L);
                logCheck(r);
                if (!r.ok()) return new PatchCheck(false, true,
                        "kptools unpack 未成功（工具能力不足或镜像格式不同），不阻断；"
                                + "以 kptools -p 的实际注入结果与输出校验为准。");

                File kernel = new File(w, "kernel");
                if (!kernel.isFile() || kernel.length() == 0) return new PatchCheck(false, true,
                        "解包后未得到 kernel（init_boot / 特殊格式），不阻断；由注入器自行判定。");

                String hit = fileMark(kernel, "kernel");
                if (hit != null) return patched(hit);

                r = Shell.execAt(new String[]{kp, "-i", "kernel", "-l"}, w, 60000L);
                String state = r.out == null ? "" : r.out.toLowerCase(Locale.ROOT);
                if (state.contains("patched=true")) return patched("kptools -l 报告 patched=true");
                if (!state.contains("patched=false")) return new PatchCheck(false, true,
                        "kptools -l 未返回明确的 patched 状态，不阻断；以注入结果与输出校验为准。");
                return new PatchCheck(false, false,
                        "kptools -i kernel -l 报告 patched=false，未发现已修补标记");
            } catch (Exception e) {
                // A genuine read/IO failure is still a hard stop; an unsupported format is not.
                return block("镜像校验异常：" + e.getMessage());
            }
        }
    }

    private static PatchCheck block(String detail) {
        return new PatchCheck(true, false, detail);
    }

    private static PatchCheck patched(String hit) {
        return new PatchCheck(true, false, "该镜像已被 Root 方案修补（" + hit
                + "），拒绝叠加以免无法开机。请改用对应机型的 stock 镜像。");
    }

    private static void logCheck(Shell.Result r) {
        // Kept for diagnostics parity with the patch log; the result itself is not trusted here.
        if (r == null || r.out == null) return;
    }

    private static String treeMark(File root, File dir) throws IOException {
        File[] files = dir.listFiles();
        if (files == null) return null;
        String canonicalRoot;
        try {
            canonicalRoot = root.getCanonicalPath();
        } catch (IOException e) {
            canonicalRoot = root.getAbsolutePath();
        }
        for (File f : files) {
            // Canonical-path containment avoids following a symlink out of the unpacked ramdisk.
            try {
                // Prefix alone would admit a sibling like <workroot>-evil.
                String cp = f.getCanonicalPath();
                if (!cp.startsWith(canonicalRoot + File.separator)
                        && !cp.equals(canonicalRoot)) continue;
            } catch (IOException ignored) {
                continue;
            }
            String nameMark = nameMark(f);
            if (nameMark != null) return nameMark;
            if (f.isDirectory()) {
                String hit = treeMark(root, f);
                if (hit != null) return hit;
                continue;
            }
            if (!f.isFile()) continue;
            String hit = fileMark(f, relative(root, f));
            if (hit != null) return hit;
        }
        return null;
    }

    private static String relative(File root, File f) {
        String r = root.getAbsolutePath();
        String p = f.getAbsolutePath();
        return p.startsWith(r + File.separator) ? p.substring(r.length() + 1) : p;
    }

    private static String nameMark(File f) {
        String n = f.getName().toLowerCase(Locale.ROOT);
        for (String mark : PATCH_MARKS) {
            if (n.contains(mark)) return f.getName() + "（条目名含 " + mark + "）";
        }
        return null;
    }

    /**
     * Exact ASCII byte search. Replacing non-printable bytes with spaces made ANY large binary
     * randomly contain short marks such as "init.real" and blocked every stock image. Only a
     * contiguous raw byte sequence counts as evidence now, with overlap across read boundaries.
     */
    private static String fileMark(File f, String label) throws IOException {
        if (f == null || !f.isFile() || f.length() == 0) return null;
        byte[][] marks = new byte[PATCH_MARKS.length][];
        int overlap = 0;
        for (int i = 0; i < PATCH_MARKS.length; i++) {
            marks[i] = PATCH_MARKS[i].getBytes("US-ASCII");
            overlap = Math.max(overlap, marks[i].length - 1);
        }
        InputStream is = new FileInputStream(f);
        try {
            byte[] buf = new byte[65536];
            byte[] carry = new byte[overlap];
            int carryLen = 0;
            int n;
            while ((n = is.read(buf)) > 0) {
                byte[] window = new byte[carryLen + n];
                System.arraycopy(carry, 0, window, 0, carryLen);
                System.arraycopy(buf, 0, window, carryLen, n);
                for (int i = 0; i < marks.length; i++) {
                    if (indexOf(window, marks[i]) >= 0) {
                        return label + " 含 " + PATCH_MARKS[i] + " 标记";
                    }
                }
                carryLen = Math.min(overlap, window.length);
                System.arraycopy(window, window.length - carryLen, carry, 0, carryLen);
            }
        } finally {
            is.close();
        }
        return null;
    }

    private static int indexOf(byte[] haystack, byte[] needle) {
        outer:
        for (int i = 0; i <= haystack.length - needle.length; i++) {
            if (haystack[i] != needle[0]) continue;
            for (int j = 1; j < needle.length; j++) {
                if (haystack[i + j] != needle[j]) continue outer;
            }
            return i;
        }
        return -1;
    }

    static boolean validSuperkey(String s) {
        if (s == null) return false;
        String k = s.trim();
        return k.length() >= 8 && k.length() <= 63 && k.matches("[A-Za-z0-9]+");
    }

    /**
     * 4.x is always covered by the generic kpimg/kptools kernel-injection route. 5/6-series LKM
     * availability requires an exact KMI in the bundled KSU-Next aarch64 asset set.
     */
    static boolean lkmAvailable(String kernelRelease) {
        if (KernelCompat.isLegacyFamily(kernelRelease)) return true;
        return KernelCompat.exactKmi(KernelCompat.kmi(kernelRelease));
    }

    /** Resolve the exact KSU-Next kernelsu.ko name for this kernel. Fail closed on unknown KMI. */
    static String matchKo(String kernelRelease) {
        String kmi = KernelCompat.kmi(kernelRelease);
        if (!KernelCompat.exactKmi(kmi)) return null;
        String exact = "aarch64_" + kmi + "_kernelsu.ko";
        for (String k : KSU_KO_ASSETS) {
            if (k.equals(exact)) return k;
        }
        return null;
    }

    /** Exact KMI match: both Android generation and kernel minor must agree. */
    static boolean koMatchesKernel(String ko, String kernelRelease) {
        return ko != null && ko.equals(matchKo(kernelRelease));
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
        if (bootMagic(image).startsWith("VNDRBOOT")) {
            return new ImageInfo(false, false,
                    "镜像为 VNDRBOOT（vendor_boot）；kptools 不认该 magic，已跳过它的探测。"
                            + "该分区请走 ksud ramdisk 注入路线。");
        }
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
        if ("vendor_boot".equals(part)) {
            return new Result(false,
                    "vendor_boot 使用 VNDRBOOT 魔数，kptools 内核注入不适用；"
                            + "请改用 KSU / ksud ramdisk 注入路线，不要让它误判为已修补。", null);
        }

        StringBuilder log = new StringBuilder();
        PatchCheck check = checkPatched(c, image, part, true);
        if (check.blocked) return new Result(false, check.detail, null);
        log.append("[校验] ").append(check.unknown ? "[工具不适用，非阻断] " : "")
                .append(check.detail).append('\n');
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

            // IKCONFIG is informational only: a valid kernel can enable KALLSYMS without shipping
            // an IKCONFIG blob. Never reject here; kptools -p is the authoritative symbol test.
            log.append("$ kptools -i kernel -f（仅读取 IKCONFIG，不作为 KALLSYMS 硬门槛）\n");
            r = Shell.execAt(new String[]{kp, "-i", "kernel", "-f"}, w, 60000L);
            log.append(r.out).append('\n');
            String configOut = r.out == null ? "" : r.out;
            if (configOut.contains("Cannot find kernel config blob") || !configOut.contains("CONFIG_KALLSYMS=y")) {
                log.append("[提示] IKCONFIG 中未读到 CONFIG_KALLSYMS=y；继续以 kptools 符号解析/注入结果为准。\n");
            }

            copy(kernel, new File(w, "kernel.ori"));
            log.append("$ kptools -p -i kernel.ori -S <superkey> -k kpimg -o kernel\n");
            r = Shell.execAt(new String[]{kp, "-p", "-i", "kernel.ori", "-S", superkey.trim(),
                    "-k", "kpimg", "-o", "kernel"}, w, 240000L);
            log.append(r.out).append('\n');
            if (!r.ok() || !r.out.contains("patch done"))
                return fail(log, "内核注入失败，请查看上方日志");

            log.append("$ kptools repack boot.img\n");
            r = Shell.execAt(new String[]{kp, "repack", "boot.img"}, w, 180000L);
            log.append("[exit=").append(r.code).append("]\n").append(r.out).append('\n');
            if (!r.ok()) return fail(log, "kptools 重打包失败（exit=" + r.code + "），已阻断刷入");
            File patched = new File(w, "new-boot.img");
            if (!patched.isFile() || !patched.exists()) {
                return fail(log, "重打包失败：未生成 new-boot.img");
            }

            File outDir = c.getExternalFilesDir(null);
            if (outDir == null) outDir = c.getFilesDir();
            File out = new File(outDir, "qingcheng_patched_" + part + ".img");
            copy(patched, out);
            if (!writeBinding(out, image, part)) {
                out.delete();
                return fail(log, "修补镜像无法写入分区绑定，已删除半成品，禁止刷入");
            }
            log.append("\n[完成] 专属内核补丁：").append(out.getAbsolutePath()).append('\n');
            log.append("目标分区：").append(part).append("（必须刷回同一分区）\n");
            log.append("kptools 运行时解析符号，通用内核注入适配 3.18-6.18；4 系全版本 LKM【加强版】非 insmod .ko。\n");
            return new Result(true, log.toString(), out);
        } catch (Exception e) {
            return fail(log, "异常：" + e.getMessage());
        }
        }
    }

    /** FP route for 4.x and older kernels: kptools kernel injection + repack. */
    static Result fpPatch(Context c, File image, String partition, String kernelRelease) {
        StringBuilder log = new StringBuilder();
        log.append("[引擎] 4 系全版本 LKM【加强版】 · kpimg/kptools 通用内核注入（非 insmod .ko）\n");
        log.append("[内核] ")
                .append(kernelRelease == null || kernelRelease.isEmpty() ? "未知" : kernelRelease)
                .append(" · ").append(KernelCompat.kmi(kernelRelease)).append('\n');
        if (KernelCompat.isK40(kernelRelease)) {
            log.append("[机型] Redmi K40 / MIUI 13.0.7.0 定向优化已启用：")
                    .append(KernelCompat.K40_KERNEL_FINGERPRINT).append('\n');
            log.append("[说明] 当前设备内核 CONFIG_MODULE_SIG 未开启、CONFIG_KALLSYMS=y，"
                    + "kpimg/kptools 运行时解析符号；不加载未签名或不匹配的 .ko。\n");
        }
        log.append("[授权] 使用当前配置的 SuperKey（与 KPM 控制链同源；未配置时为内置默认值）。\n");
        synchronized (WORK_LOCK) {
        Result r = patchBoot(c, image, superkey(c),
                image == null ? "image" : image.getName(), partition);
        log.append(r.log == null ? "" : r.log).append('\n');
        if (!r.ok || !validPatchedImage(image, r.output, partition, log)) {
            return fail(log, "4 系 LKM【加强版】未生成有效镜像，请查看上方日志。");
        }
        return new Result(true, log.toString(), r.output);
        }
    }

    /**
     * KSU-class LKM route for 5.x / 6.x kernels.
     *
     * Enhanced route: pick the exact KSU-Next aarch64 kernelsu.ko by Android generation + kernel
     * minor, inject it into the chosen boot-family ramdisk with ksud boot-patch, then verify the
     * output magic, size and SHA-256. An unmatched KMI falls back to Boot injection; no unrelated
     * module is ever loaded.
     */
    static Result exclusivePatch(Context c, File image, String partition, String kernelRelease) {
        StringBuilder log = new StringBuilder();
        int major = KernelCompat.major(kernelRelease);
        if (!(major >= 5 && major <= 6)) {
            return fail(log, "KSU 类 LKM【增强综合版】仅适用于 5.x / 6.x 内核（当前："
                    + (kernelRelease == null || kernelRelease.isEmpty() ? "未知" : kernelRelease)
                    + "）。4.x 全版本请使用 LKM【加强版】通用内核注入。");
        }
        String ko = matchKo(kernelRelease);
        String kmi = KernelCompat.kmi(kernelRelease);
        log.append("[引擎] KSU 类 LKM【增强综合版】 · 5/6 系\n");
        log.append("[内核] ").append(kernelRelease).append(" · ").append(kmi).append('\n');

        synchronized (WORK_LOCK) {
        Result r;
        if (ko != null && koMatchesKernel(ko, kernelRelease)) {
            log.append("[路线] KMI 精确匹配 ramdisk/insmod 注入\n");
            log.append("[模块] ").append(ko).append("（精确匹配 ").append(kmi).append("）\n");
            log.append("[授权] DF / GhostLock 场景 Root 直接授予倾城；本地 KSU 场景由管理器授权；倾城只刷入 KMI 匹配的 kernelsu.ko，不创建另一套提权链。\n");
            r = LkmPatchEngine.patchWithKsuKo(c, image, partition, kernelRelease);
        } else {
            log.append("[路线] 无精确 KMI 匹配，改用通用 Boot 内核注入（不加载不匹配 .ko）\n");
            log.append("[授权] 使用当前配置的 SuperKey（与 KPM 控制链同源；未配置时为内置默认值）。\n");
            r = patchBoot(c, image, superkey(c),
                    image == null ? "image" : image.getName(), partition);
        }
        log.append(r.log == null ? "" : r.log).append('\n');
        if (!r.ok || !validPatchedImage(image, r.output, partition, log)) {
            return fail(log, "KSU 类 LKM【增强综合版】未生成有效镜像，请查看上方注入器日志。");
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

    /** Boot-family magic: 8-byte ANDROID! or VNDRBOOT; read 16 bytes for tolerance. */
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

    /** Reject truncated/foreign output: partition-bound magic, size, ratio and SHA-256. */
    static boolean validPatchedImage(File src, File out, String partition, StringBuilder log) {
        if (out == null || !out.isFile()) {
            log.append("\n[失败] 修补未生成镜像文件。\n");
            return false;
        }
        if (!("boot".equals(partition) || "init_boot".equals(partition)
                || "vendor_boot".equals(partition))) {
            log.append("\n[失败] 目标分区未确认，已阻断输出校验。\n");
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
        String expected = "vendor_boot".equals(partition) ? "VNDRBOOT" : "ANDROID!";
        if (!magic.startsWith(expected)) {
            log.append("\n[失败] 输出文件魔数（")
                    .append(magic.isEmpty() ? "空" : magic)
                    .append("）与目标分区 ").append(partition)
                    .append(" 要求的 ").append(expected)
                    .append(" 不一致，已阻断，禁止刷入。\n");
            return false;
        }
        String hash = sha256(out);
        if (hash.isEmpty()) {
            log.append("\n[失败] 无法计算输出镜像 SHA-256，已阻断刷入。\n");
            return false;
        }
        // A "successful" injector that merely copied the source must not be reported as patched:
        // flashing an unchanged boot would leave Root absent while the UI claims "工作中".
        if (src != null && src.isFile()) {
            String sourceHash = sha256(src);
            if (!sourceHash.isEmpty() && sourceHash.equals(hash)) {
                log.append("\n[失败] 输出镜像与源镜像 SHA-256 相同，注入器未实际改动镜像，"
                        + "已阻断刷入。\n");
                return false;
            }
        }
        log.append("[校验] 镜像魔数 ").append(magic).append("，大小 ")
                .append(out.length()).append(" 字节\n");
        log.append("[校验] SHA-256 ").append(hash).append('\n');
        return true;
    }

    private static final String BINDING_SUFFIX = ".qc-binding";

    /** boot / init_boot carry ANDROID!; only vendor_boot carries VNDRBOOT. */
    static boolean magicMatchesPartition(File image, String partition) {
        String magic = bootMagic(image);
        if ("vendor_boot".equals(partition)) return magic.startsWith("VNDRBOOT");
        if ("boot".equals(partition) || "init_boot".equals(partition)) {
            return magic.startsWith("ANDROID!");
        }
        return false;
    }

    /**
     * Bind a generated image to its partition and content hash. Failure is fatal: an image with
     * no binding cannot prove which partition it belongs to (boot/init_boot share ANDROID!), so
     * it must never reach the flash path.
     */
    static boolean writeBinding(File image, File source, String partition) {
        if (image == null || !image.isFile() || !magicMatchesPartition(image, partition)) return false;
        File f = new File(image.getAbsolutePath() + BINDING_SUFFIX);
        StringBuilder text = new StringBuilder();
        text.append("partition=").append(partition).append('\n');
        text.append("image_sha256=").append(sha256(image)).append('\n');
        text.append("source_sha256=").append(source == null ? "" : sha256(source)).append('\n');
        File tmp = new File(f.getAbsolutePath() + ".tmp");
        try {
            FileOutputStream out = new FileOutputStream(tmp);
            try {
                out.write(text.toString().getBytes("UTF-8"));
                out.flush();
            } finally {
                out.close();
            }
            if (!tmp.renameTo(f)) return false;
            return f.isFile() && f.length() > 0;
        } catch (Exception e) {
            tmp.delete();
            return false;
        }
    }

    /** @return null only when the binding exists and agrees; missing/corrupt binding is a hard error. */
    static String bindingError(File image, String partition) {
        if (image == null) return "镜像不存在";
        File f = new File(image.getAbsolutePath() + BINDING_SUFFIX);
        if (!f.isFile() || f.length() == 0) {
            return "镜像缺少倾城修补绑定，无法确认目标分区（boot / init_boot 魔数相同），"
                    + "禁止刷入；外部镜像请用 fastboot 自行刷写。";
        }
        String boundPart = "";
        String boundHash = "";
        try {
            BufferedReader br = new BufferedReader(
                    new InputStreamReader(new FileInputStream(f), "UTF-8"));
            try {
                String line;
                while ((line = br.readLine()) != null) {
                    if (line.startsWith("partition=")) boundPart = line.substring(10).trim();
                    else if (line.startsWith("image_sha256=")) {
                        boundHash = line.substring(13).trim();
                    }
                }
            } finally {
                br.close();
            }
        } catch (Exception e) {
            return "读取修补绑定失败：" + e.getMessage();
        }
        if (boundPart.isEmpty()) return "修补绑定文件损坏，禁止刷入";
        if (!boundPart.equals(partition)) {
            return "该镜像修补时绑定分区 " + boundPart + "，当前选择的是 " + partition
                    + "，禁止刷到别的分区。";
        }
        if (boundHash.isEmpty()) return "修补绑定缺少镜像 SHA-256，禁止刷入";
        if (!boundHash.equals(sha256(image))) {
            return "镜像内容与修补时不一致（SHA-256 变化），禁止刷入。";
        }
        return null;
    }

    /**
     * UI gate for choosing a source image (first patch OR later flash): magic and trustworthy
     * filename only. A freshly picked stock image has no binding by design; the binding is a
     * flash-side gate checked by {@link FlashManager#flash} after a generated image exists.
     */
    static String imagePartitionError(File image, String sourceName, String partition) {
        if (image == null || !image.isFile()) return "镜像不存在";
        String magic = bootMagic(image);
        String expected = "vendor_boot".equals(partition) ? "VNDRBOOT" : "ANDROID!";
        if (!("boot".equals(partition) || "init_boot".equals(partition)
                || "vendor_boot".equals(partition))) return "目标分区未确认";
        if (!magic.startsWith(expected)) {
            return "镜像魔数 " + (magic.isEmpty() ? "空" : magic) + " 与分区 " + partition
                    + "（要求 " + expected + "）不一致，禁止刷入。";
        }
        String guessed = LkmPatchEngine.guessPartition(sourceName);
        if (guessed != null && !guessed.equals(partition)) {
            return "镜像文件名指向 " + guessed + "，不能刷到 " + partition + "。";
        }
        return null;
    }

    /**
     * Build a KSU-style module carrying the exact KMI kernelsu.ko. This helper is not exposed in
     * the UI; the normal install path uses ksud boot-patch directly.
     */
    static Result buildLkmModule(Context c, String kernelRelease) {
        StringBuilder log = new StringBuilder();
        String ko = matchKo(kernelRelease);
        if (ko == null) {
            return fail(log, "内核版本未知或没有精确匹配的 KSU kernelsu.ko（内核："
                    + (kernelRelease == null ? "未知" : kernelRelease)
                    + "）。为避免加载错误模块，已阻断 LKM 路线；请改用 Boot 修补。");
        }
        synchronized (WORK_LOCK) {
        File w = workDir(c);
        try {
            File koFile = new File(w, ko);
            extract(c, "patch/kernelsu/" + ko, koFile);
            if (!LkmPatchEngine.validKo(koFile, ko)) {
                return fail(log, "KSU 内核模块 SHA-256 与内置资产不一致，已阻断，禁止打包刷入。");
            }
            File out = new File(w, "qingcheng_ksu_lkm.zip");
            writeLkmZip(out, ko, koFile, kernelRelease);

            log.append("KMI 精确匹配：").append(KernelCompat.kmi(kernelRelease)).append('\n');
            log.append("内核：").append(kernelRelease == null ? "未知" : kernelRelease).append('\n');
            log.append("模块：").append(ko).append('\n');
            log.append("\n[完成] KSU 类 LKM 模块：").append(out.getAbsolutePath()).append('\n');
            log.append("DF / GhostLock 场景加载与 Root 授权直接归倾城；本地 KSU 场景由管理器负责；倾城不创建另一套提权链。\n");
            return new Result(true, log.toString(), out);
        } catch (Exception e) {
            return fail(log, "异常：" + e.getMessage());
        }
        }
    }

    private static void writeLkmZip(File out, String ko, File koFile, String kernel) throws IOException {
        final String id = "qingcheng_ksu_lkm";
        ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(out));
        try {
            put(zos, "module.prop",
                    "id=" + id + "\n"
                            + "name=倾城 KSU 类内核补丁 (LKM)\n"
                            + "version=1.0\n"
                            + "versionCode=1\n"
                            + "author=Qingcheng\n"
                            + "description=KMI-matched KernelSU-Next LKM for kernel "
                            + (kernel == null ? "unknown" : kernel) + "\n");
            put(zos, "README.txt",
                    "KSU-class LKM【增强综合版】\n"
                            + "Module: " + ko + "\n"
                            + "Load and authorize with KernelSU Next manager.\n"
                            + "Qingcheng does not create a separate root chain.\n");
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

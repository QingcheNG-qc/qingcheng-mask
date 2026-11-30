package com.qingcheng.mask;

import android.content.Context;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Runtime LKM loading, modelled on KernelSU's documented `ksud insmod <path>` flow.
 *
 * This is deliberately narrower than a boot image patch: it does not swap kernels or pretend an
 * arbitrary .ko is safe. It asks the CURRENT su session's ksud (or the bundled ARM64 ksud) to load
 * the file, then requires a clean pre-load baseline plus a /proc/modules readback and a zero exit
 * code before saying anything is loaded. An already-loaded module or a nonzero rc stays UNVERIFIED.
 */
final class KoLoadManager {

    static final class Result {
        final boolean ok;
        final boolean verified;
        final String message;

        Result(boolean ok, boolean verified, String message) {
            this.ok = ok;
            this.verified = verified;
            this.message = message == null ? "" : message;
        }
    }

    private static final long MAX_KO = 64L * 1024 * 1024;
    private static final long TIMEOUT = 45000L;

    private KoLoadManager() {
    }

    /** The user-controlled SAF filename is never interpolated into shell commands. */
    static String safeModuleName(File f) {
        if (f == null) return "qcmodule";
        String raw = f.getName();
        int dot = raw.lastIndexOf('.');
        if (dot > 0) raw = raw.substring(0, dot);
        StringBuilder sb = new StringBuilder("qcmod_");
        for (int i = 0; i < raw.length() && sb.length() < 48; i++) {
            char ch = raw.charAt(i);
            if ((ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z')
                    || (ch >= '0' && ch <= '9') || ch == '_' || ch == '-') {
                sb.append(ch);
            } else {
                sb.append('_');
            }
        }
        if (sb.length() <= "qcmod_".length()) sb.append("ko");
        return sb.toString();
    }

    static Result load(Context c, RootManager.Info info, File src) {
        if (c == null || info == null || !info.granted) {
            return new Result(false, false, "请先授予 Root 权限，笨蛋。");
        }
        if (StealthManager.isStealth(c)) {
            return new Result(false, false, "伪装模式下不下发内核命令，笨蛋。");
        }
        if (src == null || !src.isFile()) return new Result(false, false, "找不到选中的 .ko 文件。");
        if (!src.getName().toLowerCase(Locale.ROOT).endsWith(".ko")) {
            return new Result(false, false, "只接受 .ko 内核模块文件。");
        }
        if (src.length() <= 0 || src.length() > MAX_KO) {
            return new Result(false, false, ".ko 文件为空或超过 64 MB 上限，已拒绝。");
        }
        Shell.Result uid = Shell.run("id -u", 6000L);
        if (!Shell.uidOk(uid)) return new Result(false, false, "su 授权已失效，无法加载 .ko。");

        List<String> bins = candidates(c, info);
        if (bins.isEmpty()) return new Result(false, false, "本次 su 会话和 App 内置目录都没有可用的 ksud。");

        String name = safeModuleName(src);
        String dst = "/data/local/tmp/" + name + "_" + System.nanoTime() + ".ko";
        Result last = new Result(false, false, "ksud insmod 未返回可验证结果。");
        for (String bin : bins) {
            String cmd = ""
                    + "BIN=" + Shell.quote(bin) + "\n"
                    + "SRC=" + Shell.quote(src.getAbsolutePath()) + "\n"
                    + "DST=" + Shell.quote(dst) + "\n"
                    + "MOD=" + Shell.quote(name) + "\n"
                    + "trap 'rm -f \"$DST\"' EXIT\n"
                    + "rm -f \"$DST\"\n"
                    + "cat \"$SRC\" > \"$DST\" || { echo '@@COPY=0'; exit 1; }\n"
                    + "chmod 0644 \"$DST\" || { echo '@@COPY=0'; exit 1; }\n"
                    + "MOD2=$(modinfo -F name \"$DST\" 2>/dev/null | head -n 1 | tr -cd '[:alnum:]_-')\n"
                    + "MODN=$(printf '%s' \"$MOD\" | tr '-' '_')\n"
                    + "MOD2N=$(printf '%s' \"$MOD2\" | tr '-' '_')\n"
                    + "echo \"@@MODNAME=$MOD2\"\n"
                    + "echo '@@PRE_BEGIN'\n"
                    + "for m in \"$MOD\" \"$MOD2\" \"$MODN\" \"$MOD2N\"; do\n"
                    + "  [ -z \"$m\" ] && continue\n"
                    + "  grep -i -E \"^${m}([[:space:]]|$)\" /proc/modules 2>/dev/null | head -n 1\n"
                    + "  lsmod 2>/dev/null | grep -i -E \"^${m}([[:space:]]|$)\" | head -n 1\n"
                    + "done\n"
                    + "echo '@@PRE_END'\n"
                    + "echo '@@INSMOD_BEGIN'\n"
                    + "\"$BIN\" insmod \"$DST\" 2>&1\n"
                    + "echo \"@@INSMOD_RC=$?\"\n"
                    + "echo '@@PROC_BEGIN'\n"
                    + "for m in \"$MOD\" \"$MOD2\" \"$MODN\" \"$MOD2N\"; do\n"
                    + "  [ -z \"$m\" ] && continue\n"
                    + "  grep -i -E \"^${m}([[:space:]]|$)\" /proc/modules 2>/dev/null | head -n 1\n"
                    + "  lsmod 2>/dev/null | grep -i -E \"^${m}([[:space:]]|$)\" | head -n 1\n"
                    + "done\n"
                    + "echo '@@PROC_END'\n";
            Shell.Result r = Shell.run(cmd, TIMEOUT);
            String out = r.out == null ? "" : r.out;
            String pre = RootManager.section(out, "@@PRE_BEGIN");
            String proc = RootManager.section(out, "@@PROC_BEGIN");
            List<String> names = new ArrayList<String>();
            addName(names, name);
            addName(names, markedValue(out, "@@MODNAME="));
            boolean preSeen = moduleSeen(pre, names);
            boolean readback = moduleSeen(proc, names);
            boolean rc0 = out.contains("@@INSMOD_RC=0");
            String detail = clean(out);
            if (preSeen) {
                last = new Result(false, false, "模块名 " + joinNames(names)
                        + " 在加载前已经存在于 /proc/modules；本次没有新加载 .ko，也不会把它算作生效。");
                break;
            }
            if (readback && rc0) {
                return new Result(true, true, "ksud insmod 已完成，/proc/modules 在加载前为空、加载后回读到 "
                        + joinNames(names) + "。模块是否改变内核行为由模块本身决定，本小姐不替它打包票。");
            }
            if (readback) {
                last = new Result(false, false, "/proc/modules 回读到 " + joinNames(names)
                        + "，但 ksud insmod 没有返回 0；不判定为本次调用加载。" + (detail.isEmpty() ? "" : "\n" + detail));
                break;
            }
            if (rc0) {
                last = new Result(false, false, "ksud insmod 返回 0，但 /proc/modules 没有回读到 "
                        + joinNames(names) + "；未判定生效。" + (detail.isEmpty() ? "" : "\n" + detail));
                // Some ksud builds report success but ignore `insmod`; try the other binary too.
                continue;
            }
            last = new Result(false, false, "ksud insmod 失败或未回读。" + (detail.isEmpty()
                    ? "" : "\n" + detail));
        }
        return last;
    }

    private static List<String> candidates(Context c, RootManager.Info info) {
        Set<String> seen = new LinkedHashSet<String>();
        if (info != null) {
            addBinary(seen, info.ksudExec);
            addBinary(seen, info.ksudPath);
        }
        if (c != null) {
            addBinary(seen, new File(c.getApplicationInfo().nativeLibraryDir,
                    "libksud.so").getAbsolutePath());
        }
        return new ArrayList<String>(seen);
    }

    private static void addBinary(Set<String> seen, String bin) {
        if (bin == null || bin.trim().isEmpty() || !seen.add(bin.trim())) return;
        Shell.Result r = Shell.run(Shell.quote(bin.trim()) + " -V", 8000L);
        if (!r.ok()) seen.remove(bin.trim());
    }

    /** Kernel /proc/modules often replaces '-' with '_'; match both spellings. */
    private static void addName(List<String> names, String raw) {
        if (names == null || raw == null) return;
        String n = raw.trim();
        if (n.isEmpty()) return;
        if (!names.contains(n)) names.add(n);
        String normalized = n.replace('-', '_');
        if (!names.contains(normalized)) names.add(normalized);
    }

    private static boolean moduleSeen(String procOut, List<String> names) {
        if (procOut == null || names == null) return false;
        for (String line : procOut.split("\\n")) {
            String s = line.trim();
            if (s.isEmpty() || s.startsWith("@@")) continue;
            String[] parts = s.split("\\s+");
            if (parts.length == 0) continue;
            for (String name : names) {
                if (parts[0].equalsIgnoreCase(name)) return true;
            }
        }
        return false;
    }

    private static String markedValue(String out, String marker) {
        if (out == null) return "";
        for (String line : out.split("\\n")) {
            String s = line.trim();
            if (s.startsWith(marker)) {
                String v = s.substring(marker.length()).trim();
                StringBuilder clean = new StringBuilder();
                for (int i = 0; i < v.length() && clean.length() < 64; i++) {
                    char ch = v.charAt(i);
                    if ((ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z')
                            || (ch >= '0' && ch <= '9') || ch == '_' || ch == '-') {
                        clean.append(ch);
                    } else {
                        break;
                    }
                }
                return clean.toString();
            }
        }
        return "";
    }

    private static String joinNames(List<String> names) {
        StringBuilder sb = new StringBuilder();
        if (names != null) {
            for (String n : names) {
                if (n == null || n.isEmpty()) continue;
                if (sb.length() > 0) sb.append(" / ");
                sb.append(n);
            }
        }
        return sb.length() == 0 ? "模块名" : sb.toString();
    }

    private static String clean(String out) {
        String s = out.replace("@@INSMOD_BEGIN", "").replace("@@PRE_BEGIN", "")
                .replace("@@PRE_END", "").replace("@@PROC_BEGIN", "")
                .replace("@@PROC_END", "").trim();
        // Internal markers such as @@MODNAME=, @@INSMOD_RC= and @@COPY=0 are protocol data,
        // not user diagnostics. Drop every marker line before showing shell output.
        StringBuilder visible = new StringBuilder();
        for (String line : s.split("\\n")) {
            if (line.trim().startsWith("@@")) continue;
            if (visible.length() > 0) visible.append('\n');
            visible.append(line);
        }
        s = visible.toString().trim();
        if (s.length() > 900) s = s.substring(0, 900) + "…";
        return s;
    }
}

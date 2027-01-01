package com.qingcheng.mask;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * KSU-family per-app Root grant, modelled on the KernelSU Superuser sheet.
 *
 * KernelSU does NOT expose an "allowlist add" CLI: the allowlist is kernel state and its profile
 * ABI is versioned. KernelSU-Next >= 3.4 exposes `ksud profile get <pkg>` / `ksud profile set -`
 * (JSON) which is the supported userspace path. We therefore feature-detect that command in the
 * CURRENT su session, edit only the JSON fields we understand, and read the profile back before
 * reporting success. If the backend lacks it, we fail closed and point the user to the manager.
 */
final class KsuGrantManager {

    static final class App {
        final String pkg;
        final String label;
        boolean stored;
        boolean allowed;
        boolean excluded;
        int uid;
        boolean readable;

        App(String pkg, String label) {
            this.pkg = pkg;
            this.label = label;
        }
    }

    static final class Result {
        final boolean ok;
        final String message;

        Result(boolean ok, String message) {
            this.ok = ok;
            this.message = message == null ? "" : message;
        }
    }

    private static final Pattern PKG = Pattern.compile("^[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+$");

    private KsuGrantManager() {
    }

    /** Only a live KSU su session may be changed; a stale ksud file is never enough. */
    static boolean reachable(RootManager.Info info) {
        return info != null && info.granted && info.isKsu() && !binary(info).isEmpty();
    }

    /** True only when this backend actually answers the JSON profile commands. */
    static boolean supported(RootManager.Info info) {
        String bin = binary(info);
        if (bin.isEmpty() || info == null || !info.granted || !info.isKsu()) return false;
        String out = profile(bin, info, "com.qingcheng.mask");
        if (out == null || out.trim().isEmpty()) return false;
        try {
            // ksud profile shape varies by version. `non_root` is a per-app state: a
            // root-granted app carries `root` instead, so requiring `non_root` here
            // misclassifies our own root-granted profile as "backend unsupported".
            return parseProfile(out).has("allow_su");
        } catch (Exception e) {
            return false;
        }
    }

    private static String binary(RootManager.Info info) {
        if (info == null) return "";
        String candidate = info.ksudExec;
        if (candidate == null || candidate.isEmpty()) candidate = info.ksudPath;
        if (candidate != null && !candidate.isEmpty()) {
            Shell.Result r = Shell.run(Shell.quote(candidate) + " -V", 8000L);
            if (r.ok()) return candidate;
        }
        Shell.Result r = Shell.run("command -v ksud 2>/dev/null", 8000L);
        String found = RootManager.firstLine(r.out);
        if (found.contains("/")) return found;
        return "";
    }

    /** Read one profile. A failed command returns an empty string, never a fabricated grant. */
    /** Some ksud builds prepend log lines; only the outermost JSON object is authoritative. */
    private static JSONObject parseProfile(String raw) throws Exception {
        if (raw == null) throw new Exception("空 profile");
        int first = raw.indexOf('{');
        int last = raw.lastIndexOf('}');
        if (first < 0 || last <= first) throw new Exception("profile 中没有 JSON 对象");
        return new JSONObject(raw.substring(first, last + 1));
    }

    private static String profile(String bin, RootManager.Info info, String pkg) {
        if (!validPackage(pkg)) return "";
        Shell.Result r = Shell.run(Shell.quote(bin) + " profile get " + Shell.quote(pkg)
                + " 2>/dev/null", 15000L);
        String out = r.out == null ? "" : r.out.trim();
        if (!r.ok() || out.startsWith("TIMEOUT") || out.startsWith("EXEC_ERROR")) return "";
        return out;
    }

    static List<App> list(Context c, RootManager.Info info) {
        List<App> out = new ArrayList<>();
        if (c == null || !reachable(info)) return out;
        PackageManager pm = c.getPackageManager();
        for (ApplicationInfo ai : pm.getInstalledApplications(0)) {
            if (ai == null || ai.packageName == null) continue;
            if ((ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0) continue;
            // Never offer to revoke the app that is driving this session: that is a lockout.
            if (ai.packageName.equals(c.getPackageName())) continue;
            if (!validPackage(ai.packageName)) continue;
            CharSequence label = ai.loadLabel(pm);
            out.add(new App(ai.packageName, label == null ? ai.packageName : label.toString()));
        }
        String bin = binary(info);
        if (bin.isEmpty()) return out;
        for (int start = 0; start < out.size(); start += 20) {
            int end = Math.min(start + 20, out.size());
            StringBuilder cmd = new StringBuilder("BIN=").append(Shell.quote(bin)).append('\n');
            for (int i = start; i < end; i++) {
                cmd.append("echo 'QC_APP|").append(out.get(i).pkg).append("'\n");
                // tr removes newlines but does not append one; without the trailing echo the next
                // QC_APP marker is glued onto this JSON line and every later app is skipped.
                cmd.append("\"$BIN\" profile get '").append(out.get(i).pkg)
                        .append("' 2>/dev/null | tr '\\n' ' '; echo\n");
            }
            Shell.Result r = Shell.run(cmd.toString(), 25000L);
            if (!r.ok() || r.out == null) continue;
            String pending = null;
            for (String line : r.out.split("\\n")) {
                if (line.startsWith("QC_APP|")) {
                    pending = line.substring("QC_APP|".length()).trim();
                    continue;
                }
                if (pending == null || line.trim().isEmpty()) continue;
                App app = find(out, pending);
                pending = null;
                if (app == null) continue;
                try {
                    JSONObject o = parseProfile(line);
                    app.readable = true;
                    app.stored = o.optBoolean("stored", false);
                    app.allowed = o.optBoolean("allow_su", false);
                    app.excluded = isExcluded(o);
                    app.uid = o.optInt("uid", -1);
                } catch (Exception ignored) {
                    // Unreadable stays "unknown"; never paint an unknown profile as revoked.
                }
            }
        }
        return out;
    }

    private static App find(List<App> apps, String pkg) {
        for (App a : apps) if (a.pkg.equals(pkg)) return a;
        return null;
    }

    /** Grant or revoke one installed package and verify the kernel profile after the write. */
    static Result setGrant(Context c, RootManager.Info info, String pkg, boolean allow) {
        if (c == null || !reachable(info)) {
            return new Result(false, "当前不是可用的 KernelSU 会话，本小姐不能改授权。");
        }
        if (!validPackage(pkg)) return new Result(false, "包名不合法，拒绝下发。");
        String bin = binary(info);
        if (bin.isEmpty()) return new Result(false, "没有找到本次会话可用的 ksud。");
        String current = profile(bin, info, pkg);
        if (current.isEmpty()) {
            return new Result(false, "当前 KSU 后端不支持 profile JSON 命令（需要 KernelSU-Next 3.4+ / SukiSU 同等实现）。"
                    + "请在原生管理器授权，本小姐不会手写二进制 allowlist。");
        }
        JSONObject target;
        try {
            target = parseProfile(current);
        } catch (Exception e) {
            return new Result(false, "读取到的 App Profile 不是合法 JSON，已停止写入。");
        }
        if (allow) {
            JSONObject root = target.optJSONObject("root");
            if (root == null) {
                root = new JSONObject();
                try {
                    root.put("use_default", true);
                    root.put("uid", 0);
                    root.put("gid", 0);
                    root.put("groups", new JSONArray());
                    root.put("capabilities", new JSONArray());
                    root.put("selinux_domain", "u:r:ksu:s0");
                    root.put("namespace", "inherited");
                    root.put("flags", new JSONArray());
                } catch (Exception ignored) {
                }
            }
            try {
                target.put("allow_su", true);
                target.put("root", root);
                target.remove("non_root");
            } catch (Exception ignored) {
            }
        } else {
            JSONObject nonRoot = new JSONObject();
            try {
                nonRoot.put("use_default", true);
                // When the user asks for KSU modules to stay open, revoked apps must follow the
                // global umount_modules=0 default instead of gaining a per-app hide override.
                if (!HideManager.ksuModulesOpen(c)) nonRoot.put("umount_modules", true);
                target.put("allow_su", false);
                target.put("non_root", nonRoot);
                target.remove("root");
            } catch (Exception ignored) {
            }
        }
        String json = target.toString();
        // A quoted here-doc keeps JSON (all double quotes) out of shell parsing; nothing from the
        // package name is interpolated into the document.
        String cmd = "BIN=" + Shell.quote(bin) + "\n"
                + "\"$BIN\" profile set - <<'QC_PROFILE_JSON'\n"
                + json + "\n"
                + "QC_PROFILE_JSON\n"
                + "RC=$?\n"
                + "echo \"QC_SET_RC=$RC\"\n"
                + "if [ \"$RC\" -eq 0 ]; then \"$BIN\" profile get " + Shell.quote(pkg)
                + " 2>/dev/null | tr '\\n' ' '; fi\n";
        Shell.Result r = Shell.run(cmd, 20000L);
        String out = r.out == null ? "" : r.out;
        boolean wrote = out.contains("QC_SET_RC=0");
        boolean verified = false;
        if (wrote) {
            String read = profile(bin, info, pkg);
            try {
                verified = parseProfile(read).optBoolean("allow_su", !allow) == allow;
            } catch (Exception ignored) {
            }
        }
        if (!wrote || !verified) {
            return new Result(false, "下发或回读失败：" + (out.trim().isEmpty()
                    ? "ksud 无输出" : out.trim().replace('\n', ' ')));
        }
        return new Result(true, (allow ? "已授权 " : "已撤销 ") + pkg
                + "（ksud profile 回读一致；下次启动 su 时生效）");
    }

    /** Explicit opt-out from module unmounting, exactly the KSU exclusion-list field. */
    private static boolean isExcluded(JSONObject profile) {
        if (profile == null) return false;
        JSONObject nr = profile.optJSONObject("non_root");
        if (nr == null || !nr.has("umount_modules")) return false;
        // use_default=true means the backend uses global policy, not an explicit user exclusion.
        if (nr.optBoolean("use_default", true)) return false;
        return !nr.optBoolean("umount_modules", true);
    }

    /**
     * Add/remove one app from the KSU-style exclusion list. An excluded app is kept NON-root but
     * gets an explicit `non_root.umount_modules=false`, so global module unmounting skips it.
     * Root-granted apps are refused: changing those here could silently revoke a working grant.
     * Every write is followed by a profile readback; no binary allowlist is ever touched.
     */
    static Result setExclusion(Context c, RootManager.Info info, String pkg, boolean exclude) {
        if (c == null || !reachable(info)) {
            return new Result(false, "当前不是可用的 KernelSU 会话，本小姐不能改排除列表。");
        }
        if (!validPackage(pkg)) return new Result(false, "包名不合法，拒绝下发。");
        if (pkg.equals(c.getPackageName())) return new Result(false, "不能把倾城自己加入排除列表。");
        String bin = binary(info);
        if (bin.isEmpty()) return new Result(false, "没有找到本次会话可用的 ksud。");
        String current = profile(bin, info, pkg);
        if (current.isEmpty()) {
            return new Result(false, "当前 KSU 后端不支持 profile JSON 命令（需要 KernelSU-Next 3.4+ / SukiSU 同等实现）。");
        }
        JSONObject target;
        try {
            target = parseProfile(current);
        } catch (Exception e) {
            return new Result(false, "读取到的 App Profile 不是合法 JSON，已停止写入。");
        }
        if (target.optBoolean("allow_su", false)) {
            return new Result(false, "该 App 已授权 Root；请先撤销授权，再来设置排除。");
        }
        JSONObject nr = target.optJSONObject("non_root");
        if (nr == null) nr = new JSONObject();
        try {
            if (exclude) {
                nr.put("use_default", false);
                nr.put("umount_modules", false);
            } else {
                nr.put("use_default", true);
                nr.remove("umount_modules");
            }
            target.put("allow_su", false);
            target.put("non_root", nr);
            target.remove("root");
        } catch (Exception ignored) {
        }
        String cmd = "BIN=" + Shell.quote(bin) + "\n"
                + "\"$BIN\" profile set - <<'QC_EXCLUDE_JSON'\n"
                + target.toString() + "\n"
                + "QC_EXCLUDE_JSON\n"
                + "echo \"QC_SET_RC=$?\"\n";
        Shell.Result r = Shell.run(cmd, 20000L);
        String out = r.out == null ? "" : r.out;
        if (!out.contains("QC_SET_RC=0")) {
            return new Result(false, "下发失败：" + (out.trim().isEmpty() ? "ksud 无输出" : out.trim().replace('\n', ' ')));
        }
        String back = profile(bin, info, pkg);
        boolean verified = false;
        try {
            JSONObject read = parseProfile(back);
            verified = !read.optBoolean("allow_su", true) && isExcluded(read) == exclude;
        } catch (Exception ignored) {
        }
        if (!verified) {
            return new Result(false, "回读与请求不一致，已停止；请到原生管理器确认 profile 状态。");
        }
        return new Result(true, (exclude ? "已排除 " : "已取消排除 ") + pkg
                + "（ksud profile 回读一致；仅影响模块卸载视图）");
    }

    /**
     * LKM hardening: force `umount_modules` on every installed detector's non-root profile so a
     * module-mounted Root cannot be seen from those UIDs even when the global kernel feature is
     * off. Root-granted apps are left alone. Returns honest readback counts, not a promise.
     */
    static String hardenDetectors(Context c, RootManager.Info info) {
        if (c == null || !reachable(info) || !supported(info)) {
            return "KSU profile 不可用，跳过 LKM 逐 App 隐藏增强（未改变任何授权）。";
        }
        if (HideManager.ksuModulesOpen(c)) {
            return "当前设置要求 KSU 模块挂载打开，未下发 umount_modules=true；"
                    + "如需逐 App 隐藏模块视图，请先在设置页关闭「KSU 模块挂载（打开）」。";
        }
        List<String> targets = new ArrayList<>();
        for (String p : DetectCatalog.allPackages(c)) {
            if (p != null && validPackage(p) && !p.equals(c.getPackageName()) && !targets.contains(p)) {
                targets.add(p);
            }
        }
        for (String p : DetectCatalog.HIDE_MANAGERS) {
            if (validPackage(p) && !p.equals(c.getPackageName()) && !targets.contains(p)) targets.add(p);
        }
        if (targets.isEmpty()) return "没有可下发的检测 App 目标，跳过 LKM 逐 App 隐藏增强。";
        String bin = binary(info);
        List<String> need = new ArrayList<>();
        for (int start = 0; start < targets.size(); start += 20) {
            int end = Math.min(start + 20, targets.size());
            StringBuilder cmd = new StringBuilder("BIN=").append(Shell.quote(bin)).append('\n');
            for (int i = start; i < end; i++) {
                cmd.append("echo 'QC_APP|").append(targets.get(i)).append("'\n");
                cmd.append("\"$BIN\" profile get '").append(targets.get(i))
                        .append("' 2>/dev/null | tr '\\n' ' '; echo\n");
            }
            Shell.Result r = Shell.run(cmd.toString(), 25000L);
            if (r.out == null) continue;
            String pending = null;
            for (String line : r.out.split("\\n")) {
                if (line.startsWith("QC_APP|")) {
                    pending = line.substring("QC_APP|".length()).trim();
                    continue;
                }
                if (pending == null || line.trim().isEmpty()) continue;
                String pkg = pending;
                pending = null;
                try {
                    JSONObject o = parseProfile(line);
                    if (o.optBoolean("allow_su", false)) continue; // never strip existing grants
                    JSONObject nr = o.optJSONObject("non_root");
                    // An explicit non-default umount_modules=false is the user's KSU exclusion
                    // choice; do not silently overwrite it with the hardening batch. Profiles that
                    // still use backend default policy are not exclusions and may be hardened.
                    if (isExcluded(o)) continue;
                    if (nr != null && nr.optBoolean("umount_modules", false)) continue;
                    need.add(pkg);
                } catch (Exception ignored) {
                }
            }
        }
        if (need.isEmpty()) return "检测 App 的 non_root profile 已全部要求 umount_modules，无需重复下发。";
        StringBuilder cmd = new StringBuilder("BIN=").append(Shell.quote(bin))
                .append("\nQC_FAIL=0\n");
        for (int i = 0; i < need.size(); i++) {
            String pkg = need.get(i);
            JSONObject nr = new JSONObject();
            JSONObject p = new JSONObject();
            try {
                nr.put("use_default", false);
                nr.put("umount_modules", true);
                p.put("allow_su", false);
                p.put("non_root", nr);
                p.put("key", pkg);
            } catch (Exception ignored) {
            }
            // Write, then READ BACK from the kernel profile. A here-doc keeps JSON double quotes
            // out of shell parsing; pkg already passed validPackage() (no quotes/metacharacters).
            cmd.append("\"$BIN\" profile set - <<'QC_PROFILE_").append(i).append("'\n")
                    .append(p.toString()).append("\nQC_PROFILE_").append(i).append("'\n")
                    .append("SET_RC=$?\n")
                    .append("BACK=$(\"$BIN\" profile get '").append(pkg)
                    .append("' 2>/dev/null | tr '\\n' ' ')\n")
                    .append("VERIFIED=0\n")
                    .append("if [ \"$SET_RC\" -eq 0 ] && printf '%s' \"$BACK\" "
                            + "| grep -Eq '\"allow_su\"[[:space:]]*:[[:space:]]*false' "
                            + "&& printf '%s' \"$BACK\" "
                            + "| grep -Eq '\"umount_modules\"[[:space:]]*:[[:space:]]*true'; "
                            + "then VERIFIED=1; fi\n")
                    .append("[ \"$VERIFIED\" -eq 1 ] || QC_FAIL=$((QC_FAIL+1))\n")
                    .append("echo \"QC_VERIFY|").append(pkg).append("|$VERIFIED\"\n");
        }
        Shell.Result r = Shell.run(cmd.toString(), 45000L);
        String out = r.out == null ? "" : r.out;
        int verifiedCount = 0;
        StringBuilder failedPkgs = new StringBuilder();
        for (String line : out.split("\\n")) {
            if (!line.startsWith("QC_VERIFY|")) continue;
            String[] parts = line.split("\\|");
            if (parts.length < 3) continue;
            if ("1".equals(parts[2].trim())) verifiedCount++;
            else if (failedPkgs.length() < 160) {
                if (failedPkgs.length() > 0) failedPkgs.append(", ");
                failedPkgs.append(parts[1]);
            }
        }
        return "LKM 逐 App 隐藏增强：回读确认 " + verifiedCount + "/" + need.size()
                + " 个 non_root profile 为 umount_modules=true / allow_su=false"
                + (failedPkgs.length() > 0 ? "；未确认：" + failedPkgs : "")
                + "。这是 profile 回读计数，不是检测视角的生效证明，请到隐藏状态页回读 mountinfo / su。";
    }

    private static boolean validPackage(String pkg) {
        return pkg != null && PKG.matcher(pkg).matches()
                && pkg.length() <= 128 && !pkg.toLowerCase(Locale.ROOT).contains("qc_profile");
    }
}

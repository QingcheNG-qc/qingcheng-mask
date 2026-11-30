package com.qingcheng.mask;

import android.content.Context;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.concurrent.atomic.AtomicBoolean;

/** Module scanning and actions through the active kernel backend. */
final class ModuleManager {

    static final class InstallResult {
        final boolean ok;
        final String log;
        final String backend;

        InstallResult(boolean ok, String log, String backend) {
            this.ok = ok;
            this.log = log;
            this.backend = backend;
        }
    }

    /** Offline compatibility report for a module zip. */
    static final class ZipInfo {
        boolean valid;
        String id = "";
        String name = "";
        String version = "";
        String requiredKmi = "";
        String warning = "";
        boolean kernelKo;
        boolean zygisk;
        boolean webroot;
        boolean action;
        boolean customize;
        /** Hard incompatibility: the three-step route must stop instead of installing it. */
        boolean blocking;
    }

    private static final Pattern KMI_PATTERN = Pattern.compile("android(1[0-9])-([0-9]+\\.[0-9]+)");
    private static final Pattern SAFE_ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]*");
    private static final Pattern MODULE_DIR = Pattern.compile("/data/adb/modules/[A-Za-z0-9][A-Za-z0-9._-]*");

    /** Distinct from an empty module list: a timeout/partial scan is UNVERIFIED. */
    private static boolean lastScanOk;

    static boolean lastScanOk() {
        return lastScanOk;
    }

    static ZipInfo inspect(File zip, RootManager.Info info) {
        ZipInfo out = new ZipInfo();
        if (zip == null || !zip.isFile()) {
            out.warning = "安装包不存在";
            return out;
        }
        ZipFile zf = null;
        try {
            zf = new ZipFile(zip);
            ZipEntry prop = zf.getEntry("module.prop");
            if (prop == null) {
                out.warning = "不是有效模块：缺少 module.prop";
                return out;
            }
            out.valid = true;
            BufferedReader reader = new BufferedReader(new InputStreamReader(zf.getInputStream(prop), "UTF-8"));
            String line;
            while ((line = reader.readLine()) != null) {
                int eq = line.indexOf('=');
                if (eq <= 0) continue;
                String k = line.substring(0, eq).trim();
                String v = line.substring(eq + 1).trim();
                if ("id".equals(k)) out.id = v;
                else if ("name".equals(k)) out.name = v;
                else if ("version".equals(k)) out.version = v;
            }
            reader.close();

            Enumeration<? extends ZipEntry> en = zf.entries();
            List<String> kmis = new ArrayList<>();
            while (en.hasMoreElements()) {
                ZipEntry e = en.nextElement();
                String name = e.getName();
                if (name.endsWith(".ko")) out.kernelKo = true;
                if (name.startsWith("zygisk/")) out.zygisk = true;
                if (name.startsWith("webroot/")) out.webroot = true;
                if ("action.sh".equals(name)) out.action = true;
                if ("customize.sh".equals(name)) out.customize = true;
                Matcher m = KMI_PATTERN.matcher(name);
                while (m.find()) {
                    String kmi = "android" + m.group(1) + "-" + m.group(2);
                    if (!kmis.contains(kmi)) kmis.add(kmi);
                }
            }
            if (!kmis.isEmpty()) {
                out.requiredKmi = kmis.get(0);
                boolean match = false;
                for (String k : kmis) {
                    if (KernelCompat.matches(k, info == null ? "" : info.kernelKmi)) {
                        match = true;
                        break;
                    }
                }
                if (!match) {
                    out.blocking = true;
                    out.warning = "模块面向 " + join(kmis) + "，当前内核 KMI 为 "
                            + (info == null ? "未知" : info.kernelKmi) + "，可能无法加载";
                }
            } else if (out.kernelKo) {
                out.warning = "包含 .ko 内核模块，必须由 KernelSU / APatch 匹配当前 KMI 后加载";
            }
            if (info != null && !info.kernelSupported && out.kernelKo) {
                out.blocking = true;
                out.warning = "当前内核 " + info.kernelShort + " 不是 5.x / 6.x，内核模块很可能不兼容";
            }
            if (out.webroot && info != null && info.isMagisk()) {
                out.warning = appendWarning(out.warning, "WebUI 模块通常需要 KernelSU / APatch 的 WebUI 支持");
            }
            if (out.zygisk && info != null && !info.granted) {
                out.warning = appendWarning(out.warning, "需要 Zygisk Next 或 Magisk 内置 Zygisk");
            }
            return out;
        } catch (Exception e) {
            out.warning = "读取模块包失败：" + e.getMessage();
            return out;
        } finally {
            if (zf != null) {
                try {
                    zf.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    private static String appendWarning(String a, String b) {
        if (a == null || a.isEmpty()) return b;
        return a + "；" + b;
    }

    private static String join(List<String> values) {
        StringBuilder sb = new StringBuilder();
        for (String v : values) {
            if (sb.length() > 0) sb.append(" / ");
            sb.append(v);
        }
        return sb.toString();
    }

    private ModuleManager() {
    }

    static List<ModuleInfo> scan() {
        List<ModuleInfo> list = new ArrayList<>();
        Shell.Result r = Shell.run(scanScript(), 30000L);
        // A timeout yields partial output; without the final marker it is not a state snapshot.
        lastScanOk = r.ok() && r.out != null && r.out.contains("@@SCAN_END");
        if (!lastScanOk) return list;

        String[] lines = r.out.split("\\n", -1);
        ModuleInfo cur = null;
        StringBuilder prop = null;
        boolean inProp = false;
        String propToken = null;
        for (String raw : lines) {
            String line = raw;
            if (cur == null) {
                if (line.equals("@@BEGIN")) {
                    cur = new ModuleInfo();
                    prop = new StringBuilder();
                    inProp = false;
                    propToken = null;
                }
                continue;
            }
            // Terminator is generated per shell with $$: module.prop cannot guess it and escape
            // into the protocol stream to forge FLAGS or extra @@BEGIN records.
            if (line.startsWith("@@PROP_TOKEN=")) {
                propToken = line.substring("@@PROP_TOKEN=".length());
                inProp = true;
                continue;
            }
            if (inProp) {
                if (propToken != null && line.equals(propToken)) inProp = false;
                else prop.append(line).append('\n');
                continue;
            }
            if (line.equals("@@END")) {
                if (validDir(cur.dir)) {
                    finish(cur, prop == null ? "" : prop.toString());
                    list.add(cur);
                }
                cur = null;
                prop = null;
            } else if (line.startsWith("DIR=")) {
                cur.dir = line.substring(4);
            } else if (line.startsWith("FLAGS=")) {
                String flags = line.substring(6);
                cur.disabled = flags.contains("D");
                cur.removePending = flags.contains("R");
                cur.updatePending = flags.contains("U");
                cur.webroot = flags.contains("W");
                cur.zygisk = flags.contains("Z");
                cur.action = flags.contains("A");
                cur.metamodule = flags.contains("M");
                cur.sepolicy = flags.contains("S");
                cur.systemProp = flags.contains("P");
            }
        }
        Collections.sort(list, new Comparator<ModuleInfo>() {
            @Override
            public int compare(ModuleInfo a, ModuleInfo b) {
                if (a.disabled != b.disabled) return a.disabled ? 1 : -1;
                return a.displayName().compareToIgnoreCase(b.displayName());
            }
        });
        return list;
    }

    private static void finish(ModuleInfo m, String propText) {
        for (String raw : propText.split("\\n")) {
            String line = raw.trim();
            int eq = line.indexOf('=');
            if (eq <= 0) continue;
            String key = line.substring(0, eq).trim();
            String value = line.substring(eq + 1).trim();
            if ("id".equals(key)) m.id = value;
            else if ("name".equals(key)) m.name = value;
            else if ("version".equals(key)) m.version = value;
            else if ("versionCode".equals(key)) m.versionCode = ModuleUpdateManager.parseInt(value);
            else if ("updateJson".equals(key)) m.updateJson = value;
            else if ("author".equals(key)) m.author = value;
            else if ("description".equals(key)) m.description = value;
            else if ("metamodule".equals(key) && ("1".equals(value) || "true".equalsIgnoreCase(value))) m.metamodule = true;
        }
        if (m.id == null || m.id.length() == 0) {
            String d = m.dir;
            int slash = d.lastIndexOf('/');
            m.id = slash >= 0 ? d.substring(slash + 1) : d;
        }
    }

    /** Only a single safe module id below /data/adb/modules may reach a root shell path. */
    private static boolean validDir(String dir) {
        return dir != null && MODULE_DIR.matcher(dir).matches();
    }

    static boolean setEnabled(ModuleInfo m, boolean enabled) {
        if (m == null || !validDir(m.dir)) return false;
        String cmd = enabled
                ? "rm -f " + Shell.quote(m.dir + "/disable")
                : "touch " + Shell.quote(m.dir + "/disable");
        Shell.Result r = Shell.run(cmd, 15000L);
        return r.ok();
    }

    static boolean markRemove(ModuleInfo m) {
        if (m == null || !validDir(m.dir)) return false;
        Shell.Result r = Shell.run("touch " + Shell.quote(m.dir + "/remove"), 15000L);
        return r.ok();
    }

    /** Best-effort rollback for a partially applied multi-module route. */
    static boolean markRemoveById(String id) {
        if (id == null || !SAFE_ID.matcher(id).matches()) return false;
        Shell.Result r = Shell.run("touch " + Shell.quote("/data/adb/modules/" + id + "/remove"), 15000L);
        return r.ok();
    }

    static Shell.Result runAction(ModuleInfo m) {
        if (m == null || !validDir(m.dir)) return new Shell.Result(-1, "模块目录无效");
        return Shell.run("cd " + Shell.quote(m.dir) + " && [ -f action.sh ] && sh action.sh", 120000L);
    }

    private static final AtomicBoolean INSTALL_BUSY = new AtomicBoolean(false);

    static InstallResult install(Context c, RootManager.Info info, File zip) {
        // Three callers (local ZIP, cloud ZIP, temp-root flow) can reach this at once;
        // two su install lines writing /data/adb/modules concurrently can roll back
        // each other's module. Serialize at the single point of truth.
        if (!INSTALL_BUSY.compareAndSet(false, true)) {
            return new InstallResult(false, "已有模块正在安装，请稍后重试", "");
        }
        try {
            return installLocked(c, info, zip);
        } finally {
            INSTALL_BUSY.set(false);
        }
    }

    private static InstallResult installLocked(Context c, RootManager.Info info, File zip) {
        StringBuilder log = new StringBuilder();
        if (zip == null || !zip.isFile()) {
            return new InstallResult(false, "安装包不存在。", "");
        }
        if (info == null || !info.granted) {
            return new InstallResult(false, "尚未获得 Root 授权，无法安装模块。", "");
        }
        List<String[]> attempts = new ArrayList<>();
        String z = Shell.quote(zip.getAbsolutePath());

        // Only the backend that owns THIS su session may install. Trying every leftover backend
        // can put the module into an inactive manager and still report success.
        boolean ksu = info.isKsu() && !info.ksudPath.isEmpty();
        boolean apatch = info.isApatch() && !info.apdPath.isEmpty();
        boolean magisk = info.isMagisk() && !info.magiskPath.isEmpty();
        int active = (ksu ? 1 : 0) + (apatch ? 1 : 0) + (magisk ? 1 : 0);
        if (active != 1) {
            return new InstallResult(false,
                    "无法唯一确认当前 su 属于哪个 Root 后端（KernelSU / APatch / Magisk），"
                            + "拒绝跨后端安装以免装进非活动后端。", "");
        }
        if (ksu) {
            addIfAbsent(attempts, "KernelSU", Shell.quote(info.ksudPath) + " module install " + z);
            addIfAbsent(attempts, "KernelSU", "ksud module install " + z);
        } else if (apatch) {
            addIfAbsent(attempts, "APatch", Shell.quote(info.apdPath) + " module install " + z);
            addIfAbsent(attempts, "APatch", "apd module install " + z);
        } else {
            addIfAbsent(attempts, "Magisk", Shell.quote(info.magiskPath) + " --install-module " + z);
            addIfAbsent(attempts, "Magisk", "magisk --install-module " + z);
        }

        for (String[] attempt : attempts) {
            String label = attempt[0];
            String cmd = attempt[1];
            log.append("▶ ").append(label).append(" 后端安装\n");
            Shell.Result r = Shell.run(cmd, 300000L);
            String out = r.out == null ? "" : r.out.trim();
            if (!out.isEmpty()) log.append(out).append('\n');
            // A successful backend exit is authoritative. customize.sh may print
            // arbitrary text containing "failed to install" without failing.
            if (r.ok()) {
                log.append("✔ 模块安装流程已返回成功。重启后由内核完成挂载。\n");
                return new InstallResult(true, log.toString(), label);
            }
            log.append("✘ ").append(label).append(" 安装失败（退出码 ").append(r.code).append("）\n");
        }
        return new InstallResult(false, log.toString(), "");
    }

    private static void addIfAbsent(List<String[]> list, String label, String command) {
        for (String[] item : list) {
            if (item[0].equals(label) && item[1].equals(command)) return;
        }
        list.add(new String[]{label, command});
    }

    static File iconFile(Context c, String id) {
        File dir = new File(c.getFilesDir(), "module_icons");
        if (!dir.exists()) dir.mkdirs();
        return new File(dir, safeId(id) + ".png");
    }

    private static final long MAX_ICON_BYTES = 2L * 1024 * 1024;

    static boolean saveIcon(Context c, String id, InputStream in) {
        if (in == null) return false;
        File f = iconFile(c, id);
        // Never truncate the real icon before the new bytes pass validation.
        File tmp = new File(f.getParentFile(), f.getName() + ".tmp." + System.currentTimeMillis());
        FileOutputStream out = null;
        boolean ok = false;
        try {
            out = new FileOutputStream(tmp);
            byte[] buf = new byte[8192];
            int n;
            long total = 0;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > MAX_ICON_BYTES) return false;
                out.write(buf, 0, n);
            }
            out.flush();
            out.close();
            out = null;
            ok = tmp.renameTo(f);
            return ok;
        } catch (Exception e) {
            return false;
        } finally {
            if (!ok) tmp.delete();
            try {
                if (out != null) out.close();
            } catch (Exception ignored) {
            }
            try {
                in.close();
            } catch (Exception ignored) {
            }
        }
    }

    private static String safeId(String id) {
        if (id == null) return "module";
        return id.replaceAll("[^A-Za-z0-9._-]", "_");
    }

    private static String scanScript() {
        return ""
                + "for d in /data/adb/modules/*; do\n"
                + "  [ -d \"$d\" ] || continue\n"
                + "  echo '@@BEGIN'\n"
                + "  echo \"DIR=$d\"\n"
                + "  F=''\n"
                + "  [ -f \"$d/disable\" ] && F=\"${F}D\"\n"
                + "  [ -f \"$d/remove\" ] && F=\"${F}R\"\n"
                + "  [ -f \"$d/update\" ] && F=\"${F}U\"\n"
                + "  [ -d \"$d/webroot\" ] && F=\"${F}W\"\n"
                + "  { [ -d \"$d/zygisk\" ] || [ -f \"$d/zygisk\" ]; } && F=\"${F}Z\"\n"
                + "  [ -f \"$d/action.sh\" ] && F=\"${F}A\"\n"
                + "  { [ -e \"$d/metamodule\" ] || grep -q '^metamodule=' \"$d/module.prop\" 2>/dev/null; } && F=\"${F}M\"\n"
                + "  [ -f \"$d/sepolicy.rule\" ] && F=\"${F}S\"\n"
                + "  [ -f \"$d/system.prop\" ] && F=\"${F}P\"\n"
                + "  echo \"FLAGS=$F\"\n"
                + "  T=\"@@QC_PROP_$$_END\"\n"
                + "  echo \"@@PROP_TOKEN=$T\"\n"
                + "  cat \"$d/module.prop\" 2>/dev/null\n"
                + "  echo \"$T\"\n"
                + "  echo '@@END'\n"
                + "done\n"
                + "echo '@@SCAN_END'\n";
    }
}

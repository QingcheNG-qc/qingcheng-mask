package com.qingcheng.mask;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;

/** The 20 environment-check apps used as hide targets. */
final class DetectCatalog {

    static final class Entry {
        final String pkg;
        final String name;
        final String note;

        Entry(String pkg, String name, String note) {
            this.pkg = pkg;
            this.name = name;
            this.note = note;
        }
    }

    /** Detection targets (apps that run the checks). */
    static final Entry[] APPS = new Entry[]{
            new Entry("com.anycheck.app", "AnyCheck", "综合环境检测"),
            new Entry("icu.nullptr.applistdetector", "Applist Detector / Ruru", "应用列表（ZIP 内 Applist Detector 与 ruru1.1.1 同包，别名去重）"),
            new Entry("com.youhu.laifu", "APT 检测", "环境与注入"),
            new Entry("me.garfieldhan.holmes", "Holmes", "综合分析"),
            new Entry("com.zhenxi.hunter", "Hunter", "Root 与框架"),
            new Entry("luna.safe.luna", "Luna", "综合安全检测"),
            new Entry("io.github.vvb2060.magiskdetector", "Magisk Detector", "Magisk 痕迹"),
            new Entry("com.maple.detect", "Maple 检测", "内核与隐藏"),
            new Entry("io.github.huskydg.memorydetector", "MemoryDetector", "内存扫描"),
            new Entry("io.github.vvb2060.mahoshojo", "Momo", "Root / 注入"),
            new Entry("com.reveny.nativecheck", "Native Detector", "Native 痕迹"),
            new Entry("icu.nullptr.nativetest", "Native Test", "Native 测试"),
            new Entry("gr.nikolasspyr.integritycheck", "Play Integrity", "完整性"),
            new Entry("io.github.vvb2060.keyattestation", "Key Attestation", "Ommega 可补位的证明链检测"),
            new Entry("com.henrikherzig.playintegritychecker", "Simple Play Integrity", "完整性"),
            new Entry("rikka.safetynetchecker", "SafetyNet Checker", "认证"),
            new Entry("com.chunqiunativecheck", "Chunqiu Native", "Native 检测"),
            new Entry("org.akanework.checker", "Checker", "系统检查"),
            new Entry("com.tsng.applistdetector", "Applist Detector 2", "应用列表"),
            new Entry("com.example.myapplication", "落叶", "综合检测")
    };

    /**
     * Built-in game targets. Targeted hiding is scoped to installed packages;
     * Delta Force Mobile is first because the user explicitly asked for it.
     * These are environment-view targets only: they do not touch ant cheat
     * behaviour, hardware attestation or server-side risk control.
     */
    static final Entry[] GAMES = new Entry[]{
            new Entry("com.tencent.tmgp.dfm", "三角洲行动", "手游 / ACE + TssSDK"),
            new Entry("com.tencent.tmgp.pubgmhd", "和平精英", "手游"),
            new Entry("com.tencent.ig", "PUBG Mobile", "手游"),
            new Entry("com.tencent.tmgp.sgame", "王者荣耀", "手游"),
            new Entry("com.tencent.tmgp.sgamece", "王者荣耀体验服", "手游"),
            new Entry("com.tencent.tmgp.cf", "穿越火线手游", "手游"),
            new Entry("com.tencent.tmgp.speedmobile", "QQ 飞车手游", "手游"),
            new Entry("com.tencent.mf.uam", "暗区突围", "手游"),
            new Entry("com.netease.l22", "永劫无间手游", "手游"),
            new Entry("com.netease.dwrg", "第五人格", "手游"),
            new Entry("com.netease.yyslscn", "燕云十六声", "手游"),
            new Entry("com.netease.nshm", "逆水寒手游", "手游"),
            new Entry("com.tencent.KiHan", "火影忍者", "手游"),
            new Entry("com.miHoYo.Yuanshen", "原神", "手游"),
            new Entry("com.miHoYo.GenshinImpact", "原神国际服", "手游"),
            new Entry("com.miHoYo.hkrpg", "崩坏：星穹铁道", "手游"),
            new Entry("com.HoYoverse.hkrpgoversea", "星穹铁道国际服", "手游"),
            new Entry("com.miHoYo.Nap", "绝区零", "手游"),
            new Entry("com.kurogame.mingchao", "鸣潮", "手游"),
            new Entry("com.kurogame.wutheringwaves.global", "鸣潮国际服", "手游")
    };

    /** Root managers / hiding tools hidden from the detection apps above via HMA app list. */
    static final String[] HIDE_MANAGERS = new String[]{
            "com.qingcheng.mask",
            "com.topjohnwu.magisk",
            "io.github.vvb2060.magisk",
            "me.weishu.kernelsu",
            "com.rifsxd.ksunext",
            "com.sukisu.nova",
            "com.sukisu.nova.pr",
            "com.resukisu.resukisu",
            "me.bmax.apatch",
            "me.yuki.folk",
            "dev.maplesu.manager",
            "com.sevenk.core",
            "com.sevenkimimasy.love",
            "com.kowx712.supermanager",
            "io.github.seyud.weave",
            "io.milksu.manager",
            "io.github.huskydg.magisk",
            "org.frknkrc44.hma_oss",
            "com.tsng.hidemyapplist",
            "io.github.xiaotong6666.fusehide"
    };

    private static final String TARGET_PREFS = "qingcheng_targets";
    private static final String CUSTOM_KEY = "custom_detectors";
    private static final String OPTION_PREFS = "qingcheng_options";
    private static final String DEBUG_PATHS_KEY = "hide_debug_paths";

    private DetectCatalog() {
    }

    /** Local-only extra detector packages. No cloud sync: module scripts run as Root. */
    static List<String> customTargets(Context c) {
        String raw = c.getSharedPreferences(TARGET_PREFS, Context.MODE_PRIVATE)
                .getString(CUSTOM_KEY, "");
        List<String> out = new ArrayList<>();
        for (String s : raw.split("[\\s,;]+")) {
            if (validPackage(s) && !out.contains(s)) out.add(s);
        }
        return out;
    }

    static boolean validPackage(String p) {
        if (p == null || p.length() < 3) return false;
        String[] seg = p.split("\\.");
        if (seg.length < 2) return false;
        for (String s : seg) {
            char first = s.isEmpty() ? 0 : s.charAt(0);
            boolean letter = first >= 'a' && first <= 'z' || first >= 'A' && first <= 'Z';
            if (!letter) return false;
            for (int i = 0; i < s.length(); i++) {
                char ch = s.charAt(i);
                boolean ok = ch >= 'a' && ch <= 'z' || ch >= 'A' && ch <= 'Z'
                        || ch >= '0' && ch <= '9' || ch == '_';
                if (!ok) return false;
            }
        }
        return true;
    }

    static boolean addCustomTarget(Context c, String p) {
        if (!validPackage(p)) return false;
        List<String> cur = customTargets(c);
        if (cur.contains(p) || p.equals("com.qingcheng.mask")) return false;
        cur.add(p);
        saveCustomTargets(c, cur);
        return true;
    }

    static boolean removeCustomTarget(Context c, String p) {
        List<String> cur = customTargets(c);
        if (!cur.remove(p)) return false;
        saveCustomTargets(c, cur);
        return true;
    }

    private static void saveCustomTargets(Context c, List<String> list) {
        StringBuilder sb = new StringBuilder();
        for (String s : list) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(s);
        }
        SharedPreferences.Editor e = c.getSharedPreferences(TARGET_PREFS, Context.MODE_PRIVATE).edit();
        e.putString(CUSTOM_KEY, sb.toString()).commit();
    }

    /** Debug tools are hidden only when the user opts in: breaking adb by default is rude. */
    static boolean hideDebugPaths(Context c) {
        return c.getSharedPreferences(OPTION_PREFS, Context.MODE_PRIVATE)
                .getBoolean(DEBUG_PATHS_KEY, false);
    }

    static void setHideDebugPaths(Context c, boolean enabled) {
        c.getSharedPreferences(OPTION_PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean(DEBUG_PATHS_KEY, enabled).commit();
    }

    /** Baseline 20 detectors + built-in games + local targets; never deduplicated away silently. */
    static List<String> allPackages(Context c) {
        List<String> out = new ArrayList<>();
        for (Entry e : APPS) if (!out.contains(e.pkg)) out.add(e.pkg);
        for (Entry e : GAMES) if (!out.contains(e.pkg)) out.add(e.pkg);
        for (String p : customTargets(c)) if (!out.contains(p)) out.add(p);
        return out;
    }

    static int installedGameCount(Context c) {
        int n = 0;
        for (Entry e : GAMES) if (installed(c, e.pkg)) n++;
        return n;
    }

    static boolean installed(Context c, String pkg) {
        try {
            c.getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        } catch (Exception e) {
            return false;
        }
    }

    static int installedCount(Context c) {
        int n = 0;
        for (String p : allPackages(c)) if (installed(c, p)) n++;
        return n;
    }

    /**
     * Distinct installed target UIDs. Package count is not comparable with the KPM's UID
     * list when two targets share a UID; -1 means the enumeration failed (fail closed).
     */
    static int distinctInstalledUidCount(Context c) {
        // Pure POSIX shell dedupe: some old toybox builds have no awk. Fail closed stays intact.
        String script = detectorUidScript(c)
                + "QC_SEEN=''\nQC_N=0\n"
                + "for u in $DET_UIDS; do\n"
                + "  case \" $QC_SEEN \" in *\" $u \"*) continue ;; esac\n"
                + "  QC_SEEN=\"$QC_SEEN $u\"\n"
                + "  QC_N=$((QC_N+1))\n"
                + "done\n"
                + "printf '%s\\n' \"$QC_N\"\n";
        Shell.Result r = Shell.run(script, 15000L);
        if (!r.ok() || r.out == null) return -1;
        for (String line : r.out.split("\\n")) {
            String s = line.trim();
            if (s.matches("\\d+")) {
                try {
                    return Integer.parseInt(s);
                } catch (Exception e) {
                    return -1;
                }
            }
        }
        return -1;
    }

    static boolean launch(Context c, String pkg) {
        try {
            Intent i = c.getPackageManager().getLaunchIntentForPackage(pkg);
            if (i == null) return false;
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(i);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    static String packageListShell() {
        StringBuilder sb = new StringBuilder();
        for (Entry[] group : new Entry[][]{APPS, GAMES}) {
            for (Entry e : group) {
                if (sb.length() > 0) sb.append(' ');
                sb.append(Shell.quote(e.pkg));
            }
        }
        return sb.toString();
    }

    /** Downlink variant: baseline plus locally configured detector packages. */
    static String packageListShell(Context c) {
        StringBuilder sb = new StringBuilder();
        for (String p : allPackages(c)) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(Shell.quote(p));
        }
        return sb.toString();
    }

    /** ERE for HMA package visibility checks from a detector UID. */
    static String hideManagerGrep() {
        StringBuilder sb = new StringBuilder();
        for (String p : HIDE_MANAGERS) {
            if (sb.length() > 0) sb.append('|');
            sb.append(p.replace(".", "\\."));
        }
        return sb.toString();
    }

    /**
     * Resolve UIDs of ALL installed detector apps from `pm list packages -U` (Android 9+).
     * No cap: DET_COUNT is the exact number of UIDs emitted into DET_UIDS, so the Java-side
     * `expectedUids > checkedUids` gate compares like with like. A capped count would silently
     * mark every target past the cap as "verified" when its probe never ran.
     * `DET_UID` / `DET_PKG` keep the first entry for the legacy single-target display.
     */
    static String detectorUidScript(Context c) {
        StringBuilder sb = new StringBuilder();
        sb.append("DET_UID=''\nDET_PKG=''\nDET_UIDS=''\nDET_COUNT=0\n")
                .append("PKGS=$(pm list packages -U 2>/dev/null)\n")
                .append("for p in ").append(packageListShell(c)).append("; do\n")
                .append("  U=$(printf '%s\\n' \"$PKGS\" | grep -F \"package:$p \"")
                .append(" | sed -n 's/.*uid:\\([0-9][0-9]*\\).*/\\1/p' | head -n1)\n")
                .append("  case \"$U\" in ''|*[!0-9]*) continue ;; esac\n")
                .append("  DET_UIDS=\"$DET_UIDS $U\"\n")
                .append("  DET_COUNT=$((DET_COUNT+1))\n")
                .append("  if [ \"$DET_COUNT\" -eq 1 ]; then DET_UID=\"$U\"; DET_PKG=\"$p\"; fi\n")
                .append("done\n");
        return sb.toString();
    }

    /**
     * CSV of installed target UIDs for qc-hide KPM init/set_uids. The KPM only
     * supports 8 UIDs; callers must compare count() with distinctInstalledUidCount()
     * and report truncation instead of pretending every target is covered.
     */
    static String installedUidCsv(Context c, int max) {
        if (max < 1) max = 8;
        // Same pure-shell dedupe with a hard cap; no awk on minSdk 24 devices.
        String script = detectorUidScript(c)
                + "QC_SEEN=''\nQC_N=0\nQC_CSV=''\n"
                + "for u in $DET_UIDS; do\n"
                + "  case \" $QC_SEEN \" in *\" $u \"*) continue ;; esac\n"
                + "  QC_SEEN=\"$QC_SEEN $u\"\n"
                + "  QC_N=$((QC_N+1))\n"
                + "  if [ \"$QC_N\" -gt " + max + " ]; then break; fi\n"
                + "  if [ -z \"$QC_CSV\" ]; then QC_CSV=\"$u\"; else QC_CSV=\"$QC_CSV,$u\"; fi\n"
                + "done\n"
                + "printf '%s\\n' \"$QC_CSV\"\n";
        Shell.Result r = Shell.run(script, 15000L);
        if (!r.ok() || r.out == null) return "";
        for (String line : r.out.split("\\n")) {
            String s = line.trim();
            if (s.isEmpty()) continue;
            boolean ok = true;
            for (int i = 0; i < s.length(); i++) {
                char ch = s.charAt(i);
                if (!(ch >= '0' && ch <= '9') && ch != ',') { ok = false; break; }
            }
            return ok ? s : "";
        }
        return "";
    }

    static int uidCount(String csv) {
        if (csv == null || csv.trim().isEmpty()) return 0;
        int n = 0;
        boolean digit = false;
        for (int i = 0; i < csv.length(); i++) {
            char ch = csv.charAt(i);
            if (ch >= '0' && ch <= '9') digit = true;
            else if (ch == ',') { if (digit) n++; digit = false; }
            else return 0;
        }
        return digit ? n + 1 : n;
    }

    static String hideManagerListShell() {
        StringBuilder sb = new StringBuilder();
        for (String p : HIDE_MANAGERS) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(Shell.quote(p));
        }
        return sb.toString();
    }

    /** Residual paths from the Chunqiu / Delta Force Mobile check lists. */
    private static void appendResiduePaths(StringBuilder sb, Context c) {
        sb.append("/data/local/xbin/su\n")
                .append("/data/local/bin/su\n")
                .append("/magisk/.core/bin/su\n")
                .append("/system/etc/init.d/99SuperSUDaemon\n")
                .append("/dev/com.koushikdutta.superuser.daemon\n")
                .append("/system/app/SuperSU\n")
                .append("/system/app/Superuser.apk\n")
                .append("/data/encore/default_cpu_gov\n")
                .append("/data/encore/custom_default_cpu_gov\n")
                .append("/data/swap_config.conf\n")
                .append("/data/local/tmp/yshell\n")
                .append("/dev/cpuset/AppOpt\n")
                .append("/storage/emulated/0/MT2\n")
                .append("/sdcard/MT2\n")
                .append("/storage/emulated/0/boot.img\n")
                .append("/sdcard/boot.img\n")
                .append("/storage/emulated/0/boot.xml\n")
                .append("/sdcard/boot.xml\n")
                .append("/apex/com.android.virt/bin/su\n")
                .append("/data/local/tmp/qc-hide.kpm\n");
        // Debug binaries are useful to the owner. Never hide them by default.
        if (c != null && hideDebugPaths(c)) {
            sb.append("/system/bin/adb\n")
                    .append("/system/bin/fastboot\n")
                    .append("/system/xbin/adb\n")
                    .append("/system/xbin/fastboot\n");
        }
    }

    /**
     * FolkPatch PathHide targets, scoped to installed detector UIDs. Without uid_mode a path hide
     * would apply globally and could break the root manager itself, so callers must check
     * QC_UIDS_OK before touching the enabled marker.
     */
    static String pathHideConfigScript(Context c) {
        StringBuilder sb = new StringBuilder();
        sb.append("mkdir -p /data/adb/ap/pathhide /data/adb/fp/pathhide\n")
                .append("cat > /data/adb/ap/pathhide/paths <<'QC_PATHS'\n")
                .append("/data/adb/magisk\n")
                .append("/data/adb/ksu\n")
                .append("/data/adb/ap\n")
                .append("/data/adb/apatch\n")
                .append("/data/adb/fp\n")
                .append("/data/adb/modules/zygisksu\n")
                .append("/data/adb/modules/hma_oss_zygisk\n")
                .append("/data/adb/modules/zygisk_fusehide\n")
                .append("/data/adb/modules/t_store_c\n")
                .append("/data/adb/modules/tricky_store\n")
                .append("/data/adb/modules/oh_my_keymint\n")
                .append("/data/adb/modules/zygisk_lsposed\n")
                .append("/data/local/tmp/frida-server\n")
                .append("/data/local/tmp/mount_mark\n")
                .append("/data/local/tmp/mount_mask\n");
        appendResiduePaths(sb, c);
        sb.append("/system/bin/su\n")
                .append("/system/xbin/su\n")
                .append("/system/sd/xbin/su\n")
                .append("/system/bin/failsafe/su\n")
                .append("/vendor/bin/su\n")
                .append("/odm/bin/su\n")
                .append("/apex/com.android.runtime/bin/su\n")
                .append("/sbin/su\n")
                .append("/su/bin/su\n")
                .append("/system/app/Superuser.apk\n")
                .append("/dev/socket/magiskd\n")
                .append("/data/adb/magisk/bin/resetprop\n")
                .append("/data/adb/ksu/bin/ksud\n")
                .append("/data/adb/ap/bin/apd\n")
                .append("/data/adb/ap/bin/fpd\n")
                .append("/data/adb/fp/bin/fpd\n")
                .append("/data/adb/ksu/.allowlist\n")
                .append("/data/adb/ksu/.feature_config\n")
                .append("/data/adb/ksu/profile\n")
                .append("/data/user/0/com.topjohnwu.magisk\n")
                .append("/data/user_de/0/com.topjohnwu.magisk\n")
                .append("/data/user/0/me.weishu.kernelsu\n")
                .append("/data/user_de/0/me.weishu.kernelsu\n")
                .append("/data/user/0/com.rifsxd.ksunext\n")
                .append("/data/user_de/0/com.rifsxd.ksunext\n")
                .append("/data/user/0/me.bmax.apatch\n")
                .append("/data/user_de/0/me.bmax.apatch\n")
                .append("/data/user/0/me.yuki.folk\n")
                .append("/data/user_de/0/me.yuki.folk\n")
                .append("/data/user/0/com.qingcheng.mask\n")
                .append("/data/user_de/0/com.qingcheng.mask\n")
                .append("QC_PATHS\n")
                // Ommega's real module id is authoritative: discover the directory from module.prop
                // at runtime instead of guessing `ommega_a`. This keeps path hide in sync with the
                // actual flashed module and avoids hiding this app's own directory by accident.
                .append("for f in /data/adb/modules/*/module.prop; do\n")
                .append("  [ -f \"$f\" ] && grep -qi '^id=.*ommega' \"$f\" "
                        + "&& printf '%s\\n' \"${f%/module.prop}\"\n")
                .append("done >> /data/adb/ap/pathhide/paths\n")
                .append("cp /data/adb/ap/pathhide/paths /data/adb/fp/pathhide/paths\n")
                .append("QC_UIDS=''\n")
                .append("for p in ").append(packageListShell(c)).append("; do\n")
                .append("  u=$(pm list packages -U 2>/dev/null | grep -F \"package:$p \" | head -n 1 | sed -n 's/.*uid:\\([0-9][0-9]*\\).*/\\1/p')\n")
                .append("  [ -n \"$u\" ] && QC_UIDS=\"$QC_UIDS $u\"\n")
                .append("done\n")
                .append("printf '%s\\n' $QC_UIDS | sort -u | grep -v '^$' > /data/adb/ap/pathhide/uids 2>/dev/null || true\n")
                .append("cp /data/adb/ap/pathhide/uids /data/adb/fp/pathhide/uids\n")
                .append("if [ -s /data/adb/ap/pathhide/uids ]; then\n")
                .append("  : > /data/adb/ap/pathhide/uid_mode\n")
                .append("  : > /data/adb/fp/pathhide/uid_mode\n")
                .append("  QC_UIDS_OK=1\n")
                .append("else\n")
                .append("  rm -f /data/adb/ap/pathhide/uid_mode /data/adb/fp/pathhide/uid_mode\n")
                .append("  QC_UIDS_OK=0\n")
                .append("fi\n");
        return sb.toString();
    }

    /**
     * FolkPatch UmountPATH must use the same authoritative path list as PathHide, otherwise the
     * umount marker is written while its target table stays empty and nothing is actually hidden.
     * The static list is only a baseline: runtime mounts (module overlays, kpimg residue, temp
     * mounts) are merged from /proc/self/mountinfo on EVERY apply. Never gate on `! -s`: a stale
     * non-empty file would keep hiding nothing while we still report "written".
     */
    static String umountPathScript(Context c) {
        StringBuilder sb = new StringBuilder();
        sb.append("mkdir -p /data/adb/ap /data/adb/fp\n")
                .append("for TARGET in /data/adb/ap/UmountPATH /data/adb/fp/UmountPATH; do\n")
                .append("  QC_TMP=\"$TARGET.qc.$$\"\n")
                .append("  cat > \"$QC_TMP\" <<'QC_UMOUNT'\n")
                .append("/data/adb/magisk\n")
                .append("/data/adb/ksu\n")
                .append("/data/adb/ap\n")
                .append("/data/adb/apatch\n")
                .append("/data/adb/fp\n")
                .append("/data/adb/modules/zygisksu\n")
                .append("/data/adb/modules/hma_oss_zygisk\n")
                .append("/data/adb/modules/zygisk_fusehide\n")
                .append("/data/adb/modules/t_store_c\n")
                .append("/data/adb/modules/tricky_store\n")
                .append("/data/adb/modules/oh_my_keymint\n")
                .append("/data/adb/modules/zygisk_lsposed\n")
                .append("/data/local/tmp/frida-server\n")
                .append("/data/local/tmp/mount_mark\n")
                .append("/data/local/tmp/mount_mask\n");
        appendResiduePaths(sb, c);
        sb.append("/system/bin/su\n")
                .append("/system/xbin/su\n")
                .append("/system/sd/xbin/su\n")
                .append("/system/bin/failsafe/su\n")
                .append("/vendor/bin/su\n")
                .append("/odm/bin/su\n")
                .append("/apex/com.android.runtime/bin/su\n")
                .append("/sbin/su\n")
                .append("/su/bin/su\n")
                .append("/system/app/Superuser.apk\n")
                .append("/dev/socket/magiskd\n")
                .append("/data/adb/magisk/bin/resetprop\n")
                .append("/data/adb/ksu/bin/ksud\n")
                .append("/data/adb/ap/bin/apd\n")
                .append("/data/adb/ap/bin/fpd\n")
                .append("/data/adb/fp/bin/fpd\n")
                .append("/data/adb/ksu/.allowlist\n")
                .append("/data/adb/ksu/.feature_config\n")
                .append("/data/adb/ksu/profile\n")
                .append("/data/user/0/com.topjohnwu.magisk\n")
                .append("/data/user_de/0/com.topjohnwu.magisk\n")
                .append("/data/user/0/me.weishu.kernelsu\n")
                .append("/data/user_de/0/me.weishu.kernelsu\n")
                .append("/data/user/0/com.rifsxd.ksunext\n")
                .append("/data/user_de/0/com.rifsxd.ksunext\n")
                .append("/data/user/0/me.bmax.apatch\n")
                .append("/data/user_de/0/me.bmax.apatch\n")
                .append("/data/user/0/me.yuki.folk\n")
                .append("/data/user_de/0/me.yuki.folk\n")
                .append("/data/user/0/com.qingcheng.mask\n")
                .append("/data/user_de/0/com.qingcheng.mask\n")
                .append("QC_UMOUNT\n")
                // Same authoritative module.prop discovery as PathHide. Appending before the
                // baseline check keeps the static floor intact; the shell dedupe below collapses it.
                .append("  for mp in /data/adb/modules/*/module.prop; do\n")
                .append("    [ -f \"$mp\" ] && grep -qi '^id=.*ommega' \"$mp\" "
                        + "&& printf '%s\\n' \"${mp%/module.prop}\"\n")
                .append("  done >> \"$QC_TMP\"\n")
                // Fail closed: never replace a working table with a truncated one when the heredoc
                // itself failed. Static baseline is 46 entries; 40 leaves room for future edits.
                .append("  [ \"$(grep -c . \"$QC_TMP\" 2>/dev/null || echo 0)\" -ge 40 ] || { echo 'UmountPATH 静态基线不完整，拒绝覆盖现有配置'; rm -f \"$QC_TMP\"; RC=1; continue; }\n")
                // Runtime mounts from mountinfo: field 5 is the mount point, the token after the
                // standalone '-' is the mount source. Chunqiu's MountScanProbeService reads
                // mountinfo, so static-only tables leave those mount IDs visible.
                .append("  QC_DYN=1\n")
                // Scan EVERY field: bind-mount sources often live in field 4 (root)
                // or in lowerdir= options, not only in $5 / the token after '-'.
                .append("  tr ' \\t' '\\n' < /proc/self/mountinfo 2>/dev/null "
                        + "| grep -E '/data/adb|/data/local/tmp|/modules' >> \"$QC_TMP\" || QC_DYN=0\n")
                .append("  [ \"$QC_DYN\" -eq 1 ] || echo 'mountinfo 动态采集失败：仅写入静态基线'\n")
                // Rebuild every time through a temp file + rename: a kill/timeout can never
                // leave a truncated UmountPATH behind. No `! -s` gate on the old file.
                .append("  QC_SEEN=''\n")
                .append("  : > \"$QC_TMP.out\"\n")
                .append("  while IFS= read -r qc_line; do\n")
                .append("    [ -n \"$qc_line\" ] || continue\n")
                .append("    case \" $QC_SEEN \" in *\" $qc_line \"*) continue ;; esac\n")
                .append("    QC_SEEN=\"$QC_SEEN $qc_line\"\n")
                .append("    printf '%s\\n' \"$qc_line\" >> \"$QC_TMP.out\"\n")
                .append("  done < \"$QC_TMP\"\n")
                .append("  [ -f \"$QC_TMP.out\" ] "
                        + "|| { echo 'UmountPATH 临时写入失败，拒绝报告成功'; rm -f \"$QC_TMP\" \"$QC_TMP.out\"; RC=1; continue; }\n")
                .append("  [ \"$(grep -c . \"$QC_TMP.out\" 2>/dev/null || echo 0)\" -ge 40 ] "
                        + "|| { echo 'UmountPATH 去重后条目不足，拒绝覆盖现有配置'; rm -f \"$QC_TMP\" \"$QC_TMP.out\"; RC=1; continue; }\n")
                .append("  mv -f \"$QC_TMP.out\" \"$TARGET\" "
                        + "|| { echo 'UmountPATH 写入目标失败，拒绝报告成功'; rm -f \"$QC_TMP\" \"$QC_TMP.out\"; RC=1; continue; }\n")
                .append("  rm -f \"$QC_TMP\"\n")
                .append("  chmod 0644 \"$TARGET\" 2>/dev/null || true\n")
                .append("done\n");
        return sb.toString();
    }
}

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
            new Entry("icu.nullptr.applistdetector", "Applist Detector", "应用列表"),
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
            new Entry("com.byxiaorun.detector", "Ruru", "综合检测"),
            new Entry("com.henrikherzig.playintegritychecker", "Simple Play Integrity", "完整性"),
            new Entry("rikka.safetynetchecker", "SafetyNet Checker", "认证"),
            new Entry("com.chunqiunativecheck", "Chunqiu Native", "Native 检测"),
            new Entry("org.akanework.checker", "Checker", "系统检查"),
            new Entry("com.tsng.applistdetector", "Applist Detector 2", "应用列表"),
            new Entry("com.example.myapplication", "落叶", "综合检测")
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

    /** Baseline 20 packages plus the user's local targets; never deduplicated away silently. */
    static List<String> allPackages(Context c) {
        List<String> out = new ArrayList<>();
        for (Entry e : APPS) if (!out.contains(e.pkg)) out.add(e.pkg);
        for (String p : customTargets(c)) if (!out.contains(p)) out.add(p);
        return out;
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
        for (Entry e : APPS) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(Shell.quote(e.pkg));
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

    static String hideManagerListShell() {
        StringBuilder sb = new StringBuilder();
        for (String p : HIDE_MANAGERS) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(Shell.quote(p));
        }
        return sb.toString();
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
                .append("/data/local/tmp/mount_mask\n")
                .append("/system/bin/su\n")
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
    static String umountPathScript() {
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
                .append("/data/local/tmp/mount_mask\n")
                .append("/system/bin/su\n")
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
                // baseline check keeps the static floor intact; the awk dedupe below collapses it.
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
                .append("  awk '{ for(i=1;i<=NF;i++) if (index($i,\"/data/adb\")>0 "
                        + "|| index($i,\"/data/local/tmp\")>0 || index($i,\"/modules\")>0) print $i }' "
                        + "/proc/self/mountinfo 2>/dev/null >> \"$QC_TMP\" || QC_DYN=0\n")
                .append("  [ \"$QC_DYN\" -eq 1 ] || echo 'mountinfo 动态采集失败：仅写入静态基线'\n")
                // Rebuild every time through a temp file + rename: a kill/timeout can never
                // leave a truncated UmountPATH behind. No `! -s` gate on the old file.
                .append("  awk 'NF && !seen[$0]++' \"$QC_TMP\" > \"$QC_TMP.out\" "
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

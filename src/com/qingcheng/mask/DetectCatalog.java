package com.qingcheng.mask;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;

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

    private DetectCatalog() {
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
        for (Entry e : APPS) if (installed(c, e.pkg)) n++;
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
    static String pathHideConfigScript() {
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
                .append("cp /data/adb/ap/pathhide/paths /data/adb/fp/pathhide/paths\n")
                .append("QC_UIDS=''\n")
                .append("for p in ").append(packageListShell()).append("; do\n")
                .append("  u=$(pm list packages -U 2>/dev/null | grep -F \"package:$p \" | head -n 1 | sed 's/.* uid://')\n")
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
}

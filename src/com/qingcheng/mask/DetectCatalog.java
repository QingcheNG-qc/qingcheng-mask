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
}

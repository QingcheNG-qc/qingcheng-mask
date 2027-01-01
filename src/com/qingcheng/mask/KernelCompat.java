package com.qingcheng.mask;

import android.os.Build;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Kernel family and KMI mapping used by the enhanced LKM routes. */
final class KernelCompat {

    /** KSU-Next v3.4.2 aarch64 KMI set used by the 5/6-series enhanced route. */
    static final String[] KMI_LIST = new String[]{
            "android12-5.10", "android13-5.10", "android13-5.15", "android14-5.15",
            "android14-6.1", "android15-6.6", "android16-6.12", "android17-6.18"
    };

    /**
     * Exact kernel fingerprint of the Redmi K40 / MIUI 13.0.7.0 boot.img supplied by the user.
     * A device-specific prebuilt .ko is only valid for this exact build: GKI-style KMI and
     * generic 4.x kernels do not share vermagic or MODVERSIONS CRCs. Other kernels keep the
     * generic kpimg/kptools route.
     */
    static final String K40_KERNEL_FINGERPRINT = "4.19.157-perf-g42d3bfdbbffc";

    /** True only for the exact K40 kernel build this project was tuned against. */
    static boolean isK40(String kernelRelease) {
        return kernelRelease != null && kernelRelease.contains(K40_KERNEL_FINGERPRINT);
    }

    private static final Pattern VERSION = Pattern.compile("(\\d+)\\.(\\d+)");
    private static final Pattern ANDROID_TOKEN = Pattern.compile("(?i)android\\s*(\\d+)");

    private KernelCompat() {
    }

    static String majorMinor(String kernelRelease) {
        if (kernelRelease == null) return "";
        Matcher m = VERSION.matcher(kernelRelease);
        if (!m.find()) return "";
        return m.group(1) + "." + m.group(2);
    }

    /** Kernel major version, or -1 when it cannot be read. */
    static int major(String kernelRelease) {
        String v = majorMinor(kernelRelease);
        if (v.isEmpty()) return -1;
        int dot = v.indexOf('.');
        if (dot <= 0) return -1;
        try {
            return Integer.parseInt(v.substring(0, dot));
        } catch (Exception e) {
            return -1;
        }
    }

    /** 4.x and older use the enhanced generic kernel-injection LKM route. */
    static boolean isLegacyFamily(String kernelRelease) {
        int major = major(kernelRelease);
        return major > 0 && major <= 4;
    }

    /** 5.x / 6.x kernels use the KSU-class LKM route. */
    static boolean isModernFamily(String kernelRelease) {
        int major = major(kernelRelease);
        return major >= 5 && major <= 6;
    }

    /**
     * Resolve the exact KMI. A kernel release that carries an androidN token is trusted;
     * otherwise the running Android generation is used. Unknown 5/6 combinations stay
     * "kernel-N.M" so the caller fails closed instead of loading a wrong .ko.
     */
    static String kmi(String kernelRelease) {
        String v = majorMinor(kernelRelease);
        if (v.isEmpty()) return "未知";
        int major = major(kernelRelease);
        if (major > 0 && major <= 4) {
            switch (v) {
                case "4.19": return "legacy-4.19";
                case "4.14": return "legacy-4.14";
                case "4.9": return "legacy-4.9";
                case "3.18": return "legacy-3.18";
                default: return "legacy-" + v;
            }
        }
        String android = null;
        if (kernelRelease != null) {
            Matcher m = ANDROID_TOKEN.matcher(kernelRelease);
            if (m.find()) android = "android" + m.group(1);
        }
        if (android == null) android = androidName();
        String exact = android + "-" + v;
        for (String k : KMI_LIST) {
            if (k.equals(exact)) return k;
        }
        return "kernel-" + v;
    }

    private static String androidName() {
        int sdk = Build.VERSION.SDK_INT;
        if (sdk >= 37) return "android17";
        if (sdk >= 36) return "android16";
        if (sdk >= 35) return "android15";
        if (sdk >= 34) return "android14";
        if (sdk >= 33) return "android13";
        if (sdk >= 31) return "android12";
        // Android 11 and older have no exact KSU-Next v3.4.2 KMI asset. Never map them to
        // "android12" just to make kmi() look exact; return a generation that cannot match
        // KMI_LIST so kmi() stays a pseudo-KMI and the caller fails closed.
        if (sdk >= 30) return "android11";
        if (sdk >= 29) return "android10";
        return "android-old";
    }

    /** 3.18+ ARM64 kernels are supported; 6.18 is covered by the KSU LKM route. */
    static boolean supported(String kernelRelease) {
        String v = majorMinor(kernelRelease);
        if (v.isEmpty()) return false;
        try {
            int dot = v.indexOf('.');
            int major = Integer.parseInt(v.substring(0, dot));
            int minor = Integer.parseInt(v.substring(dot + 1));
            if (major < 3 || major > 6) return false;
            if (major == 3) return minor >= 18;
            if (major == 6) return minor <= 18;
            return true; // 4.x and 5.x
        } catch (Exception e) {
            return false;
        }
    }

    static String display(String kernelRelease) {
        String v = majorMinor(kernelRelease);
        if (v.isEmpty()) return "内核版本未知";
        return v + " 系 · " + kmi(kernelRelease);
    }

    static String supportText(String kernelRelease) {
        if (!supported(kernelRelease)) {
            String v = majorMinor(kernelRelease);
            if (v.isEmpty()) return "未能读取内核版本，请确认 Root 授权";
            return "当前 " + v + " 超出支持范围（3.18-6.18）";
        }
        String route;
        if (isK40(kernelRelease)) {
            route = "4 系 LKM【加强版】· K40 定向优化（kpimg/kptools 通用内核注入，非 insmod .ko）";
        } else if (isLegacyFamily(kernelRelease)) {
            route = "4 系全版本 LKM【加强版】通用内核注入（非 insmod .ko）";
        } else if (isModernFamily(kernelRelease)) {
            String k = kmi(kernelRelease);
            route = exactKmi(k)
                    ? "KSU 类 LKM【增强综合版】· " + k + " 精确匹配"
                    : "KSU 类 LKM【增强综合版】无精确 KMI，回退通用 Boot 注入";
        } else {
            route = "通用 Boot 注入";
        }
        return "支持内核 3.18-6.18；当前 " + display(kernelRelease) + "，" + route;
    }

    static boolean exactKmi(String kmi) {
        if (kmi == null) return false;
        for (String k : KMI_LIST) {
            if (k.equals(kmi)) return true;
        }
        return false;
    }

    static boolean matches(String required, String currentKmi) {
        if (required == null || required.trim().isEmpty()) return false;
        String req = required.toLowerCase(Locale.US).trim();
        String cur = currentKmi == null ? "" : currentKmi.toLowerCase(Locale.US).trim();
        if (cur.isEmpty() || "未知".equals(cur) || cur.startsWith("kernel-")
                || cur.startsWith("legacy-")) return false;
        if (req.equals(cur)) return true;
        if (req.matches("\\d+\\.\\d+")) return cur.endsWith("-" + req);
        return false;
    }
}

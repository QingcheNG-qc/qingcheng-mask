package com.qingcheng.mask;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Kernel 5.x / 6.x family and KMI mapping used by KernelSU / APatch modules. */
final class KernelCompat {

    static final String[] KMI_LIST = new String[]{
            "android11-5.4",
            "android12-5.10",
            "android13-5.15",
            "android14-6.1",
            "android15-6.6",
            "android16-6.12"
    };

    private static final Pattern VERSION = Pattern.compile("(\\d+)\\.(\\d+)");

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

    /** 4.x and older use the FP (kptools kernel injection) route. */
    static boolean isLegacyFamily(String kernelRelease) {
        int major = major(kernelRelease);
        return major > 0 && major <= 4;
    }

    /** 5.x / 6.x kernels can use the Qingcheng exclusive KMI patch. */
    static boolean isModernFamily(String kernelRelease) {
        int major = major(kernelRelease);
        return major >= 5 && major <= 6;
    }

    static String kmi(String kernelRelease) {
        String v = majorMinor(kernelRelease);
        if (v.isEmpty()) return "未知";
        switch (v) {
            case "5.4": return "android11-5.4";
            case "5.10": return "android12-5.10";
            case "5.15": return "android13-5.15";
            case "6.1": return "android14-6.1";
            case "6.6": return "android15-6.6";
            case "6.12": return "android16-6.12";
            case "4.19": return "legacy-4.19";
            case "4.14": return "legacy-4.14";
            case "4.9": return "legacy-4.9";
            case "3.18": return "legacy-3.18";
            default: return "kernel-" + v;
        }
    }

    /** KernelPatch / APatch officially support ARM64 kernels 3.18 through 6.12. */
    static boolean supported(String kernelRelease) {
        String v = majorMinor(kernelRelease);
        if (v.isEmpty()) return false;
        try {
            int dot = v.indexOf('.');
            int major = Integer.parseInt(v.substring(0, dot));
            int minor = Integer.parseInt(v.substring(dot + 1));
            if (major < 3 || major > 6) return false;
            if (major == 3) return minor >= 18;
            if (major == 6) return minor <= 12;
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
        if (supported(kernelRelease)) {
            String v = majorMinor(kernelRelease);
            String lkm = PatchEngine.lkmAvailable(kernelRelease)
                    ? "LKM 与 Boot 修补均可用" : "仅 Boot 修补可用（无匹配的预编译 LKM）";
            return "支持内核 3.18-6.12；当前 " + display(kernelRelease) + "，" + lkm;
        }
        String v = majorMinor(kernelRelease);
        if (v.isEmpty()) return "未能读取内核版本，请确认 Root 授权";
        return "当前 " + v + " 超出 KernelPatch 支持范围（3.18-6.12）";
    }

    static boolean matches(String required, String currentKmi) {
        if (required == null || required.trim().isEmpty()) return false;
        String req = required.toLowerCase(Locale.US).trim();
        String cur = currentKmi == null ? "" : currentKmi.toLowerCase(Locale.US).trim();
        // Fail closed: an unknown KMI is not evidence of compatibility for a .ko module.
        if (cur.isEmpty() || "未知".equals(cur) || cur.startsWith("kernel-")
                || cur.startsWith("legacy-")) return false;
        if (req.equals(cur)) return true;
        // A module may declare only the kernel minor (e.g. "6.1"); accept as an exact suffix.
        if (req.matches("\\d+\\.\\d+")) return cur.endsWith("-" + req);
        return false;
    }
}

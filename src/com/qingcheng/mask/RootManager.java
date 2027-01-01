package com.qingcheng.mask;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Build;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.List;
import java.util.Map;

/** Detects the installed root backend and exposes one shared su channel. */
final class RootManager {

    static final class Info {
        boolean granted;
        String backend = "未检测到 Root";
        String version = "";
        String suPath = "";
        /** The su binary that actually executed the detection script, for diagnostics. */
        String suExec = "";
        String suProbe = "";
        String ksudPath = "";
        /** ksud binary whose version probe actually succeeded in this su session. */
        String ksudExec = "";
        String apdPath = "";
        String magiskPath = "";
        String selinux = "未知";
        String kernel = "";
        String kernelKmi = "未知";
        String kernelShort = "";
        boolean kernelSupported;
        String android = Build.VERSION.RELEASE;
        String model = Build.MODEL;
        String verifiedBoot = "";
        String flashLocked = "";
        String bootPartitions = "";
        String slotSuffix = "";
        boolean hasBoot;
        boolean hasInitBoot;
        boolean hasVendorBoot;
        boolean abPartition;
        String managerPackage = "";
        String managerLabel = "";
        /** Evidence from the su shell itself, not merely files/apps present on the device. */
        boolean magiskActive;
        boolean ksuActive;
        boolean apatchActive;
        /** Root was borrowed from an external Shizuku/Stellar shell, not from an installed manager. */
        boolean externalBridge;
        /** True for any externally granted Root, including DF/GhostKey/GhostLock direct su. */
        boolean externalEscalation;
        /** Human-readable escalation method: 月虹 DF/DirtyFrag, GhostKey CVE98260, etc. */
        String escalation = "";
        /** Which compatible binder delivered the shell: Stellar (月虹) or Shizuku. */
        String bridgeKind = "";
        /** Short binder/permission/attach state for failure diagnosis. */
        String bridgeState = "";
        /** Full step-by-step binder probe log. */
        String bridgeDetail = "";
        /**
         * Active kernel-level Root from our patched image without a manager driving the session.
         * KSU routes expose ksud; 4-series kpimg injection exposes apd instead, so a working
         * version probe on either one counts. A generic su with no version probe never does.
         */
        boolean ownKernelRoot;
        /** `ksud debug info` reported lkm=true: the kernel root was loaded as a module. */
        boolean lkm;
        /** `ksud debug info` reported late_load=true: post-boot LKM hand-off. */
        boolean lateLoad;
        int moduleCount;
        String raw = "";
        String error = "";
        /** Actionable hint when a staged /data/local/tmp su is blocked by SELinux. */
        String grantHint = "";

        boolean isKsu() {
            return ksuActive || backend.contains("KernelSU") || backend.contains("SukiSU")
                    || backend.contains("7kimisu") || backend.contains("MilkSU")
                    || backend.contains("KowSU") || backend.contains("BakaSU")
                    || backend.contains("MapleSU") || backend.contains("WeaveMask");
        }

        boolean isApatch() {
            return apatchActive || backend.contains("APatch") || backend.contains("FolkPatch");
        }

        boolean isMagisk() {
            return magiskActive || backend.contains("Magisk") || backend.contains("Alpha");
        }

        /**
         * True only when the su session itself shows an active known backend. A manager that is
         * merely installed on the device must NOT make an unrelated escalation tool's Root look
         * like "寄生模式", otherwise "LKM 模式" can never be reached.
         */
        boolean hasActiveBackend() {
            return magiskActive || ksuActive || apatchActive;
        }

        boolean hasKnownManager() {
            // An active ksud alone can come from an external tool. Only a real installed manager
            // that was matched to this su session counts as a parasitic/local manager root.
            return !managerPackage.isEmpty() && hasActiveBackend();
        }

        String shortState() {
            if (!granted) return "未授权";
            if (backend == null || backend.isEmpty()) return "已 Root";
            return backend;
        }

        String capabilityText() {
            if (!granted) return "等待 Root 授权";
            StringBuilder sb = new StringBuilder();
            if (isMagisk()) sb.append("Magisk 模块 / Zygisk / DenyList");
            if (isKsu()) {
                if (sb.length() > 0) sb.append(" · ");
                sb.append("KSU 模块 / Action / WebUI / 元模块");
            }
            if (isApatch()) {
                if (sb.length() > 0) sb.append(" · ");
                sb.append("APatch 模块 / KernelPatch");
            }
            if (sb.length() == 0) sb.append("通用 su 后端");
            return sb.toString();
        }

        String kernelDisplay() {
            if (kernelShort == null || kernelShort.isEmpty()) return "内核未知";
            return kernelShort + " 系 · " + kernelKmi;
        }

        String kernelSupportText() {
            return KernelCompat.supportText(kernel);
        }
    }

    private static final String[][] KNOWN_MANAGERS = new String[][]{
            {"com.rifsxd.ksunext", "KernelSU Next"},
            {"com.sukisu.ultra", "SukiSU Ultra"},
            {"com.sevenk.core", "7kimisu"},
            {"dev.maplesu.manager", "MapleSU"},
            {"io.milksu.manager", "MilkSU"},
            {"com.kowx712.supermanager", "KowSU"},
            {"com.resukisu.resukisu", "BakaSU"},
            {"io.github.seyud.weave", "WeaveMask"},
            {"me.bmax.apatch", "APatch"},
            {"io.github.vvb2060.magisk", "Alpha"},
            {"me.yuki.folk", "FolkPatch"},
            {"com.topjohnwu.magisk", "Magisk"},
            {"me.weishu.kernelsu", "KernelSU 系"},
            {"io.github.huskydg.magisk", "小绿定制"}
    };

    private final Context ctx;

    RootManager(Context c) {
        this.ctx = c.getApplicationContext();
    }

    Info detect() {
        Info info = new Info();
        info.model = Build.MODEL == null ? "Android" : Build.MODEL;
        info.android = Build.VERSION.RELEASE == null ? "" : Build.VERSION.RELEASE;

        Shell.resetSu();
        Shell.Result r = Shell.run(detectScript(), 30000L);
        String rawOut = r.out == null ? "" : r.out;
        String hints = section(rawOut, "@@ESCALATION").trim();
        info.suExec = r.suExec;
        info.externalBridge = !r.channel.isEmpty();
        info.bridgeKind = r.bridgeKind;
        info.bridgeState = r.bridgeState;
        info.bridgeDetail = r.bridgeDetail;
        info.suProbe = r.attempt + "\nbinder: " + r.bridgeState + "\n"
                + r.bridgeDetail + "\nescalation_hints="
                + hints.replace('\n', ' ') + "\n";
        info.grantHint = r.permissionHint;
        info.raw = "su_exec=" + info.suExec + "\n"
                + "external_bridge=" + info.externalBridge + "\n"
                + "bridge_kind=" + info.bridgeKind + "\n"
                + "bridge_state=" + info.bridgeState + "\n"
                + "bridge_detail=" + info.bridgeDetail.replace('\n', ' ') + "\n"
                + "grant_hint=" + info.grantHint.replace('\n', ' ') + "\n"
                + rawOut;

        // A truncated/aborted script must never be read as Root. The trailing marker proves the
        // su shell ran to completion. Scan every id line: external su often prints a banner or
        // warning before `uid=0(root)`, and Shell.uidOk() accepts exactly the same lines. Using
        // only the first line made a real escalation grant show up as "未安装".
        boolean idOk = false;
        for (String line : section(info.raw, "@@ID").split("\\n")) {
            String t = line.trim();
            if (t.equals("0") || t.startsWith("uid=0(")) {
                idOk = true;
                break;
            }
        }
        // @@END proves the script ran to completion, but a TIMEOUT may carry that marker in
        // partial output. Never call an unfinished shell a granted Root session.
        boolean completed = r.ok() && !rawOut.trim().startsWith("TIMEOUT")
                && !rawOut.trim().startsWith("EXEC_ERROR");
        info.granted = completed && info.raw.contains("@@END") && idOk;
        // Only attach the SELinux guidance when there really is no Root; otherwise a successful
        // grant can surface as an error in the diagnostic log.
        if (!info.granted && !info.grantHint.isEmpty()) {
            info.error = info.grantHint + "\n" + rawOut;
        } else if (!info.granted && r.code == -1) {
            info.error = r.out;
        }

        info.suPath = firstLine(section(info.raw, "@@SU"));
        info.magiskPath = firstLine(section(info.raw, "@@MAGISK_PATH"));
        info.ksudPath = firstLine(section(info.raw, "@@KSUD_PATH"));
        info.ksudExec = firstLine(section(info.raw, "@@KSUD_EXEC"));
        info.apdPath = firstLine(section(info.raw, "@@APD_PATH"));
        info.selinux = firstLine(section(info.raw, "@@SELINUX"));
        info.kernel = firstLine(section(info.raw, "@@KERNEL"));
        String boot = section(info.raw, "@@BOOT").trim();
        for (String line : boot.split("\\n")) {
            if (line.startsWith("verified=")) info.verifiedBoot = line.substring("verified=".length()).trim();
            if (line.startsWith("locked=")) info.flashLocked = line.substring("locked=".length()).trim();
        }
        String parts = section(info.raw, "@@PARTITIONS").trim();
        for (String line : parts.split("\\n")) {
            String t = line.trim();
            if (t.isEmpty()) continue;
            if (t.startsWith("slot=")) {
                info.slotSuffix = t.substring(5).trim();
                continue;
            }
            info.bootPartitions = info.bootPartitions.isEmpty() ? t : info.bootPartitions + " " + t;
            if (t.equals("boot")) info.hasBoot = true;
            if (t.startsWith("init_boot")) info.hasInitBoot = true;
            if (t.startsWith("vendor_boot")) info.hasVendorBoot = true;
            if (t.startsWith("boot_") || t.startsWith("init_boot_") || t.startsWith("vendor_boot_"))
                info.abPartition = true;
        }
        String props = section(info.raw, "@@PROPS").trim();
        for (String line : props.split("\\n")) {
            if (line.startsWith("android=") && line.length() > 8) info.android = line.substring(8).trim();
            if (line.startsWith("model=") && line.length() > 6) info.model = line.substring(6).trim();
        }

        String modules = section(info.raw, "@@MODULES").trim();
        if (!modules.isEmpty()) {
            for (String line : modules.split("\\n")) {
                if (!line.trim().isEmpty()) info.moduleCount++;
            }
        }

        String magiskVersion = firstLine(section(info.raw, "@@MAGISK_VER"));
        String ksudVersion = firstLine(section(info.raw, "@@KSUD_VER"));
        String apdVersion = firstLine(section(info.raw, "@@APD_VER"));

        // Arbitrate the backend that OWNS THIS su session; never OR three independent probes.
        // A path hint outranks leftover files. With no path hint, one working version probe is
        // conclusive; several probes are just leftovers, so stay "通用 su" instead of guessing
        // APatch > KSU > Magisk and installing into an inactive backend.
        String suEvidence = ((info.suExec == null ? "" : info.suExec) + " "
                + (info.suPath == null ? "" : info.suPath)).toLowerCase(Locale.ROOT);
        boolean pathApatch = suEvidence.contains("apd") || suEvidence.contains("apatch");
        boolean pathKsu = suEvidence.contains("ksud") || suEvidence.contains("kernelsu")
                || suEvidence.contains("ksu");
        boolean pathMagisk = suEvidence.contains("magisk");
        int pathHints = (pathApatch ? 1 : 0) + (pathKsu ? 1 : 0) + (pathMagisk ? 1 : 0);
        int probes = (!apdVersion.isEmpty() ? 1 : 0) + (!ksudVersion.isEmpty() ? 1 : 0)
                + (!magiskVersion.isEmpty() ? 1 : 0);
        // A path hint alone is only a candidate. Without a live version probe it must not drive
        // ownKernelRoot/MODE_WORKING: a leftover su binary can still sit in a ksu/apd-named path.
        if (pathHints == 1 && probes >= 1) {
            info.apatchActive = pathApatch;
            info.ksuActive = pathKsu;
            info.magiskActive = pathMagisk;
        } else if (pathHints == 0 && probes == 1) {
            info.apatchActive = !apdVersion.isEmpty();
            info.ksuActive = !ksudVersion.isEmpty();
            info.magiskActive = !magiskVersion.isEmpty();
        } else if (probes == 1) {
            // Ambiguous path hints but exactly one working version probe: trust the probe.
            info.apatchActive = !apdVersion.isEmpty();
            info.ksuActive = !ksudVersion.isEmpty();
            info.magiskActive = !magiskVersion.isEmpty();
        } else {
            info.apatchActive = false;
            info.ksuActive = false;
            info.magiskActive = false;
        }
        // Our patched image exposes ksud (5/6 系) or apd via kpimg (4 系); neither installs a
        // Manager app. Requiring one of the two version probes keeps a bare "su exists" from
        // being mislabeled as 工作中, while no longer depending on ksud alone. If path hints are
        // ambiguous but a ksud/apd probe works, still treat as own kernel root.
        info.ownKernelRoot = (info.ksuActive || info.apatchActive) && (!ksudVersion.isEmpty() || !apdVersion.isEmpty());
        if (!info.ownKernelRoot && probes >= 1 && !magiskVersion.isEmpty() && ksudVersion.isEmpty() && apdVersion.isEmpty()) {
            info.ownKernelRoot = false;
        }

        // LKM evidence comes only from the same su session's working ksud. A stale file or a
        // manager app cannot turn a built-in GKI root into "LKM 模式".
        String lkmInfo = section(info.raw, "@@LKM_INFO").toLowerCase(Locale.ROOT);
        info.lkm = lkmInfo.contains("lkm: true") || lkmInfo.contains("lkm=true");
        info.lateLoad = lkmInfo.contains("late_load: true") || lkmInfo.contains("late_load=true");
        info.raw = "lkm=" + info.lkm + "\nlate_load=" + info.lateLoad + "\n" + info.raw;

        if (info.apatchActive) {
            info.backend = info.apdPath.contains("folk") ? "FolkPatch" : "APatch";
            info.version = apdVersion;
        } else if (info.ksuActive) {
            info.backend = "KernelSU 系";
            info.version = ksudVersion;
        } else if (info.magiskActive) {
            info.backend = "Magisk";
            info.version = magiskVersion;
        } else if (info.granted && !info.suPath.isEmpty()) {
            info.backend = "通用 su";
            info.version = "";
        } else if (info.granted) {
            info.backend = "已 Root";
        } else {
            info.backend = "未检测到 Root";
        }

        // Installed manager apps are only used to label a backend that is already proven active.
        // Merely having Magisk/KSU/APatch installed must not change the mode of an external su.
        List<String[]> managers = installedManagers();
        refineBackend(info, managers);

        // DF/DirtyFrag, GhostKey CVE98260 and GhostLock stage su/ksud in /data/local/tmp or
        // /data/user_de/0/df.root before handing off to KernelSU. Session-linked evidence and a
        // configured qingcheng SU manager outrank an installed manager app. Weak leftovers only
        // count when this session has no active local manager, so stale files cannot steal a
        // later Magisk/KSU/APatch grant.
        boolean knownManagerLocal = info.hasKnownManager();
        // File-enumeration hints ([ -e ] / grep -s) and the "first existing su path"
        // are NOT session-linked: stale tool files must not survive a later local
        // manager grant. Only the actually executed paths stay un-gated.
        boolean executedExternal = startsWithEscalationStage(info.suExec)
                || startsWithEscalationStage(info.ksudExec)
                || (startsWithEscalationStage(info.suPath) && !knownManagerLocal);
        boolean fileStrongHint = hints.contains("qingcheng_su_manager")
                || hints.contains("/data/user_de/0/df.root/ksud")
                || isNamedToolPath(info.suPath);
        boolean strongExternalHint = (fileStrongHint && !knownManagerLocal)
                || isNamedToolPath(info.suExec) || isNamedToolPath(info.ksudExec);
        boolean weakToolHint = hints.contains("yhroot") || hints.contains("cve98260")
                || hints.contains("ghostlock") || hints.contains("df.root")
                || hints.contains("dfsu") || hints.contains("dfroot") || hints.contains("dirtyfrag");
        boolean toolFileHint = strongExternalHint || weakToolHint;
        // A manager allowlist entry alone is not proof of escalation: on a normal KSU device the
        // user grants us Root and lands in that file too. Only treat it as LKM evidence when
        // there is no active local manager, or when this session already has tool/Binder evidence.
        boolean allowlistEvidence = hints.contains("qingcheng_su_manager_allowlist")
                && (!knownManagerLocal || info.externalBridge || executedExternal);
        info.externalEscalation = info.granted && (info.externalBridge || executedExternal
                || strongExternalHint || allowlistEvidence
                || (weakToolHint && !knownManagerLocal));

        if (info.externalEscalation) {
            if (hints.contains("cve98260") || info.suExec.contains("cve98260")
                    || info.suPath.contains("cve98260") || info.ksudExec.contains("cve98260")) {
                info.escalation = "GhostKey CVE98260";
            } else if (hints.contains("ghostlock") || info.suExec.contains("ghostlock")
                    || info.suPath.contains("ghostlock") || info.ksudExec.contains("ghostlock")) {
                info.escalation = "GhostLock";
            } else if (hints.contains("yhroot") || hints.contains("df.root")
                    || hints.contains("dfsu") || hints.contains("dfroot") || hints.contains("dirtyfrag")
                    || hints.contains("qingcheng_su_manager")
                    || hints.contains("qingcheng_su_manager_allowlist")
                    || isNamedToolPath(info.suExec) || isNamedToolPath(info.suPath)
                    || isNamedToolPath(info.ksudExec)) {
                info.escalation = "月虹 DF/DirtyFrag";
            } else if (info.externalBridge && !info.bridgeKind.isEmpty()) {
                info.escalation = "stellar".equals(info.bridgeKind)
                        ? "Stellar Binder" : "Shizuku Binder";
            } else {
                info.escalation = "外部临时提权";
            }
            info.backend = info.isKsu()
                    ? "KernelSU（" + info.escalation + "）"
                    : info.escalation;
        }
        info.raw = "external_escalation=" + info.externalEscalation + "\n"
                + "escalation=" + info.escalation + "\n"
                + "executed_external=" + executedExternal + "\n"
                + "strong_external_hint=" + strongExternalHint + "\n"
                + "weak_tool_hint=" + weakToolHint + "\n"
                + "known_manager_local=" + knownManagerLocal + "\n"
                + "allowlist_evidence=" + allowlistEvidence + "\n"
                + "external_priority=true\n" + info.raw;
        info.suProbe += "external_escalation=" + info.externalEscalation
                + "\nescalation=" + info.escalation
                + "\nexecuted_external=" + executedExternal
                + "\nstrong_external_hint=" + strongExternalHint
                + "\nweak_tool_hint=" + weakToolHint
                + "\nknown_manager_local=" + knownManagerLocal
                + "\nallowlist_evidence=" + allowlistEvidence
                + "\nexternal_priority=true\n";

        if (info.selinux.isEmpty()) info.selinux = readPropNoRoot("getenforce");
        if (info.selinux.isEmpty()) info.selinux = "未知";
        if (info.kernel.isEmpty()) info.kernel = System.getProperty("os.version", "");
        info.kernelShort = KernelCompat.majorMinor(info.kernel);
        info.kernelKmi = KernelCompat.kmi(info.kernel);
        info.kernelSupported = KernelCompat.supported(info.kernel);
        return info;
    }

    private void refineBackend(Info info, List<String[]> managers) {
        if (info.isKsu()) {
            String[] preference = {"KernelSU Next", "SukiSU Ultra", "7kimisu", "MapleSU",
                    "MilkSU", "KowSU", "BakaSU", "WeaveMask", "KernelSU 系"};
            for (String want : preference) {
                for (String[] m : managers) {
                    if (want.equals(m[1])) {
                        info.backend = m[1];
                        info.managerPackage = m[0];
                        info.managerLabel = m[1];
                        return;
                    }
                }
            }
        } else if (info.isApatch()) {
            for (String[] m : managers) {
                if ("APatch".equals(m[1]) || "FolkPatch".equals(m[1])) {
                    info.backend = m[1];
                    info.managerPackage = m[0];
                    info.managerLabel = m[1];
                    return;
                }
            }
        } else if (info.isMagisk()) {
            for (String[] m : managers) {
                if ("Alpha".equals(m[1]) || "Magisk".equals(m[1]) || "小绿定制".equals(m[1])) {
                    info.backend = m[1];
                    info.managerPackage = m[0];
                    info.managerLabel = m[1];
                    return;
                }
            }
        }
    }

    private List<String[]> installedManagers() {
        List<String[]> out = new ArrayList<>();
        PackageManager pm = ctx.getPackageManager();
        for (String[] pair : KNOWN_MANAGERS) {
            try {
                pm.getApplicationInfo(pair[0], 0);
                // Keep the canonical label here: refineBackend() matches against these names.
                // A device-localized or user-renamed app label would break backend detection.
                out.add(new String[]{pair[0], pair[1]});
            } catch (Exception ignored) {
            }
        }
        return out;
    }

    private static String readPropNoRoot(String cmd) {
        Shell.Result r = Shell.runNoRoot(cmd, 4000L);
        return firstLine(r.out);
    }

    static String section(String text, String marker) {
        if (text == null) return "";
        String[] lines = text.split("\\n");
        StringBuilder out = new StringBuilder();
        boolean inside = false;
        for (String line : lines) {
            String t = line.trim();
            if (t.equals(marker)) {
                inside = true;
                continue;
            }
            if (inside && t.startsWith("@@")) break;
            if (inside) out.append(line).append('\n');
        }
        return out.toString();
    }

    private static boolean startsWithEscalationStage(String path) {
        if (path == null) return false;
        return path.startsWith("/data/local/tmp/")
                || path.startsWith("/data/user_de/0/df.root/")
                || path.startsWith("/data/local/tmp/dfsu")
                || path.startsWith("/data/local/tmp/dfroot");
    }

    /** Named escalation-tool staging paths, used for labels; generic tmp su stays generic. */
    private static boolean isNamedToolPath(String path) {
        if (path == null) return false;
        String p = path.toLowerCase(java.util.Locale.ROOT);
        return p.contains("yhroot") || p.contains("yuehong") || p.contains("cve98260")
                || p.contains("ghostlock") || p.contains("df.root") || p.contains("dfsu")
                || p.contains("dfroot") || p.contains("dirtyfrag");
    }

    static String firstLine(String s) {
        if (s == null) return "";
        String[] lines = s.split("\\n");
        for (String line : lines) {
            String t = line.trim();
            if (t.isEmpty() || t.startsWith("@@")) continue;
            if (t.startsWith("sh:") || t.contains("not found")
                    || t.contains("Permission denied") || t.contains("EXEC_ERROR")) continue;
            return t;
        }
        return "";
    }

    private static String detectScript() {
        return ""
                + "echo '@@ID'; id 2>/dev/null\n"
                + "echo '@@SU'; command -v su 2>/dev/null\n"
                + "for x in /system/bin/su /system/xbin/su /sbin/su /vendor/bin/su /odm/bin/su /product/bin/su /apex/com.android.virt/bin/su /debug_ramdisk/su /data/local/tmp/su /data/adb/su /data/adb/magisk/su /data/adb/ksu/bin/su /data/adb/ap/bin/su /data/adb/apatch/bin/su /data/adb/kernelpatch/su /data/local/tmp/dfsu/su /data/local/tmp/dfroot/su /data/user_de/0/df.root/su /data/local/tmp/yuehong/su /data/local/tmp/cve98260-app/su /data/local/tmp/ghostlock-app/su; do [ -x \"$x\" ] && echo \"$x\"; done\n"
                + "echo '@@MAGISK_PATH'\n"
                + "QC_MAGISK_BINS='/data/adb/magisk/magisk /data/adb/magisk/magisk64 /data/adb/magisk/magisk32 /data/local/tmp/magisk/magisk /data/local/tmp/magisk/magisk64'\n"
                + "for x in $QC_MAGISK_BINS; do [ -x \"$x\" ] && echo \"$x\" && break; done\n"
                + "command -v magisk 2>/dev/null\n"
                + "echo '@@KSUD_PATH'\n"
                + "QC_KSUD_BINS='/data/local/tmp/ksud /data/local/tmp/yuehong/ksud /data/local/tmp/cve98260-app/ksud /data/local/tmp/ghostlock-app/ksud /data/user_de/0/df.root/ksud /data/local/tmp/dfsu/ksud /data/local/tmp/dfroot/ksud /data/adb/ksud /data/adb/ksu/bin/ksud /data/adb/ksu/bin/ksud64 /data/adb/kernelpatch/ksud /data/adb/sevenk/ksud /data/adb/sevenk/bin/ksud'\n"
                + "for x in $QC_KSUD_BINS; do [ -x \"$x\" ] && echo \"$x\" && break; done\n"
                + "command -v ksud 2>/dev/null\n"
                + "echo '@@APD_PATH'\n"
                + "QC_APD_BINS='/data/local/tmp/apd /data/adb/apd /data/adb/ap/bin/apd /data/adb/apatch/bin/apd /data/adb/kernelpatch/apd /data/adb/kpatch'\n"
                + "for x in $QC_APD_BINS; do [ -x \"$x\" ] && echo \"$x\" && break; done\n"
                + "command -v apd 2>/dev/null\n"
                + "echo '@@MAGISK_VER'\n"
                + "for x in $QC_MAGISK_BINS; do [ -x \"$x\" ] && \"$x\" -v 2>/dev/null && break; done\n"
                + "command -v magisk >/dev/null 2>&1 && magisk -v 2>/dev/null\n"
                + "echo '@@KSUD_VER'\n"
                + "for x in $QC_KSUD_BINS; do [ -x \"$x\" ] && \"$x\" -V 2>/dev/null && break; done\n"
                + "command -v ksud >/dev/null 2>&1 && ksud -V 2>/dev/null\n"
                + "echo '@@KSUD_EXEC'\n"
                + "for x in $QC_KSUD_BINS; do if [ -x \"$x\" ] && \"$x\" -V >/dev/null 2>&1; then echo \"$x\"; break; fi; done\n"
                + "command -v ksud >/dev/null 2>&1 && ksud -V >/dev/null 2>&1 && command -v ksud\n"
                + "echo '@@LKM_INFO'\n"
                + "QC_LKM_DONE=0\n"
                + "for x in $QC_KSUD_BINS; do if [ \"$QC_LKM_DONE\" -eq 0 ] && [ -x \"$x\" ] "
                + "&& \"$x\" -V >/dev/null 2>&1; then \"$x\" debug info 2>/dev/null; QC_LKM_DONE=1; fi; done\n"
                + "if [ \"$QC_LKM_DONE\" -eq 0 ] && command -v ksud >/dev/null 2>&1 "
                + "&& ksud -V >/dev/null 2>&1; then ksud debug info 2>/dev/null; fi\n"
                + "echo '@@APD_VER'\n"
                + "for x in $QC_APD_BINS; do [ -x \"$x\" ] && \"$x\" -V 2>/dev/null && break; done\n"
                + "command -v apd >/dev/null 2>&1 && apd -V 2>/dev/null\n"
                + "echo '@@ESCALATION'\n"
                + "for x in /data/local/tmp/yhroot_ksu_activate.sh /data/local/tmp/cve98260-app /data/local/tmp/ghostlock-app /data/user_de/0/df.root /data/user_de/0/df.root/ksud /data/user_de/0/df.root/shared_prefs/dfroot.xml /data/local/tmp/dfsu /data/local/tmp/dfroot /data/local/tmp/dfsu/su /data/local/tmp/dfroot/su; do [ -e \"$x\" ] && echo \"$x\"; done\n"
                + "grep -s 'com.qingcheng.mask' /data/user_de/0/df.root/shared_prefs/dfroot.xml >/dev/null 2>&1 && echo 'qingcheng_su_manager'\n"
                + "grep -s 'com.qingcheng.mask' /data/adb/ksu/.allowlist 2>/dev/null && echo 'qingcheng_su_manager_allowlist'\n"
                + "echo '@@MODULES'; ls -1 /data/adb/modules 2>/dev/null\n"
                + "echo '@@SELINUX'; getenforce 2>/dev/null\n"
                + "echo '@@KERNEL'; uname -r 2>/dev/null\n"
                + "echo '@@PROPS'; echo \"android=$(getprop ro.build.version.release 2>/dev/null)\"; echo \"model=$(getprop ro.product.model 2>/dev/null)\"\n"
                + "echo '@@BOOT'; echo \"verified=$(getprop ro.boot.verifiedbootstate 2>/dev/null)\"; echo \"locked=$(getprop ro.boot.flash.locked 2>/dev/null)\"\n"
                + "echo '@@PARTITIONS'\n"
                + "for p in boot boot_a boot_b init_boot init_boot_a init_boot_b vendor_boot vendor_boot_a vendor_boot_b; do\n"
                + "  for base in /dev/block/by-name /dev/block/platform/*/by-name /dev/block/platform/*/*/by-name; do\n"
                + "    [ -e \"$base/$p\" ] && { echo \"$p\"; break; }\n"
                + "  done\n"
                + "done\n"
                + "echo \"slot=$(getprop ro.boot.slot_suffix 2>/dev/null)\"\n"
                + "echo '@@PATHS'; for x in /data/adb/modules /data/adb/ksu /data/adb/ap /data/adb/magisk; do [ -e \"$x\" ] && echo \"$x\"; done\n"
                + "echo '@@MANAGERS'; pm list packages 2>/dev/null | grep -Ei 'magisk|kernelsu|ksunext|sukisu|apatch|maplesu|milksu|kowx|sevenk|resukisu|weave|folk'\n"
                + "echo '@@END'\n";
    }
}

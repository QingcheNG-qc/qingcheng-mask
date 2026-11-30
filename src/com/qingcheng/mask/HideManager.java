package com.qingcheng.mask;

import android.content.Context;
import android.os.SystemClock;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** One-tap environment hiding: kernel features + Zygisk modules + key attestation. */
final class HideManager {

    /** Pinned SHA-256 of assets/patch/qc-hide.kpm; must match build.ps1 hash guard. */
    private static final String KPM_SHA256 =
            "43288e75595d10316dc950be9215271f24e89571448ce94a69618ba862e878af";

    interface Progress {
        void step(String line);
    }

    static final class Step {
        final String name;
        final String desc;
        boolean modulePresent;
        boolean configured;
        String detail = "";

        Step(String name, String desc) {
            this.name = name;
            this.desc = desc;
        }
    }

    static final class Status {
        boolean available;
        boolean effectReadable;
        String message = "";
        Step fuse = new Step("FuseHide", "按 UID 隐藏 /sdcard 路径");
        Step hma = new Step("HMA-OSS", "检测软件视角隐藏面具/管理器");
        Step zygisk = new Step("Zygisk Next", "仅还原挂载 / 匿名内存 / 内置链接器");
        Step kernel = new Step("内核级隐藏", "SELinux hide / Kernel umount / DenyList");
        Step tricky = new Step("TrickyStore", "A 模式 + 检测包/游戏 target");
        Step kpm = new Step("qc-hide KPM", "statx/getdents64/mountinfo 视图融合（回读 status）");
        Step keymint = new Step("隐藏 BL", "KeyMint / 启动状态伪装");
        Step ommega = new Step("远程 TEE 转发", "Ommega 配置 / 在线 B 端 / 链根实证");
        boolean ommegaPresent;
        boolean ommegaConfigured;
        boolean ommegaRelayOnline;
        boolean ommegaConflict;
        String ommegaDetail = "";
        boolean selinuxHide;
        String selinuxHideDetail = "";
        boolean apatchHide;
        String apatchHideDetail = "";
        boolean fpHide;
        String fpHideDetail = "";
        boolean fpUmount;
        String fpUmountDetail = "";
        boolean fpPathHide;
        String fpPathHideDetail = "";
        boolean fpSpoof;
        String fpSpoofDetail = "";
        boolean selinuxHideEffective;
        boolean mountHideEffective;
        boolean kernelUmountEffective;
        boolean apatchHideEffective;
        boolean fpHideEffective;
        boolean fpUmountEffective;
        boolean fpPathHideEffective;
        boolean fpSpoofEffective;
        boolean hmaEffective;
        boolean kpmEffective;
        String kpmDetail = "";
        String effectDetail = "";
        boolean mountHide;
        String mountHideDetail = "";
        boolean kernelUmount;
        String kernelUmountDetail = "";
        /** Inverse KSU feature view: true means umount_modules=0 and module mounts stay visible. */
        boolean ksuModulesOpen;
        boolean ksuModulesDesired;
        boolean ksuModulesSupported;
        /** False while a module-mount write is still waiting for a reboot to take full effect. */
        boolean ksuModulesPostReboot = true;
        String ksuModulesOpenDetail = "";
        boolean denyList;
        String denyListDetail = "";
        int detectTargets;
    }

    static final class Result {
        final boolean ok;
        final int completed;
        final String log;

        Result(boolean ok, int completed, String log) {
            this.ok = ok;
            this.completed = completed;
            this.log = log;
        }
    }

    private final Context ctx;

    HideManager(Context c) {
        this.ctx = c.getApplicationContext();
    }

    Status detect(RootManager.Info info) {
        Status s = new Status();
        if (info == null || !info.granted) {
            s.message = "需要 Root 授权后才能检测隐藏模块。";
            return s;
        }
        Shell.Result sr = Shell.run(statusScript(), 30000L);
        // "Marker exists" is not "hide works". Probe once as Root and once as an installed
        // detector's real UID. Shell UID 2000 is NOT a detector UID and is UID-scope blind.
        Shell.Result er = Shell.run(effectScript(), 25000L);
        boolean effectReadable = er.ok() && er.out != null
                && !er.out.trim().startsWith("TIMEOUT")
                && !er.out.trim().startsWith("EXEC_ERROR");
        String effectOut = effectReadable ? er.out : "";
        s.effectReadable = effectReadable;
        String rootEffect = RootManager.section(effectOut, "@@ROOT_EFFECT");
        String userEffect = RootManager.section(effectOut, "@@APP_EFFECT");
        String allUids = RootManager.section(effectOut, "@@ALL_UIDS");
        String targetUid = effectValue(effectOut, "target_uid");
        String targetPkg = effectValue(effectOut, "target_pkg");
        if (sr.code == -1 || sr.out == null) {
            s.available = false;
            s.message = "读取隐藏状态失败：" + (sr.out == null ? "无输出" : sr.out)
                    + "。请确认 Root 授权后重试。";
            return s;
        }
        s.available = true;
        if (!effectReadable) {
            // A timed-out/aborted probe is a READ failure, not evidence that hiding is absent.
            // Never let the caller render "未生效/待重启" from an empty effectOut.
            s.effectDetail = "隐藏效果读取失败：" + (er.out == null ? "无输出" : er.out.trim())
                    + "。已配置项不能据此判定未生效，请确认 Root 后重试。";
        }
        String out = sr.out;
        String mods = RootManager.section(out, "@@MODS");
        // module.prop id is authoritative; directory names are only a fallback for old modules.
        String moduleIds = RootManager.section(out, "@@MODULE_IDS");
        String fuseApp = RootManager.section(out, "@@FUSE_APP").trim();
        String fuseCount = RootManager.firstLine(RootManager.section(out, "@@FUSE_COUNT"));
        String hmaDir = RootManager.firstLine(RootManager.section(out, "@@HMA_DIR"));
        String hmaCount = RootManager.firstLine(RootManager.section(out, "@@HMA_COUNT"));
        // Shell greps only prove that strings exist somewhere in the file. Parse the same config
        // in Java so a target in an unused template is not counted as configured.
        if (!hmaDir.isEmpty()) {
            try {
                Shell.Result hc = Shell.run("cat " + Shell.quote(hmaDir + "/config.json") + "\n", 15000L);
                if (hc.ok() && hc.out != null) {
                    List<String> hmaTargets = new ArrayList<>(DetectCatalog.allPackages(ctx));
                    for (String m : DetectCatalog.HIDE_MANAGERS) hmaTargets.add(m);
                    hmaCount = String.valueOf(hmaConfiguredCount(hc.out, hmaTargets));
                }
            } catch (Exception ignored) {
            }
        }
        String tsCount = RootManager.firstLine(RootManager.section(out, "@@TS_COUNT"));
        String zy = RootManager.firstLine(RootManager.section(out, "@@ZYGISK"));
        String sel = RootManager.section(out, "@@SELHIDE").trim();
        String apHide = RootManager.firstLine(RootManager.section(out, "@@AP_SELHIDE"));
        String fpBackend = RootManager.section(out, "@@FP_BACKEND").trim();
        String fpHideVal = RootManager.firstLine(RootManager.section(out, "@@FP_HIDE"));
        String fpUmountVal = RootManager.firstLine(RootManager.section(out, "@@FP_UMOUNT"));
        String fpPathVal = RootManager.firstLine(RootManager.section(out, "@@FP_PATHHIDE"));
        String fpSpoofVal = RootManager.firstLine(RootManager.section(out, "@@FP_SPOOF"));
        String umount = RootManager.section(out, "@@KUMOUNT").trim();
        String mount = RootManager.section(out, "@@MOUNTHIDE").trim();
        String ksuModules = RootManager.section(out, "@@KSUMODULES").trim();
        String deny = RootManager.firstLine(RootManager.section(out, "@@DENYLIST"));
        String key = RootManager.section(out, "@@KEYMINT").trim();
        String om = RootManager.section(out, "@@OMMEGA").trim();
        String props = RootManager.section(out, "@@PROPS").trim();
        String rootAdb = effectValue(rootEffect, "adb");
        String userAdb = effectValue(userEffect, "adb");
        String rootMnt = effectValue(rootEffect, "mounts");
        String userMnt = effectValue(userEffect, "mounts");
        String rootMntInfo = effectValue(rootEffect, "mountinfo");
        String userMntInfo = effectValue(userEffect, "mountinfo");
        String rootSu = effectValue(rootEffect, "su");
        String userSu = effectValue(userEffect, "su");
        String rootEnf = effectValue(rootEffect, "enforce");
        String userEnf = effectValue(userEffect, "enforce");
        String rootUname = effectValue(rootEffect, "uname");
        String userUname = effectValue(userEffect, "uname");
        String rootRelease = effectValue(rootEffect, "release");
        String userRelease = effectValue(userEffect, "release");
        String rootFp = effectValue(rootEffect, "fingerprint");
        String userFp = effectValue(userEffect, "fingerprint");
        String rootDate = effectValue(rootEffect, "builddate");
        String userDate = effectValue(userEffect, "builddate");
        String rootHma = effectValue(rootEffect, "hma_visible");
        String userHma = effectValue(userEffect, "hma_visible");
        String rootMaps = effectValue(rootEffect, "maps");
        String userMaps = effectValue(userEffect, "maps");
        String rootSelfCmd = effectValue(rootEffect, "selfcmd");
        String userSelfCmd = effectValue(userEffect, "selfcmd");
        String rootBootCmd = effectValue(rootEffect, "bootcmd");
        String userBootCmd = effectValue(userEffect, "bootcmd");
        String rootBootCfg = effectValue(rootEffect, "bootconfig");
        String userBootCfg = effectValue(userEffect, "bootconfig");
        boolean selinuxEffective = !rootEnf.isEmpty() && !userEnf.isEmpty()
                && !rootEnf.equalsIgnoreCase(userEnf);
        // /data/adb is SELinux-restricted even on an unmodified device, so "app cannot stat it"
        // proves nothing. Only a real module-mount drop in both views counts as evidence:
        // /proc/mounts is the classic view, /proc/self/mountinfo is what Chunqiu/Native mount
        // scanners read. A drop in only one of them is NOT enough to claim "已生效".
        // `su <uid>` may fail (missing su, denied switch, timeout). Its `|| true` keeps the shell
        // alive, so an empty detector output MUST NOT be parsed as "0 mounts = hidden".
        boolean mountsEffective = numeric(rootMnt) && numeric(userMnt)
                && parseCount(rootMnt) > 0 && parseCount(userMnt) < parseCount(rootMnt);
        boolean mountinfoEffective = numeric(rootMntInfo) && numeric(userMntInfo)
                && parseCount(rootMntInfo) > 0 && parseCount(userMntInfo) < parseCount(rootMntInfo);
        // Worst case across ALL installed detector UIDs: any UID still seeing mounts, mountinfo
        // or su invalidates the hide. A UID whose probe produced no numeric data is NOT counted
        // as hidden — silence is an unknown, never evidence of success.
        int checkedUids = 0;
        int invalidUids = 0;
        int leakedUids = 0;
        int pathLeakedUids = 0;
        int expectedUids = parseCount(effectValue(effectOut, "target_count"));
        StringBuilder uidDetail = new StringBuilder();
        for (String line : allUids.split("\\n")) {
            if (!line.startsWith("uid=")) continue;
            String u = tokenValue(line, "uid");
            String m = tokenValue(line, "mnt");
            String inf = tokenValue(line, "info");
            String uSu = tokenValue(line, "su");
            if (!numeric(m) || !numeric(inf) || uSu.isEmpty()) {
                invalidUids++;
                uidDetail.append("\n  UID ").append(u)
                        .append(": 探测失败/无输出（不计入生效证据）");
                continue;
            }
            checkedUids++;
            boolean mountLeak = !numeric(rootMnt) || parseCount(m) >= parseCount(rootMnt);
            boolean infoLeak = !numeric(rootMntInfo) || parseCount(inf) >= parseCount(rootMntInfo);
            boolean suLeak = !"none".equals(uSu);
            if (mountLeak || infoLeak) leakedUids++;
            if (suLeak) pathLeakedUids++;
            uidDetail.append("\n  UID ").append(u).append(": mounts=").append(m)
                    .append(" mountinfo=").append(inf).append(" su=").append(uSu);
        }
        // Only trust the multi-UID verdict when every expected UID answered and none leaked.
        // A `su <uid>` probe runs in the su domain, not the app's real SELinux domain, so this
        // is evidence of mount/path visibility, NOT a guarantee for Maple's policy oracle.
        boolean multiUidOk = checkedUids > 0 && invalidUids == 0 && leakedUids == 0
                && (expectedUids <= 0 || checkedUids >= expectedUids);
        boolean hideEffective = mountsEffective && mountinfoEffective && multiUidOk;
        // UID-scoped path hide only counts when a real detector UID was resolved; our own UID
        // fallback is not in the FolkPatch uid list and would be a false negative.
        boolean pathEffective = !targetPkg.isEmpty() && !rootSu.isEmpty()
                && !"none".equals(rootSu) && "none".equals(userSu)
                && invalidUids == 0 && (checkedUids == 0 || pathLeakedUids == 0);
        boolean spoofEffective = !rootUname.isEmpty() && !userUname.isEmpty()
                && (!rootUname.equalsIgnoreCase(userUname)
                    || !rootRelease.equalsIgnoreCase(userRelease)
                    || !rootFp.equalsIgnoreCase(userFp)
                    || !rootDate.equalsIgnoreCase(userDate));
        s.apatchHideEffective = "1".equals(apHide.trim()) && selinuxEffective;
        s.fpHideEffective = "1".equals(fpHideVal.trim()) && hideEffective;
        s.fpUmountEffective = "1".equals(fpUmountVal.trim()) && hideEffective;
        s.fpPathHideEffective = "1".equals(fpPathVal.trim()) && pathEffective;
        s.fpSpoofEffective = "1".equals(fpSpoofVal.trim()) && spoofEffective;
        s.hmaEffective = !rootHma.isEmpty() && !userHma.isEmpty()
                && parseCount(userHma) < parseCount(rootHma);
        String detector = effectValue(rootEffect, "detector");
        s.effectDetail = "探测 UID：" + (checkedUids > 0 ? checkedUids + " 个已安装目标（首个 "
                + (targetUid.isEmpty() ? "未知" : targetUid) + " / "
                + (targetPkg.isEmpty() ? "?" : targetPkg) + "）"
                : (targetUid.isEmpty() ? "未知" : targetUid)
                    + "（" + (targetPkg.isEmpty() ? "未安装检测 App，退回本 App UID" : targetPkg) + "）")
                + "\n全 UID 判定：" + (checkedUids == 0 ? "无有效探测" :
                    (leakedUids == 0 && invalidUids == 0 ? "全部隐藏"
                            : leakedUids + " 个仍可见 / " + invalidUids + " 个探测失败"))
                + (expectedUids > checkedUids
                        ? "（预期 " + expectedUids + " 个，仅 " + checkedUids + " 个有数据）" : "")
                + (uidDetail.length() > 0 ? uidDetail.toString() : "")
                + "\nRoot：su=" + rootSu + " mounts=" + rootMnt + " mountinfo=" + rootMntInfo
                + " enforce=" + rootEnf + " kernel=" + rootUname + " 指纹=" + rootFp
                + " 构建时间=" + rootDate
                + "\n检测视角：su=" + userSu + " mounts=" + userMnt + " mountinfo=" + userMntInfo
                + " enforce=" + userEnf + " kernel=" + userUname + " 指纹=" + userFp
                + " 构建时间=" + userDate
                + "\n挂载隐藏判定：/proc/mounts " + (mountsEffective ? "已隐藏" : "仍可见/无差异")
                + " · /proc/self/mountinfo " + (mountinfoEffective ? "已隐藏" : "仍可见/无差异")
                + "（两项都隐藏才算生效，春秋类扫描读 mountinfo）"
                + "\nHMA 管理器包可见数：Root " + rootHma + " / 检测 UID " + userHma
                + "\n痕迹对比（仅记录，不改写）：self cmdline "
                + (rootSelfCmd.equalsIgnoreCase(userSelfCmd) ? "一致" : "不同")
                + " · boot cmdline "
                + (rootBootCmd.equalsIgnoreCase(userBootCmd) ? "一致" : "不同")
                + " · bootconfig "
                + (rootBootCfg.equalsIgnoreCase(userBootCfg) ? "一致" : "不同")
                + " · maps 命中 Root " + rootMaps + " / 检测 UID " + userMaps
                + "\n注：`su <uid>` 切到的是 su domain，非检测 App 真实 SELinux domain；"
                + "本探测只证实挂载/路径可见性，不能替代 Maple SelinuxPolicyOracleService 实测。"
                + "\n未改写内核启动参数 / maps / AVC / Kprobe；可见值伪装不等于硬件证明伪造"
                + "\n本项只判定 mount / path 视角；密钥 / 证明类状态请看「远程 TEE 转发」项"
                + "\n属性卫生：" + (props.isEmpty() ? "未读取到 service.d 状态" : props)
                + "（只恢复白名单出厂值，不碰 ro.boot.*，不清零属性区空洞）";
        if (!effectReadable) {
            // The empty probe above must never be rendered as "无有效探测/仍可见". Keep the
            // explicit READ failure and mark every comparison below as unknown.
            s.effectDetail = "隐藏效果读取失败：" + (er.out == null ? "无输出" : er.out.trim())
                    + "。本次没有可用探测数据，不能据此判定隐藏未生效；请确认 Root 后重试。";
        }
        s.detectTargets = DetectCatalog.installedCount(ctx);

        // Config-count probes cover the FULL configured set, not just packages installed here.
        // Use each probe's own denominator so we never print "已隐藏 40 / 1"; installedCount is
        // reported separately as a fact.
        int configFuseCount = DetectCatalog.allPackages(ctx).size();
        int configTsCount = configFuseCount;
        // HMA and TrickyStore also cover manager packages; FuseHide only receives detectors,
        // games and custom targets. Use the matching denominator for each probe.
        int configHmaCount = configFuseCount + DetectCatalog.HIDE_MANAGERS.length;
        int fuseN = parseCount(fuseCount);
        s.fuse.modulePresent = mods.contains("zygisk_fusehide") || "1".equals(fuseApp);
        s.fuse.configured = configFuseCount > 0 && fuseN > 0 && fuseN >= configFuseCount;
        s.fuse.detail = s.fuse.modulePresent
                ? ("已隐藏 " + fuseN + " / " + configFuseCount + " 个配置目标"
                        + "（本机已安装 " + s.detectTargets + " 个；配置命中不等于通过游戏反作弊）")
                : "未检测到 FuseHide 模块";

        int hmaN = parseCount(hmaCount);
        int targetCount = configHmaCount;
        s.hma.modulePresent = mods.contains("hma_oss_zygisk") || !hmaDir.isEmpty();
        s.hma.configured = !hmaDir.isEmpty() && hmaN >= targetCount;
        s.hma.detail = hmaDir.isEmpty()
                ? "未检测到 HMA-OSS 配置"
                : ("隐藏目标 " + hmaN + " / " + targetCount
                        + "（检测软件 + 游戏 + 自定义 + 面具/管理器）"
                        + (s.hma.configured ? "，规则已下发" : "，请重新下发配置")
                        + (s.hmaEffective ? "；检测 UID 视角管理器包更少（实测生效）"
                        : "；未能在检测 UID 视角证实（未安装目标或待重启）")
                        + "\n配置目录：" + hmaDir);

        KpmState kpmState = parseKpm(out);
        s.kpm.modulePresent = kpmState.present;
        // "Configured" for KPM can only mean the full status readback passed; a loaded module
        // with unverified hooks must never light up the card or the aggregate hide gate.
        s.kpmEffective = kpmState.verified();
        s.kpm.configured = s.kpmEffective;
        StringBuilder kd2 = new StringBuilder();
        kd2.append(kpmState.ctl ? "CTL0 可调用" : "CTL0 不可用（未找到 KernelPatch/supercall）");
        if (!kpmState.raw.isEmpty()) kd2.append("\n回读：").append(kpmState.raw);
        if (!kpmState.kallsyms) kd2.append("\n降级：未回读到 CONFIG_KALLSYMS=y，不能认为 hook 已装");
        if (kpmState.randstruct) kd2.append("\n降级：CONFIG_GCC_PLUGIN_RANDSTRUCT=y，mountinfo 偏移假设可能静默失效");
        if (kpmState.truncated) kd2.append("\n降级：UID 超过 8 个被截断，超出目标未生效");
        kd2.append("\nAVC 预期 off(external)：本模块不处理，需外部 selinux_hook；不计失败");
        kd2.append("\nautoload=").append(kpmState.autoload ? "1" : "0")
                .append("；仅 env 视图已回读，不代表游戏通过或硬件证明伪造");
        s.kpmDetail = kd2.toString();
        s.kpm.detail = (s.kpmEffective ? "status 回读达标" : "status 未达标/未验证") + "\n" + kd2;

        s.zygisk.modulePresent = mods.contains("zygisksu") || !zy.isEmpty();
        s.zygisk.configured = !zy.isEmpty();
        s.zygisk.detail = s.zygisk.configured ? ("控制命令：" + zy) : "未检测到 Zygisk Next";

        // @@SELHIDE can carry both "ksud=..." and "apatch=1"; read them independently so the
        // KSU toggle and the APatch marker toggle never light up from each other's state.
        // ksud's `feature get` prints several lines (Feature:/Description:/Value:/Status:),
        // so the whole response is flattened into one line before it reaches this parser.
        String ksudSel = "";
        for (String line : sel.split("\n")) {
            String t = line.trim();
            if (t.startsWith("ksud=")) {
                ksudSel = t.substring(5).trim();
                break;
            }
        }
        int selState = featureState(ksudSel);
        s.selinuxHide = selState == 1;
        s.selinuxHideEffective = s.selinuxHide && selinuxEffective;
        s.selinuxHideDetail = ksudSel.isEmpty() ? "未读取到 KernelSU selinux_hide 状态（当前可能不是 KSU 后端）"
                : (selState < 0 ? "当前后端不支持或由模块托管 selinux_hide\n后端返回：" + ksudSel
                : (s.selinuxHide ? (s.selinuxHideEffective
                    ? "已开启，检测视角 getenforce 与 Root 不同（实测生效）"
                    : "已开启，但检测视角未观察到 SELinux 差异（待重启或未生效）")
                : "未开启\n后端返回：ksud=" + ksudSel));
        s.apatchHide = "1".equals(apHide.trim());
        s.apatchHideDetail = s.apatchHide
                ? (s.apatchHideEffective
                    ? "已写入标记，且检测视角 getenforce 与 Root 不同（实测生效）"
                    : "已写入标记，但检测视角未观察到 SELinux 差异（待重启或未生效）")
                : "未检测到 APatch/KernelPatch selinux_hide 标记";

        // KernelPatch branch (APatch / FolkPatch) uses marker files under /data/adb/ap.
        // Legacy FolkPatch paths under /data/adb are accepted as well.
        s.fpHide = "1".equals(fpHideVal.trim());
        s.fpHideDetail = s.fpHide
                ? (s.fpHideEffective ? "已启用，检测视角看不到模块挂载 / 目录（实测生效）"
                    : "已启用标记，但检测视角仍可见（待重启或未生效）")
                : "未启用 FolkPatch Hide";
        s.fpUmount = "1".equals(fpUmountVal.trim());
        s.fpUmountDetail = s.fpUmount
                ? (s.fpUmountEffective ? "已启用，检测视角挂载表已缺少模块挂载（实测生效）"
                    : "已启用标记，但检测视角仍可见挂载（待重启或未生效）")
                : "未启用 FolkPatch Umount 服务";
        s.fpPathHide = "1".equals(fpPathVal.trim());
        String fpPathCount = RootManager.firstLine(RootManager.section(out, "@@FP_PATH_COUNT"));
        s.fpPathHideDetail = s.fpPathHide
                ? (s.fpPathHideEffective
                    ? "已按检测 UID 写入路径隐藏；su domain 探测看不到 su 路径"
                            + "（仅 su domain 视图，不等于真实检测 App domain；"
                            + "不能替代 Maple SelinuxPolicyOracleService 实测）"
                    : "已启用标记，但 su domain 探测仍可见 su（待重启或未生效）")
                : "未启用 FolkPatch 路径隐藏";
        if (!fpPathCount.isEmpty()) s.fpPathHideDetail += "\n" + fpPathCount;
        s.fpSpoof = "1".equals(fpSpoofVal.trim());
        s.fpSpoofDetail = s.fpSpoof
                ? (s.fpSpoofEffective ? "已启用，检测视角 uname 与 Root 不同（实测生效）"
                    : "已启用标记，但检测视角 uname 未变化（待重启或未生效）")
                : "未启用 FolkPatch 内核伪装";
        if (!fpBackend.isEmpty()) {
            s.fpHideDetail += "\n4 系后端：" + fpBackend.replace("\n", " · ");
        }

        // SukiSU / KernelSU-Next feature: hide suspicious mounts from non-root processes.
        // Only meaningful when the running kernel actually exposes mount_hide; otherwise the
        // backend reports "unsupported" and we must not claim it is configured.
        int mountState = featureState(mount);
        s.mountHide = mountState == 1;
        s.mountHideEffective = s.mountHide && hideEffective;
        s.mountHideDetail = mount.isEmpty() ? "未读取到后端开关状态"
                : (mountState < 0 ? "当前后端不支持或由模块托管 mount_hide\n后端返回：" + mount
                : (s.mountHide ? (s.mountHideEffective
                    ? "已开启，检测视角模块挂载条目更少（实测生效）"
                    : "已开启，但检测视角仍能看到模块挂载（待重启或未生效）")
                : "未开启\n后端返回：" + mount.replace("\n", " · ")));

        int umountState = featureState(umount);
        s.kernelUmount = umountState == 1;
        s.kernelUmountEffective = s.kernelUmount && hideEffective;
        s.kernelUmountDetail = umount.isEmpty() ? "未读取到后端开关状态"
                : (umountState < 0 ? "当前后端不支持或由模块托管 kernel_umount\n后端返回：" + umount
                : (s.kernelUmount ? (s.kernelUmountEffective
                    ? "已开启，检测视角模块挂载条目更少（实测生效）"
                    : "已开启，但检测视角仍能看到模块挂载（待重启或未生效）")
                : "未开启\n后端返回：" + umount.replace("\n", " · ")));

        // KSU's "Umount modules by default" is inverted here for the user-facing switch:
        // feature=0 keeps module mounts visible, feature=1 hides them from non-root processes.
        int ksuModulesState = featureState(ksuModules);
        s.ksuModulesSupported = ksuModulesState >= 0;
        s.ksuModulesOpen = ksuModulesState == 0;
        s.ksuModulesDesired = ksuModulesOpen(ctx);
        s.ksuModulesPostReboot = !ksuModulesPending(ctx);
        s.ksuModulesOpenDetail = ksuModules.isEmpty()
                ? "未读取到 KernelSU umount_modules 状态（当前可能不是 KSU 后端）"
                : (!s.ksuModulesSupported
                    ? "当前后端不支持或由模块托管 umount_modules\n后端返回：" + ksuModules
                    : (s.ksuModulesOpen != s.ksuModulesDesired
                        ? (s.ksuModulesPostReboot ? "配置与偏好不一致（仅视图配置，不代表检测通过）\n后端返回："
                                + ksuModules.replace("\n", " · ")
                            : "已按偏好下发，待重启后复查进程视图\n后端返回："
                                + ksuModules.replace("\n", " · "))
                        : (s.ksuModulesOpen
                            ? "已打开：umount_modules=0，非 Root 进程保留模块挂载视图（仅视图配置，不代表检测通过）"
                            : "已关闭：umount_modules=1，非 Root 进程的模块挂载会被卸载\n后端返回："
                                    + ksuModules.replace("\n", " · "))));

        int denyN = parseCount(deny);
        s.denyList = denyN > 0;
        s.denyListDetail = denyN > 0
                ? "已加入 " + denyN + " 项目标"
                : "未检测到 DenyList 目标";

        s.kernel.configured = s.selinuxHide || s.apatchHide || s.mountHide || s.kernelUmount
                || s.fpHide || s.fpUmount || s.fpPathHide || s.fpSpoof || s.denyList
                || s.kpm.configured;
        StringBuilder kd = new StringBuilder();
        if (s.selinuxHide) kd.append("KSU SELinux hide");
        if (s.mountHide) sep(kd).append("KSU mount_hide");
        if (s.kernelUmount) sep(kd).append("KSU kernel_umount");
        if (s.apatchHide) sep(kd).append("APatch selinux_hide");
        if (s.fpHide) sep(kd).append("FP Hide");
        if (s.fpUmount) sep(kd).append("FP Umount");
        if (s.fpPathHide) sep(kd).append("FP 路径隐藏");
        if (s.fpSpoof) sep(kd).append("FP 内核伪装");
        if (s.denyList) sep(kd).append("DenyList ").append(denyN).append(" 项");
        if (s.kpm.configured) sep(kd).append("qc-hide KPM");
        s.kernel.detail = s.kernel.configured ? kd.toString() : "未检测到内核隐藏开关";

        // ---- Ommega / remote key attestation local status gate -----------------------------
        // The App never talks to a relay. It only reads the module's local config/status; a
        // missing online or chain field stays "unknown" and must never turn this gate green.
        String modsLower = mods.toLowerCase(Locale.ROOT);
        String idsLower = moduleIds.toLowerCase(Locale.ROOT);
        boolean trickyId = idsLower.contains("t_store_c") || idsLower.contains("tricky_store")
                || modsLower.contains("t_store_c");
        boolean teesimPresent = idsLower.contains("teesimulator") || idsLower.contains("tee_sim")
                || modsLower.contains("teesimulator") || modsLower.contains("tee_sim");
        boolean keymintId = idsLower.contains("oh_my_keymint") || modsLower.contains("oh_my_keymint");
        boolean ommegaId = idsLower.contains("ommega") || modsLower.contains("ommega");
        // Single parse of the single status stream: status page, mutual exclusion and the
        // one-click step all consume this exact OmState. No second "present" definition.
        OmState omst = parseOm(om);
        // Only a fully proven route (config + online B end + chain facts) takes over keystore2.
        // A syntactic config with a dead B end leaves the local key modules in charge.
        boolean omProven = omst.fullyConfigured();
        s.ommegaPresent = omst.present;
        s.ommegaRelayOnline = omst.online;
        boolean ommegaRealOk = omst.realOk;
        String ommegaRemote = omst.remote;
        boolean ommegaUrlSet = omst.urlSet;
        boolean ommegaTokenSet = omst.tokenSet;
        boolean ommegaTlsInsecure = omst.tlsInsecure;
        String ommegaDeviceId = omst.deviceId;
        String ommegaOnline = effectValue(om, "online");
        boolean chainProven = omst.chainProven();
        // Config correctness is necessary but not sufficient: the B end must be online and the
        // local status must actually expose securityLevel / Google root / CRL / challenge binding.
        s.ommegaConfigured = omProven;
        StringBuilder od = new StringBuilder();
        if (!s.ommegaPresent) {
            od.append(ommegaId
                    ? "Ommega 模块已安装，但配置未生效：/data/adb/ommega/ommegadata/config "
                            + "需为指向 /data/misc/keystore/ommega 的软链；写一个同名普通文件无效。"
                    : "未检测到 Ommega；本 App 不连接 relay server");
        } else {
            od.append("配置软链 ").append(ommegaRealOk
                    ? "已指向 /data/misc/keystore/ommega"
                    : "未指向 /data/misc/keystore/ommega（/data/adb/ommega/config 同名文件无效）");
            od.append("\nremote=").append(ommegaRemote.isEmpty() ? "未读到" : ommegaRemote)
                    .append(" · url/token=")
                    .append((ommegaUrlSet && ommegaTokenSet) ? "均已设置（token 不回显）" : "不完整")
                    .append(" · device_id=")
                    .append(ommegaDeviceId.isEmpty() ? "未读到" : ommegaDeviceId);
            od.append("\nB 端在线=").append(ommegaOnline.isEmpty()
                    ? "未知（App 不联网；请查自部署 server /status/ 或本地 status 文件）"
                    : (s.ommegaRelayOnline ? "是" : "否"));
            od.append("\n链实证=").append(chainProven
                    ? "已读到 securityLevel=TrustedEnvironment/StrongBox、根 Google、无 revoked、challenge 绑定"
                    : "未读到完整字段（securityLevel / 链根 / CRL / challenge），不能判硬件真值");
            if (ommegaTlsInsecure) {
                od.append("\ntls_insecure=true 仅适合自签自测；正式环境请上真 TLS");
            }
        }
        s.ommegaDetail = od.toString();
        // Ommega itself is a keystore hook. Running it together with TrickyStore / TEESimulator /
        // oh_my_keymint causes conflicts, so those chains are reported as mutually excluded.
        // Only a FULLY configured Ommega route actually hooks keystore2. A flashed module with a
        // broken/missing config must not suppress the local key modules, or all three end up dead.
        s.ommegaConflict = omProven && (trickyId || teesimPresent || keymintId);
        if (s.ommegaConflict) {
            s.ommegaDetail += "\n检测到互斥模块：TrickyStore / TEESimulator / oh_my_keymint 应禁用或卸载";
        } else if (ommegaId && (trickyId || teesimPresent || keymintId)) {
            s.ommegaDetail += "\nOmmega 未达到完整实证门（配置 / 在线 B 端 / 链字段）："
                    + "本次不触发互斥跳过，TrickyStore / KeyMint 继续兜底";
        }
        s.ommega.configured = s.ommegaConfigured;
        s.ommega.modulePresent = s.ommegaPresent || ommegaId;
        s.ommega.detail = s.ommegaDetail;

        int tsN = parseCount(tsCount);
        s.tricky.modulePresent = trickyId || teesimPresent;
        s.tricky.configured = !omProven && configTsCount > 0 && tsN > 0 && tsN >= configTsCount;
        s.tricky.detail = omProven
                ? "检测到已配置的 Ommega：TrickyStore / TEESimulator 互斥，按未启用处理"
                : (s.tricky.modulePresent
                    ? ("target " + tsN + " / " + configTsCount + " 个配置目标"
                            + "（本机已安装 " + s.detectTargets + " 个）")
                    : "未检测到 TrickyStore / TEESimulator");

        s.keymint.modulePresent = keymintId || effectValue(key, "present").equals("1");
        boolean bootPropsMasked = "1".equals(effectValue(key, "locked"))
                && "green".equalsIgnoreCase(effectValue(key, "verified"))
                && "locked".equalsIgnoreCase(effectValue(key, "vbmeta"));
        // A module directory alone is not proof: the visible boot props must actually read back
        // as masked. Hardware Key Attestation / TEE truth is never touched by resetprop.
        s.keymint.configured = !omProven && s.keymint.modulePresent && bootPropsMasked;
        s.keymint.detail = omProven
                ? ("检测到已配置的 Ommega：oh_my_keymint 互斥，按未启用处理。"
                        + "本机 TEE 未改，远程证明链由 B 端提供；可见属性仍只是 resetprop。"
                        + "远程链实证以“远程 TEE 转发”项为准")
                : (s.keymint.modulePresent
                    ? ("隐藏 BL 模块已安装；可见启动属性回读 "
                            + (bootPropsMasked ? "已伪装" : "未达标（locked/verified/vbmeta）")
                            + "；本机 TEE 未改，硬件 Key Attestation 不由本机伪造")
                    : "未检测到隐藏 BL 模块；resetprop 只改可见值，本机 TEE 真值不可伪造");
        return s;
    }

    Result applyAll(Progress progress, RootManager.Info info) {
        StringBuilder log = new StringBuilder();
        int ok = 0;
        int skipped = 0;
        int failed = 0;
        boolean kpmOk = false; // optional step, but reported separately from the required chain
        // Remote TEE forwarding is an OPTIONAL tactical path: the App only reads local state and
        // never touches a relay. Its absence must not fail an otherwise complete base hide chain.
        // Only a FULLY CONFIGURED Ommega route suppresses TrickyStore / oh_my_keymint: a flashed
        // module with a broken config must leave the local key modules as the fallback.
        ommegaRouteCache = null;
        boolean ommegaRoute = ommegaRoute();
        int requiredTotal = ommegaRoute ? 4 : 6; // steps 0-3, plus 4-5 only without Ommega
        int requiredOk = 0;
        String[] names = {"FuseHide", "Zygisk Next", "HMA-OSS", "内核级隐藏",
                "TrickyStore", "隐藏 BL", "远程 TEE 转发（本地校验）",
                "qc-hide KPM（回读 status）"};
        for (int i = 0; i < names.length; i++) {
            boolean optional = i == 6 || i == 7 || (ommegaRoute && (i == 4 || i == 5));
            say(progress, log, "\n[" + (i + 1) + "/8] " + names[i] + " …");
            StepResult r = applyStep(i);
            log.append(r.log).append('\n');
            // One-click hide writes the preferred umount_modules value too. Keep a separate
            // pending bit so the reboot recheck verifies that exact module-mount preference
            // instead of letting the generic one_click_hide verdict clear it prematurely.
            if (i == 3 && r.log.contains("umount_modules get:")
                    && !r.log.contains("umount_modules 回读") && !r.log.contains("umount_modules 下发失败")) {
                markKsuModulesPending(ctx);
            }
            if (r.skipped) {
                skipped++;
                say(progress, log, "— " + names[i] + " 跳过（"
                        + (optional ? "可选/互斥路径，不影响基础隐藏" : "未安装或不可用，不计入成功") + "）");
            } else if (r.ok) {
                ok++;
                if (!optional) requiredOk++;
                if (i == 7) kpmOk = true;
                say(progress, log, "✔ " + names[i] + " 完成");
            } else {
                failed++;
                say(progress, log, "✘ " + names[i] + " 未完成");
            }
        }
        // LKM hardening writes per-app non_root.umount_modules=true, which would override the
        // user's explicit "KSU modules open" preference for those detector UIDs. Keep the two
        // modes mutually exclusive; the manual Superuser action is gated by the same preference.
        if (StealthManager.mode(ctx, info) == StealthManager.MODE_LKM) {
            if (ksuModulesOpen(ctx)) {
                say(progress, log, "\n[LKM 增强] 跳过：KSU 模块挂载保持打开，不下发 umount_modules=true。");
            } else {
                say(progress, log, "\n[LKM 增强] 逐 App 加固检测 App 的 non_root profile …");
                String hardening = KsuGrantManager.hardenDetectors(ctx, info);
                log.append(hardening).append('\n');
                say(progress, log, hardening);
            }
        }
        String tail = "\n实际完成 " + ok + "/8 步（必做 " + requiredOk + "/" + requiredTotal
                + "）；跳过 " + skipped + " 步；失败 " + failed
                + " 步。只有真正执行的步骤才计入成功。\n"
                + "qc-hide KPM（可选）本次"
                + (kpmOk ? "已回读 status 达标（仅内核环境视图）" : "未回读达标，不算 KPM 生效")
                + "；「必做 " + requiredOk + "/" + requiredTotal + "」达标不代表 KPM 生效。\n"
                + "Ommega 是可选远程证明路径，只做本地校验、本 App 不连接 relay；未安装或 B 端未实证"
                + "不影响基础隐藏，本地 TrickyStore / KeyMint 继续接管。\n"
                + "qc-hide KPM 只在 KernelPatch/supercall 可用时执行，必须回读到全部 hook 位才算"
                + "视图层达标；RANDSTRUCT / 8 UID 上限 / 未实现 newfstatat 与 openat 都是已知降级。\n"
                + "注意：「必做 " + requiredOk + "/" + requiredTotal + "」只代表基础隐藏链执行完毕，"
                + "不等于 RKA 已通；密钥类是否真生效请看状态页「远程 TEE 转发」。"
                + "隐藏配置通常需要重启一次才能完全接管。";
        log.append(tail);
        say(progress, log, tail);
        LogStore.add(ctx, "一键隐藏：必做 " + requiredOk + "/" + requiredTotal
                + " 完成，跳过 " + skipped + " 步；qc-hide KPM "
                + (kpmOk ? "已回读达标" : "未回读达标"));
        // The one-click flow writes 4-series markers / kernel features that only take full effect
        // after a reboot. Without a pending bit MainActivity never rechecks the detection view.
        // Step 7 (Ommega) is read-only local validation; step 8 writes KPM + autoload config.
        // Neither optional step alone schedules a reboot recheck; only real config writes in
        // the required chain justify a pending bit.
        if (requiredOk > 0) {
            addPendingFeature(ctx, "one_click_hide");
            setPendingReboot(ctx, true);
        }
        // Only the required base chain gates success. Optional Ommega absence and the intentional
        // TrickyStore / keymint mutual-exclusion skips are not failures; a genuine error still is.
        return new Result(failed == 0 && requiredOk == requiredTotal, ok, log.toString());
    }

    StepResult applyStep(int index) {
        try {
            switch (index) {
                case 0:
                    return applyFuseHide();
                case 1:
                    return applyZygisk();
                case 2:
                    return applyHma();
                case 3:
                    return applyKernelHide();
                case 4:
                    // Only a PROVEN Ommega route (config + online B end + chain facts) takes over
                    // keystore2. A flashed module or a dead B end leaves the local chain in charge.
                    return ommegaRoute()
                            ? new StepResult(true, "跳过：Ommega 已读到在线 B 端与链实证，"
                                    + "TrickyStore/TEESimulator 互斥未启用；切换前请先禁用对应模块", true)
                            : applyTrickyStore();
                case 5:
                    return ommegaRoute()
                            ? new StepResult(true, "跳过：Ommega 已读到在线 B 端与链实证，"
                                    + "oh_my_keymint 互斥未启用；切换前请先禁用对应模块", true)
                            : applyKeyMint();
                case 6:
                    return applyOmmega();
                case 7:
                    return applyKpm();
                default:
                    return new StepResult(false, "未知步骤");
            }
        } catch (Exception e) {
            String msg = e.getMessage();
            return new StepResult(false, "异常：" + (msg == null ? e.getClass().getSimpleName() : msg));
        }
    }

    /** Parsed qc-hide KPM CTL0 status. No status string means no green light. */
    private static final class KpmState {
        boolean ctl;
        boolean present;
        boolean autoload;
        boolean kallsyms;
        boolean randstruct;
        String raw = "";
        int uids;
        int statx;
        int getdents;
        int compatStatx;
        int compatGetdents;
        int mountinfo;
        int filterErr = -1;
        boolean truncated;

        boolean hooksOk() {
            return present && uids > 0 && statx == 1 && getdents == 1
                    && compatStatx == 1 && compatGetdents == 1 && mountinfo == 1
                    && filterErr == 0
                    && raw.contains("avc=off(external)") && !truncated;
        }

        boolean verified() {
            return ctl && hooksOk() && kallsyms && !randstruct;
        }
    }

    private static KpmState parseKpm(String out) {
        KpmState st = new KpmState();
        String sec = RootManager.section(out, "@@KPM_STATUS");
        st.ctl = "1".equals(effectValue(sec, "ctl"));
        st.autoload = "1".equals(effectValue(sec, "autoload"));
        st.kallsyms = "1".equals(effectValue(sec, "kallsyms"));
        st.randstruct = "1".equals(effectValue(sec, "randstruct"));
        st.raw = effectValue(sec, "status");
        st.present = st.raw.contains("uids=") && st.raw.contains("statx=");
        st.uids = parseCount(tokenValue(st.raw, "uids"));
        st.statx = parseCount(tokenValue(st.raw, "statx"));
        st.getdents = parseCount(tokenValue(st.raw, "getdents"));
        st.compatStatx = parseCount(tokenValue(st.raw, "compat_statx"));
        st.compatGetdents = parseCount(tokenValue(st.raw, "compat_getdents"));
        st.mountinfo = parseCount(tokenValue(st.raw, "mountinfo"));
        st.filterErr = st.raw.contains("filter_err=") ? parseCount(tokenValue(st.raw, "filter_err")) : -1;
        st.truncated = st.raw.contains("WARN");
        return st;
    }

    /**
     * One parsed view of the Ommega local gate. Status UI, mutual exclusion and one-click step 7
     * all consume this exact struct from the exact same status script, so "present" can never mean
     * "module.prop exists" in one place and "config file exists" in another.
     */
    private static final class OmState {
        boolean present;
        boolean realOk;
        boolean remoteOn;
        boolean urlSet;
        boolean tokenSet;
        boolean tlsInsecure;
        String remote = "";
        String deviceId = "";
        boolean online;
        boolean level;
        boolean root;
        boolean revokedOk;
        boolean challenge;

        /** Full local config gate. A flashed module alone is NOT enough to take over keystore2. */
        boolean localGate() {
            return present && realOk && remoteOn && urlSet && tokenSet && !deviceId.isEmpty();
        }

        boolean chainProven() {
            return level && root && revokedOk && challenge;
        }

        boolean fullyConfigured() {
            return localGate() && online && chainProven();
        }
    }

    private static OmState parseOm(String out) {
        OmState s = new OmState();
        s.present = "1".equals(effectValue(out, "present"));
        s.realOk = "1".equals(effectValue(out, "realok"));
        s.remote = effectValue(out, "remote");
        s.remoteOn = "on".equalsIgnoreCase(s.remote)
                || "true".equalsIgnoreCase(s.remote) || "1".equals(s.remote);
        s.urlSet = "1".equals(effectValue(out, "urlset"));
        s.tokenSet = "1".equals(effectValue(out, "tokenset"));
        s.tlsInsecure = "1".equals(effectValue(out, "tls_insecure"));
        s.deviceId = effectValue(out, "device_id");
        s.online = "1".equals(effectValue(out, "online"));
        s.level = "1".equals(effectValue(out, "level"));
        s.root = "1".equals(effectValue(out, "root"));
        s.revokedOk = "1".equals(effectValue(out, "revokedok"));
        s.challenge = "1".equals(effectValue(out, "challenge"));
        return s;
    }

    private Boolean ommegaRouteCache;

    /**
     * Authoritative "Ommega route is live" gate: the FULL proof (local config + online B end +
     * chain facts), not merely a flashed module and not merely a syntactically valid config.
     * Otherwise a dropped B end would suppress TrickyStore / oh_my_keymint while step 7 only skips,
     * leaving all three keystore chains inactive yet reporting "required 4/4 completed".
     */
    private boolean ommegaRoute() {
        if (ommegaRouteCache == null) {
            Shell.Result r = Shell.run(ommegaStatusScript(), 15000L);
            ommegaRouteCache = Boolean.valueOf(r.ok() && parseOm(r.out).fullyConfigured());
        }
        return ommegaRouteCache.booleanValue();
    }

    /**
     * Step 7 of one-click hide is local validation only: it never writes url/token/device_id and
     * never calls the relay. A SEPARATE user-driven button may write those values, but only values
     * the user typed in from their own console. One-click hide checks the symlink, required keys,
     * and whether locally written status already proves B-end online + chain facts. Unknown
     * online/chain state is reported as skipped, not success, so it cannot fake an RKA green light.
     */
    private StepResult applyOmmega() {
        Shell.Result r = Shell.run(ommegaStatusScript(), 15000L);
        if (!r.ok()) return new StepResult(false, "读取 Ommega 本地状态失败：" + clean(r.out));
        // Same parser as detect()/applyAll: no second definition of "configured".
        OmState st = parseOm(r.out);
        if (!st.present) {
            return new StepResult(true, "跳过：未检测到 Ommega 配置。远程 TEE 转发需从官方 Releases "
                    + "自行安装并设置 config 软链；本 App 不下载、不内置 token/url，"
                    + "旁边的『自动配置』只写你填的值", true);
        }
        StringBuilder help = new StringBuilder();
        help.append("本地配置校验：软链 ").append(st.realOk ? "正确" : "错误（/data/adb/ommega/config 无效）")
                .append(" · remote=").append(st.remote.isEmpty() ? "未读到" : st.remote)
                .append(" · url/token=").append((st.urlSet && st.tokenSet) ? "已设置" : "不完整")
                .append(" · device_id=").append(st.deviceId.isEmpty() ? "未读到" : st.deviceId);
        if (!st.localGate()) {
            // Optional tactical path: an unusable config is a SKIP, never a hard failure. The
            // required TrickyStore / KeyMint chain is still configured as the fallback in this case.
            help.append("\n请检查 /data/adb/ommega/ommegadata/config（软链指向 "
                    + "/data/misc/keystore/ommega）；关键项 url / token / device_id / remote: on。"
                    + "device_id 必须是在线 B 端 ID，否则 relay 会派给别的设备。"
                    + "\n本次按可选路径跳过；TrickyStore / KeyMint 继续兜底。");
            return new StepResult(true, help.toString(), true);
        }
        if (!st.online || !st.chainProven()) {
            help.append("\nB 端在线 / 链字段尚未在本地读到：App 不联网，请到自部署 server /status/ "
                    + "确认在线，再用 Key Attestation 验证 securityLevel / 根 Google / 无 revoked / "
                    + "challenge 绑定。此项不判成功。");
            return new StepResult(true, help.toString(), true);
        }
        help.append("\n本地状态已读到在线 B 端与完整链字段；硬件证明真值仍以 vvb2060 Key "
                + "Attestation / Play Integrity STRONG / Maple Ultra 实测为准。");
        return new StepResult(true, help.toString());
    }

    /**
     * User-driven local setup for the OPTIONAL RKA route. The App ships no relay URL, no token and
     * no device id: all three come from the user's own self-deployed console via a dialog. This
     * method only repairs the local config symlink and writes exactly those values to the real
     * keystore config path. It never opens a network connection and never touches boot images.
     */
    StepResult configureOmmega(String url, String token, String deviceId) {
        if (url == null || !url.matches("^https://[^\\s]+")) {
            return new StepResult(false, "relay 地址必须以 https:// 开头且不能带空格；"
                    + "明文 http 会让 token 在网络上裸奔，本小姐不允许。");
        }
        if (token == null || token.isEmpty()
                || token.indexOf('\r') >= 0 || token.indexOf('\n') >= 0) {
            return new StepResult(false, "token 不能为空、也不能含换行；请原样从控制台复制，App 不会改你的 token。");
        }
        if (deviceId == null || !deviceId.matches("[A-Za-z0-9._-]+")) {
            return new StepResult(false, "设备号只能是字母、数字、点、下划线或短横线。");
        }
        String script = ""
                + "URL=" + Shell.quote(url) + "\n"
                + "TOKEN=" + Shell.quote(token) + "\n"
                + "DEV=" + Shell.quote(deviceId) + "\n"
                + "M=''\n"
                + "for f in /data/adb/modules/*/module.prop; do\n"
                + "  [ -f \"$f\" ] || continue\n"
                + "  grep -qi '^id=.*ommega' \"$f\" || continue\n"
                + "  M=${f%/module.prop}\n"
                + "  break\n"
                + "done\n"
                + "[ -n \"$M\" ] || { echo '未检测到 Ommega 模块；请先从官方 Releases 安装 A 端模块'; exit 2; }\n"
                + "mkdir -p /data/adb/ommega/ommegadata /data/misc/keystore/ommega || exit 1\n"
                + "C=/data/adb/ommega/ommegadata/config\n"
                + "REAL=/data/misc/keystore/ommega/config\n"
                + "[ -d \"$C\" ] && { echo 'config 意外是目录，未覆盖，请人工检查'; exit 1; }\n"
                + "T=$(readlink -f \"$C\" 2>/dev/null)\n"
                + "case \"$T\" in\n"
                + "  /data/misc/keystore/ommega/*) : ;;\n"
                + "  *)\n"
                // A regular file at the symlink path may be a decoy from the "same filename
                // does not work" folklore. Never let it overwrite an existing real config.
                + "    if [ -f \"$C\" ] && [ ! -L \"$C\" ]; then\n"
                + "      if [ -e \"$REAL\" ]; then\n"
                + "        QC_STAMP=\"$(date +%s)_$$\"\n"
                + "        DBK=\"$REAL.decoy.bak.$QC_STAMP\"\n"
                + "        i=0; while [ -e \"$DBK\" ] && [ $i -lt 100 ]; do i=$((i+1)); DBK=\"$REAL.decoy.bak.$QC_STAMP.$i\"; done\n"
                + "        [ -e \"$DBK\" ] && { echo '备份文件名冲突'; exit 1; }\n"
                + "        cp -a \"$C\" \"$DBK\" || exit 1\n"
                + "        chmod 600 \"$DBK\" 2>/dev/null || true\n"
                + "      else\n"
                + "        cp -a \"$C\" \"$REAL\" || exit 1\n"
                + "      fi\n"
                + "    fi\n"
                + "    if [ -e \"$C\" ] || [ -L \"$C\" ]; then rm -f \"$C\" || exit 1; fi\n"
                + "    ln -sfn \"$REAL\" \"$C\" || exit 1\n"
                + "    T=\"$REAL\"\n"
                + "    ;;\n"
                + "esac\n"
                + "[ -f \"$T\" ] || : > \"$T\" || exit 1\n"
                // Back up the REAL file behind the symlink, not the symlink itself.
                + "QC_STAMP=\"$(date +%s)_$$\"\n"
                + "BK=\"$T.bak.$QC_STAMP\"\n"
                + "i=0; while [ -e \"$BK\" ] && [ $i -lt 100 ]; do i=$((i+1)); BK=\"$T.bak.$QC_STAMP.$i\"; done\n"
                + "[ -e \"$BK\" ] && { echo '备份文件名冲突'; exit 1; }\n"
                + "cp -a \"$T\" \"$BK\" || exit 1\n"
                + "chmod 600 \"$BK\" 2>/dev/null || true\n"
                // Key-wise edit: only these four keys are replaced; tls_insecure / mode /
                // timeouts / cert paths written by the user's own setup survive untouched.
                + "sed -i '/^[[:space:]]*remote[[:space:]]*[:=]/d; "
                + "/^[[:space:]]*url[[:space:]]*[:=]/d; "
                + "/^[[:space:]]*token[[:space:]]*[:=]/d; "
                + "/^[[:space:]]*device_id[[:space:]]*[:=]/d' \"$T\" || exit 1\n"
                + "{\n"
                + "  printf 'remote: on\\n'\n"
                + "  printf 'url: %s\\n' \"$URL\"\n"
                + "  printf 'token: %s\\n' \"$TOKEN\"\n"
                + "  printf 'device_id: %s\\n' \"$DEV\"\n"
                + "} >> \"$T\" || exit 1\n"
                + "chmod 600 \"$T\" 2>/dev/null || true\n"
                + "echo \"已按 key 更新 $T（真实文件已备份；软链 $C）\"\n"
                + "echo 'tls_insecure / mode 等其他配置项已保留；token 不在本页回显，本 App 没有联网。'\n";
        Shell.Result r = Shell.run(script, 15000L);
        if (!r.ok()) return new StepResult(false, clean(r.out));
        // Re-read through the exact same parser the status page uses. No second definition of green.
        Shell.Result chk = Shell.run(ommegaStatusScript(), 15000L);
        OmState st = chk.ok() ? parseOm(chk.out) : new OmState();
        StringBuilder msg = new StringBuilder(clean(r.out));
        msg.append("\n本地复查：软链 ").append(st.realOk ? "正确" : "异常")
                .append(" · 配置门 ").append(st.localGate() ? "齐全" : "未齐全")
                .append(" · 远端实证 ").append(st.fullyConfigured() ? "已读到"
                        : ("未读到（B 端在线/链字段请你自己去控制台与 Key Attestation 确认）"))
                .append("\n注意：本 App 不内置 token、不连 relay、不伪造 TEE；"
                        + "STRONG 真值仍以 Key Attestation / Play Integrity 实测为准。");
        return new StepResult(true, msg.toString());
    }

    /**
     * Deploy qc-hide KPM and REQUIRE a CTL0 status readback. A compiled KPM is
     * not evidence; KALLSYMS/RANDSTRUCT gaps and the 8-UID cap are explicit.
     */
    private StepResult applyKpm() {
        String uids = DetectCatalog.installedUidCsv(ctx, 8);
        if (uids.isEmpty()) {
            return new StepResult(true, "跳过：未解析到已安装检测/游戏 UID；qc-hide init 在无 UID 时"
                    + "会失败关门，绝不全局装 hook。", true);
        }
        // Compare distinct UIDs, not package count: two targets may share a UID.
        int installedUids = DetectCatalog.distinctInstalledUidCount(ctx);
        if (installedUids < 0) {
            return new StepResult(false, "无法枚举已安装目标 UID，拒绝在未知目标集上装 hook。");
        }
        int coveredUids = DetectCatalog.uidCount(uids);
        if (coveredUids < installedUids) {
            return new StepResult(false, "UID 超过 KPM 的 8 个上限：只解析到 "
                    + coveredUids + " / " + installedUids
                    + "，未覆盖目标不能算生效。请优先保留《三角洲行动》与当前检测 App。");
        }
        try {
            File kpm = extractAsset("patch/qc-hide.kpm", "qc-hide.kpm");
            String actual = sha256(kpm);
            // Pin against the source-tree constant. Hashing the extracted copy and comparing
            // it to itself proves nothing about asset integrity.
            if (actual.isEmpty() || !KPM_SHA256.equalsIgnoreCase(actual)) {
                return new StepResult(false, "内置 KPM SHA-256 与固定门禁不符（实际 "
                        + actual + "），拒绝部署未校验资产。");
            }
            File ctl = new File(ctx.getApplicationInfo().nativeLibraryDir, "libqckpmctl.so");
            String cmd = ""
                    + "RC=0\n"
                    + "CTL=" + Shell.quote(ctl.getAbsolutePath()) + "\n"
                    + "SRC=" + Shell.quote(kpm.getAbsolutePath()) + "\n"
                    + "KEY=" + Shell.quote(PatchEngine.superkey(ctx)) + "\n"
                    + "UIDS=" + Shell.quote(uids) + "\n"
                    + "EXPECT=" + Shell.quote(actual) + "\n"
                    + "[ -x \"$CTL\" ] || { echo '缺少 libqckpmctl.so，无法回读 KPM status'; exit 3; }\n"
                    + "command -v sha256sum >/dev/null 2>&1 "
                    + "|| { echo '缺少 sha256sum，拒绝部署未校验 KPM'; exit 3; }\n"
                    + "CFG=''\n"
                    + "if [ -r /proc/config.gz ]; then CFG=$(zcat /proc/config.gz 2>/dev/null); fi\n"
                    + "if [ -z \"$CFG\" ]; then for f in /boot/config-$(uname -r 2>/dev/null) "
                    + "/vendor/config.gz; do [ -r \"$f\" ] && CFG=$(cat \"$f\" 2>/dev/null) && break; done; fi\n"
                    + "printf '%s\\n' \"$CFG\" | grep -q '^CONFIG_KALLSYMS=y' "
                    + "|| { echo '未读到 CONFIG_KALLSYMS=y；qc-hide 依赖 kallsyms，硬阻断'; exit 3; }\n"
                    + "RAND=0\n"
                    + "printf '%s\\n' \"$CFG\" | grep -q '^CONFIG_GCC_PLUGIN_RANDSTRUCT=y' && RAND=1\n"
                    + "ACT=$(sha256sum \"$SRC\" 2>/dev/null | cut -d' ' -f1)\n"
                    + "[ \"$ACT\" = \"$EXPECT\" ] || { echo 'KPM 资产 hash 不匹配，拒绝加载'; exit 1; }\n"
                    + "mkdir -p /data/local/tmp || RC=1\n"
                    + "cp \"$SRC\" /data/local/tmp/qc-hide.kpm || RC=1\n"
                    + "chmod 600 /data/local/tmp/qc-hide.kpm 2>/dev/null || true\n"
                    + "OUT=$(\"$CTL\" \"$KEY\" list 2>&1)\n"
                    + "case \"$OUT\" in *err=no_kp*) echo '未检测到 KernelPatch/supercall，跳过 KPM'; exit 2 ;; esac\n"
                    + "if printf '%s\\n' \"$OUT\" | grep -qx 'qc-hide'; then\n"
                    + "  echo 'qc-hide 已加载，下发最新 UID'\n"
                    + "  \"$CTL\" \"$KEY\" set_uids \"$UIDS\" 2>&1\n"
                    + "else\n"
                    + "  echo 'qc-hide 未加载，执行 load'\n"
                    + "  \"$CTL\" \"$KEY\" load /data/local/tmp/qc-hide.kpm \"$UIDS\" 2>&1\n"
                    + "fi\n"
                    // Persist through FP autoload where the directory exists. Field names differ
                    // across FP builds, so both documented variants are written; CTL0 status is
                    // still the only authority for "verified".
                    + "for D in /data/adb/fp/kpms /data/adb/ap/kpms; do\n"
                    + "  [ -d \"$D\" ] || continue\n"
                    + "  mkdir -p \"$D/autoload\" || RC=1\n"
                    + "  cp \"$SRC\" \"$D/autoload/qc-hide.kpm\" || RC=1\n"
                    + "  chmod 600 \"$D/autoload/qc-hide.kpm\" 2>/dev/null || true\n"
                    + "  cat > \"$D/kpm_autoload_config.json\" <<QCJSON\n"
                    + "{\"enabled\":true,\"kpmEntries\":[{\"path\":\"$D/autoload/qc-hide.kpm\","
                    + "\"event\":\"post-fs-data\",\"phase\":\"post-fs-data\",\"args\":\"$UIDS\"}],"
                    + "\"entries\":[{\"path\":\"$D/autoload/qc-hide.kpm\","
                    + "\"event\":\"post-fs-data\",\"phase\":\"post-fs-data\",\"args\":\"$UIDS\"}]}\n"
                    + "QCJSON\n"
                    + "  chmod 600 \"$D/kpm_autoload_config.json\" 2>/dev/null || true\n"
                    + "  echo \"FP autoload 已写入 $D（字段名兼容两种版本，status 为准）\"\n"
                    + "done\n"
                    + "OUT=$(\"$CTL\" \"$KEY\" status 2>&1)\n"
                    + "echo \"$OUT\"\n"
                    + "printf '%s\\n' \"$OUT\" | grep -q '^ret=0$' || RC=1\n"
                    + "ST=$(printf '%s\\n' \"$OUT\" | grep '^uids=' | tail -n1)\n"
                    + "[ -n \"$ST\" ] || RC=1\n"
                    + "for k in statx getdents compat_statx compat_getdents mountinfo; do\n"
                    // Token match: plain `grep statx=1` also matches `compat_statx=1`.
                    + "  case \" $ST \" in *\" $k=1 \"*) ;; *) RC=1 ;; esac\n"
                    + "done\n"
                    + "printf '%s\\n' \"$ST\" | grep -q '^uids=[1-9][0-9]*' || RC=1\n"
                    + "printf '%s\\n' \"$ST\" | grep -q 'avc=off(external)' || RC=1\n"
                    + "case \"$ST\" in *WARN*) echo '检测到 WARN，按未达标处理'; RC=1 ;; esac\n"
                    + "case \" $ST \" in *\" filter_err=0 \"*) ;; *) echo 'filter_err 非零：分配/拷贝失败，目录未被完整过滤'; RC=1 ;; esac\n"
                    + "if [ \"$RAND\" -eq 1 ]; then\n"
                    + "  echo '警告：RANDSTRUCT=y，mountinfo 字段偏移假设可能静默失效；status=1 也不算完整证据'\n"
                    + "  RC=1\n"
                    + "fi\n"
                    + "[ \"$RC\" -eq 0 ] && echo 'qc-hide KPM status 回读达标（仅内核视图层）'\n"
                    + "exit $RC\n";
            Shell.Result r = Shell.run(cmd, 60000L);
            StepResult res = fromShell(r);
            // exit 3 = hard prerequisite absent (ctl / sha256sum / CONFIG_KALLSYMS). That is an
            // honest skip for an optional path, never a failed required step and never a green bit.
            if (r.code == 3) {
                return new StepResult(true, res.log
                        + "\n硬前置条件缺失，qc-hide KPM 按跳过处理（不计失败，也不算生效）", true);
            }
            return res;
        } catch (Exception e) {
            return new StepResult(false, "部署 qc-hide KPM 异常：" + e.getMessage());
        }
    }

    private StepResult applyFuseHide() {
        File script = writeRaw(R.raw.fusehide_config, "fusehide_config.sh");
        // The raw script carries the 20 fixed detectors. Games and local custom targets are
        // injected at runtime so FuseHide sees the same set as HMA / PathHide / TrickyStore.
        StringBuilder extra = new StringBuilder();
        for (String p : DetectCatalog.allPackages(ctx)) {
            boolean baseline = false;
            for (DetectCatalog.Entry e : DetectCatalog.APPS) {
                if (e.pkg.equals(p)) { baseline = true; break; }
            }
            // Quote the whole value exactly once. Per-package quoting would survive shell word
            // splitting and write literal quotes into the FuseHide XML as fake package names.
            if (!baseline) extra.append(' ').append(p);
        }
        String cmd = "QC_EXTRA_PKGS=" + Shell.quote(extra.toString().trim()) + "\n"
                + "sh " + Shell.quote(script.getAbsolutePath()) + "\n";
        Shell.Result r = Shell.run(cmd, 45000L);
        return fromShell(r);
    }

    private StepResult applyZygisk() {
        String cmd = ""
                + "ZYG=''\n"
                + "for p in /data/adb/modules/zygisksu/bin/zygiskd \\\n"
                + "         /data/adb/modules/zygisksu/bin/zygiskd64 \\\n"
                + "         /data/adb/ksu/bin/znctl \\\n"
                + "         /data/adb/ksu/bin/zygisk-ctl \\\n"
                + "         /data/adb/apatch/bin/znctl; do\n"
                + "  if [ -x \"$p\" ]; then ZYG=\"$p\"; break; fi\n"
                + "done\n"
                + "if [ -z \"$ZYG\" ]; then ZYG=$(command -v znctl 2>/dev/null); fi\n"
                + "if [ -z \"$ZYG\" ]; then ZYG=$(command -v zygisk-ctl 2>/dev/null); fi\n"
                + "if [ -z \"$ZYG\" ]; then echo '未找到 Zygisk Next 控制命令，跳过'; exit 2; fi\n"
                + "echo \"控制命令: $ZYG\"\n"
                + "RC=0\n"
                + "\"$ZYG\" enforce-denylist just_umount || { echo '仅还原挂载设置失败'; RC=1; }\n"
                + "\"$ZYG\" memory-type anonymous || { echo '匿名内存设置失败'; RC=1; }\n"
                + "\"$ZYG\" linker builtin || { echo '内置链接器设置失败'; RC=1; }\n"
                + "[ \"$RC\" -eq 0 ] && echo 'Zygisk Next 配置已下发'\n"
                + "exit $RC\n";
        Shell.Result r = Shell.run(cmd, 45000L);
        return fromShell(r);
    }

    private StepResult applyHma() {
        File raw = writeRaw(R.raw.hma_config, "hma_config_src.json");
        String builtin;
        try {
            builtin = readAll(raw);
        } catch (Exception e) {
            return new StepResult(false, "内置 HMA 配置读取失败：" + e.getMessage());
        }
        int builtinVer = configVersion(builtin);
        if (builtinVer <= 0) return new StepResult(false, "内置 HMA configVersion 读取失败");

        // HMA must hide detectors/games/custom targets and the manager packages from scope.
        List<String> hmaTargets = new ArrayList<>(DetectCatalog.allPackages(ctx));
        for (String manager : DetectCatalog.HIDE_MANAGERS) hmaTargets.add(manager);
        int total = hmaTargets.size();

        // Destination is the service data dir. Source is HMA's own active config when we can find
        // it: the manager UI writes there and syncs it to the service, so a leftover profile with a
        // higher configVersion is not automatically the one the user is actually looking at.
        String dir = "";
        String base = "";
        int existingVer = 0;
        String sourceNote = "";
        try {
            Shell.Result sel = Shell.run(hmaDirScript() + "printf '%s\\n' \"$DIR\"\n", 15000L);
            if (sel.ok() && sel.out != null) dir = RootManager.firstLine(sel.out);
            if (!dir.isEmpty()) {
                Shell.Result cur = Shell.run("cat " + Shell.quote(dir + "/config.json") + "\n", 15000L);
                if (cur.ok() && cur.out != null && configVersion(cur.out) > 0) {
                    base = cur.out.trim();
                    existingVer = configVersion(base);
                    sourceNote = dir + "/config.json（回退来源）";
                }
            }
            String[] markers = {
                    "/data/user/0/org.frknkrc44.hma_oss/files/config.json",
                    "/data/user_de/0/org.frknkrc44.hma_oss/files/config.json",
                    "/data/user/0/com.tsng.hidemyapplist/files/config.json"
            };
            for (String f : markers) {
                Shell.Result mr = Shell.run("[ -f " + Shell.quote(f) + " ] && cat "
                        + Shell.quote(f) + "\n", 15000L);
                if (!mr.ok() || mr.out == null) continue;
                String j = mr.out.trim();
                if (configVersion(j) <= 0) continue;
                try {
                    if (!new JSONObject(j).has("scope")) continue;
                } catch (Exception e) {
                    continue;
                }
                base = j;
                existingVer = configVersion(j);
                sourceNote = f + "（HMA 活动配置）";
                break;
            }
        } catch (Exception ignored) {
        }
        if (dir.isEmpty()) return new StepResult(false,
                "未找到 HMA-OSS 数据目录，请先启动一次 HMA-OSS；拒绝新建可能选错的 profile");
        String source = base.isEmpty() ? builtin : base;
        String merged = mergeHmaConfig(source, hmaTargets);
        if (merged == null) return new StepResult(false,
                "HMA 配置合并失败（结构不完整），已放弃写入，原配置未改动");
        int newVer = Math.max(existingVer + 1, builtinVer);
        merged = merged.replaceFirst("\"configVersion\"\\s*:\\s*[0-9]+",
                "\"configVersion\":" + newVer);
        if (configVersion(merged) != newVer) return new StepResult(false, "HMA configVersion 重写失败");
        int semantic = hmaConfiguredCount(merged, hmaTargets);
        if (semantic != total) return new StepResult(false,
                "HMA 语义校验失败：模板/scope 实际命中 " + semantic + " / " + total + "，已放弃写入");
        if (merged.contains("QC_HMA_JSON_EOF")) return new StepResult(false,
                "HMA 配置含保留分隔符，已放弃写入");

        String cmd = ""
                + "set -e\n"
                + "NEWVER=" + newVer + "\n"
                + hmaDirScript()
                + "SEL=\"$DIR\"\n"
                + "if [ -n \"$HMA_NOTE\" ]; then echo \"$HMA_NOTE\"; fi\n"
                + "EXP=" + Shell.quote(dir) + "\n"
                + "[ \"$SEL\" = \"$EXP\" ] || { echo 'HMA 目标目录在写入期间发生变化，放弃写入'; exit 1; }\n"
                + "TMPCFG=\"$SEL/config.json.qc.$$\"\n"
                + "trap 'rm -f \"$TMPCFG\"' EXIT\n"
                + "umask 077\n"
                + "cat > \"$TMPCFG\" <<'QC_HMA_JSON_EOF'\n"
                + merged + "\n"
                + "QC_HMA_JSON_EOF\n"
                + "V=$(sed -n 's/.*\"configVersion\"[[:space:]]*:[[:space:]]*\\([0-9][0-9]*\\).*/\\1/p' \"$TMPCFG\" | head -n1)\n"
                + "[ \"$V\" = \"$NEWVER\" ] || { echo 'HMA configVersion 校验失败'; exit 3; }\n"
                + hmaDirScript()
                + "[ \"$DIR\" = \"$EXP\" ] || { echo 'HMA 目录在提交前发生变化，放弃写入'; exit 1; }\n"
                + "mv -f \"$TMPCFG\" \"$SEL/config.json\"\n"
                + "chown -R system:system \"$SEL\" 2>/dev/null || true\n"
                + "chmod u+rw \"$SEL/config.json\" 2>/dev/null || true\n"
                + "command -v restorecon >/dev/null 2>&1 && restorecon -R \"$SEL\" 2>/dev/null || true\n"
                + "echo \"HMA-OSS 配置已写入: $SEL（隐藏目标 " + total + "/" + total
                + "，configVersion=$NEWVER，来源=" + sourceNote + "，重启后生效）\"\n";
        Shell.Result r = Shell.run(cmd, 45000L);
        StepResult written = fromShell(r);
        if (!written.ok) return written;
        // Read the final file back and parse it as JSON. Shell grep cannot prove the target is in
        // a template that the scope entry actually applies.
        try {
            Shell.Result check = Shell.run("cat " + Shell.quote(dir + "/config.json") + "\n", 15000L);
            int after = check.ok() && check.out != null
                    ? hmaConfiguredCount(check.out, hmaTargets) : 0;
            if (after != total || configVersion(check.out) != newVer) {
                return new StepResult(false, "HMA 写入后回读语义校验失败：" + after + " / " + total
                        + "，请到 HMA 界面确认实际生效配置");
            }
        } catch (Exception e) {
            return new StepResult(false, "HMA 写入后回读失败：" + e.getMessage());
        }
        return written;
    }

    private static String readAll(File f) throws IOException {
        FileInputStream in = new FileInputStream(f);
        try {
            byte[] b = new byte[(int) f.length()];
            int n = 0;
            while (n < b.length) {
                int r = in.read(b, n, b.length - n);
                if (r < 0) break;
                n += r;
            }
            return new String(b, 0, n, "UTF-8");
        } finally {
            in.close();
        }
    }

    private static void writeAll(File f, String text) throws IOException {
        FileOutputStream out = new FileOutputStream(f);
        try {
            byte[] b = text.getBytes("UTF-8");
            out.write(b, 0, b.length);
        } finally {
            out.close();
        }
    }

    private static int configVersion(String json) {
        if (json == null) return 0;
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("\"configVersion\"\\s*:\\s*([0-9]+)").matcher(json);
        if (!m.find()) return 0;
        try {
            return Integer.parseInt(m.group(1));
        } catch (Exception e) {
            return 0;
        }
    }

    private static boolean arrayHas(JSONArray arr, String value) {
        if (arr == null) return false;
        for (int i = 0; i < arr.length(); i++) {
            if (value.equals(arr.opt(i))) return true;
        }
        return false;
    }

    /** Templates a scope entry actually applies; empty means only extraAppList is effective. */
    private static List<String> appliedTemplates(JSONObject entry, JSONObject templates) {
        List<String> names = new ArrayList<String>();
        if (entry == null || templates == null) return names;
        JSONArray applied = entry.optJSONArray("applyTemplates");
        if (applied == null) return names;
        for (int i = 0; i < applied.length(); i++) {
            String n = String.valueOf(applied.opt(i));
            if (templates.has(n) && !names.contains(n)) names.add(n);
        }
        return names;
    }

    /**
     * Semantic readback: a target counts only when its scope entry applies a template that really
     * lists it (or carries it in extraAppList). String greps cannot prove that relationship.
     */
    private static int hmaConfiguredCount(String json, List<String> targets) {
        if (json == null || targets == null) return 0;
        try {
            JSONObject root = new JSONObject(json);
            JSONObject templates = root.optJSONObject("templates");
            JSONObject scope = root.optJSONObject("scope");
            if (templates == null || scope == null) return 0;
            int n = 0;
            for (String p : targets) {
                JSONObject entry = scope.optJSONObject(p);
                if (entry == null) continue;
                boolean listed = false;
                for (String name : appliedTemplates(entry, templates)) {
                    JSONObject t = templates.optJSONObject(name);
                    if (arrayHas(t == null ? null : t.optJSONArray("appList"), p)) {
                        listed = true;
                        break;
                    }
                }
                if (!listed && arrayHas(entry.optJSONArray("extraAppList"), p)) listed = true;
                if (listed) n++;
            }
            return n;
        } catch (Exception e) {
            return 0;
        }
    }

    /** @return merged JSON, or null when the expected structure is absent (fail closed). */
    private static String mergeHmaConfig(String json, List<String> targets) {
        try {
            JSONObject root = new JSONObject(json);
            JSONObject templates = root.optJSONObject("templates");
            JSONObject scope = root.optJSONObject("scope");
            JSONObject anchor = scope == null ? null : scope.optJSONObject("com.anycheck.app");
            if (templates == null || scope == null || anchor == null) return null;
            List<String> names = appliedTemplates(anchor, templates);
            if (names.isEmpty()) return null;
            for (String p : targets) {
                for (String name : names) {
                    JSONObject t = templates.optJSONObject(name);
                    if (t == null) continue;
                    JSONArray arr = t.optJSONArray("appList");
                    if (arr == null) {
                        arr = new JSONArray();
                        t.put("appList", arr);
                    }
                    if (!arrayHas(arr, p)) arr.put(p);
                }
                if (scope.optJSONObject(p) == null) {
                    scope.put(p, new JSONObject(anchor.toString()));
                }
            }
            return root.toString();
        } catch (Exception e) {
            return null;
        }
    }

    /** Kernel-level hiding: KSU features, 4-series markers, Magisk DenyList. */
    private StepResult applyKernelHide() {
        String pkgs = DetectCatalog.packageListShell(ctx);
        File props = extractAsset("patch/qc_props.sh", "qc_props.sh");
        String cmd = ""
                + "QPROPS=" + Shell.quote(props.getAbsolutePath()) + "\n"
                + "RC=0\n"
                + "DID=0\n"
                + "KSUD=''\n"
                + "for p in /data/adb/ksud /data/adb/ksu/bin/ksud /data/adb/sevenk/ksud; do [ -x \"$p\" ] && KSUD=\"$p\" && break; done\n"
                + "[ -z \"$KSUD\" ] && KSUD=$(command -v ksud 2>/dev/null)\n"
                + "if [ -n \"$KSUD\" ]; then\n"
                + "  echo \"内核后端: $KSUD\"\n"
                + "  SET_FEATURES=''\n"
                + "  MOD_OPEN=" + (ksuModulesOpen(ctx) ? 1 : 0) + "\n"
                + "  echo \"KSU 模块挂载偏好: $([ \"$MOD_OPEN\" -eq 1 ] && echo '打开 umount_modules=0' || echo '关闭 umount_modules=1')\"\n"
                + "  LKM_EVIDENCE=$((\"$KSUD\" debug info 2>/dev/null) | tr '\\n' ' ')\n"
                + "  case \"$(printf '%s' \"$LKM_EVIDENCE\" | tr 'A-Z' 'a-z')\" in\n"
                + "    *lkm*|*late_load*) echo \"LKM 模式证据: $LKM_EVIDENCE\" ;;\n"
                + "  esac\n"
                + "  for f in selinux_hide mount_hide kernel_umount; do\n"
                + "    CHK=$(\"$KSUD\" feature check \"$f\" 2>&1)\n"
                + "    echo \"$f check: $CHK\"\n"
                + "    CHK=$(printf '%s' \"$CHK\" | tr 'A-Z' 'a-z')\n"
                + "    case \"$CHK\" in\n"
                + "      *unsupported*|*not\\ supported*) echo \"$f 不受当前内核支持（内核 config 缺能力）\"; continue ;;\n"
                + "      *managed*) echo \"$f 由模块托管\"; continue ;;\n"
                + "    esac\n"
                + "    \"$KSUD\" feature set \"$f\" 1 2>&1 || { echo \"$f 下发失败\"; RC=1; continue; }\n"
                + "    SET_FEATURES=\"$SET_FEATURES $f\"\n"
                + "    DID=1\n"
                + "  done\n"
                // feature save and get-back are mandatory: without persistence a reboot wipes it.
                + "  if [ -n \"$SET_FEATURES\" ]; then\n"
                + "    \"$KSUD\" feature save 2>&1 || { echo 'feature save 失败'; RC=1; }\n"
                + "    for f in $SET_FEATURES; do\n"
                + "      GET=$(\"$KSUD\" feature get \"$f\" 2>&1)\n"
                + "      echo \"$f get: $GET\"\n"
                + "      printf '%s' \"$GET\" | tr 'A-Z' 'a-z' "
                + "| grep -Eq 'value[[:space:]]*[:=][[:space:]]*[1-9]' "
                + "|| { echo \"$f 回读未生效（未落盘或内核不支持）\"; RC=1; }\n"
                + "    done\n"
                + "  fi\n"
                // KSU module visibility is deliberately inverted and persisted separately:
                // "modules open" means umount_modules=0. Never pin it to 1 as v1.0.23 did.
                + "  UMOD=1\n"
                + "  [ \"$MOD_OPEN\" -eq 1 ] && UMOD=0\n"
                + "  UCHK=$(\"$KSUD\" feature check umount_modules 2>&1)\n"
                + "  echo \"umount_modules check: $UCHK\"\n"
                + "  UCHK=$(printf '%s' \"$UCHK\" | tr 'A-Z' 'a-z')\n"
                + "  case \"$UCHK\" in\n"
                + "    *unsupported*|*not\\ supported*) echo 'umount_modules 不受当前内核支持（内核 config 缺能力）' ;;\n"
                + "    *managed*) echo 'umount_modules 由模块托管' ;;\n"
                + "    *) \"$KSUD\" feature set umount_modules \"$UMOD\" 2>&1 "
                + "|| { echo 'umount_modules 下发失败'; RC=1; }\n"
                + "       DID=1\n"
                + "       \"$KSUD\" feature save 2>&1 || { echo 'feature save 失败'; RC=1; }\n"
                + "       UGET=$(\"$KSUD\" feature get umount_modules 2>&1)\n"
                + "       echo \"umount_modules get: $UGET\"\n"
                + "       UGETL=$(printf '%s' \"$UGET\" | tr 'A-Z' 'a-z')\n"
                + "       if [ \"$UMOD\" -eq 0 ]; then\n"
                + "         printf '%s' \"$UGETL\" | grep -Eq "
                + "'value[[:space:]]*[:=][[:space:]]*0|status[[:space:]]*[:=][[:space:]]*(disabled|disable|off)' "
                + "|| { echo 'umount_modules 回读未关闭（模块视图仍会被卸载）'; RC=1; }\n"
                + "       else\n"
                + "         printf '%s' \"$UGETL\" | grep -Eq "
                + "'value[[:space:]]*[:=][[:space:]]*[1-9]|status[[:space:]]*[:=][[:space:]]*(enabled|enable|on)' "
                + "|| { echo 'umount_modules 回读未开启'; RC=1; }\n"
                + "       fi\n"
                + "       ;;\n"
                + "  esac\n"
                + "fi\n"
                + "APBACK=0\n"
                + "for x in /data/adb/apd /data/adb/ap/bin/apd /data/adb/apatch/bin/apd \\\n"
                + "         /data/adb/kernelpatch/apd /data/adb/kpatch \\\n"
                + "         /data/adb/ap/bin/fpd /data/adb/fp/bin/fpd; do\n"
                + "  [ -x \"$x\" ] && APBACK=1 && break\n"
                + "done\n"
                + "if [ \"$APBACK\" -eq 1 ]; then\n"
                + "  mkdir -p /data/adb/ap /data/adb/ap/pathhide /data/adb/fp/pathhide\n"
                + DetectCatalog.pathHideConfigScript(ctx)
                // The umount marker alone is meaningless: rebuild UmountPATH here too, otherwise
                // a one-click run leaves a stale/empty target table while the UI reports success.
                + DetectCatalog.umountPathScript(ctx)
                + "  for m in /data/adb/ap/selinux_hide \\\n"
                + "           /data/adb/ap/hide_service /data/adb/.hide_service_enable \\\n"
                + "           /data/adb/ap/umount_service /data/adb/.umount_service_enable; do\n"
                + "    : > \"$m\" || RC=1\n"
                + "    chmod 600 \"$m\" 2>/dev/null || true\n"
                + "  done\n"
                + "  if [ \"$QC_UIDS_OK\" -eq 1 ]; then\n"
                + "    for m in /data/adb/ap/pathhide/enabled /data/adb/fp/pathhide/enabled; do\n"
                + "      : > \"$m\" || RC=1\n"
                + "      chmod 600 \"$m\" 2>/dev/null || true\n"
                + "    done\n"
                + "  else\n"
                + "    rm -f /data/adb/ap/pathhide/enabled /data/adb/fp/pathhide/enabled\n"
                + "    echo '未解析到检测 App UID，已跳过 FolkPatch 路径隐藏以免全局误伤'\n"
                + "  fi\n"
                + "  FPD=''\n"
                + "  for x in /data/adb/ap/bin/fpd /data/adb/fp/bin/fpd; do [ -x \"$x\" ] && FPD=\"$x\" && break; done\n"
                + "  [ -z \"$FPD\" ] && FPD=$(command -v fpd 2>/dev/null)\n"
                + "  if [ -n \"$FPD\" ]; then\n"
                + "    \"$FPD\" -hide 2>&1 || { echo 'fpd -hide 立即执行失败，不能算作隐藏生效'; RC=1; }\n"
                + "    \"$FPD\" -umount 2>&1 || { echo 'fpd -umount 立即执行失败，不能算作隐藏生效'; RC=1; }\n"
                + "  fi\n"
                + "  echo 'KernelPatch/APatch/FolkPatch: 已写入隐藏标记（重启后完整生效）'\n"
                + "  DID=1\n"
                + "fi\n"
                // Property hygiene is deliberately a separate service.d script: it restores only
                // the allowlisted props from stock build.prop and never touches boot proof props.
                + "mkdir -p /data/adb/service.d\n"
                + "cp \"$QPROPS\" /data/adb/service.d/qc_props.sh || RC=1\n"
                + "chmod 0755 /data/adb/service.d/qc_props.sh 2>/dev/null || true\n"
                + "sh \"$QPROPS\" 2>&1 || { echo '属性卫生脚本本次执行失败，详见 /data/adb/qc_props_last.log'; RC=1; }\n"
                + "DID=1\n"
                + "if command -v magisk >/dev/null 2>&1 || [ -x /data/adb/magisk/magisk ]; then\n"
                + "  MG=$(command -v magisk 2>/dev/null); [ -z \"$MG\" ] && MG=/data/adb/magisk/magisk\n"
                + "  \"$MG\" --denylist enable 2>&1 || RC=1\n"
                + "  OK=0; BAD=0\n"
                 + "  for p in " + pkgs + "; do\n"
                 + "    if \"$MG\" --denylist add \"$p\" 2>&1; then OK=$((OK+1)); else BAD=$((BAD+1)); fi\n"
                 + "  done\n"
                + "  echo \"Magisk DenyList：成功 $OK / 失败 $BAD\"\n"
                 + "  [ \"$BAD\" -eq 0 ] || RC=1\n"
                + "  DID=1\n"
                + "fi\n"
                + "if [ \"$DID\" -eq 0 ]; then echo '未找到可配置的内核级 Root 后端，已跳过'; exit 2; fi\n"
                + "[ \"$RC\" -eq 0 ] && echo '内核级隐藏开关处理完成，重启后完整生效'\n"
                + "exit $RC\n";
        Shell.Result r = Shell.run(cmd, 120000L);
        return fromShell(r);
    }

    private StepResult applyTrickyStore() {
        String pkgs = DetectCatalog.packageListShell(ctx);
        String cmd = ""
                + "set -e\n"
                + "if [ ! -d /data/adb/modules/t_store_c ]; then echo '未安装 TrickyStore（t_store_c），跳过'; exit 2; fi\n"
                + "mkdir -p /data/adb/t_store_c\n"
                + "printf 'A\\n' > /data/adb/t_store_c/mode.txt\n"
                + "[ -f /data/adb/t_store_c/target.txt ] || : > /data/adb/t_store_c/target.txt\n"
                + "for p in " + pkgs + "; do\n"
                + "  pe=$(printf '%s' \"$p\" | sed 's/\\./\\\\./g')\n"
                + "  sed -i \"/^${pe}\\([?!A~]*\\)\\$/d\" /data/adb/t_store_c/target.txt 2>/dev/null || true\n"
                // Maple v2.3.0 documents com.maple.detect! — '!' forces certificate generation.
                // TrickyStore honours a per-target suffix override, so keep global mode A but give
                // Maple its own '!' line. TEE-forging detection may still fire; this is a trial.
                + "  case \"$p\" in\n"
                + "    com.maple.detect) printf '%s!\\n' \"$p\" >> /data/adb/t_store_c/target.txt ;;\n"
                + "    *) printf '%sA\\n' \"$p\" >> /data/adb/t_store_c/target.txt ;;\n"
                + "  esac\n"
                + "done\n"
                + "grep -qx 'A' /data/adb/t_store_c/mode.txt || { echo 'TrickyStore 模式写入校验失败'; exit 1; }\n"
                + "BAD=0\n"
                + "for p in " + pkgs + "; do\n"
                + "  case \"$p\" in\n"
                + "    com.maple.detect) Sfx='!' ;;\n"
                + "    *) Sfx='A' ;;\n"
                + "  esac\n"
                + "  grep -Fxq \"${p}${Sfx}\" /data/adb/t_store_c/target.txt || { echo \"target 缺失: $p$Sfx\"; BAD=$((BAD+1)); }\n"
                + "done\n"
                + "[ \"$BAD\" -eq 0 ] || { echo \"TrickyStore target 写入校验失败：$BAD 个缺失\"; exit 1; }\n"
                + "chmod 0644 /data/adb/t_store_c/mode.txt /data/adb/t_store_c/target.txt 2>/dev/null || true\n"
                + "echo \"TrickyStore: A 模式（maple=com.maple.detect!），target $(wc -l < /data/adb/t_store_c/target.txt) 行，全部命中\"\n";
        Shell.Result r = Shell.run(cmd, 45000L);
        return fromShell(r);
    }

    private StepResult applyKeyMint() {
        // Checker / 落叶 / Chunqiu read these props. resetprop only changes the visible value;
        // it cannot forge Key Attestation, SafetyNet or Play Integrity results.
        String cmd = ""
                + "RC=0\n"
                + "DID=0\n"
                + "RP=''\n"
                + "for x in /data/adb/magisk/resetprop /data/adb/ksu/bin/resetprop \\\n"
                + "         /data/adb/ap/bin/resetprop /data/adb/apatch/bin/resetprop; do\n"
                + "  [ -x \"$x\" ] && RP=\"$x\" && break\n"
                + "done\n"
                + "[ -z \"$RP\" ] && RP=$(command -v resetprop 2>/dev/null)\n"
                + "if [ -n \"$RP\" ]; then\n"
                + "  echo \"使用 resetprop: $RP\"\n"
                + "  \"$RP\" ro.boot.flash.locked 1 2>&1 || RC=1\n"
                + "  \"$RP\" ro.boot.verifiedbootstate green 2>&1 || RC=1\n"
                + "  \"$RP\" ro.secureboot.lockstate locked 2>&1 || RC=1\n"
                + "  \"$RP\" ro.boot.vbmeta.device_state locked 2>&1 || RC=1\n"
                + "  echo '启动属性已伪装；重启后需由已安装模块继续维持'\n"
                + "  DID=1\n"
                + "fi\n"
                + "S=/data/adb/modules/oh_my_keymint/webroot/script3.sh\n"
                + "PIN=/data/adb/qc_keymint_script.sha256\n"
                + "if [ -f \"$S\" ]; then\n"
                // Supply-chain hardening: no sha256sum => refuse to run the module script.
                // TOFU: the first run records the current hash; a pre-first-run swap is out of
                // scope for an App-side pin. A legit module upgrade must be re-pinned explicitly.
                + "  command -v sha256sum >/dev/null 2>&1 || { echo '缺少 sha256sum，拒绝执行未校验脚本'; exit 1; }\n"
                + "  SHA=$(sha256sum \"$S\" | cut -d' ' -f1)\n"
                + "  [ -n \"$SHA\" ] || { echo '脚本哈希读取失败'; exit 1; }\n"
                + "  if [ ! -s \"$PIN\" ]; then\n"
                + "    printf '%s\\n' \"$SHA\" > \"$PIN\" || { echo '首次记录脚本 SHA-256 失败，拒绝执行未校验脚本'; exit 1; }\n"
                + "    [ \"$(cat \"$PIN\" 2>/dev/null)\" = \"$SHA\" ] || { echo '首次记录 SHA-256 回读失败，拒绝执行未校验脚本'; exit 1; }\n"
                + "    echo \"首次记录脚本 SHA-256: $SHA\"\n"
                + "  else\n"
                + "    OLD=$(cat \"$PIN\")\n"
                + "    [ \"$OLD\" = \"$SHA\" ] || { echo \"脚本指纹变更（供应链风险），拒绝执行：$OLD -> $SHA。确认模块来源可信后删除 $PIN（/data/adb/qc_keymint_script.sha256）再试；首次执行会重新记录 hash\"; exit 1; }\n"
                + "    echo \"脚本指纹校验通过: $SHA\"\n"
                + "  fi\n"
                + "  sh \"$S\" || { echo '隐藏 BL 远程下载 TS 执行失败'; exit 1; }\n"
                + "  echo '隐藏 BL 模块脚本已执行'\n"
                + "  DID=1\n"
                + "else\n"
                + "  echo '未找到 oh_my_keymint；若已执行 resetprop，本次伪装仅在本次启动有效'\n"
                + "fi\n"
                + "[ \"$DID\" -eq 0 ] && { echo '未找到 resetprop 或隐藏 BL 模块，跳过'; exit 2; }\n"
                + "exit $RC\n";
        Shell.Result r = Shell.run(cmd, 300000L);
        return fromShell(r);
    }

    static final class StepResult {
        final boolean ok;
        final boolean skipped;
        final String log;

        StepResult(boolean ok, String log) {
            this(ok, log, false);
        }

        StepResult(boolean ok, String log, boolean skipped) {
            this.ok = ok;
            this.log = log;
            this.skipped = skipped;
        }
    }

    /** exit 2 means "module not installed / nothing to do" — never count it as success. */
    private static StepResult fromShell(Shell.Result r) {
        return new StepResult(r.ok(), clean(r.out), r.code == 2);
    }

    private static void say(Progress p, StringBuilder log, String s) {
        log.append(s).append('\n');
        if (p != null) p.step(s);
    }

    private static String hmaDirScript() {
        // HMA's service keeps one data dir; leftovers can coexist after recovery. Keep the
        // highest-version heuristic (explicit product requirement) but count candidates and let
        // callers surface a warning, and use HMA's own manager config as the source when present.
        // Structural checks tolerate whitespace around ':' so legal JSON is not discarded.
        return "DIR=''\n"
                + "BEST=-1\n"
                + "CAND=0\n"
                + "HMA_NOTE=''\n"
                + "for d in /data/misc/hide_my_applist_*; do\n"
                + "  [ -f \"$d/config.json\" ] || continue\n"
                + "  grep -Eq '\"scope\"[[:space:]]*:[[:space:]]*\\{' \"$d/config.json\" || continue\n"
                + "  grep -Eq '\"appList\"[[:space:]]*:[[:space:]]*\\[' \"$d/config.json\" || continue\n"
                + "  CAND=$((CAND+1))\n"
                + "  V=$(sed -n 's/.*\"configVersion\"[[:space:]]*:[[:space:]]*\\([0-9][0-9]*\\).*/\\1/p' \"$d/config.json\" | head -n1)\n"
                + "  [ -n \"$V\" ] || V=0\n"
                + "  if [ \"$V\" -gt \"$BEST\" ]; then BEST=\"$V\"; DIR=\"$d\"; fi\n"
                + "done\n"
                + "[ \"$CAND\" -le 1 ] || HMA_NOTE=\"检测到 $CAND 个 HMA profile，按最高 configVersion 选目录；若与 HMA 界面不一致，请在 HMA 内切换或清理旧 profile\"\n";
    }

    private static StringBuilder sep(StringBuilder sb) {
        return sb.length() == 0 ? sb : sb.append(" · ");
    }

    private static int parseCount(String s) {
        try {
            return Integer.parseInt(s.trim());
        } catch (Exception e) {
            return 0;
        }
    }

    /** Only a numeric probe result is evidence; empty/garbage means "unknown", never zero. */
    private static boolean numeric(String s) {
        return s != null && s.trim().matches("\\d+");
    }

    /**
     * Interpret a ksud `feature get` response. KernelSU-Next prints a multi-line report such as
     * "Feature: selinux_hide (3) / Description: ... / Value: 1 / Status: enabled"; older builds
     * print a bare 0/1. Return 1 = on, 0 = off, -1 = unreadable/unsupported.
     */
    static int featureState(String out) {
        String s = out == null ? "" : out.toLowerCase(Locale.ROOT);
        if (s.isEmpty()) return -1;
        if (s.contains("unsupported") || s.contains("not supported") || s.contains("managed")
                || s.contains("unknown feature") || s.contains("failed to get")) return -1;
        Matcher value = Pattern.compile("value\\s*[:=]\\s*([0-9]+)").matcher(s);
        if (value.find()) return Integer.parseInt(value.group(1)) != 0 ? 1 : 0;
        Matcher status = Pattern.compile("status\\s*[:=]\\s*(enabled|disabled|enable|disable|on|off)")
                .matcher(s);
        if (status.find()) {
            String v = status.group(1);
            return "enabled".equals(v) || "enable".equals(v) || "on".equals(v) ? 1 : 0;
        }
        Matcher eq = Pattern.compile("(?:^|[^a-z0-9])([01])\\s*$", Pattern.MULTILINE).matcher(s);
        if (eq.find()) return "1".equals(eq.group(1)) ? 1 : 0;
        return -1;
    }

    private static String clean(String s) {
        if (s == null) return "";
        return s.replaceAll("\u001B\\[[;\\d]*[ -/]*[@-~]", "").trim();
    }

    private File writeRaw(int id, String name) {
        File f = new File(ctx.getCacheDir(), name);
        InputStream in = null;
        OutputStream out = null;
        try {
            in = ctx.getResources().openRawResource(id);
            out = new FileOutputStream(f);
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            out.flush();
        } catch (Exception e) {
            throw new RuntimeException("释放内置资源失败：" + e.getMessage());
        } finally {
            try {
                if (out != null) out.close();
            } catch (Exception ignored) {
            }
            try {
                if (in != null) in.close();
            } catch (Exception ignored) {
            }
        }
        return f;
    }

    private File extractAsset(String asset, String name) {
        File f = new File(ctx.getCacheDir(), name);
        InputStream in = null;
        OutputStream out = null;
        try {
            in = ctx.getAssets().open(asset);
            out = new FileOutputStream(f);
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            out.flush();
        } catch (Exception e) {
            throw new RuntimeException("释放 APK 内置资源失败：" + e.getMessage());
        } finally {
            try { if (out != null) out.close(); } catch (Exception ignored) {}
            try { if (in != null) in.close(); } catch (Exception ignored) {}
        }
        return f;
    }

    private static String sha256(File f) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            FileInputStream in = new FileInputStream(f);
            try {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
            } finally {
                in.close();
            }
            byte[] d = md.digest();
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format(Locale.ROOT, "%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    /**
     * One root shell probes twice: once as Root, once as a REAL installed detector UID via
     * `su <uid>`. Shell UID (2000) is not a detector UID: KSU mount_hide and FolkPatch pathhide
     * are UID-scoped, so a shell probe can be a false positive or a false negative.
     */
    private String effectScript() {
        // One SU list for the Root view, the detector UID view and the multi-UID loop. A shorter
        // list in any one of them reports `none` for a real /vendor/bin/su and fakes path hiding.
        String suProbe = "for x in /system/bin/su /system/xbin/su /sbin/su /vendor/bin/su "
                + "/odm/bin/su /product/bin/su /apex/com.android.virt/bin/su /debug_ramdisk/su "
                + "/data/local/tmp/su /data/adb/su /data/adb/magisk/su /data/adb/ksu/bin/su "
                + "/data/adb/ap/bin/su /data/adb/apatch/bin/su /data/adb/kernelpatch/su "
                + "/data/local/tmp/ksu/bin/su /data/local/tmp/kernelpatch/su "
                + "/data/local/tmp/magisk/su /data/local/tmp/apatch/su "
                + "/data/local/tmp/yuehong/su /data/adb/yuehong/su "
                + "/data/local/tmp/cve98260-app/su /data/local/tmp/ghostlock-app/su /su /system/su; do "
                + "[ -x \"$x\" ] && echo hit && break; done";
        String body = ""
                + "echo \"uid=$(id -u)\"\n"
                + "echo \"adb=$([ -d /data/adb/modules ] && echo 1 || echo 0)\"\n"
                + "echo \"mounts=$(grep -Ec '^/data/adb/(modules|ap|fp|ksu|magisk)' /proc/mounts 2>/dev/null)\"\n"
                + "echo \"mountinfo=$(grep -Ec '/data/adb/(modules|ap|fp|ksu|magisk)' /proc/self/mountinfo 2>/dev/null)\"\n"
                + "echo \"enforce=$(getenforce 2>/dev/null)\"\n"
                + "echo \"uname=$(uname -r 2>/dev/null)\"\n"
                + "echo \"release=$(getprop ro.build.version.release 2>/dev/null)\"\n"
                + "echo \"incremental=$(getprop ro.build.version.incremental 2>/dev/null)\"\n"
                + "echo \"fingerprint=$(getprop ro.build.fingerprint 2>/dev/null)\"\n"
                + "echo \"builddate=$(getprop ro.build.date 2>/dev/null)\"\n"
                + "SU=$(" + suProbe + ")\n"
                + "echo \"su=${SU:-none}\"\n"
                + "echo \"selfcmd=$(tr '\\0' ' ' < /proc/self/cmdline 2>/dev/null | cut -c1-160)\"\n"
                + "echo \"bootcmd=$(tr '\\0' ' ' < /proc/cmdline 2>/dev/null | cut -c1-240)\"\n"
                + "echo \"bootconfig=$(cat /proc/bootconfig 2>/dev/null | tr '\\n' ' ' | cut -c1-200)\"\n"
                + "echo \"maps=$(grep -Ec 'kpimg|kernelsu|hma_oss|/data/adb/modules|magisk' /proc/self/maps 2>/dev/null)\"\n"
                + "echo \"hma_visible=$(pm list packages 2>/dev/null | grep -Ec '"
                + DetectCatalog.hideManagerGrep() + "' 2>/dev/null)\"\n"
                + "Q=''\n"
                + "for p in " + DetectCatalog.packageListShell(ctx) + "; do\n"
                + "  R=$(pm path \"$p\" 2>/dev/null | head -n1)\n"
                + "  if [ -n \"$R\" ]; then Q=\"$R\"; break; fi\n"
                + "done\n"
                + "echo \"detector=${Q:-none}\"\n";
        String inner = "sh -c " + Shell.quote(body);
        // Compact per-UID probe: one line per installed detector. The full body is expensive, so
        // each extra UID only re-checks the hide-critical metrics. Worst case across all UIDs is
        // used by status() so a single unhidden detector cannot be masked by the first one.
        String perUid = ""

                + "echo \"uid=$(id -u)\"\n"
                + "echo \"mnt=$(grep -Ec '^/data/adb/(modules|ap|fp|ksu|magisk)' /proc/mounts 2>/dev/null)\"\n"
                + "echo \"info=$(grep -Ec '/data/adb/(modules|ap|fp|ksu|magisk)' /proc/self/mountinfo 2>/dev/null)\"\n"
                + "echo \"domain=$(getprop ro.boot.selinux 2>/dev/null)\"\n";
        String perUidCmd = "sh -c " + Shell.quote(perUid);
        // `suProbe` is declared once at the top of this method: Root view, detector UID view and
        // the multi-UID loop must use the exact same candidate list or path hiding fakes green.
        StringBuilder multi = new StringBuilder();
        multi.append("echo '@@ALL_UIDS'\n")
                .append("for u in $DET_UIDS; do\n")
                .append("  R=$(su \"$u\" -c ").append(Shell.quote(perUidCmd))
                .append(" 2>/dev/null)\n")
                .append("  M=$(printf '%s\\n' \"$R\" | sed -n 's/^mnt=//p' | head -n1)\n")
                .append("  I=$(printf '%s\\n' \"$R\" | sed -n 's/^info=//p' | head -n1)\n")
                .append("  SU=$(su \"$u\" -c ").append(Shell.quote(suProbe))
                .append(" 2>/dev/null)\n")
                .append("  echo \"uid=$u mnt=$M info=$I su=${SU:-none}\"\n")
                .append("done\n");
        return ""
                + DetectCatalog.detectorUidScript(ctx)
                + "[ -n \"$DET_UID\" ] || DET_UID=" + ctx.getApplicationInfo().uid + "\n"
                + "echo \"target_uid=$DET_UID target_pkg=$DET_PKG target_count=$DET_COUNT\"\n"
                + "echo '@@ROOT_EFFECT'\n"
                + body
                + "echo '@@APP_EFFECT'\n"
                + "su \"$DET_UID\" -c " + Shell.quote(inner) + " 2>/dev/null || true\n"
                + multi;
    }

    private static String effectValue(String text, String key) {
        if (text == null || text.isEmpty()) return "";
        for (String line : text.split("\\n")) {
            if (line.startsWith(key + "=")) return line.substring(key.length() + 1).trim();
        }
        return "";
    }

    /** Extract `key=value` from a single space-separated token line. */
    private static String tokenValue(String line, String key) {
        if (line == null) return "";
        String[] parts = line.trim().split("\\s+");
        for (String p : parts) {
            if (p.startsWith(key + "=")) return p.substring(key.length() + 1).trim();
        }
        return "";
    }

    private String statusScript() {
        return ""
                + "echo '@@MODS'; ls -1 /data/adb/modules 2>/dev/null\n"
                + "echo '@@MODULE_IDS'\n"
                + "for f in /data/adb/modules/*/module.prop; do [ -f \"$f\" ] && sed -n 's/^id=//p' \"$f\" | head -n1; done\n"
                + "echo '@@FUSE_APP'; [ -d /data/user/0/io.github.xiaotong6666.fusehide ] && echo 1 || echo 0\n"
                + "echo '@@FUSE_COUNT'\n"
                + "F=/data/user/0/io.github.xiaotong6666.fusehide/shared_prefs/hide_config.xml\n"
                + "[ -f \"$F\" ] || F=/data/user_de/0/io.github.xiaotong6666.fusehide/shared_prefs/hide_config_snapshot.xml\n"
                + "if [ -f \"$F\" ]; then sed -n 's/.*<string name=\"hidden_packages\">\\([^<]*\\)<\\/string>.*/\\1/p' \"$F\" | head -n1 | sed 's/&#10;/\\n/g' | grep -c .; else echo 0; fi\n"
                + "echo '@@HMA_DIR'; " + hmaDirScript() + "printf '%s\\n' \"$DIR\"\n"
                + "if [ -n \"$HMA_NOTE\" ]; then printf '%s\\n' \"$HMA_NOTE\"; fi\n"
                + "echo '@@HMA_COUNT'\n"
                + hmaDirScript()
                + "D=\"$DIR\"\n"
                + "if [ -n \"$D\" ] && [ -f \"$D/config.json\" ]; then\n"
                + "  HMC=0\n"
                + "  J=$(tr -d '\\n\\r' < \"$D/config.json\")\n"
                + "  SAL=$(printf '%s' \"$J\" | grep -o '\"appList\":\\[[^]]*\\]' | tr -d '\\n' || true)\n"
                + "  SSC=$(printf '%s' \"$J\" | sed -n 's/.*\"scope\":{\\(.*\\)/\\1/p' | head -n1)\n"
                + "  for p in " + DetectCatalog.packageListShell(ctx) + " " + DetectCatalog.hideManagerListShell() + "; do\n"
                + "    if printf '%s' \"$SAL\" | grep -Fq \"\\\"$p\\\"\" && printf '%s' \"$SSC\" | grep -Fq \"\\\"$p\\\"\"; then HMC=$((HMC+1)); fi\n"
                + "  done\n"
                + "  echo \"$HMC\"\n"
                + "else echo 0; fi\n"
                + "echo '@@TS_COUNT'\n"
                + "if [ -f /data/adb/t_store_c/target.txt ]; then\n"
                + "  TSC=0\n"
                + "  for p in " + DetectCatalog.packageListShell(ctx) + "; do\n"
                + "    case \"$p\" in com.maple.detect) Sfx='!' ;; *) Sfx='A' ;; esac\n"
                + "    grep -Fxq \"${p}${Sfx}\" /data/adb/t_store_c/target.txt && TSC=$((TSC+1))\n"
                + "  done\n"
                + "  echo \"$TSC\"\n"
                + "else echo 0; fi\n"
                + "echo '@@ZYGISK'\n"
                + "for p in /data/adb/modules/zygisksu/bin/zygiskd /data/adb/ksu/bin/znctl /data/adb/apatch/bin/znctl; do [ -x \"$p\" ] && echo \"$p\" && break; done\n"
                + "echo '@@SELHIDE'\n"
                + "KSUD=''; for p in /data/adb/ksud /data/adb/ksu/bin/ksud /data/adb/sevenk/ksud /data/adb/sevenk/bin/ksud; do [ -x \"$p\" ] && KSUD=\"$p\" && break; done\n"
                + "[ -z \"$KSUD\" ] && KSUD=$(command -v ksud 2>/dev/null)\n"
                + "if [ -n \"$KSUD\" ]; then echo \"ksud=$(\"$KSUD\" feature get selinux_hide 2>/dev/null | tr '\\n' ' ')\"; fi\n"
                + "echo '@@AP_SELHIDE'; [ -f /data/adb/ap/selinux_hide ] && echo 1 || echo 0\n"
                + "echo '@@FP_BACKEND'\n"
                + "APD=''; for x in /data/adb/apd /data/adb/ap/bin/apd /data/adb/kpatch; do [ -x \"$x\" ] && APD=\"$x\" && break; done\n"
                + "[ -z \"$APD\" ] && APD=$(command -v apd 2>/dev/null)\n"
                + "[ -n \"$APD\" ] && echo \"apd=$APD\"\n"
                + "FPD=''; for x in /data/adb/ap/bin/fpd /data/adb/fp/bin/fpd; do [ -x \"$x\" ] && FPD=\"$x\" && break; done\n"
                + "[ -z \"$FPD\" ] && FPD=$(command -v fpd 2>/dev/null)\n"
                + "[ -n \"$FPD\" ] && echo \"fpd=$FPD\"\n"
                + "echo '@@FP_HIDE'; if [ -f /data/adb/ap/hide_service ] || [ -f /data/adb/.hide_service_enable ]; then echo 1; else echo 0; fi\n"
                + "echo '@@FP_UMOUNT'; if [ -f /data/adb/ap/umount_service ] || [ -f /data/adb/.umount_service_enable ]; then echo 1; else echo 0; fi\n"
                + "echo '@@FP_PATHHIDE'; if [ -f /data/adb/ap/pathhide/enabled ] || [ -f /data/adb/fp/pathhide/enabled ]; then echo 1; else echo 0; fi\n"
                + "echo '@@FP_SPOOF'; if [ -f /data/adb/ap/uts_enable ] || [ -f /data/adb/.uts_spoof_enable ]; then echo 1; else echo 0; fi\n"
                + "echo '@@FP_PATH_COUNT'\n"
                + "P=/data/adb/ap/pathhide/paths; U=/data/adb/ap/pathhide/uids\n"
                + "[ -f \"$P\" ] || P=/data/adb/fp/pathhide/paths\n"
                + "[ -f \"$U\" ] || U=/data/adb/fp/pathhide/uids\n"
                + "echo \"paths=$(grep -c . \"$P\" 2>/dev/null || true) uids=$(grep -c . \"$U\" 2>/dev/null || true) uid_mode=$([ -f /data/adb/ap/pathhide/uid_mode ] || [ -f /data/adb/fp/pathhide/uid_mode ] && echo 1 || echo 0)\"\n"
                + "echo '@@KUMOUNT'\n"
                + "if [ -n \"$KSUD\" ]; then echo \"ksud=$(\"$KSUD\" feature get kernel_umount 2>/dev/null | tr '\\n' ' ')\"; fi\n"
                + "echo '@@MOUNTHIDE'\n"
                + "if [ -n \"$KSUD\" ]; then echo \"ksud=$(\"$KSUD\" feature get mount_hide 2>/dev/null | tr '\\n' ' ')\"; fi\n"
                + "echo '@@KSUMODULES'\n"
                + "if [ -n \"$KSUD\" ]; then echo \"ksud=$(\"$KSUD\" feature get umount_modules 2>/dev/null | tr '\\n' ' ')\"; fi\n"
                + "echo '@@DENYLIST'\n"
                + "MG=$(command -v magisk 2>/dev/null); [ -z \"$MG\" ] && [ -x /data/adb/magisk/magisk ] && MG=/data/adb/magisk/magisk\n"
                + "if [ -n \"$MG\" ]; then \"$MG\" --denylist ls 2>/dev/null | grep -c .; else echo 0; fi\n"
                + "echo '@@KEYMINT'\n"
                + "[ -d /data/adb/modules/oh_my_keymint ] && echo present=1\n"
                // Directory presence is not proof: read back the props applyKeymint() writes.
                + "echo \"locked=$(getprop ro.boot.flash.locked 2>/dev/null)\"\n"
                + "echo \"verified=$(getprop ro.boot.verifiedbootstate 2>/dev/null)\"\n"
                + "echo \"vbmeta=$(getprop ro.boot.vbmeta.device_state 2>/dev/null)\"\n"
                + "echo '@@KPM_STATUS'\n"
                + "QCTL=" + Shell.quote(new File(ctx.getApplicationInfo().nativeLibraryDir,
                        "libqckpmctl.so").getAbsolutePath()) + "\n"
                + "if [ -x \"$QCTL\" ]; then\n"
                + "  echo ctl=1\n"
                + "  if command -v timeout >/dev/null 2>&1; then\n"
                + "    QOUT=$(timeout 8 \"$QCTL\" " + Shell.quote(PatchEngine.superkey(ctx))
                + " status 2>&1)\n"
                + "  else\n"
                + "    QOUT=$(\"$QCTL\" " + Shell.quote(PatchEngine.superkey(ctx))
                + " status 2>&1)\n"
                + "  fi\n"
                + "  printf '%s\\n' \"$QOUT\" | grep '^uids=' | tail -n1 | sed 's/^/status=/'\n"
                + "  printf '%s\\n' \"$QOUT\" | grep '^abi=' | tail -n1\n"
                + "  printf '%s\\n' \"$QOUT\" | grep '^ret=' | tail -n1 | sed 's/^/ctlret=/'\n"
                + "else echo ctl=0; fi\n"
                + "QC_CFG=''\n"
                + "[ -r /proc/config.gz ] && QC_CFG=$(zcat /proc/config.gz 2>/dev/null)\n"
                + "if [ -z \"$QC_CFG\" ]; then for f in /boot/config-$(uname -r 2>/dev/null) "
                + "/vendor/config.gz; do [ -r \"$f\" ] && QC_CFG=$(cat \"$f\" 2>/dev/null) && break; done; fi\n"
                + "printf '%s\\n' \"$QC_CFG\" | grep -q '^CONFIG_KALLSYMS=y' && echo kallsyms=1 || echo kallsyms=0\n"
                + "printf '%s\\n' \"$QC_CFG\" | grep -q '^CONFIG_GCC_PLUGIN_RANDSTRUCT=y' && echo randstruct=1 || echo randstruct=0\n"
                + "if [ -f /data/adb/fp/kpms/kpm_autoload_config.json ] "
                + "|| [ -f /data/adb/ap/kpms/kpm_autoload_config.json ]; then echo autoload=1; else echo autoload=0; fi\n"
                + "echo '@@PROPS'\n"
                + "if [ -f /data/adb/service.d/qc_props.sh ]; then echo installed=1; else echo installed=0; fi\n"
                + "if [ -f /data/adb/qc_props_last.log ]; then "
                + "tail -n 8 /data/adb/qc_props_last.log 2>/dev/null | tr '\\n' ' '; fi\n"
                // Ommega/RKA local status gate. App never contacts the relay: online state and
                // attestation facts must already be written locally by the module; otherwise
                // they stay unknown instead of turning green.
                + "echo '@@OMMEGA'\n"
                + ommegaStatusScript();
    }

    /**
     * Single source for the Ommega local gate. Used by both statusScript() (UI/CheckPage) and
     * applyOmmega() (one-click validation), so the two can never drift apart. No token value is
     * ever emitted; the App never contacts the relay.
     */
    private String ommegaStatusScript() {
        return ""
                + "C=/data/adb/ommega/ommegadata/config\n"
                + "REAL=$(readlink -f \"$C\" 2>/dev/null)\n"
                + "echo \"path=$C\"\n"
                + "echo \"real=$REAL\"\n"
                + "if [ -f \"$C\" ]; then\n"
                + "  echo present=1\n"
                // The ommegadata symlink must resolve into /data/misc/keystore/ommega; the same
                // filename directly under /data/adb/ommega/config is deliberately ignored.
                + "  case \"$REAL\" in /data/misc/keystore/ommega/*) echo realok=1 ;; *) echo realok=0 ;; esac\n"
                + "  echo \"remote=$(sed -n 's/^[[:space:]]*remote[[:space:]]*[:=][[:space:]]*\\([A-Za-z0-9]*\\).*/\\1/p' \"$C\" | head -n1)\"\n"
                + "  echo \"device_id=$(sed -n 's/^[[:space:]]*device_id[[:space:]]*[:=][[:space:]]*\\([A-Za-z0-9._-][A-Za-z0-9._-]*\\).*/\\1/p' \"$C\" | head -n1)\"\n"
                + "  grep -Eq '^[[:space:]]*url[[:space:]]*[:=][[:space:]]*[^[:space:]#]' \"$C\" && echo urlset=1 || echo urlset=0\n"
                // Never print the token itself, only whether it is present.
                + "  grep -Eq '^[[:space:]]*token[[:space:]]*[:=][[:space:]]*[^[:space:]#]' \"$C\" && echo tokenset=1 || echo tokenset=0\n"
                + "  grep -Eqi '^[[:space:]]*tls_insecure[[:space:]]*[:=][[:space:]]*(true|1|on)' \"$C\" && echo tls_insecure=1 || echo tls_insecure=0\n"
                // Read the freshest status file. An old file earlier in the list must not win and
                // feed stale chain facts into a green verdict.
                + "  S=''\n"
                + "  for s in /data/adb/ommega/status /data/adb/ommega/ommegadata/status /data/misc/keystore/ommega/status; do\n"
                + "    [ -f \"$s\" ] || continue\n"
                + "    [ -n \"$S\" ] && [ ! \"$s\" -nt \"$S\" ] && continue\n"
                + "    S=\"$s\"\n"
                + "  done\n"
                + "  if [ -n \"$S\" ]; then\n"
                + "    echo \"status=$S\"\n"
                // Line-start anchors: `last_online=1` or a comment saying "root Google" must not
                // be mistaken for a live B end / Google root. `challenge=not_bound` is rejected too.
                + "    if grep -Eqi '^[[:space:]]*online[[:space:]]*[:=][[:space:]]*(1|true|yes)' \"$S\"; then echo online=1; else echo online=0; fi\n"
                + "    if grep -Eqi '^[[:space:]]*securityLevel[[:space:]]*[:=][[:space:]]*(TrustedEnvironment|StrongBox)([[:space:]]|$|#)' \"$S\"; then echo level=1; fi\n"
                + "    if grep -Eqi '^[[:space:]]*root[[:space:]]*[:=][[:space:]]*Google' \"$S\"; then echo root=1; fi\n"
                + "    if grep -Eqi '^[[:space:]]*revoked[[:space:]]*[:=][[:space:]]*(0|false|no|none)[[:space:]]*(#.*)?$' \"$S\"; then echo revokedok=1; fi\n"
                + "    if grep -Eqi '^[[:space:]]*challenge[[:space:]]*[:=][[:space:]]*(bound|match|ok|verified|1|true)' \"$S\" "
                + "&& ! grep -Eqi '^[[:space:]]*challenge.*(not_|unbound|false|mismatch)' \"$S\"; then echo challenge=1; fi\n"
                + "  fi\n"
                + "else\n"
                + "  echo present=0\n"
                + "fi\n";
    }

    private static final String HIDE_PREFS = "qingcheng_hide";
    private static final String PENDING_REBOOT = "hide_pending_reboot";
    private static final String PENDING_FEATURES = "hide_pending_features";
    private static final String FEATURE_EFFECT_DELIMITER = ",";
    /** User preference: default to KSU module mounts staying open, never silently hide them. */
    private static final String KSU_MODULES_OPEN = "ksu_modules_open";
    private static final String KSU_MODULES_PENDING_BOOT = "ksu_modules_pending_boot";
    private static final String KSU_MODULES_RECONCILED = "ksu_modules_reconciled_1024";

    static boolean ksuModulesOpen(Context c) {
        // A missing preference means "open": v1.0.23 force-enabled umount_modules must not linger.
        return c == null || c.getSharedPreferences(HIDE_PREFS, Context.MODE_PRIVATE)
                .getBoolean(KSU_MODULES_OPEN, true);
    }

    static void setKsuModulesOpen(Context c, boolean open) {
        if (c == null) return;
        c.getSharedPreferences(HIDE_PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean(KSU_MODULES_OPEN, open).commit();
    }

    /** Wall clock minus uptime only advances when the device actually boots again. */
    private static long bootFingerprint() {
        return System.currentTimeMillis() - SystemClock.elapsedRealtime();
    }

    /** A module-mount write is only fully verified after the next boot. */
    static void markKsuModulesPending(Context c) {
        if (c == null) return;
        c.getSharedPreferences(HIDE_PREFS, Context.MODE_PRIVATE).edit()
                .putLong(KSU_MODULES_PENDING_BOOT, bootFingerprint()).commit();
        addPendingFeature(c, "ksu_modules_open");
    }

    private static boolean ksuModulesPending(Context c) {
        if (c == null) return false;
        long since = c.getSharedPreferences(HIDE_PREFS, Context.MODE_PRIVATE)
                .getLong(KSU_MODULES_PENDING_BOOT, 0L);
        if (since <= 0L) return false;
        return bootFingerprint() <= since + 5000L;
    }

    /**
     * Never flip module mounts while a built-in game is running. The privileged shell uses pidof
     * for the same package list the UI shows as game targets; exit 3 means "refused, no write".
     */
    static String ksuModulesGameGuard() {
        StringBuilder sb = new StringBuilder();
        sb.append("GRUN=0\n");
        sb.append("if command -v pidof >/dev/null 2>&1; then\n");
        for (DetectCatalog.Entry e : DetectCatalog.GAMES) {
            sb.append("  [ -n \"$(pidof ").append(Shell.quote(e.pkg))
                    .append(" 2>/dev/null)\" ] && GRUN=1\n");
        }
        sb.append("fi\n");
        sb.append("if [ \"$GRUN\" -eq 1 ]; then echo '游戏进程仍在运行，拒绝切换模块挂载'; exit 3; fi\n");
        return sb.toString();
    }

    /**
     * v1.0.23 forced umount_modules=1. The preference now defaults to open, but an upgraded device
     * must be corrected once or the UI would claim "open" while mounts stay hidden. Runs only with
     * root, only when the user wants modules open, and never while a game is running.
     */
    static String reconcileKsuModulesOpen(Context c, RootManager.Info info) {
        if (c == null || info == null || !info.granted) return "";
        android.content.SharedPreferences sp =
                c.getSharedPreferences(HIDE_PREFS, Context.MODE_PRIVATE);
        if (sp.getBoolean(KSU_MODULES_RECONCILED, false) || !ksuModulesOpen(c)) return "";
        String cmd = ""
                + "KSUD=''\n"
                + "for p in /data/adb/ksud /data/adb/ksu/bin/ksud /data/adb/sevenk/ksud; do [ -x \"$p\" ] && KSUD=\"$p\" && break; done\n"
                + "[ -z \"$KSUD\" ] && KSUD=$(command -v ksud 2>/dev/null)\n"
                + "[ -z \"$KSUD\" ] && exit 2\n"
                + ksuModulesGameGuard()
                + "CHK=$(\"$KSUD\" feature check umount_modules 2>&1)\n"
                + "CHKL=$(printf '%s' \"$CHK\" | tr 'A-Z' 'a-z')\n"
                + "case \"$CHKL\" in\n"
                + "  *unsupported*|*not\\ supported*|*managed*) echo 'KSU 模块挂载：当前后端不支持或由模块托管，跳过纠正'; exit 0 ;;\n"
                + "esac\n"
                + "GET=$(\"$KSUD\" feature get umount_modules 2>&1)\n"
                + "GETL=$(printf '%s' \"$GET\" | tr 'A-Z' 'a-z')\n"
                + "if printf '%s' \"$GETL\" | grep -Eq "
                + "'value[[:space:]]*[:=][[:space:]]*0|status[[:space:]]*[:=][[:space:]]*(disabled|disable|off)'; then\n"
                + "  echo 'KSU 模块挂载：已是 umount_modules=0，无需纠正'; exit 0\n"
                + "fi\n"
                + "\"$KSUD\" feature set umount_modules 0 2>&1 || { echo 'KSU 模块挂载：下发失败'; exit 1; }\n"
                + "\"$KSUD\" feature save 2>&1 || { echo 'KSU 模块挂载：保存失败'; exit 1; }\n"
                + "GET2=$(\"$KSUD\" feature get umount_modules 2>&1)\n"
                + "GET2L=$(printf '%s' \"$GET2\" | tr 'A-Z' 'a-z')\n"
                + "printf '%s' \"$GET2L\" | grep -Eq "
                + "'value[[:space:]]*[:=][[:space:]]*0|status[[:space:]]*[:=][[:space:]]*(disabled|disable|off)' "
                + "|| { echo 'KSU 模块挂载：回读仍为 1，纠正失败'; exit 1; }\n"
                + "echo 'KSU 模块挂载：旧版强制隐藏已纠正为 umount_modules=0'\n";
        Shell.Result r = Shell.run(cmd, 20000L);
        String out = clean(r.out);
        if (r.code == 3) return "KSU 模块挂载纠正：游戏进程仍在运行，保持现有配置不变。";
        if (r.code == 2) return ""; // no KSU backend yet; retry on a later detection
        if (r.ok()) {
            sp.edit().putBoolean(KSU_MODULES_RECONCILED, true).commit();
            if (out.contains("已纠正为 umount_modules=0")) markKsuModulesPending(c);
        }
        return "KSU 模块挂载纠正：" + (out.isEmpty() ? "无输出" : out.replace("\n", " · "));
    }

    /** Set only after a successful write; a failed toggle must not promise a reboot will fix it. */
    static boolean pendingReboot(Context c) {
        if (c == null) return false;
        return c.getSharedPreferences(HIDE_PREFS, Context.MODE_PRIVATE)
                .getBoolean(PENDING_REBOOT, false)
                || !pendingFeatures(c).isEmpty();
    }

    /** Per-feature pending bits: one feature becoming effective must not clear the others. */
    static java.util.Set<String> pendingFeatures(Context c) {
        java.util.Set<String> out = new java.util.LinkedHashSet<String>();
        if (c == null) return out;
        String raw = c.getSharedPreferences(HIDE_PREFS, Context.MODE_PRIVATE)
                .getString(PENDING_FEATURES, "");
        if (raw == null || raw.isEmpty()) return out;
        for (String part : raw.split(FEATURE_EFFECT_DELIMITER)) {
            if (!part.isEmpty()) out.add(part);
        }
        return out;
    }

    static void addPendingFeature(Context c, String feature) {
        if (c == null || feature == null || feature.isEmpty()) return;
        java.util.Set<String> features = pendingFeatures(c);
        features.add(feature);
        savePendingFeatures(c, features);
    }

    static void removePendingFeature(Context c, String feature) {
        if (c == null || feature == null || feature.isEmpty()) return;
        java.util.Set<String> features = pendingFeatures(c);
        features.remove(feature);
        savePendingFeatures(c, features);
    }

    private static void savePendingFeatures(Context c, java.util.Set<String> features) {
        StringBuilder raw = new StringBuilder();
        for (String f : features) {
            if (raw.length() > 0) raw.append(FEATURE_EFFECT_DELIMITER);
            raw.append(f);
        }
        c.getSharedPreferences(HIDE_PREFS, Context.MODE_PRIVATE).edit()
                .putString(PENDING_FEATURES, raw.toString())
                .putBoolean(PENDING_REBOOT, !features.isEmpty()).commit();
    }

    static void setPendingReboot(Context c, boolean pending) {
        if (c == null) return;
        c.getSharedPreferences(HIDE_PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean(PENDING_REBOOT, pending).commit();
        if (!pending) savePendingFeatures(c, new java.util.LinkedHashSet<String>());
    }

    /**
     * Clear only features that have a real detection-view verdict here. The one-click marker and
     * other non-toggle bits must survive: SettingsPage only knows the eight toggle probes, so a
     * blanket setPendingReboot(false) would erase a pending one-click recheck.
     */
    static void clearVerifiedPendingFeatures(Context c, java.util.Map<String, Boolean> effectState) {
        if (c == null || effectState == null) return;
        java.util.Set<String> remain = pendingFeatures(c);
        remain.removeAll(effectState.keySet());
        savePendingFeatures(c, remain);
    }

    /**
     * At least one hide feature must be configured, and every configured feature must have real
     * detection-view evidence. An empty configuration must not render a green check.
     */
    static boolean allEffective(Status s) {
        if (s == null || !s.available || !s.effectReadable) return false;
        // KPM CTL0 "status all 1" only proves the env-view hooks were installed; it is NOT a
        // detection-view verdict and must not light up "检测视角对比" or clear one_click pending.
        boolean anyConfigured = s.selinuxHide || s.mountHide || s.kernelUmount || s.apatchHide
                || s.fpHide || s.fpUmount || s.fpPathHide || s.fpSpoof || s.hmaEffective;
        if (!anyConfigured) return false;
        if (s.selinuxHide && !s.selinuxHideEffective) return false;
        if (s.mountHide && !s.mountHideEffective) return false;
        if (s.kernelUmount && !s.kernelUmountEffective) return false;
        if (s.apatchHide && !s.apatchHideEffective) return false;
        if (s.fpHide && !s.fpHideEffective) return false;
        if (s.fpUmount && !s.fpUmountEffective) return false;
        if (s.fpPathHide && !s.fpPathHideEffective) return false;
        if (s.fpSpoof && !s.fpSpoofEffective) return false;
        return true;
    }

    /**
     * Shared pending verdict: an enabled feature without detection-view evidence keeps the
     * pending-reboot state alive. Used by both SettingsPage (in-memory toggles) and MainActivity
     * (persisted per-feature bits after a reboot recheck).
     */
    static boolean stillPendingReboot(java.util.Map<String, Boolean> effectState,
                                      java.util.Set<String> enabledFeatures) {
        if (enabledFeatures == null || effectState == null) return false;
        for (String f : enabledFeatures) {
            if (!Boolean.TRUE.equals(effectState.get(f))) return true;
        }
        return false;
    }

    /** @return the effective field key for a config feature, or null when it has no probe. */
    static String effectKeyForFeature(String feature) {
        if (feature == null) return null;
        if ("fp_spoof".equals(feature)) return "fpSpoofEffective";
        if ("selinux_hide".equals(feature)) return "selinuxHideEffective";
        if ("mount_hide".equals(feature)) return "mountHideEffective";
        if ("kernel_umount".equals(feature)) return "kernelUmountEffective";
        if ("ksu_modules_open".equals(feature)) return "ksuModulesOpen";
        if ("apatch_hide".equals(feature)) return "apatchHideEffective";
        if ("fp_hide".equals(feature)) return "fpHideEffective";
        if ("fp_umount".equals(feature)) return "fpUmountEffective";
        if ("fp_pathhide".equals(feature)) return "fpPathHideEffective";
        return null;
    }

    static boolean featureEffective(Status s, String feature) {
        if (s == null || !s.available) return false;
        // The one-click marker has no single toggle: it is satisfied only when every configured
        // hide feature has real detection-view evidence.
        if ("one_click_hide".equals(feature)) return allEffective(s);
        // Inverted user preference: the kernel feature must match the request AND a reboot must have
        // happened since the write. Immediate `feature get` proves only the stored config, not the
        // post-boot process view; readback is structural, never a game verdict.
        if ("ksu_modules_open".equals(feature)) {
            return s.ksuModulesSupported && s.ksuModulesPostReboot
                    && s.ksuModulesOpen == s.ksuModulesDesired;
        }
        String key = effectKeyForFeature(feature);
        if (key == null) return false;
        if ("fpSpoofEffective".equals(key)) return s.fpSpoofEffective;
        if ("selinuxHideEffective".equals(key)) return s.selinuxHideEffective;
        if ("mountHideEffective".equals(key)) return s.mountHideEffective;
        if ("kernelUmountEffective".equals(key)) return s.kernelUmountEffective;
        if ("ksuModulesOpen".equals(key)) return s.ksuModulesOpen;
        if ("apatchHideEffective".equals(key)) return s.apatchHideEffective;
        if ("fpHideEffective".equals(key)) return s.fpHideEffective;
        if ("fpUmountEffective".equals(key)) return s.fpUmountEffective;
        if ("fpPathHideEffective".equals(key)) return s.fpPathHideEffective;
        return false;
    }
}

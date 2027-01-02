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
            "7bfd7f6981483ddf5809cb11af9c7557caf6316cbd16e8e2b9d8b4884de02046";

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
        Step fuse = new Step("FuseHide", "鎸?UID 闅愯棌 /sdcard 璺緞");
        Step hma = new Step("HMA-OSS", "妫€娴嬭蒋浠惰瑙掗殣钘忛潰鍏?绠＄悊鍣?);
        Step zygisk = new Step("Zygisk Next", "浠呰繕鍘熸寕杞?/ 鍖垮悕鍐呭瓨 / 鍐呯疆閾炬帴鍣?);
        Step kernel = new Step("鍐呮牳绾ч殣钘?, "SELinux hide / Kernel umount / DenyList");
        Step ommega = new Step("Ommega 杩滅▼ TEE", "A 绔ā鍧?+ 鏈湴 relay/token 閰嶇疆 + 閾惧疄璇佹牎楠?);
        Step kpm = new Step("qc-hide KPM", "statx/getdents64/mountinfo 瑙嗗浘铻嶅悎锛堝洖璇?status锛?);
        Step keymint = new Step("闅愯棌 BL", "KeyMint / 鍚姩鐘舵€佷吉瑁?);
        boolean ommegaPresent;
        boolean ommegaConfigured;
        boolean ommegaRelayOnline;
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
            s.message = "闇€瑕?Root 鎺堟潈鍚庢墠鑳芥娴嬮殣钘忔ā鍧椼€?;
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
            s.message = "璇诲彇闅愯棌鐘舵€佸け璐ワ細" + (sr.out == null ? "鏃犺緭鍑? : sr.out)
                    + "銆傝纭 Root 鎺堟潈鍚庨噸璇曘€?;
            return s;
        }
        s.available = true;
        if (!effectReadable) {
            // A timed-out/aborted probe is a READ failure, not evidence that hiding is absent.
            // Never let the caller render "鏈敓鏁?寰呴噸鍚? from an empty effectOut.
            s.effectDetail = "闅愯棌鏁堟灉璇诲彇澶辫触锛? + (er.out == null ? "鏃犺緭鍑? : er.out.trim())
                    + "銆傚凡閰嶇疆椤逛笉鑳芥嵁姝ゅ垽瀹氭湭鐢熸晥锛岃纭 Root 鍚庨噸璇曘€?;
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
        // scanners read. A drop in only one of them is NOT enough to claim "宸茬敓鏁?.
        // `su <uid>` may fail (missing su, denied switch, timeout). Its `|| true` keeps the shell
        // alive, so an empty detector output MUST NOT be parsed as "0 mounts = hidden".
        boolean mountsEffective = numeric(rootMnt) && numeric(userMnt)
                && parseCount(rootMnt) > 0 && parseCount(userMnt) < parseCount(rootMnt);
        boolean mountinfoEffective = numeric(rootMntInfo) && numeric(userMntInfo)
                && parseCount(rootMntInfo) > 0 && parseCount(userMntInfo) < parseCount(rootMntInfo);
        // Worst case across ALL installed detector UIDs: any UID still seeing mounts, mountinfo
        // or su invalidates the hide. A UID whose probe produced no numeric data is NOT counted
        // as hidden 鈥?silence is an unknown, never evidence of success.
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
                        .append(": 鎺㈡祴澶辫触/鏃犺緭鍑猴紙涓嶈鍏ョ敓鏁堣瘉鎹級");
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
        s.effectDetail = "鎺㈡祴 UID锛? + (checkedUids > 0 ? checkedUids + " 涓凡瀹夎鐩爣锛堥涓?"
                + (targetUid.isEmpty() ? "鏈煡" : targetUid) + " / "
                + (targetPkg.isEmpty() ? "?" : targetPkg) + "锛?
                : (targetUid.isEmpty() ? "鏈煡" : targetUid)
                    + "锛? + (targetPkg.isEmpty() ? "鏈畨瑁呮娴?App锛岄€€鍥炴湰 App UID" : targetPkg) + "锛?)
                + "\n鍏?UID 鍒ゅ畾锛? + (checkedUids == 0 ? "鏃犳湁鏁堟帰娴? :
                    (leakedUids == 0 && invalidUids == 0 ? "鍏ㄩ儴闅愯棌"
                            : leakedUids + " 涓粛鍙 / " + invalidUids + " 涓帰娴嬪け璐?))
                + (expectedUids > checkedUids
                        ? "锛堥鏈?" + expectedUids + " 涓紝浠?" + checkedUids + " 涓湁鏁版嵁锛? : "")
                + (uidDetail.length() > 0 ? uidDetail.toString() : "")
                + "\nRoot锛歴u=" + rootSu + " mounts=" + rootMnt + " mountinfo=" + rootMntInfo
                + " enforce=" + rootEnf + " kernel=" + rootUname + " 鎸囩汗=" + rootFp
                + " 鏋勫缓鏃堕棿=" + rootDate
                + "\n妫€娴嬭瑙掞細su=" + userSu + " mounts=" + userMnt + " mountinfo=" + userMntInfo
                + " enforce=" + userEnf + " kernel=" + userUname + " 鎸囩汗=" + userFp
                + " 鏋勫缓鏃堕棿=" + userDate
                + "\n鎸傝浇闅愯棌鍒ゅ畾锛?proc/mounts " + (mountsEffective ? "宸查殣钘? : "浠嶅彲瑙?鏃犲樊寮?)
                + " 路 /proc/self/mountinfo " + (mountinfoEffective ? "宸查殣钘? : "浠嶅彲瑙?鏃犲樊寮?)
                + "锛堜袱椤归兘闅愯棌鎵嶇畻鐢熸晥锛屾槬绉嬬被鎵弿璇?mountinfo锛?
                + "\nHMA 绠＄悊鍣ㄥ寘鍙鏁帮細Root " + rootHma + " / 妫€娴?UID " + userHma
                + "\n鐥曡抗瀵规瘮锛堜粎璁板綍锛屼笉鏀瑰啓锛夛細self cmdline "
                + (rootSelfCmd.equalsIgnoreCase(userSelfCmd) ? "涓€鑷? : "涓嶅悓")
                + " 路 boot cmdline "
                + (rootBootCmd.equalsIgnoreCase(userBootCmd) ? "涓€鑷? : "涓嶅悓")
                + " 路 bootconfig "
                + (rootBootCfg.equalsIgnoreCase(userBootCfg) ? "涓€鑷? : "涓嶅悓")
                + " 路 maps 鍛戒腑 Root " + rootMaps + " / 妫€娴?UID " + userMaps
                + "\n娉細`su <uid>` 鍒囧埌鐨勬槸 su domain锛岄潪妫€娴?App 鐪熷疄 SELinux domain锛?
                + "鏈帰娴嬪彧璇佸疄鎸傝浇/璺緞鍙鎬э紝涓嶈兘鏇夸唬 Maple SelinuxPolicyOracleService 瀹炴祴銆?
                + "\n鏈敼鍐欏唴鏍稿惎鍔ㄥ弬鏁?/ maps / AVC / Kprobe锛涘彲瑙佸€间吉瑁呬笉绛変簬纭欢璇佹槑浼€?
                + "\n鏈」鍙垽瀹?mount / path 瑙嗚锛涘瘑閽?/ 璇佹槑绫荤姸鎬佽鐪嬨€岃繙绋?TEE 杞彂銆嶉」"
                + "\n灞炴€у崼鐢燂細" + (props.isEmpty() ? "鏈鍙栧埌 service.d 鐘舵€? : props)
                + "锛堝彧鎭㈠鐧藉悕鍗曞嚭鍘傚€硷紝涓嶇 ro.boot.*锛屼笉娓呴浂灞炴€у尯绌烘礊锛?;
        if (!effectReadable) {
            // The empty probe above must never be rendered as "鏃犳湁鏁堟帰娴?浠嶅彲瑙?. Keep the
            // explicit READ failure and mark every comparison below as unknown.
            s.effectDetail = "闅愯棌鏁堟灉璇诲彇澶辫触锛? + (er.out == null ? "鏃犺緭鍑? : er.out.trim())
                    + "銆傛湰娆℃病鏈夊彲鐢ㄦ帰娴嬫暟鎹紝涓嶈兘鎹鍒ゅ畾闅愯棌鏈敓鏁堬紱璇风‘璁?Root 鍚庨噸璇曘€?;
        }
        s.detectTargets = DetectCatalog.installedCount(ctx);

        // Config-count probes cover the FULL configured set, not just packages installed here.
        // Use each probe's own denominator so we never print "宸查殣钘?40 / 1"; installedCount is
        // reported separately as a fact.
        int configFuseCount = DetectCatalog.allPackages(ctx).size();
        // HMA covers manager packages; FuseHide only receives detectors,
        // games and custom targets. Use the matching denominator for each probe.
        int configHmaCount = configFuseCount + DetectCatalog.HIDE_MANAGERS.length;
        int fuseN = parseCount(fuseCount);
        s.fuse.modulePresent = mods.contains("zygisk_fusehide") || "1".equals(fuseApp);
        s.fuse.configured = configFuseCount > 0 && fuseN > 0 && fuseN >= configFuseCount;
        s.fuse.detail = s.fuse.modulePresent
                ? ("宸查殣钘?" + fuseN + " / " + configFuseCount + " 涓厤缃洰鏍?
                        + "锛堟湰鏈哄凡瀹夎 " + s.detectTargets + " 涓紱閰嶇疆鍛戒腑涓嶇瓑浜庨€氳繃娓告垙鍙嶄綔寮婏級")
                : "鏈娴嬪埌 FuseHide 妯″潡";

        int hmaN = parseCount(hmaCount);
        int targetCount = configHmaCount;
        s.hma.modulePresent = mods.contains("hma_oss_zygisk") || !hmaDir.isEmpty();
        s.hma.configured = !hmaDir.isEmpty() && hmaN >= targetCount;
        s.hma.detail = hmaDir.isEmpty()
                ? "鏈娴嬪埌 HMA-OSS 閰嶇疆"
                : ("闅愯棌鐩爣 " + hmaN + " / " + targetCount
                        + "锛堟娴嬭蒋浠?+ 娓告垙 + 鑷畾涔?+ 闈㈠叿/绠＄悊鍣級"
                        + (s.hma.configured ? "锛岃鍒欏凡涓嬪彂" : "锛岃閲嶆柊涓嬪彂閰嶇疆")
                        + (s.hmaEffective ? "锛涙娴?UID 瑙嗚绠＄悊鍣ㄥ寘鏇村皯锛堝疄娴嬬敓鏁堬級"
                        : "锛涙湭鑳藉湪妫€娴?UID 瑙嗚璇佸疄锛堟湭瀹夎鐩爣鎴栧緟閲嶅惎锛?)
                        + "\n閰嶇疆鐩綍锛? + hmaDir);

        KpmState kpmState = parseKpm(out);
        s.kpm.modulePresent = kpmState.present;
        // "Configured" for KPM can only mean the full status readback passed; a loaded module
        // with unverified hooks must never light up the card or the aggregate hide gate.
        s.kpmEffective = kpmState.verified();
        s.kpm.configured = s.kpmEffective;
        StringBuilder kd2 = new StringBuilder();
        kd2.append(kpmState.ctl ? "CTL0 鍙皟鐢? : "CTL0 涓嶅彲鐢紙鏈壘鍒?KernelPatch/supercall锛?);
        if (!kpmState.raw.isEmpty()) kd2.append("\n鍥炶锛?).append(kpmState.raw);
        if (!kpmState.kallsyms) kd2.append("\n闄嶇骇锛氭湭鍥炶鍒?CONFIG_KALLSYMS=y锛屼笉鑳借涓?hook 宸茶");
        if (kpmState.randstruct) kd2.append("\n闄嶇骇锛欳ONFIG_GCC_PLUGIN_RANDSTRUCT=y锛宮ountinfo 鍋忕Щ鍋囪鍙兘闈欓粯澶辨晥");
        if (kpmState.truncated) kd2.append("\n闄嶇骇锛歎ID 瓒呰繃 8 涓鎴柇锛岃秴鍑虹洰鏍囨湭鐢熸晥");
        kd2.append("\nAVC 棰勬湡 off(external)锛氭湰妯″潡涓嶅鐞嗭紝闇€澶栭儴 selinux_hook锛涗笉璁″け璐?);
        kd2.append("\nautoload=").append(kpmState.autoload ? "1" : "0")
                .append("锛涗粎 env 瑙嗗浘宸插洖璇伙紝涓嶄唬琛ㄦ父鎴忛€氳繃鎴栫‖浠惰瘉鏄庝吉閫?);
        s.kpmDetail = kd2.toString();
        s.kpm.detail = (s.kpmEffective ? "status 鍥炶杈炬爣" : "status 鏈揪鏍?鏈獙璇?) + "\n" + kd2;

        s.zygisk.modulePresent = mods.contains("zygisksu") || !zy.isEmpty();
        s.zygisk.configured = !zy.isEmpty();
        s.zygisk.detail = s.zygisk.configured ? ("鎺у埗鍛戒护锛? + zy) : "鏈娴嬪埌 Zygisk Next";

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
        s.selinuxHideDetail = ksudSel.isEmpty() ? "鏈鍙栧埌 KernelSU selinux_hide 鐘舵€侊紙褰撳墠鍙兘涓嶆槸 KSU 鍚庣锛?
                : (selState < 0 ? "褰撳墠鍚庣涓嶆敮鎸佹垨鐢辨ā鍧楁墭绠?selinux_hide\n鍚庣杩斿洖锛? + ksudSel
                : (s.selinuxHide ? (s.selinuxHideEffective
                    ? "宸插紑鍚紝妫€娴嬭瑙?getenforce 涓?Root 涓嶅悓锛堝疄娴嬬敓鏁堬級"
                    : "宸插紑鍚紝浣嗘娴嬭瑙掓湭瑙傚療鍒?SELinux 宸紓锛堝緟閲嶅惎鎴栨湭鐢熸晥锛?)
                : "鏈紑鍚痋n鍚庣杩斿洖锛歬sud=" + ksudSel));
        s.apatchHide = "1".equals(apHide.trim());
        s.apatchHideDetail = s.apatchHide
                ? (s.apatchHideEffective
                    ? "宸插啓鍏ユ爣璁帮紝涓旀娴嬭瑙?getenforce 涓?Root 涓嶅悓锛堝疄娴嬬敓鏁堬級"
                    : "宸插啓鍏ユ爣璁帮紝浣嗘娴嬭瑙掓湭瑙傚療鍒?SELinux 宸紓锛堝緟閲嶅惎鎴栨湭鐢熸晥锛?)
                : "鏈娴嬪埌 APatch/KernelPatch selinux_hide 鏍囪";

        // KernelPatch branch (APatch / FolkPatch) uses marker files under /data/adb/ap.
        // Legacy FolkPatch paths under /data/adb are accepted as well.
        s.fpHide = "1".equals(fpHideVal.trim());
        s.fpHideDetail = s.fpHide
                ? (s.fpHideEffective ? "宸插惎鐢紝妫€娴嬭瑙掔湅涓嶅埌妯″潡鎸傝浇 / 鐩綍锛堝疄娴嬬敓鏁堬級"
                    : "宸插惎鐢ㄦ爣璁帮紝浣嗘娴嬭瑙掍粛鍙锛堝緟閲嶅惎鎴栨湭鐢熸晥锛?)
                : "鏈惎鐢?FolkPatch Hide";
        s.fpUmount = "1".equals(fpUmountVal.trim());
        s.fpUmountDetail = s.fpUmount
                ? (s.fpUmountEffective ? "宸插惎鐢紝妫€娴嬭瑙掓寕杞借〃宸茬己灏戞ā鍧楁寕杞斤紙瀹炴祴鐢熸晥锛?
                    : "宸插惎鐢ㄦ爣璁帮紝浣嗘娴嬭瑙掍粛鍙鎸傝浇锛堝緟閲嶅惎鎴栨湭鐢熸晥锛?)
                : "鏈惎鐢?FolkPatch Umount 鏈嶅姟";
        s.fpPathHide = "1".equals(fpPathVal.trim());
        String fpPathCount = RootManager.firstLine(RootManager.section(out, "@@FP_PATH_COUNT"));
        s.fpPathHideDetail = s.fpPathHide
                ? (s.fpPathHideEffective
                    ? "宸叉寜妫€娴?UID 鍐欏叆璺緞闅愯棌锛泂u domain 鎺㈡祴鐪嬩笉鍒?su 璺緞"
                            + "锛堜粎 su domain 瑙嗗浘锛屼笉绛変簬鐪熷疄妫€娴?App domain锛?
                            + "涓嶈兘鏇夸唬 Maple SelinuxPolicyOracleService 瀹炴祴锛?
                    : "宸插惎鐢ㄦ爣璁帮紝浣?su domain 鎺㈡祴浠嶅彲瑙?su锛堝緟閲嶅惎鎴栨湭鐢熸晥锛?)
                : "鏈惎鐢?FolkPatch 璺緞闅愯棌";
        if (!fpPathCount.isEmpty()) s.fpPathHideDetail += "\n" + fpPathCount;
        s.fpSpoof = "1".equals(fpSpoofVal.trim());
        s.fpSpoofDetail = s.fpSpoof
                ? (s.fpSpoofEffective ? "宸插惎鐢紝妫€娴嬭瑙?uname 涓?Root 涓嶅悓锛堝疄娴嬬敓鏁堬級"
                    : "宸插惎鐢ㄦ爣璁帮紝浣嗘娴嬭瑙?uname 鏈彉鍖栵紙寰呴噸鍚垨鏈敓鏁堬級")
                : "鏈惎鐢?FolkPatch 鍐呮牳浼";
        if (!fpBackend.isEmpty()) {
            s.fpHideDetail += "\n4 绯诲悗绔細" + fpBackend.replace("\n", " 路 ");
        }

        // SukiSU / KernelSU-Next feature: hide suspicious mounts from non-root processes.
        // Only meaningful when the running kernel actually exposes mount_hide; otherwise the
        // backend reports "unsupported" and we must not claim it is configured.
        int mountState = featureState(mount);
        s.mountHide = mountState == 1;
        s.mountHideEffective = s.mountHide && hideEffective;
        s.mountHideDetail = mount.isEmpty() ? "鏈鍙栧埌鍚庣寮€鍏崇姸鎬?
                : (mountState < 0 ? "褰撳墠鍚庣涓嶆敮鎸佹垨鐢辨ā鍧楁墭绠?mount_hide\n鍚庣杩斿洖锛? + mount
                : (s.mountHide ? (s.mountHideEffective
                    ? "宸插紑鍚紝妫€娴嬭瑙掓ā鍧楁寕杞芥潯鐩洿灏戯紙瀹炴祴鐢熸晥锛?
                    : "宸插紑鍚紝浣嗘娴嬭瑙掍粛鑳界湅鍒版ā鍧楁寕杞斤紙寰呴噸鍚垨鏈敓鏁堬級")
                : "鏈紑鍚痋n鍚庣杩斿洖锛? + mount.replace("\n", " 路 ")));

        int umountState = featureState(umount);
        s.kernelUmount = umountState == 1;
        s.kernelUmountEffective = s.kernelUmount && hideEffective;
        s.kernelUmountDetail = umount.isEmpty() ? "鏈鍙栧埌鍚庣寮€鍏崇姸鎬?
                : (umountState < 0 ? "褰撳墠鍚庣涓嶆敮鎸佹垨鐢辨ā鍧楁墭绠?kernel_umount\n鍚庣杩斿洖锛? + umount
                : (s.kernelUmount ? (s.kernelUmountEffective
                    ? "宸插紑鍚紝妫€娴嬭瑙掓ā鍧楁寕杞芥潯鐩洿灏戯紙瀹炴祴鐢熸晥锛?
                    : "宸插紑鍚紝浣嗘娴嬭瑙掍粛鑳界湅鍒版ā鍧楁寕杞斤紙寰呴噸鍚垨鏈敓鏁堬級")
                : "鏈紑鍚痋n鍚庣杩斿洖锛? + umount.replace("\n", " 路 ")));

        // KSU's "Umount modules by default" is inverted here for the user-facing switch:
        // feature=0 keeps module mounts visible, feature=1 hides them from non-root processes.
        int ksuModulesState = featureState(ksuModules);
        s.ksuModulesSupported = ksuModulesState >= 0;
        s.ksuModulesOpen = ksuModulesState == 0;
        s.ksuModulesDesired = ksuModulesOpen(ctx);
        s.ksuModulesPostReboot = !ksuModulesPending(ctx);
        s.ksuModulesOpenDetail = ksuModules.isEmpty()
                ? "鏈鍙栧埌 KernelSU umount_modules 鐘舵€侊紙褰撳墠鍙兘涓嶆槸 KSU 鍚庣锛?
                : (!s.ksuModulesSupported
                    ? "褰撳墠鍚庣涓嶆敮鎸佹垨鐢辨ā鍧楁墭绠?umount_modules\n鍚庣杩斿洖锛? + ksuModules
                    : (s.ksuModulesOpen != s.ksuModulesDesired
                        ? (s.ksuModulesPostReboot ? "閰嶇疆涓庡亸濂戒笉涓€鑷达紙浠呰鍥鹃厤缃紝涓嶄唬琛ㄦ娴嬮€氳繃锛塡n鍚庣杩斿洖锛?
                                + ksuModules.replace("\n", " 路 ")
                            : "宸叉寜鍋忓ソ涓嬪彂锛屽緟閲嶅惎鍚庡鏌ヨ繘绋嬭鍥綷n鍚庣杩斿洖锛?
                                + ksuModules.replace("\n", " 路 "))
                        : (s.ksuModulesOpen
                            ? "宸叉墦寮€锛歶mount_modules=0锛岄潪 Root 杩涚▼淇濈暀妯″潡鎸傝浇瑙嗗浘锛堜粎瑙嗗浘閰嶇疆锛屼笉浠ｈ〃妫€娴嬮€氳繃锛?
                            : "宸插叧闂細umount_modules=1锛岄潪 Root 杩涚▼鐨勬ā鍧楁寕杞戒細琚嵏杞絓n鍚庣杩斿洖锛?
                                    + ksuModules.replace("\n", " 路 "))));

        int denyN = parseCount(deny);
        s.denyList = denyN > 0;
        s.denyListDetail = denyN > 0
                ? "宸插姞鍏?" + denyN + " 椤圭洰鏍?
                : "鏈娴嬪埌 DenyList 鐩爣";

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
        if (s.fpPathHide) sep(kd).append("FP 璺緞闅愯棌");
        if (s.fpSpoof) sep(kd).append("FP 鍐呮牳浼");
        if (s.denyList) sep(kd).append("DenyList ").append(denyN).append(" 椤?);
        if (s.kpm.configured) sep(kd).append("qc-hide KPM");
        s.kernel.detail = s.kernel.configured ? kd.toString() : "鏈娴嬪埌鍐呮牳闅愯棌寮€鍏?;

        // ---- Ommega / remote key attestation local status gate -----------------------------
        // The App never talks to a relay. It only reads the module's local config/status; a
        // missing online or chain field stays "unknown" and must never turn this gate green.
        String modsLower = mods.toLowerCase(Locale.ROOT);
        String idsLower = moduleIds.toLowerCase(Locale.ROOT);
        boolean keymintId = idsLower.contains("oh_my_keymint") || modsLower.contains("oh_my_keymint");
        boolean ommegaId = idsLower.contains("ommega") || modsLower.contains("ommega");
        OmState omst = parseOm(om);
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
        s.ommegaConfigured = omProven;
        StringBuilder od = new StringBuilder();
        if (!s.ommegaPresent) {
            od.append(ommegaId
                    ? "Ommega 妯″潡宸插畨瑁咃紝浣嗛厤缃湭鐢熸晥锛?data/adb/ommega/ommegadata/config "
                            + "闇€涓烘寚鍚?/data/misc/keystore/ommega 鐨勮蒋閾撅紱鍐欎竴涓悓鍚嶆櫘閫氭枃浠舵棤鏁堛€?
                    : "鏈娴嬪埌 Ommega锛涙湰 App 涓嶈繛鎺?relay server");
        } else {
            od.append("閰嶇疆杞摼 ").append(ommegaRealOk
                    ? "宸叉寚鍚?/data/misc/keystore/ommega"
                    : "鏈寚鍚?/data/misc/keystore/ommega锛?data/adb/ommega/config 鍚屽悕鏂囦欢鏃犳晥锛?);
            od.append("\nremote=").append(ommegaRemote.isEmpty() ? "鏈鍒? : ommegaRemote)
                    .append(" 路 url/token=")
                    .append((ommegaUrlSet && ommegaTokenSet) ? "鍧囧凡璁剧疆锛坱oken 涓嶅洖鏄撅級" : "涓嶅畬鏁?)
                    .append(" 路 device_id=")
                    .append(ommegaDeviceId.isEmpty() ? "鏈鍒? : ommegaDeviceId);
            od.append("\nB 绔湪绾?").append(ommegaOnline.isEmpty()
                    ? "鏈煡锛圓pp 涓嶈仈缃戯紱璇锋煡鑷儴缃?server /status/ 鎴栨湰鍦?status 鏂囦欢锛?
                    : (s.ommegaRelayOnline ? "鏄? : "鍚?));
            od.append("\n閾惧疄璇?").append(chainProven
                    ? "宸茶鍒?securityLevel=TrustedEnvironment/StrongBox銆佹牴 Google銆佹棤 revoked銆乧hallenge 缁戝畾"
                    : "鏈鍒板畬鏁村瓧娈碉紙securityLevel / 閾炬牴 / CRL / challenge锛夛紝涓嶈兘鍒ょ‖浠剁湡鍊?);
            if (ommegaTlsInsecure) {
                od.append("\ntls_insecure=true 浠呴€傚悎鑷鑷祴锛涙寮忕幆澧冭涓婄湡 TLS");
            }
        }
        s.ommegaDetail = od.toString();
        s.ommega.configured = s.ommegaConfigured;
        s.ommega.modulePresent = s.ommegaPresent || ommegaId;
        s.ommega.detail = s.ommegaDetail;

        s.keymint.modulePresent = keymintId || effectValue(key, "present").equals("1");
        boolean bootPropsMasked = "1".equals(effectValue(key, "locked"))
                && "green".equalsIgnoreCase(effectValue(key, "verified"))
                && "locked".equalsIgnoreCase(effectValue(key, "vbmeta"));
        s.keymint.configured = s.keymint.modulePresent && bootPropsMasked;
        s.keymint.detail = s.keymint.modulePresent
                ? ("闅愯棌 BL 妯″潡宸插畨瑁咃紱鍙鍚姩灞炴€у洖璇?"
                        + (bootPropsMasked ? "宸蹭吉瑁? : "鏈揪鏍囷紙locked/verified/vbmeta锛?)
                        + "锛涙湰鏈?TEE 鏈敼锛岀‖浠?Key Attestation 涓嶇敱鏈満浼€?)
                : "鏈娴嬪埌闅愯棌 BL 妯″潡锛況esetprop 鍙敼鍙鍊硷紝鏈満 TEE 鐪熷€间笉鍙吉閫?;
        return s;
    }

    Result applyAll(Progress progress, RootManager.Info info) {
        StringBuilder log = new StringBuilder();
        int ok = 0;
        int skipped = 0;
        int failed = 0;
        boolean kpmOk = false; // optional step, but reported separately from the required chain
        int requiredTotal = 6; // steps 0-5
        int requiredOk = 0;
        String[] names = {"FuseHide", "Zygisk Next", "HMA-OSS", "鍐呮牳绾ч殣钘?,
                "Ommega 杩滅▼ TEE", "闅愯棌 BL", "qc-hide KPM锛堝洖璇?status锛?};
        for (int i = 0; i < names.length; i++) {
            boolean optional = i == 6;
            say(progress, log, "\n[" + (i + 1) + "/7] " + names[i] + " 鈥?);
            StepResult r = applyStep(i);
            log.append(r.log).append('\n');
            if (i == 3 && r.log.contains("umount_modules get:")
                    && !r.log.contains("umount_modules 鍥炶") && !r.log.contains("umount_modules 涓嬪彂澶辫触")) {
                markKsuModulesPending(ctx);
            }
            if (r.skipped) {
                skipped++;
                say(progress, log, "鈥?" + names[i] + " 璺宠繃锛?
                        + (optional ? "鍙€夛紝涓嶅奖鍝嶅熀纭€闅愯棌" : "鏈畨瑁呮垨涓嶅彲鐢紝涓嶈鍏ユ垚鍔?) + "锛?);
            } else if (r.ok) {
                ok++;
                if (!optional) requiredOk++;
                if (i == 6) kpmOk = true;
                say(progress, log, "鉁?" + names[i] + " 瀹屾垚");
            } else {
                failed++;
                say(progress, log, "鉁?" + names[i] + " 鏈畬鎴?);
            }
        }
        if (StealthManager.mode(ctx, info) == StealthManager.MODE_LKM) {
            if (ksuModulesOpen(ctx)) {
                say(progress, log, "\n[LKM 澧炲己] 璺宠繃锛欿SU 妯″潡鎸傝浇淇濇寔鎵撳紑锛屼笉涓嬪彂 umount_modules=true銆?);
            } else {
                say(progress, log, "\n[LKM 澧炲己] 閫?App 鍔犲浐妫€娴?App 鐨?non_root profile 鈥?);
                String hardening = KsuGrantManager.hardenDetectors(ctx, info);
                log.append(hardening).append('\n');
                say(progress, log, hardening);
            }
        }
        String tail = "\n瀹為檯瀹屾垚 " + ok + "/7 姝ワ紙蹇呭仛 " + requiredOk + "/" + requiredTotal
                + "锛夛紱璺宠繃 " + skipped + " 姝ワ紱澶辫触 " + failed
                + " 姝ャ€傚彧鏈夌湡姝ｆ墽琛岀殑姝ラ鎵嶈鍏ユ垚鍔熴€俓n"
                + "qc-hide KPM锛堝彲閫夛級鏈"
                + (kpmOk ? "宸插洖璇?status 杈炬爣锛堜粎鍐呮牳鐜瑙嗗浘锛? : "鏈洖璇昏揪鏍囷紝涓嶇畻 KPM 鐢熸晥")
                + "锛涖€屽繀鍋?" + requiredOk + "/" + requiredTotal + "銆嶈揪鏍囦笉浠ｈ〃 KPM 鐢熸晥銆俓n"
                + "Ommega 鏄繙绋?TEE 璺緞锛屽彧鍋氭湰鍦伴厤缃?鐘舵€佹牎楠岋紝鏈?App 涓嶈繛鎺?relay銆佷笉鍐呯疆 token锛?
                + "B 绔绾挎垨閾惧瓧娈电己澶辨椂涓嶄細鍒ょ豢銆俓n"
                + "qc-hide KPM 鍙湪 KernelPatch/supercall 鍙敤鏃舵墽琛岋紝蹇呴』鍥炶鍒板叏閮?hook 浣嶆墠绠?
                + "瑙嗗浘灞傝揪鏍囷紱RANDSTRUCT / 8 UID 涓婇檺 / 鏈疄鐜?newfstatat 涓?openat 閮芥槸宸茬煡闄嶇骇銆俓n"
                + "闅愯棌閰嶇疆閫氬父闇€瑕侀噸鍚竴娆℃墠鑳藉畬鍏ㄦ帴绠°€?;
        log.append(tail);
        say(progress, log, tail);
        LogStore.add(ctx, "涓€閿殣钘忥細蹇呭仛 " + requiredOk + "/" + requiredTotal
                + " 瀹屾垚锛岃烦杩?" + skipped + " 姝ワ紱qc-hide KPM "
                + (kpmOk ? "宸插洖璇昏揪鏍? : "鏈洖璇昏揪鏍?));
        if (requiredOk > 0) {
            addPendingFeature(ctx, "one_click_hide");
            setPendingReboot(ctx, true);
        }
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
                    return applyOmmega();
                case 5:
                    return applyKeyMint();
                case 6:
                    return applyKpm();
                default:
                    return new StepResult(false, "鏈煡姝ラ");
            }
        } catch (Exception e) {
            String msg = e.getMessage();
            return new StepResult(false, "寮傚父锛? + (msg == null ? e.getClass().getSimpleName() : msg));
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
        int mounts;
        int readlink;
        int filterErr = -1;
        boolean truncated;

        int getattr;
        int openat;
        int faccessat;
        int statfs;

        boolean hooksOk() {
            boolean base = present && uids > 0 && statx == 1 && getdents == 1
                    && compatStatx == 1 && compatGetdents == 1 && mountinfo == 1
                    && filterErr == 0
                    && raw.contains("avc=off(external)") && !truncated;
            // New path-layer bits (v0.2.0+): when reported they must all be green.
            boolean pathReported = raw.contains("getattr=") || raw.contains("open=")
                    || raw.contains("access=") || raw.contains("statfs=");
            boolean pathOk = !pathReported
                    || (getattr == 1 && openat == 1 && faccessat == 1 && statfs == 1);
            // v0.3.0 adds /proc/self/mounts and readlink; enforce only when reported.
            if (raw.contains("mounts=")) pathOk = pathOk && mounts == 1;
            if (raw.contains("readlink=")) pathOk = pathOk && readlink == 1;
            return base && pathOk;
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
        st.mounts = parseCount(tokenValue(st.raw, "mounts"));
        st.readlink = parseCount(tokenValue(st.raw, "readlink"));
        st.getattr = parseCount(tokenValue(st.raw, "getattr"));
        st.openat = parseCount(tokenValue(st.raw, "open"));
        st.faccessat = parseCount(tokenValue(st.raw, "access"));
        st.statfs = parseCount(tokenValue(st.raw, "statfs"));
        st.filterErr = st.raw.contains("filter_err=") ? parseCount(tokenValue(st.raw, "filter_err")) : -1;
        st.truncated = st.raw.contains("WARN");
        return st;
    }

    /**
     * One parsed view of the Ommega local gate. Status UI and the permanent-route Ommega step
     * consume this exact struct from the exact same status script, so "present" can never mean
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



    /**
     * Ommega permanent-route step is local validation only: it never writes url/token/device_id
     * and never calls the relay. A SEPARATE user-driven button may write those values, but only
     * values the user typed in from their own console. One-click hide checks the symlink, required
     * keys, and whether locally written status already proves B-end online + chain facts. Unknown
     * online/chain state is reported as skipped, not success, so it cannot fake an RKA green light.
     */
    private StepResult applyOmmega() {
        Shell.Result r = Shell.run(ommegaStatusScript(), 15000L);
        if (!r.ok()) return new StepResult(false, "璇诲彇 Ommega 鏈湴鐘舵€佸け璐ワ細" + clean(r.out));
        // Same parser as detect()/applyAll: no second definition of "configured".
        OmState st = parseOm(r.out);
        if (!st.present) {
            return new StepResult(true, "璺宠繃锛氭湭妫€娴嬪埌 Ommega 閰嶇疆銆傝繙绋?TEE 杞彂闇€浠庡畼鏂?Releases "
                    + "鑷瀹夎骞惰缃?config 杞摼锛涙湰 App 涓嶄笅杞姐€佷笉鍐呯疆 token/url锛?
                    + "鏃佽竟鐨勩€庤嚜鍔ㄩ厤缃€忓彧鍐欎綘濉殑鍊?, true);
        }
        StringBuilder help = new StringBuilder();
        help.append("鏈湴閰嶇疆鏍￠獙锛氳蒋閾?").append(st.realOk ? "姝ｇ‘" : "閿欒锛?data/adb/ommega/config 鏃犳晥锛?)
                .append(" 路 remote=").append(st.remote.isEmpty() ? "鏈鍒? : st.remote)
                .append(" 路 url/token=").append((st.urlSet && st.tokenSet) ? "宸茶缃? : "涓嶅畬鏁?)
                .append(" 路 device_id=").append(st.deviceId.isEmpty() ? "鏈鍒? : st.deviceId);
        if (!st.localGate()) {
            // Optional tactical path: an unusable config is a SKIP, never a hard failure. The
            // An unusable Ommega config is a SKIP, never a hard failure; required total still not met.
            help.append("\n璇锋鏌?/data/adb/ommega/ommegadata/config锛堣蒋閾炬寚鍚?"
                    + "/data/misc/keystore/ommega锛夛紱鍏抽敭椤?url / token / device_id / remote: on銆?
                    + "device_id 蹇呴』鏄湪绾?B 绔?ID锛屽惁鍒?relay 浼氭淳缁欏埆鐨勮澶囥€?
                    + "\n鏈鎸夊彲閫夎矾寰勮烦杩囷紱鏈湴 KeyMint/BL 浼閾句粛鍙户缁€?);
            return new StepResult(true, help.toString(), true);
        }
        if (!st.online || !st.chainProven()) {
            help.append("\nB 绔湪绾?/ 閾惧瓧娈靛皻鏈湪鏈湴璇诲埌锛欰pp 涓嶈仈缃戯紝璇峰埌鑷儴缃?server /status/ "
                    + "纭鍦ㄧ嚎锛屽啀鐢?Key Attestation 楠岃瘉 securityLevel / 鏍?Google / 鏃?revoked / "
                    + "challenge 缁戝畾銆傛椤逛笉鍒ゆ垚鍔熴€?);
            return new StepResult(true, help.toString(), true);
        }
        help.append("\n鏈湴鐘舵€佸凡璇诲埌鍦ㄧ嚎 B 绔笌瀹屾暣閾惧瓧娈碉紱纭欢璇佹槑鐪熷€间粛浠?vvb2060 Key "
                + "Attestation / Play Integrity STRONG / Maple Ultra 瀹炴祴涓哄噯銆?);
        return new StepResult(true, help.toString());
    }

    /**
     * User-driven local setup for the permanent-route Ommega RKA module. The App ships no relay URL, no token and
     * no device id: all three come from the user's own self-deployed console via a dialog. This
     * method only repairs the local config symlink and writes exactly those values to the real
     * keystore config path. It never opens a network connection and never touches boot images.
     */
    StepResult configureOmmega(String url, String token, String deviceId) {
        if (url == null || !url.matches("^https://[^\\s]+")) {
            return new StepResult(false, "relay 鍦板潃蹇呴』浠?https:// 寮€澶翠笖涓嶈兘甯︾┖鏍硷紱"
                    + "鏄庢枃 http 浼氳 token 鍦ㄧ綉缁滀笂瑁稿锛屾湰灏忓涓嶅厑璁搞€?);
        }
        if (token == null || token.isEmpty()
                || token.indexOf('\r') >= 0 || token.indexOf('\n') >= 0) {
            return new StepResult(false, "token 涓嶈兘涓虹┖銆佷篃涓嶈兘鍚崲琛岋紱璇峰師鏍蜂粠鎺у埗鍙板鍒讹紝App 涓嶄細鏀逛綘鐨?token銆?);
        }
        if (deviceId == null || !deviceId.matches("[A-Za-z0-9._-]+")) {
            return new StepResult(false, "璁惧鍙峰彧鑳芥槸瀛楁瘝銆佹暟瀛椼€佺偣銆佷笅鍒掔嚎鎴栫煭妯嚎銆?);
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
                + "[ -n \"$M\" ] || { echo '鏈娴嬪埌 Ommega 妯″潡锛涜鍏堜粠瀹樻柟 Releases 瀹夎 A 绔ā鍧?; exit 2; }\n"
                + "mkdir -p /data/adb/ommega/ommegadata /data/misc/keystore/ommega || exit 1\n"
                + "C=/data/adb/ommega/ommegadata/config\n"
                + "REAL=/data/misc/keystore/ommega/config\n"
                + "[ -d \"$C\" ] && { echo 'config 鎰忓鏄洰褰曪紝鏈鐩栵紝璇蜂汉宸ユ鏌?; exit 1; }\n"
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
                + "        [ -e \"$DBK\" ] && { echo '澶囦唤鏂囦欢鍚嶅啿绐?; exit 1; }\n"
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
                + "[ -e \"$BK\" ] && { echo '澶囦唤鏂囦欢鍚嶅啿绐?; exit 1; }\n"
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
                + "echo \"宸叉寜 key 鏇存柊 $T锛堢湡瀹炴枃浠跺凡澶囦唤锛涜蒋閾?$C锛塡"\n"
                + "echo 'tls_insecure / mode 绛夊叾浠栭厤缃」宸蹭繚鐣欙紱token 涓嶅湪鏈〉鍥炴樉锛屾湰 App 娌℃湁鑱旂綉銆?\n";
        Shell.Result r = Shell.run(script, 15000L);
        if (!r.ok()) return new StepResult(false, clean(r.out));
        // Re-read through the exact same parser the status page uses. No second definition of green.
        Shell.Result chk = Shell.run(ommegaStatusScript(), 15000L);
        OmState st = chk.ok() ? parseOm(chk.out) : new OmState();
        StringBuilder msg = new StringBuilder(clean(r.out));
        msg.append("\n鏈湴澶嶆煡锛氳蒋閾?").append(st.realOk ? "姝ｇ‘" : "寮傚父")
                .append(" 路 閰嶇疆闂?").append(st.localGate() ? "榻愬叏" : "鏈綈鍏?)
                .append(" 路 杩滅瀹炶瘉 ").append(st.fullyConfigured() ? "宸茶鍒?
                        : ("鏈鍒帮紙B 绔湪绾?閾惧瓧娈佃浣犺嚜宸卞幓鎺у埗鍙颁笌 Key Attestation 纭锛?))
                .append("\n娉ㄦ剰锛氭湰 App 涓嶅唴缃?token銆佷笉杩?relay銆佷笉浼€?TEE锛?
                        + "STRONG 鐪熷€间粛浠?Key Attestation / Play Integrity 瀹炴祴涓哄噯銆?);
        return new StepResult(true, msg.toString());
    }

    /**
     * Deploy qc-hide KPM and REQUIRE a CTL0 status readback. A compiled KPM is
     * not evidence; KALLSYMS/RANDSTRUCT gaps and the 8-UID cap are explicit.
     */
    private StepResult applyKpm() {
        String uids = DetectCatalog.installedUidCsv(ctx, 8);
        if (uids.isEmpty()) {
            return new StepResult(true, "璺宠繃锛氭湭瑙ｆ瀽鍒板凡瀹夎妫€娴?娓告垙 UID锛泀c-hide init 鍦ㄦ棤 UID 鏃?
                    + "浼氬け璐ュ叧闂紝缁濅笉鍏ㄥ眬瑁?hook銆?, true);
        }
        // Compare distinct UIDs, not package count: two targets may share a UID.
        int installedUids = DetectCatalog.distinctInstalledUidCount(ctx);
        if (installedUids < 0) {
            return new StepResult(false, "鏃犳硶鏋氫妇宸插畨瑁呯洰鏍?UID锛屾嫆缁濆湪鏈煡鐩爣闆嗕笂瑁?hook銆?);
        }
        int coveredUids = DetectCatalog.uidCount(uids);
        if (coveredUids < installedUids) {
            return new StepResult(false, "UID 瓒呰繃 KPM 鐨?8 涓笂闄愶細鍙В鏋愬埌 "
                    + coveredUids + " / " + installedUids
                    + "锛屾湭瑕嗙洊鐩爣涓嶈兘绠楃敓鏁堛€傝浼樺厛淇濈暀銆婁笁瑙掓床琛屽姩銆嬩笌褰撳墠妫€娴?App銆?);
        }
        try {
            File kpm = extractAsset("patch/qc-hide.kpm", "qc-hide.kpm");
            String actual = sha256(kpm);
            // Pin against the source-tree constant. Hashing the extracted copy and comparing
            // it to itself proves nothing about asset integrity.
            if (actual.isEmpty() || !KPM_SHA256.equalsIgnoreCase(actual)) {
                return new StepResult(false, "鍐呯疆 KPM SHA-256 涓庡浐瀹氶棬绂佷笉绗︼紙瀹為檯 "
                        + actual + "锛夛紝鎷掔粷閮ㄧ讲鏈牎楠岃祫浜с€?);
            }
            File ctl = new File(ctx.getApplicationInfo().nativeLibraryDir, "libqckpmctl.so");
            String cmd = ""
                    + "RC=0\n"
                    + "CTL=" + Shell.quote(ctl.getAbsolutePath()) + "\n"
                    + "SRC=" + Shell.quote(kpm.getAbsolutePath()) + "\n"
                    + "KEY=" + Shell.quote(PatchEngine.superkey(ctx)) + "\n"
                    + "UIDS=" + Shell.quote(uids) + "\n"
                    + "EXPECT=" + Shell.quote(actual) + "\n"
                    + "[ -x \"$CTL\" ] || { echo '缂哄皯 libqckpmctl.so锛屾棤娉曞洖璇?KPM status'; exit 3; }\n"
                    + "command -v sha256sum >/dev/null 2>&1 "
                    + "|| { echo '缂哄皯 sha256sum锛屾嫆缁濋儴缃叉湭鏍￠獙 KPM'; exit 3; }\n"
                    + "CFG=''\n"
                    + "if [ -r /proc/config.gz ]; then CFG=$(zcat /proc/config.gz 2>/dev/null); fi\n"
                    + "if [ -z \"$CFG\" ]; then for f in /boot/config-$(uname -r 2>/dev/null) "
                    + "/vendor/config.gz; do [ -r \"$f\" ] && CFG=$(cat \"$f\" 2>/dev/null) && break; done; fi\n"
                    + "printf '%s\\n' \"$CFG\" | grep -q '^CONFIG_KALLSYMS=y' "
                    + "|| { echo '鏈鍒?CONFIG_KALLSYMS=y锛泀c-hide 渚濊禆 kallsyms锛岀‖闃绘柇'; exit 3; }\n"
                    + "RAND=0\n"
                    + "printf '%s\\n' \"$CFG\" | grep -q '^CONFIG_GCC_PLUGIN_RANDSTRUCT=y' && RAND=1\n"
                    + "ACT=$(sha256sum \"$SRC\" 2>/dev/null | cut -d' ' -f1)\n"
                    + "[ \"$ACT\" = \"$EXPECT\" ] || { echo 'KPM 璧勪骇 hash 涓嶅尮閰嶏紝鎷掔粷鍔犺浇'; exit 1; }\n"
                    + "mkdir -p /data/local/tmp || RC=1\n"
                    + "cp \"$SRC\" /data/local/tmp/qc-hide.kpm || RC=1\n"
                    + "chmod 600 /data/local/tmp/qc-hide.kpm 2>/dev/null || true\n"
                    + "OUT=$(\"$CTL\" \"$KEY\" list 2>&1)\n"
                    + "case \"$OUT\" in *err=no_kp*) echo '鏈娴嬪埌 KernelPatch/supercall锛岃烦杩?KPM'; exit 2 ;; esac\n"
                    + "if printf '%s\\n' \"$OUT\" | grep -qx 'qc-hide'; then\n"
                    + "  echo 'qc-hide 宸插姞杞斤紝涓嬪彂鏈€鏂?UID'\n"
                    + "  \"$CTL\" \"$KEY\" set_uids \"$UIDS\" 2>&1\n"
                    + "else\n"
                    + "  echo 'qc-hide 鏈姞杞斤紝鎵ц load'\n"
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
                    + "  echo \"FP autoload 宸插啓鍏?$D锛堝瓧娈靛悕鍏煎涓ょ鐗堟湰锛宻tatus 涓哄噯锛塡"\n"
                    + "done\n"
                    + "OUT=$(\"$CTL\" \"$KEY\" status 2>&1)\n"
                    + "echo \"$OUT\"\n"
                    + "printf '%s\\n' \"$OUT\" | grep -q '^ret=0$' || RC=1\n"
                    + "ST=$(printf '%s\\n' \"$OUT\" | grep '^uids=' | tail -n1)\n"
                    + "[ -n \"$ST\" ] || RC=1\n"
                    + "for k in statx getdents compat_statx compat_getdents mountinfo mounts readlink; do\n"
                    // Token match: plain `grep statx=1` also matches `compat_statx=1`.
                    + "  case \" $ST \" in *\" $k=1 \"*) ;; *) RC=1 ;; esac\n"
                    + "done\n"
                    + "printf '%s\\n' \"$ST\" | grep -q '^uids=[1-9][0-9]*' || RC=1\n"
                    + "printf '%s\\n' \"$ST\" | grep -q 'avc=off(external)' || RC=1\n"
                    + "case \"$ST\" in *WARN*) echo '妫€娴嬪埌 WARN锛屾寜鏈揪鏍囧鐞?; RC=1 ;; esac\n"
                    + "case \" $ST \" in *\" filter_err=0 \"*) ;; *) echo 'filter_err 闈為浂锛氬垎閰?鎷疯礉澶辫触锛岀洰褰曟湭琚畬鏁磋繃婊?; RC=1 ;; esac\n"
                    + "if [ \"$RAND\" -eq 1 ]; then\n"
                    + "  echo '璀﹀憡锛歊ANDSTRUCT=y锛宮ountinfo 瀛楁鍋忕Щ鍋囪鍙兘闈欓粯澶辨晥锛泂tatus=1 涔熶笉绠楀畬鏁磋瘉鎹?\n"
                    + "  RC=1\n"
                    + "fi\n"
                    + "[ \"$RC\" -eq 0 ] && echo 'qc-hide KPM status 鍥炶杈炬爣锛堜粎鍐呮牳瑙嗗浘灞傦級'\n"
                    + "exit $RC\n";
            Shell.Result r = Shell.run(cmd, 60000L);
            StepResult res = fromShell(r);
            // exit 3 = hard prerequisite absent (ctl / sha256sum / CONFIG_KALLSYMS). That is an
            // honest skip for an optional path, never a failed required step and never a green bit.
            if (r.code == 3) {
                return new StepResult(true, res.log
                        + "\n纭墠缃潯浠剁己澶憋紝qc-hide KPM 鎸夎烦杩囧鐞嗭紙涓嶈澶辫触锛屼篃涓嶇畻鐢熸晥锛?, true);
            }
            return res;
        } catch (Exception e) {
            return new StepResult(false, "閮ㄧ讲 qc-hide KPM 寮傚父锛? + e.getMessage());
        }
    }

    private StepResult applyFuseHide() {
        File script = writeRaw(R.raw.fusehide_config, "fusehide_config.sh");
        // The raw script carries the 20 fixed detectors. Games and local custom targets are
        // injected at runtime so FuseHide sees the same set as HMA / PathHide.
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
                + "if [ -z \"$ZYG\" ]; then echo '鏈壘鍒?Zygisk Next 鎺у埗鍛戒护锛岃烦杩?; exit 2; fi\n"
                + "echo \"鎺у埗鍛戒护: $ZYG\"\n"
                + "RC=0\n"
                + "\"$ZYG\" enforce-denylist just_umount || { echo '浠呰繕鍘熸寕杞借缃け璐?; RC=1; }\n"
                + "\"$ZYG\" memory-type anonymous || { echo '鍖垮悕鍐呭瓨璁剧疆澶辫触'; RC=1; }\n"
                + "\"$ZYG\" linker builtin || { echo '鍐呯疆閾炬帴鍣ㄨ缃け璐?; RC=1; }\n"
                + "[ \"$RC\" -eq 0 ] && echo 'Zygisk Next 閰嶇疆宸蹭笅鍙?\n"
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
            return new StepResult(false, "鍐呯疆 HMA 閰嶇疆璇诲彇澶辫触锛? + e.getMessage());
        }
        int builtinVer = configVersion(builtin);
        if (builtinVer <= 0) return new StepResult(false, "鍐呯疆 HMA configVersion 璇诲彇澶辫触");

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
                    sourceNote = dir + "/config.json锛堝洖閫€鏉ユ簮锛?;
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
                sourceNote = f + "锛圚MA 娲诲姩閰嶇疆锛?;
                break;
            }
        } catch (Exception ignored) {
        }
        if (dir.isEmpty()) return new StepResult(false,
                "鏈壘鍒?HMA-OSS 鏁版嵁鐩綍锛岃鍏堝惎鍔ㄤ竴娆?HMA-OSS锛涙嫆缁濇柊寤哄彲鑳介€夐敊鐨?profile");
        String source = base.isEmpty() ? builtin : base;
        String merged = mergeHmaConfig(source, hmaTargets);
        if (merged == null) return new StepResult(false,
                "HMA 閰嶇疆鍚堝苟澶辫触锛堢粨鏋勪笉瀹屾暣锛夛紝宸叉斁寮冨啓鍏ワ紝鍘熼厤缃湭鏀瑰姩");
        int newVer = Math.max(existingVer + 1, builtinVer);
        merged = merged.replaceFirst("\"configVersion\"\\s*:\\s*[0-9]+",
                "\"configVersion\":" + newVer);
        if (configVersion(merged) != newVer) return new StepResult(false, "HMA configVersion 閲嶅啓澶辫触");
        int semantic = hmaConfiguredCount(merged, hmaTargets);
        if (semantic != total) return new StepResult(false,
                "HMA 璇箟鏍￠獙澶辫触锛氭ā鏉?scope 瀹為檯鍛戒腑 " + semantic + " / " + total + "锛屽凡鏀惧純鍐欏叆");
        if (merged.contains("QC_HMA_JSON_EOF")) return new StepResult(false,
                "HMA 閰嶇疆鍚繚鐣欏垎闅旂锛屽凡鏀惧純鍐欏叆");

        String cmd = ""
                + "set -e\n"
                + "NEWVER=" + newVer + "\n"
                + hmaDirScript()
                + "SEL=\"$DIR\"\n"
                + "if [ -n \"$HMA_NOTE\" ]; then echo \"$HMA_NOTE\"; fi\n"
                + "EXP=" + Shell.quote(dir) + "\n"
                + "[ \"$SEL\" = \"$EXP\" ] || { echo 'HMA 鐩爣鐩綍鍦ㄥ啓鍏ユ湡闂村彂鐢熷彉鍖栵紝鏀惧純鍐欏叆'; exit 1; }\n"
                + "TMPCFG=\"$SEL/config.json.qc.$$\"\n"
                + "trap 'rm -f \"$TMPCFG\"' EXIT\n"
                + "umask 077\n"
                + "cat > \"$TMPCFG\" <<'QC_HMA_JSON_EOF'\n"
                + merged + "\n"
                + "QC_HMA_JSON_EOF\n"
                + "V=$(sed -n 's/.*\"configVersion\"[[:space:]]*:[[:space:]]*\\([0-9][0-9]*\\).*/\\1/p' \"$TMPCFG\" | head -n1)\n"
                + "[ \"$V\" = \"$NEWVER\" ] || { echo 'HMA configVersion 鏍￠獙澶辫触'; exit 3; }\n"
                + hmaDirScript()
                + "[ \"$DIR\" = \"$EXP\" ] || { echo 'HMA 鐩綍鍦ㄦ彁浜ゅ墠鍙戠敓鍙樺寲锛屾斁寮冨啓鍏?; exit 1; }\n"
                + "mv -f \"$TMPCFG\" \"$SEL/config.json\"\n"
                + "chown -R system:system \"$SEL\" 2>/dev/null || true\n"
                + "chmod u+rw \"$SEL/config.json\" 2>/dev/null || true\n"
                + "command -v restorecon >/dev/null 2>&1 && restorecon -R \"$SEL\" 2>/dev/null || true\n"
                + "echo \"HMA-OSS 閰嶇疆宸插啓鍏? $SEL锛堥殣钘忕洰鏍?" + total + "/" + total
                + "锛宑onfigVersion=$NEWVER锛屾潵婧?" + sourceNote + "锛岄噸鍚悗鐢熸晥锛塡"\n";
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
                return new StepResult(false, "HMA 鍐欏叆鍚庡洖璇昏涔夋牎楠屽け璐ワ細" + after + " / " + total
                        + "锛岃鍒?HMA 鐣岄潰纭瀹為檯鐢熸晥閰嶇疆");
            }
        } catch (Exception e) {
            return new StepResult(false, "HMA 鍐欏叆鍚庡洖璇诲け璐ワ細" + e.getMessage());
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
                + "  echo \"鍐呮牳鍚庣: $KSUD\"\n"
                + "  SET_FEATURES=''\n"
                + "  MOD_OPEN=" + (ksuModulesOpen(ctx) ? 1 : 0) + "\n"
                + "  echo \"KSU 妯″潡鎸傝浇鍋忓ソ: $([ \"$MOD_OPEN\" -eq 1 ] && echo '鎵撳紑 umount_modules=0' || echo '鍏抽棴 umount_modules=1')\"\n"
                + "  LKM_EVIDENCE=$((\"$KSUD\" debug info 2>/dev/null) | tr '\\n' ' ')\n"
                + "  case \"$(printf '%s' \"$LKM_EVIDENCE\" | tr 'A-Z' 'a-z')\" in\n"
                + "    *lkm*|*late_load*) echo \"LKM 妯″紡璇佹嵁: $LKM_EVIDENCE\" ;;\n"
                + "  esac\n"
                + "  for f in selinux_hide mount_hide kernel_umount; do\n"
                + "    CHK=$(\"$KSUD\" feature check \"$f\" 2>&1)\n"
                + "    echo \"$f check: $CHK\"\n"
                + "    CHK=$(printf '%s' \"$CHK\" | tr 'A-Z' 'a-z')\n"
                + "    case \"$CHK\" in\n"
                + "      *unsupported*|*not\\ supported*) echo \"$f 涓嶅彈褰撳墠鍐呮牳鏀寔锛堝唴鏍?config 缂鸿兘鍔涳級\"; continue ;;\n"
                + "      *managed*) echo \"$f 鐢辨ā鍧楁墭绠"; continue ;;\n"
                + "    esac\n"
                + "    \"$KSUD\" feature set \"$f\" 1 2>&1 || { echo \"$f 涓嬪彂澶辫触\"; RC=1; continue; }\n"
                + "    SET_FEATURES=\"$SET_FEATURES $f\"\n"
                + "    DID=1\n"
                + "  done\n"
                // feature save and get-back are mandatory: without persistence a reboot wipes it.
                + "  if [ -n \"$SET_FEATURES\" ]; then\n"
                + "    \"$KSUD\" feature save 2>&1 || { echo 'feature save 澶辫触'; RC=1; }\n"
                + "    for f in $SET_FEATURES; do\n"
                + "      GET=$(\"$KSUD\" feature get \"$f\" 2>&1)\n"
                + "      echo \"$f get: $GET\"\n"
                + "      printf '%s' \"$GET\" | tr 'A-Z' 'a-z' "
                + "| grep -Eq 'value[[:space:]]*[:=][[:space:]]*[1-9]' "
                + "|| { echo \"$f 鍥炶鏈敓鏁堬紙鏈惤鐩樻垨鍐呮牳涓嶆敮鎸侊級\"; RC=1; }\n"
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
                + "    *unsupported*|*not\\ supported*) echo 'umount_modules 涓嶅彈褰撳墠鍐呮牳鏀寔锛堝唴鏍?config 缂鸿兘鍔涳級' ;;\n"
                + "    *managed*) echo 'umount_modules 鐢辨ā鍧楁墭绠? ;;\n"
                + "    *) \"$KSUD\" feature set umount_modules \"$UMOD\" 2>&1 "
                + "|| { echo 'umount_modules 涓嬪彂澶辫触'; RC=1; }\n"
                + "       DID=1\n"
                + "       \"$KSUD\" feature save 2>&1 || { echo 'feature save 澶辫触'; RC=1; }\n"
                + "       UGET=$(\"$KSUD\" feature get umount_modules 2>&1)\n"
                + "       echo \"umount_modules get: $UGET\"\n"
                + "       UGETL=$(printf '%s' \"$UGET\" | tr 'A-Z' 'a-z')\n"
                + "       if [ \"$UMOD\" -eq 0 ]; then\n"
                + "         printf '%s' \"$UGETL\" | grep -Eq "
                + "'value[[:space:]]*[:=][[:space:]]*0|status[[:space:]]*[:=][[:space:]]*(disabled|disable|off)' "
                + "|| { echo 'umount_modules 鍥炶鏈叧闂紙妯″潡瑙嗗浘浠嶄細琚嵏杞斤級'; RC=1; }\n"
                + "       else\n"
                + "         printf '%s' \"$UGETL\" | grep -Eq "
                + "'value[[:space:]]*[:=][[:space:]]*[1-9]|status[[:space:]]*[:=][[:space:]]*(enabled|enable|on)' "
                + "|| { echo 'umount_modules 鍥炶鏈紑鍚?; RC=1; }\n"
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
                + "    echo '鏈В鏋愬埌妫€娴?App UID锛屽凡璺宠繃 FolkPatch 璺緞闅愯棌浠ュ厤鍏ㄥ眬璇激'\n"
                + "  fi\n"
                + "  FPD=''\n"
                + "  for x in /data/adb/ap/bin/fpd /data/adb/fp/bin/fpd; do [ -x \"$x\" ] && FPD=\"$x\" && break; done\n"
                + "  [ -z \"$FPD\" ] && FPD=$(command -v fpd 2>/dev/null)\n"
                + "  if [ -n \"$FPD\" ]; then\n"
                + "    \"$FPD\" -hide 2>&1 || { echo 'fpd -hide 绔嬪嵆鎵ц澶辫触锛屼笉鑳界畻浣滈殣钘忕敓鏁?; RC=1; }\n"
                + "    \"$FPD\" -umount 2>&1 || { echo 'fpd -umount 绔嬪嵆鎵ц澶辫触锛屼笉鑳界畻浣滈殣钘忕敓鏁?; RC=1; }\n"
                + "  fi\n"
                + "  echo 'KernelPatch/APatch/FolkPatch: 宸插啓鍏ラ殣钘忔爣璁帮紙閲嶅惎鍚庡畬鏁寸敓鏁堬級'\n"
                + "  DID=1\n"
                + "fi\n"
                // Property hygiene is deliberately a separate service.d script: it restores only
                // the allowlisted props from stock build.prop and never touches boot proof props.
                + "mkdir -p /data/adb/service.d\n"
                + "cp \"$QPROPS\" /data/adb/service.d/qc_props.sh || RC=1\n"
                + "chmod 0755 /data/adb/service.d/qc_props.sh 2>/dev/null || true\n"
                + "sh \"$QPROPS\" 2>&1 || { echo '灞炴€у崼鐢熻剼鏈湰娆℃墽琛屽け璐ワ紝璇﹁ /data/adb/qc_props_last.log'; RC=1; }\n"
                + "DID=1\n"
                + "if command -v magisk >/dev/null 2>&1 || [ -x /data/adb/magisk/magisk ]; then\n"
                + "  MG=$(command -v magisk 2>/dev/null); [ -z \"$MG\" ] && MG=/data/adb/magisk/magisk\n"
                + "  \"$MG\" --denylist enable 2>&1 || RC=1\n"
                + "  OK=0; BAD=0\n"
                 + "  for p in " + pkgs + "; do\n"
                 + "    if \"$MG\" --denylist add \"$p\" 2>&1; then OK=$((OK+1)); else BAD=$((BAD+1)); fi\n"
                 + "  done\n"
                + "  echo \"Magisk DenyList锛氭垚鍔?$OK / 澶辫触 $BAD\"\n"
                 + "  [ \"$BAD\" -eq 0 ] || RC=1\n"
                + "  DID=1\n"
                + "fi\n"
                + "if [ \"$DID\" -eq 0 ]; then echo '鏈壘鍒板彲閰嶇疆鐨勫唴鏍哥骇 Root 鍚庣锛屽凡璺宠繃'; exit 2; fi\n"
                + "[ \"$RC\" -eq 0 ] && echo '鍐呮牳绾ч殣钘忓紑鍏冲鐞嗗畬鎴愶紝閲嶅惎鍚庡畬鏁寸敓鏁?\n"
                + "exit $RC\n";
        Shell.Result r = Shell.run(cmd, 120000L);
        return fromShell(r);
    }



    private StepResult applyKeyMint() {
        // Checker / 钀藉彾 / Chunqiu read these props. resetprop only changes the visible value;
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
                + "  echo \"浣跨敤 resetprop: $RP\"\n"
                + "  \"$RP\" ro.boot.flash.locked 1 2>&1 || RC=1\n"
                + "  \"$RP\" ro.boot.verifiedbootstate green 2>&1 || RC=1\n"
                + "  \"$RP\" ro.secureboot.lockstate locked 2>&1 || RC=1\n"
                + "  \"$RP\" ro.boot.vbmeta.device_state locked 2>&1 || RC=1\n"
                + "  echo '鍚姩灞炴€у凡浼锛涢噸鍚悗闇€鐢卞凡瀹夎妯″潡缁х画缁存寔'\n"
                + "  DID=1\n"
                + "fi\n"
                + "S=/data/adb/modules/oh_my_keymint/webroot/script3.sh\n"
                + "PIN=/data/adb/qc_keymint_script.sha256\n"
                + "if [ -f \"$S\" ]; then\n"
                // Supply-chain hardening: no sha256sum => refuse to run the module script.
                // TOFU: the first run records the current hash; a pre-first-run swap is out of
                // scope for an App-side pin. A legit module upgrade must be re-pinned explicitly.
                + "  command -v sha256sum >/dev/null 2>&1 || { echo '缂哄皯 sha256sum锛屾嫆缁濇墽琛屾湭鏍￠獙鑴氭湰'; exit 1; }\n"
                + "  SHA=$(sha256sum \"$S\" | cut -d' ' -f1)\n"
                + "  [ -n \"$SHA\" ] || { echo '鑴氭湰鍝堝笇璇诲彇澶辫触'; exit 1; }\n"
                + "  if [ ! -s \"$PIN\" ]; then\n"
                + "    printf '%s\\n' \"$SHA\" > \"$PIN\" || { echo '棣栨璁板綍鑴氭湰 SHA-256 澶辫触锛屾嫆缁濇墽琛屾湭鏍￠獙鑴氭湰'; exit 1; }\n"
                + "    [ \"$(cat \"$PIN\" 2>/dev/null)\" = \"$SHA\" ] || { echo '棣栨璁板綍 SHA-256 鍥炶澶辫触锛屾嫆缁濇墽琛屾湭鏍￠獙鑴氭湰'; exit 1; }\n"
                + "    echo \"棣栨璁板綍鑴氭湰 SHA-256: $SHA\"\n"
                + "  else\n"
                + "    OLD=$(cat \"$PIN\")\n"
                + "    [ \"$OLD\" = \"$SHA\" ] || { echo \"鑴氭湰鎸囩汗鍙樻洿锛堜緵搴旈摼椋庨櫓锛夛紝鎷掔粷鎵ц锛?OLD -> $SHA銆傜‘璁ゆā鍧楁潵婧愬彲淇″悗鍒犻櫎 $PIN锛?data/adb/qc_keymint_script.sha256锛夊啀璇曪紱棣栨鎵ц浼氶噸鏂拌褰?hash\"; exit 1; }\n"
                + "    echo \"鑴氭湰鎸囩汗鏍￠獙閫氳繃: $SHA\"\n"
                + "  fi\n"
                + "  sh \"$S\" || { echo '闅愯棌 BL 杩滅▼涓嬭浇 TS 鎵ц澶辫触'; exit 1; }\n"
                + "  echo '闅愯棌 BL 妯″潡鑴氭湰宸叉墽琛?\n"
                + "  DID=1\n"
                + "else\n"
                + "  echo '鏈壘鍒?oh_my_keymint锛涜嫢宸叉墽琛?resetprop锛屾湰娆′吉瑁呬粎鍦ㄦ湰娆″惎鍔ㄦ湁鏁?\n"
                + "fi\n"
                + "[ \"$DID\" -eq 0 ] && { echo '鏈壘鍒?resetprop 鎴栭殣钘?BL 妯″潡锛岃烦杩?; exit 2; }\n"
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

    /** exit 2 means "module not installed / nothing to do" 鈥?never count it as success. */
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
                + "[ \"$CAND\" -le 1 ] || HMA_NOTE=\"妫€娴嬪埌 $CAND 涓?HMA profile锛屾寜鏈€楂?configVersion 閫夌洰褰曪紱鑻ヤ笌 HMA 鐣岄潰涓嶄竴鑷达紝璇峰湪 HMA 鍐呭垏鎹㈡垨娓呯悊鏃?profile\"\n";
    }

    private static StringBuilder sep(StringBuilder sb) {
        return sb.length() == 0 ? sb : sb.append(" 路 ");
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
            throw new RuntimeException("閲婃斁鍐呯疆璧勬簮澶辫触锛? + e.getMessage());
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
            throw new RuntimeException("閲婃斁 APK 鍐呯疆璧勬簮澶辫触锛? + e.getMessage());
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
        sb.append("if [ \"$GRUN\" -eq 1 ]; then echo '娓告垙杩涚▼浠嶅湪杩愯锛屾嫆缁濆垏鎹㈡ā鍧楁寕杞?; exit 3; fi\n");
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
                + "  *unsupported*|*not\\ supported*|*managed*) echo 'KSU 妯″潡鎸傝浇锛氬綋鍓嶅悗绔笉鏀寔鎴栫敱妯″潡鎵樼锛岃烦杩囩籂姝?; exit 0 ;;\n"
                + "esac\n"
                + "GET=$(\"$KSUD\" feature get umount_modules 2>&1)\n"
                + "GETL=$(printf '%s' \"$GET\" | tr 'A-Z' 'a-z')\n"
                + "if printf '%s' \"$GETL\" | grep -Eq "
                + "'value[[:space:]]*[:=][[:space:]]*0|status[[:space:]]*[:=][[:space:]]*(disabled|disable|off)'; then\n"
                + "  echo 'KSU 妯″潡鎸傝浇锛氬凡鏄?umount_modules=0锛屾棤闇€绾犳'; exit 0\n"
                + "fi\n"
                + "\"$KSUD\" feature set umount_modules 0 2>&1 || { echo 'KSU 妯″潡鎸傝浇锛氫笅鍙戝け璐?; exit 1; }\n"
                + "\"$KSUD\" feature save 2>&1 || { echo 'KSU 妯″潡鎸傝浇锛氫繚瀛樺け璐?; exit 1; }\n"
                + "GET2=$(\"$KSUD\" feature get umount_modules 2>&1)\n"
                + "GET2L=$(printf '%s' \"$GET2\" | tr 'A-Z' 'a-z')\n"
                + "printf '%s' \"$GET2L\" | grep -Eq "
                + "'value[[:space:]]*[:=][[:space:]]*0|status[[:space:]]*[:=][[:space:]]*(disabled|disable|off)' "
                + "|| { echo 'KSU 妯″潡鎸傝浇锛氬洖璇讳粛涓?1锛岀籂姝ｅけ璐?; exit 1; }\n"
                + "echo 'KSU 妯″潡鎸傝浇锛氭棫鐗堝己鍒堕殣钘忓凡绾犳涓?umount_modules=0'\n";
        Shell.Result r = Shell.run(cmd, 20000L);
        String out = clean(r.out);
        if (r.code == 3) return "KSU 妯″潡鎸傝浇绾犳锛氭父鎴忚繘绋嬩粛鍦ㄨ繍琛岋紝淇濇寔鐜版湁閰嶇疆涓嶅彉銆?;
        if (r.code == 2) return ""; // no KSU backend yet; retry on a later detection
        if (r.ok()) {
            sp.edit().putBoolean(KSU_MODULES_RECONCILED, true).commit();
            if (out.contains("宸茬籂姝ｄ负 umount_modules=0")) markKsuModulesPending(c);
        }
        return "KSU 妯″潡鎸傝浇绾犳锛? + (out.isEmpty() ? "鏃犺緭鍑? : out.replace("\n", " 路 "));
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
        // detection-view verdict and must not light up "妫€娴嬭瑙掑姣? or clear one_click pending.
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

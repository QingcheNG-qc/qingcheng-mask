package com.qingcheng.mask;

import android.content.Context;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** One-tap environment hiding: kernel features + Zygisk modules + key attestation. */
final class HideManager {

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
        String message = "";
        Step fuse = new Step("FuseHide", "按 UID 隐藏 /sdcard 路径");
        Step hma = new Step("HMA-OSS", "检测软件视角隐藏面具/管理器");
        Step zygisk = new Step("Zygisk Next", "仅还原挂载 / 匿名内存 / 内置链接器");
        Step kernel = new Step("内核级隐藏", "SELinux hide / Kernel umount / DenyList");
        Step tricky = new Step("TrickyStore", "A 模式 + 20 个检测包 target");
        Step keymint = new Step("隐藏 BL", "KeyMint / 启动状态伪装");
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
        boolean mountHide;
        String mountHideDetail = "";
        boolean kernelUmount;
        String kernelUmountDetail = "";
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
        if (sr.code == -1 || sr.out == null) {
            s.available = false;
            s.message = "读取隐藏状态失败：" + (sr.out == null ? "无输出" : sr.out)
                    + "。请确认 Root 授权后重试。";
            return s;
        }
        s.available = true;
        String out = sr.out;
        String mods = RootManager.section(out, "@@MODS");
        String fuseApp = RootManager.section(out, "@@FUSE_APP").trim();
        String fuseCount = RootManager.firstLine(RootManager.section(out, "@@FUSE_COUNT"));
        String hmaDir = RootManager.firstLine(RootManager.section(out, "@@HMA_DIR"));
        String hmaCount = RootManager.firstLine(RootManager.section(out, "@@HMA_COUNT"));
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
        String deny = RootManager.firstLine(RootManager.section(out, "@@DENYLIST"));
        String key = RootManager.section(out, "@@KEYMINT").trim();
        s.detectTargets = DetectCatalog.installedCount(ctx);

        int targets = s.detectTargets;
        int fuseN = parseCount(fuseCount);
        s.fuse.modulePresent = mods.contains("zygisk_fusehide") || "1".equals(fuseApp);
        s.fuse.configured = targets > 0 && fuseN > 0 && fuseN >= targets;
        s.fuse.detail = s.fuse.modulePresent
                ? ("已隐藏 " + fuseN + " / " + targets + " 个已安装目标")
                : "未检测到 FuseHide 模块";

        int hmaN = parseCount(hmaCount);
        int targetCount = DetectCatalog.APPS.length + DetectCatalog.HIDE_MANAGERS.length;
        s.hma.modulePresent = mods.contains("hma_oss_zygisk") || !hmaDir.isEmpty();
        s.hma.configured = !hmaDir.isEmpty() && hmaN >= targetCount;
        s.hma.detail = hmaDir.isEmpty()
                ? "未检测到 HMA-OSS 配置"
                : ("隐藏目标 " + hmaN + " / " + targetCount
                        + "（检测软件 + 面具/管理器）"
                        + (s.hma.configured ? "，重启后生效" : "，请重新下发配置")
                        + "\n配置目录：" + hmaDir);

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
        s.selinuxHideDetail = ksudSel.isEmpty() ? "未读取到 KernelSU selinux_hide 状态（当前可能不是 KSU 后端）"
                : (selState < 0 ? "当前后端不支持或由模块托管 selinux_hide\n后端返回：" + ksudSel
                : (s.selinuxHide ? "已开启（内核后端会向检测应用报告原始 SELinux 状态）"
                : "未开启\n后端返回：ksud=" + ksudSel));
        s.apatchHide = "1".equals(apHide.trim());
        s.apatchHideDetail = s.apatchHide
                ? "已写入 /data/adb/ap/selinux_hide"
                : "未检测到 APatch/KernelPatch selinux_hide 标记";

        // KernelPatch branch (APatch / FolkPatch) uses marker files under /data/adb/ap.
        // Legacy FolkPatch paths under /data/adb are accepted as well.
        s.fpHide = "1".equals(fpHideVal.trim());
        s.fpHideDetail = s.fpHide
                ? "已启用 Hide（基础属性隐藏）"
                : "未启用 FolkPatch Hide";
        s.fpUmount = "1".equals(fpUmountVal.trim());
        s.fpUmountDetail = s.fpUmount
                ? "已启用 Umount 服务"
                : "未启用 FolkPatch Umount 服务";
        s.fpPathHide = "1".equals(fpPathVal.trim());
        String fpPathCount = RootManager.firstLine(RootManager.section(out, "@@FP_PATH_COUNT"));
        s.fpPathHideDetail = s.fpPathHide
                ? "已启用路径隐藏（内核 VFS 层，按检测 UID 生效）"
                : "未启用 FolkPatch 路径隐藏";
        if (!fpPathCount.isEmpty()) s.fpPathHideDetail += "\n" + fpPathCount;
        s.fpSpoof = "1".equals(fpSpoofVal.trim());
        s.fpSpoofDetail = s.fpSpoof
                ? "已启用内核伪装（UTS）"
                : "未启用 FolkPatch 内核伪装";
        if (!fpBackend.isEmpty()) {
            s.fpHideDetail += "\n4 系后端：" + fpBackend.replace("\n", " · ");
        }

        // SukiSU / KernelSU-Next feature: hide suspicious mounts from non-root processes.
        // Only meaningful when the running kernel actually exposes mount_hide; otherwise the
        // backend reports "unsupported" and we must not claim it is configured.
        int mountState = featureState(mount);
        s.mountHide = mountState == 1;
        s.mountHideDetail = mount.isEmpty() ? "未读取到后端开关状态"
                : (mountState < 0 ? "当前后端不支持或由模块托管 mount_hide\n后端返回：" + mount
                : (s.mountHide ? "已开启（内核向非 Root 进程隐藏可疑挂载）"
                : "未开启\n后端返回：" + mount.replace("\n", " · ")));

        int umountState = featureState(umount);
        s.kernelUmount = umountState == 1;
        s.kernelUmountDetail = umount.isEmpty() ? "未读取到后端开关状态"
                : (umountState < 0 ? "当前后端不支持或由模块托管 kernel_umount\n后端返回：" + umount
                : (s.kernelUmount ? "已开启（非 Root 进程的模块挂载会被卸载）"
                : "未开启\n后端返回：" + umount.replace("\n", " · ")));

        int denyN = parseCount(deny);
        s.denyList = denyN > 0;
        s.denyListDetail = denyN > 0
                ? "已加入 " + denyN + " 项目标"
                : "未检测到 DenyList 目标";

        s.kernel.configured = s.selinuxHide || s.apatchHide || s.mountHide || s.kernelUmount
                || s.fpHide || s.fpUmount || s.fpPathHide || s.fpSpoof || s.denyList;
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
        s.kernel.detail = s.kernel.configured ? kd.toString() : "未检测到内核隐藏开关";

        int tsN = parseCount(tsCount);
        s.tricky.modulePresent = mods.contains("t_store_c");
        s.tricky.configured = targets > 0 && tsN > 0 && tsN >= targets;
        s.tricky.detail = s.tricky.modulePresent
                ? ("target " + tsN + " / " + targets + " 个已安装目标")
                : "未检测到 TrickyStore";

        s.keymint.modulePresent = mods.contains("oh_my_keymint");
        s.keymint.configured = !key.isEmpty();
        s.keymint.detail = s.keymint.modulePresent ? "隐藏 BL 模块已安装" : "未检测到隐藏 BL 模块";
        return s;
    }

    Result applyAll(Progress progress, RootManager.Info info) {
        StringBuilder log = new StringBuilder();
        int ok = 0;
        int skipped = 0;
        int failed = 0;
        String[] names = {"FuseHide", "Zygisk Next", "HMA-OSS", "内核级隐藏",
                "TrickyStore", "隐藏 BL"};
        for (int i = 0; i < names.length; i++) {
            say(progress, log, "\n[" + (i + 1) + "/6] " + names[i] + " …");
            StepResult r = applyStep(i);
            log.append(r.log).append('\n');
            if (r.skipped) {
                skipped++;
                say(progress, log, "— " + names[i] + " 跳过（未安装或不可用，不计入成功）");
            } else if (r.ok) {
                ok++;
                say(progress, log, "✔ " + names[i] + " 完成");
            } else {
                failed++;
                say(progress, log, "✘ " + names[i] + " 未完成");
            }
        }
        String tail = "\n实际完成 " + ok + "/6 步；跳过 " + skipped + " 步；失败 " + failed
                + " 步。只有真正执行的步骤才计入成功。\n"
                + "跳过通常表示对应模块未安装，请先安装后重试。隐藏配置通常需要重启一次才能完全接管。";
        log.append(tail);
        say(progress, log, tail);
        LogStore.add(ctx, "一键隐藏：" + ok + "/6 步完成，跳过 " + skipped + " 步");
        // A skipped step means the corresponding module is not installed: the hide chain is
        // incomplete. Only report full success when every step actually ran and none failed.
        return new Result(failed == 0 && skipped == 0 && ok == 6, ok, log.toString());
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
                    return applyTrickyStore();
                case 5:
                    return applyKeyMint();
                default:
                    return new StepResult(false, "未知步骤");
            }
        } catch (Exception e) {
            String msg = e.getMessage();
            return new StepResult(false, "异常：" + (msg == null ? e.getClass().getSimpleName() : msg));
        }
    }

    private StepResult applyFuseHide() {
        File script = writeRaw(R.raw.fusehide_config, "fusehide_config.sh");
        Shell.Result r = Shell.run("sh " + Shell.quote(script.getAbsolutePath()), 45000L);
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
        String pkgs = DetectCatalog.packageListShell() + " " + DetectCatalog.hideManagerListShell();
        int total = DetectCatalog.APPS.length + DetectCatalog.HIDE_MANAGERS.length;
        String cmd = ""
                + "set -e\n"
                + "SRC=" + Shell.quote(raw.getAbsolutePath()) + "\n"
                + "[ -f \"$SRC\" ] || { echo '内置配置不存在'; exit 1; }\n"
                + "VER=$(sed -n 's/.*\"configVersion\":\\([0-9][0-9]*\\).*/\\1/p' \"$SRC\" | head -n1)\n"
                + "[ -n \"$VER\" ] || { echo 'HMA configVersion 读取失败'; exit 1; }\n"
                + hmaDirScript()
                + "[ -n \"$DIR\" ] || { echo '未找到 HMA-OSS 数据目录，请先启动一次 HMA-OSS'; exit 2; }\n"
                + "TMPCFG=\"$DIR/config.json.qc.$$\"\n"
                + "trap 'rm -f \"$TMPCFG\"' EXIT\n"
                + "umask 077\n"
                + "cp \"$SRC\" \"$TMPCFG\"\n"
                + "grep -q '\"configVersion\":'\"$VER\" \"$TMPCFG\" || { echo 'HMA configVersion 校验失败'; exit 3; }\n"
                + "MISS=0\n"
                + "for p in " + pkgs + "; do\n"
                + "  grep -q \"\\\"$p\\\"\" \"$TMPCFG\" || { echo \"缺少：$p\"; MISS=$((MISS+1)); }\n"
                + "done\n"
                + "[ \"$MISS\" -eq 0 ] || { echo \"HMA 隐藏目标缺失 $MISS / " + total + "\"; exit 3; }\n"
                + "mv -f \"$TMPCFG\" \"$DIR/config.json\"\n"
                + "chown -R system:system \"$DIR\" 2>/dev/null || true\n"
                + "chmod u+rw \"$DIR/config.json\" 2>/dev/null || true\n"
                + "command -v restorecon >/dev/null 2>&1 && restorecon -R \"$DIR\" 2>/dev/null || true\n"
                + "echo \"HMA-OSS 配置已写入: $DIR（隐藏目标 " + total + "/" + total
                + "，configVersion=$VER，重启后生效）\"\n";
        Shell.Result r = Shell.run(cmd, 45000L);
        return fromShell(r);
    }

    /** Kernel-level hiding: KSU features, 4-series markers, Magisk DenyList. */
    private StepResult applyKernelHide() {
        String pkgs = DetectCatalog.packageListShell();
        String cmd = ""
                + "RC=0\n"
                + "DID=0\n"
                + "KSUD=''\n"
                + "for p in /data/adb/ksud /data/adb/ksu/bin/ksud /data/adb/sevenk/ksud; do [ -x \"$p\" ] && KSUD=\"$p\" && break; done\n"
                + "[ -z \"$KSUD\" ] && KSUD=$(command -v ksud 2>/dev/null)\n"
                + "if [ -n \"$KSUD\" ]; then\n"
                + "  echo \"内核后端: $KSUD\"\n"
                + "  for f in selinux_hide mount_hide kernel_umount; do\n"
                + "    CHK=$(\"$KSUD\" feature check \"$f\" 2>&1)\n"
                + "    echo \"$f check: $CHK\"\n"
                + "    case \"$CHK\" in\n"
                + "      unsupported) echo \"$f 不受当前内核支持\"; continue ;;\n"
                + "      managed) echo \"$f 由模块托管\"; continue ;;\n"
                + "    esac\n"
                + "    \"$KSUD\" feature set \"$f\" 1 2>&1 || { echo \"$f 下发失败\"; RC=1; }\n"
                + "    DID=1\n"
                + "  done\n"
                + "  \"$KSUD\" feature save 2>&1 || true\n"
                + "  \"$KSUD\" feature get selinux_hide 2>&1 || true\n"
                + "  \"$KSUD\" feature get kernel_umount 2>&1 || true\n"
                + "fi\n"
                + "APBACK=0\n"
                + "for x in /data/adb/apd /data/adb/ap/bin/apd /data/adb/apatch/bin/apd \\\n"
                + "         /data/adb/kernelpatch/apd /data/adb/kpatch \\\n"
                + "         /data/adb/ap/bin/fpd /data/adb/fp/bin/fpd; do\n"
                + "  [ -x \"$x\" ] && APBACK=1 && break\n"
                + "done\n"
                + "if [ \"$APBACK\" -eq 1 ]; then\n"
                + "  mkdir -p /data/adb/ap /data/adb/ap/pathhide /data/adb/fp/pathhide\n"
                + DetectCatalog.pathHideConfigScript()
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
                + "    \"$FPD\" -hide 2>&1 || echo 'fpd -hide 立即执行失败，标记将在下次启动生效'\n"
                + "    \"$FPD\" -umount 2>&1 || echo 'fpd -umount 立即执行失败，标记将在下次启动生效'\n"
                + "  fi\n"
                + "  echo 'KernelPatch/APatch/FolkPatch: 已写入隐藏标记（重启后完整生效）'\n"
                + "  DID=1\n"
                + "fi\n"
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
        String pkgs = DetectCatalog.packageListShell();
        String cmd = ""
                + "set -e\n"
                + "if [ ! -d /data/adb/modules/t_store_c ]; then echo '未安装 TrickyStore（t_store_c），跳过'; exit 2; fi\n"
                + "mkdir -p /data/adb/t_store_c\n"
                + "printf 'A\\n' > /data/adb/t_store_c/mode.txt\n"
                + "[ -f /data/adb/t_store_c/target.txt ] || : > /data/adb/t_store_c/target.txt\n"
                + "for p in " + pkgs + "; do\n"
                + "  pe=$(printf '%s' \"$p\" | sed 's/\\./\\\\./g')\n"
                + "  sed -i \"/^${pe}\\([?!A~]*\\)\\$/d\" /data/adb/t_store_c/target.txt 2>/dev/null || true\n"
                + "  printf '%sA\\n' \"$p\" >> /data/adb/t_store_c/target.txt\n"
                + "done\n"
                + "grep -qx 'A' /data/adb/t_store_c/mode.txt || { echo 'TrickyStore 模式写入校验失败'; exit 1; }\n"
                + "grep -qx 'com.anycheck.appA' /data/adb/t_store_c/target.txt || { echo 'TrickyStore target 写入校验失败'; exit 1; }\n"
                + "chmod 0644 /data/adb/t_store_c/mode.txt /data/adb/t_store_c/target.txt 2>/dev/null || true\n"
                + "echo \"TrickyStore: A 模式，target $(wc -l < /data/adb/t_store_c/target.txt) 行\"\n";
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
                + "if [ -f \"$S\" ]; then\n"
                + "  echo '注意：隐藏 BL 执行模块自带脚本，内容可能随模块更新变化'\n"
                + "  if command -v sha256sum >/dev/null 2>&1; then\n"
                + "    echo \"脚本 SHA-256: $(sha256sum \"$S\" | cut -d' ' -f1)\"\n"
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
        // Pick the first directory that actually has config.json, not a stale empty leftover.
        return "DIR=''\n"
                + "for d in /data/misc/hide_my_applist_*; do\n"
                + "  [ -f \"$d/config.json\" ] && DIR=\"$d\" && break\n"
                + "done\n";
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

    private static String statusScript() {
        return ""
                + "echo '@@MODS'; ls -1 /data/adb/modules 2>/dev/null\n"
                + "echo '@@FUSE_APP'; [ -d /data/user/0/io.github.xiaotong6666.fusehide ] && echo 1 || echo 0\n"
                + "echo '@@FUSE_COUNT'\n"
                + "F=/data/user/0/io.github.xiaotong6666.fusehide/shared_prefs/hide_config.xml\n"
                + "[ -f \"$F\" ] || F=/data/user_de/0/io.github.xiaotong6666.fusehide/shared_prefs/hide_config_snapshot.xml\n"
                + "if [ -f \"$F\" ]; then sed -n 's/.*<string name=\"hidden_packages\">\\([^<]*\\)<\\/string>.*/\\1/p' \"$F\" | head -n1 | sed 's/&#10;/\\n/g' | grep -c .; else echo 0; fi\n"
                + "echo '@@HMA_DIR'; " + hmaDirScript() + "printf '%s\\n' \"$DIR\"\n"
                + "echo '@@HMA_COUNT'\n"
                + hmaDirScript()
                + "D=\"$DIR\"\n"
                + "if [ -n \"$D\" ] && [ -f \"$D/config.json\" ]; then\n"
                + "  C=0\n"
                + "  for p in " + DetectCatalog.packageListShell() + " " + DetectCatalog.hideManagerListShell() + "; do\n"
                + "    grep -q \"\\\"$p\\\"\" \"$D/config.json\" && C=$((C+1))\n"
                + "  done\n"
                + "  echo \"$C\"\n"
                + "else echo 0; fi\n"
                + "echo '@@TS_COUNT'; if [ -f /data/adb/t_store_c/target.txt ]; then grep -c 'A$' /data/adb/t_store_c/target.txt 2>/dev/null || true; else echo 0; fi\n"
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
                + "echo '@@DENYLIST'\n"
                + "MG=$(command -v magisk 2>/dev/null); [ -z \"$MG\" ] && [ -x /data/adb/magisk/magisk ] && MG=/data/adb/magisk/magisk\n"
                + "if [ -n \"$MG\" ]; then \"$MG\" --denylist ls 2>/dev/null | grep -c .; else echo 0; fi\n"
                + "echo '@@KEYMINT'; [ -d /data/adb/modules/oh_my_keymint ] && echo 1\n";
    }
}

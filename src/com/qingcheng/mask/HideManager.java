package com.qingcheng.mask;

import android.content.Context;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;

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
        Step hma = new Step("HMA-OSS", "应用列表隔离配置");
        Step zygisk = new Step("Zygisk Next", "仅还原挂载 / 匿名内存 / 内置链接器");
        Step kernel = new Step("内核级隐藏", "SELinux hide / Kernel umount / DenyList");
        Step tricky = new Step("TrickyStore", "A 模式 + 20 个检测包 target");
        Step keymint = new Step("隐藏 BL", "KeyMint / 启动状态伪装");
        boolean selinuxHide;
        String selinuxHideDetail = "";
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
        int targetCount = DetectCatalog.APPS.length;
        s.hma.modulePresent = mods.contains("hma_oss_zygisk") || !hmaDir.isEmpty();
        s.hma.configured = !hmaDir.isEmpty() && hmaN >= targetCount;
        s.hma.detail = hmaDir.isEmpty()
                ? "未检测到 HMA-OSS 配置"
                : ("固定目标 " + hmaN + " / " + targetCount
                        + (s.hma.configured ? "，重启后生效" : "，请重新下发配置")
                        + "\n配置目录：" + hmaDir);

        s.zygisk.modulePresent = mods.contains("zygisksu") || !zy.isEmpty();
        s.zygisk.configured = !zy.isEmpty();
        s.zygisk.detail = s.zygisk.configured ? ("控制命令：" + zy) : "未检测到 Zygisk Next";

        s.selinuxHide = sel.contains("=1") || sel.trim().equals("1");
        s.selinuxHideDetail = sel.isEmpty() ? "未读取到后端开关状态"
                : (s.selinuxHide ? "已开启（内核后端会向检测应用报告原始 SELinux 状态）"
                : "未开启\n后端返回：" + sel.replace("\n", " · "));

        int denyCount = parseCount(deny);
        s.kernel.configured = s.selinuxHide || denyCount > 0;
        s.kernel.detail = !s.selinuxHide && denyCount == 0
                ? "未检测到内核隐藏开关"
                : (s.selinuxHide ? "SELinux hide 已开" : "")
                + (denyCount == 0 ? "" : (s.selinuxHide ? " · " : "") + "DenyList " + denyCount + " 项");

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
        String pkgs = DetectCatalog.packageListShell();
        int total = DetectCatalog.APPS.length;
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
                + "  grep -q \"\\\"$p\\\"\" \"$TMPCFG\" || MISS=$((MISS+1))\n"
                + "done\n"
                + "[ \"$MISS\" -eq 0 ] || { echo \"HMA 固定目标缺失 $MISS / " + total + "\"; exit 3; }\n"
                + "mv -f \"$TMPCFG\" \"$DIR/config.json\"\n"
                + "chown -R system:system \"$DIR\" 2>/dev/null || true\n"
                + "chmod u+rw \"$DIR/config.json\" 2>/dev/null || true\n"
                + "command -v restorecon >/dev/null 2>&1 && restorecon -R \"$DIR\" 2>/dev/null || true\n"
                + "echo \"HMA-OSS 配置已写入: $DIR（固定目标 " + total + "/" + total
                + "，configVersion=$VER，重启后生效）\"\n";
        Shell.Result r = Shell.run(cmd, 45000L);
        return fromShell(r);
    }

    /** Kernel-level hiding: KSU features, APatch flag, Magisk DenyList. */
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
                + "  for f in selinux_hide kernel_umount; do\n"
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
                + "if [ -x /data/adb/ap/bin/apd ] || [ -x /data/adb/apd ]; then\n"
                + "  mkdir -p /data/adb/ap\n"
                + "  : > /data/adb/ap/selinux_hide\n"
                + "  chmod 600 /data/adb/ap/selinux_hide\n"
                + "  echo 'APatch/KernelPatch: 已写入 selinux_hide 标记'\n"
                + "  DID=1\n"
                + "fi\n"
                + "if command -v magisk >/dev/null 2>&1 || [ -x /data/adb/magisk/magisk ]; then\n"
                + "  MG=$(command -v magisk 2>/dev/null); [ -z \"$MG\" ] && MG=/data/adb/magisk/magisk\n"
                + "  \"$MG\" --denylist enable 2>&1 || RC=1\n"
                + "  for p in " + pkgs + "; do \"$MG\" --denylist add \"$p\" 2>&1 || true; done\n"
                + "  echo 'Magisk DenyList 已加入检测应用'\n"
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
        String cmd = ""
                + "S=/data/adb/modules/oh_my_keymint/webroot/script3.sh\n"
                + "if [ -f \"$S\" ]; then\n"
                + "  echo '注意：隐藏 BL 执行模块自带脚本，内容可能随模块更新变化'\n"
                + "  if command -v sha256sum >/dev/null 2>&1; then\n"
                + "    echo \"脚本 SHA-256: $(sha256sum \"$S\" | cut -d' ' -f1)\"\n"
                + "  fi\n"
                + "  sh \"$S\" || { echo '隐藏 BL 远程下载 TS 执行失败'; exit 1; }\n"
                + "  echo '隐藏 BL 模块脚本已执行'\n"
                + "else\n"
                + "  echo '未找到 oh_my_keymint，跳过'\n"
                + "  exit 2\n"
                + "fi\n";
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
        return "DIR=$(ls -d /data/misc/hide_my_applist_* 2>/dev/null | head -n 1)\n";
    }

    private static int parseCount(String s) {
        try {
            return Integer.parseInt(s.trim());
        } catch (Exception e) {
            return 0;
        }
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
                + "echo '@@HMA_DIR'; ls -d /data/misc/hide_my_applist_* 2>/dev/null | head -n 1\n"
                + "echo '@@HMA_COUNT'\n"
                + "D=$(ls -d /data/misc/hide_my_applist_* 2>/dev/null | head -n 1)\n"
                + "if [ -n \"$D\" ] && [ -f \"$D/config.json\" ]; then\n"
                + "  C=0\n"
                + "  for p in " + DetectCatalog.packageListShell() + "; do\n"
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
                + "if [ -n \"$KSUD\" ]; then echo \"ksud=$(\"$KSUD\" feature get selinux_hide 2>/dev/null | head -n 1)\"; fi\n"
                + "[ -f /data/adb/ap/selinux_hide ] && echo 'apatch=1'\n"
                + "echo '@@DENYLIST'\n"
                + "MG=$(command -v magisk 2>/dev/null); [ -z \"$MG\" ] && [ -x /data/adb/magisk/magisk ] && MG=/data/adb/magisk/magisk\n"
                + "if [ -n \"$MG\" ]; then \"$MG\" --denylist ls 2>/dev/null | grep -c .; else echo 0; fi\n"
                + "echo '@@KEYMINT'; [ -d /data/adb/modules/oh_my_keymint ] && echo 1\n";
    }
}

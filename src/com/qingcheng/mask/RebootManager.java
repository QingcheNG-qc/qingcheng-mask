package com.qingcheng.mask;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.PowerManager;

import java.io.File;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * KSU-style reboot actions. Everything runs through the existing su channel; this class never
 * grants root or touches boot images. All actions require an explicit confirmation in the UI.
 *
 * Commands mirror KernelSU upstream (KsuCli.reboot): svc power reboot with a plain reboot fallback,
 * ksud soft-reboot, and the power keyevent used before recovery. Fastboot is deliberately absent:
 * current KSU has no such menu entry (bootloader covers it on almost all devices).
 */
final class RebootManager {

    static final class Option {
        final String label;
        final String desc;
        final String command;
        final String preCommand;
        final boolean soft;

        Option(String label, String desc, String command) {
            this(label, desc, command, null, false);
        }

        Option(String label, String desc, String command, String preCommand, boolean soft) {
            this.label = label;
            this.desc = desc;
            this.command = command;
            this.preCommand = preCommand;
            this.soft = soft;
        }
    }

    private static final String REBOOT_SENT = "__QC_REBOOT_SENT__";
    private static final String REBOOT_DONE = "__QC_REBOOT_DONE_";
    private static final long REBOOT_TIMEOUT_MS = 15000L;
    private static final int REBOOT_FAILED = 0;
    private static final int REBOOT_UNCERTAIN = 1;
    private static final int REBOOT_DELIVERED = 2;
    private static final AtomicBoolean PENDING = new AtomicBoolean(false);

    private RebootManager() {
    }

    private static String rebootCommand(String reason) {
        String r = reason == null ? "" : reason.trim();
        if (r.isEmpty()) return "/system/bin/svc power reboot || /system/bin/reboot";
        return "/system/bin/svc power reboot " + r + " || /system/bin/reboot " + r;
    }

    static final Option SOFT_REBOOT = new Option("哼，软重启",
            "哼，KSU 后端优先走 libksud.so；LKM / 非 KSU 环境自动改用通用重启，才不会静默装死。",
            "__KSUD_SOFT_REBOOT__", null, true);
    static final Option NORMAL_REBOOT = new Option("哼，重启",
            "哼，正常重启设备。「哼，借你的内核用一用罢了」下会额外提醒重启后可能失去临时 Root。",
            rebootCommand(""));
    static final Option USERSPACE_REBOOT = new Option("哼，用户空间重启",
            "哼，只重启用户空间（Android 11+ 支持时显示）。", rebootCommand("userspace"));
    static final Option RECOVERY = new Option("哼，重启到 Recovery",
            "哼，进入恢复模式，适合刷入 ZIP 或清除缓存。", rebootCommand("recovery"),
            "/system/bin/input keyevent 26", false);
    static final Option BOOTLOADER = new Option("哼，重启到 Bootloader",
            "哼，进入 Bootloader 界面，电脑端可用 fastboot 操作。", rebootCommand("bootloader"));
    static final Option DOWNLOAD = new Option("哼，重启到 Download",
            "哼，三星下载模式（Odin）；非三星设备可能无效，App 无法验证最终模式。", rebootCommand("download"));
    static final Option EDL = new Option("哼，重启到 EDL",
            "笨蛋，高通 9008 紧急下载模式；仅部分机型支持，App 无法验证最终模式，谨慎使用。", rebootCommand("edl"));

    static final Option[] OPTIONS = new Option[]{
            SOFT_REBOOT, NORMAL_REBOOT, RECOVERY, BOOTLOADER, DOWNLOAD, EDL
    };

    /** KSU only shows the userspace entry on devices whose PowerManager supports it. */
    private static boolean userspaceRebootSupported(MainActivity a) {
        if (a == null || Build.VERSION.SDK_INT < 30) return false;
        try {
            PowerManager pm = (PowerManager) a.getSystemService(Context.POWER_SERVICE);
            return pm != null && pm.isRebootingUserspaceSupported();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static String ksudSoftRebootCommand(MainActivity a) {
        return Shell.quote(new File(a.getApplicationInfo().nativeLibraryDir,
                "libksud.so").getAbsolutePath()) + " soft-reboot";
    }

    /**
     * LKM / non-KSU kernels have no matching KernelSU UAPI, and ksud then returns 0 while
     * only writing "skip soft_reboot" to logcat. Android 11+ has a real userspace reboot; older
     * devices get an emulated Framework stop/start route without needing a KernelSU driver.
     */
    private static String softRebootFallback(MainActivity a) {
        if (userspaceRebootSupported(a)) return rebootCommand("userspace");
        return "/system/bin/setprop sys.boot_completed 0; /system/bin/stop; /system/bin/start";
    }

    /** Only a live KSU backend in non-LKM mode can make ksud soft-reboot meaningful. */
    private static boolean softUseKsud(MainActivity a) {
        if (a == null || a.currentMaskMode() == StealthManager.MODE_LKM) return false;
        RootManager.Info info = a.root();
        return info != null && info.isKsu();
    }

    /**
     * Mark delivery before the reboot command. A real reboot kills the shell before the done
     * marker; a command that exits without rebooting prints the marker and is treated as failure.
     */
    private static String guarded(String cmd) {
        return "echo " + REBOOT_SENT + "; " + cmd + "; rc=$?; sleep 3; echo "
                + REBOOT_DONE + "$rc__";
    }

    private static boolean emulatedSoftReboot(String cmd) {
        return cmd != null && cmd.contains("/system/bin/stop") && cmd.contains("/system/bin/start");
    }

    private static boolean ksudSoftCommand(String cmd) {
        return cmd != null && cmd.contains("soft-reboot");
    }

    /** Scan only the guarded command region, not su banners / earlier fallback noise. */
    private static String commandOutput(String out) {
        if (out == null) return "";
        int s = out.indexOf(REBOOT_SENT);
        if (s < 0) return "";
        s += REBOOT_SENT.length();
        int e = out.indexOf(REBOOT_DONE, s);
        return e >= s ? out.substring(s, e) : out.substring(s);
    }

    private static boolean hasRebootError(String out) {
        String lower = commandOutput(out).toLowerCase(Locale.ROOT);
        return lower.contains("permission denied")
                || lower.contains("operation not permitted")
                || lower.contains("invalid argument")
                || lower.contains("failed to reboot")
                || lower.contains("error:")
                || lower.contains("not found");
    }

    private static String exitCode(String out) {
        if (out == null) return "";
        int start = out.indexOf(REBOOT_DONE);
        if (start < 0) return "";
        start += REBOOT_DONE.length();
        int end = out.indexOf("__", start);
        return end > start ? out.substring(start, end) : "";
    }

    private static String cleanOutput(String out) {
        if (out == null) return "";
        return out.replace(REBOOT_SENT, "")
                .replaceAll(REBOOT_DONE + "\\d+__", "")
                .replace("rc=", "")
                .trim();
    }

    /**
     * Tri-state result: TIMEOUT after delivery is genuinely uncertain. A real reboot can kill
     * the shell, but a stuck command with the sent marker can also time out without rebooting.
     * Never upgrade that case to "delivered", and never auto-run a fallback after it either.
     */
    private static int rebootState(Shell.Result r, String cmd) {
        if (r == null) return REBOOT_FAILED;
        String out = r.out == null ? "" : r.out;
        if (out.startsWith("EXEC_ERROR")) return REBOOT_FAILED;
        // TIMEOUT output embeds partial stdout/stderr that may contain "error:" or "not found"
        // from an earlier fallback command. A timeout is genuinely ambiguous, never a definite
        // failure — checking broad error text first would auto-run a second reboot.
        if (out.startsWith("TIMEOUT")) return REBOOT_UNCERTAIN;
        boolean sent = out.contains(REBOOT_SENT);
        boolean done = out.contains(REBOOT_DONE);
        String rc = done ? exitCode(out) : "";
        // A successful `svc ... || reboot` fallback often prints "Error: ... not found" from the
        // failed first command. When the done marker and rc=0 prove delivery, treat that text as
        // diagnostics only; never fail (and never re-issue a reboot) on it.
        if (sent && done && "0".equals(rc)) {
            if (ksudSoftCommand(cmd)
                    && cleanOutput(out).toLowerCase(Locale.ROOT).contains("skip soft_reboot")) {
                return REBOOT_FAILED;
            }
            return REBOOT_DELIVERED;
        }
        if (hasRebootError(out)) return REBOOT_FAILED;
        if (!sent) return REBOOT_FAILED;
        if (done) return REBOOT_FAILED; // done marker present but non-zero rc
        return REBOOT_DELIVERED;
    }

    private static String uncertainDetail(Shell.Result r) {
        String out = r == null ? "" : r.out;
        if (out != null && out.startsWith("TIMEOUT")) {
            return "命令超时，可能正在重启，也可能没有生效；请检查设备状态后再决定是否重试";
        }
        return "无法确认是否已经下发；请检查设备状态后再决定是否重试";
    }

    private static String failureDetail(Shell.Result r, String cmd) {
        if (r == null) return "su 执行失败";
        String out = r.out == null ? "" : r.out.trim();
        String detail = cleanOutput(out);
        if (!detail.isEmpty()) return detail;
        String code = exitCode(out);
        if (!code.isEmpty() && !"0".equals(code)) {
            return "命令已结束但未触发重启（exit " + code + "）";
        }
        if (out.startsWith("TIMEOUT")) return "命令无响应或 su 会话中断";
        return "命令已结束但未触发重启";
    }

    private static void logRebootOutput(MainActivity a, String label, Shell.Result r, String cmd) {
        if (r == null) return;
        String out = cleanOutput(r.out);
        LogStore.add(a, label + " · " + cmd);
        if (!out.isEmpty()) LogStore.add(a, label + " 输出：" + out);
    }

    static Option[] options(MainActivity a) {
        boolean userspace = userspaceRebootSupported(a);
        if (!userspace) return OPTIONS;
        Option[] out = new Option[OPTIONS.length + 1];
        System.arraycopy(OPTIONS, 0, out, 0, 2);
        out[2] = USERSPACE_REBOOT;
        System.arraycopy(OPTIONS, 2, out, 3, OPTIONS.length - 2);
        return out;
    }

    /** Ask for confirmation, then run the command off the UI thread. */
    static void confirmAndRun(final MainActivity a, final Option option) {
        if (a == null || option == null || !a.alive() || StealthManager.isStealth(a)) return;
        if (PENDING.get()) {
            a.toast("哼，上一条重启命令还在执行");
            return;
        }
        RootManager.Info info = a.root();
        if (info == null || !info.granted) {
            a.showText("哼，需要 Root", "重启菜单需要通过已授权的 su 执行命令。\n\n"
                    + "请先让设备上的 Magisk / KernelSU / APatch 或外部提权工具授予本应用 Root。");
            return;
        }
        String message = option.desc;
        if (a.currentMaskMode() == StealthManager.MODE_LKM) {
            message += "\n\n笨蛋，当前「哼，借你的内核用一用罢了」的 Root 由内核模块 / 外部工具临时提供；"
                    + "任何重启都可能失去 Root，开机后需重新走 LKM / 提权链路。";
        }
        if (option.soft) {
            message += softUseKsud(a)
                    ? "\n\n优先走 KSU 软重启；若内核没有对应 UAPI，本小姐会自动回退。"
                    : "\n\n当前 Root 后端不走 KSU 软重启；本小姐会用通用重启，才不会静默装死。";
            if (!userspaceRebootSupported(a)) {
                message += "\n\n这台设备没有用户空间重启接口，旧设备回退只重启 Framework。";
            }
        }
        a.confirm(option.label, message + "\n\n命令：" + displayCommand(a, option)
                        + "\n确认后立即执行，设备可能短暂失去连接。",
                new Runnable() {
                    @Override
                    public void run() {
                        if (!PENDING.compareAndSet(false, true)) return;
                        execute(a, option);
                    }
                });
    }

    private static String displayCommand(MainActivity a, Option option) {
        if (option.soft && a != null) {
            if (softUseKsud(a)) {
                return ksudSoftRebootCommand(a) + "\n回退：" + softRebootFallback(a);
            }
            return softRebootFallback(a);
        }
        return option.command;
    }

    private static void execute(final MainActivity a, final Option option) {
        a.runBg(new Runnable() {
            @Override
            public void run() {
                String message = null;
                try {
                    if (!a.alive() || StealthManager.isStealth(a)) return;
                    // External su binaries often print a banner before "0"; scan every line.
                    Shell.Result check = Shell.run("id -u", 6000L);
                    if (!Shell.uidOk(check)) {
                        message = option.label + " 失败：su 授权已失效";
                    } else {
                        if (option.preCommand != null) {
                            // KSU uses this to hide the "Factory data reset" prompt in recovery.
                            Shell.Result pre = Shell.run(option.preCommand, 6000L);
                            LogStore.add(a, option.label + " 预处理：" + (pre != null && pre.ok()
                                    ? "已执行" : "跳过/失败"));
                        }
                        String cmd;
                        Shell.Result r;
                        int state;
                        if (option.soft) {
                            boolean useKsud = softUseKsud(a);
                            cmd = useKsud ? ksudSoftRebootCommand(a) : softRebootFallback(a);
                            r = Shell.run(guarded(cmd), REBOOT_TIMEOUT_MS);
                            logRebootOutput(a, "重启命令", r, cmd);
                            state = rebootState(r, cmd);
                            // Only a definite failure triggers the fallback. A timeout means the
                            // shell may already be rebooting; sending another reboot could hurt.
                            if (useKsud && state == REBOOT_FAILED) {
                                String reason = failureDetail(r, cmd);
                                LogStore.add(a, "软重启 ksud 未接管，改用通用回退 · " + reason);
                                cmd = softRebootFallback(a);
                                r = Shell.run(guarded(cmd), REBOOT_TIMEOUT_MS);
                                logRebootOutput(a, "软重启回退", r, cmd);
                                state = rebootState(r, cmd);
                            }
                        } else {
                            cmd = option.command;
                            r = Shell.run(guarded(cmd), REBOOT_TIMEOUT_MS);
                            logRebootOutput(a, "重启命令", r, cmd);
                            state = rebootState(r, cmd);
                        }
                        if (state == REBOOT_UNCERTAIN) {
                            message = option.label + " 结果不确定：" + uncertainDetail(r);
                            LogStore.add(a, "重启操作 " + option.label + "：结果不确定 · " + cmd);
                        } else if (state == REBOOT_FAILED) {
                            message = option.label + " 失败：" + failureDetail(r, cmd);
                            LogStore.add(a, "重启操作 " + option.label + "：失败 · " + cmd);
                        } else {
                            LogStore.add(a, "重启操作 " + option.label + "：已下发 · " + cmd);
                        }
                    }
                } finally {
                    PENDING.set(false);
                }
                final String toast = message;
                if (toast != null) {
                    a.post(new Runnable() {
                        @Override
                        public void run() {
                            if (a.alive()) a.toast(toast);
                        }
                    });
                }
            }
        });
    }
}

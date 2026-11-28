package com.qingcheng.mask;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.PowerManager;

import java.io.File;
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

    private static String rebootCommand(String reason) {
        String r = reason == null ? "" : reason;
        return "/system/bin/svc power reboot " + r + " || /system/bin/reboot " + r;
    }

    static final Option SOFT_REBOOT = new Option("哼，软重启",
            "哼，与 KSU 一致，通过 libksud.so soft-reboot 重启用户空间，保留内核与 Root 状态。",
            "__KSUD_SOFT_REBOOT__", null, true);
    static final Option NORMAL_REBOOT = new Option("哼，重启",
            "哼，正常重启设备。越狱模式下会额外提醒重启后可能失去临时 Root。",
            rebootCommand(""));
    static final Option USERSPACE_REBOOT = new Option("哼，用户空间重启",
            "哼，只重启用户空间（Android 11+ 支持时显示）。", rebootCommand("userspace"));
    static final Option RECOVERY = new Option("哼，重启到 Recovery",
            "哼，进入恢复模式，适合刷入 ZIP 或清除缓存。", rebootCommand("recovery"),
            "/system/bin/input keyevent 26", false);
    static final Option BOOTLOADER = new Option("哼，重启到 Bootloader",
            "哼，进入 Bootloader 界面，电脑端可用 fastboot 操作。", rebootCommand("bootloader"));
    static final Option DOWNLOAD = new Option("哼，重启到 Download",
            "哼，三星下载模式（Odin）；非三星设备可能无效。", rebootCommand("download"));
    static final Option EDL = new Option("哼，重启到 EDL",
            "笨蛋，高通 9008 紧急下载模式；仅部分机型支持，谨慎使用。", rebootCommand("edl"));

    static final Option[] OPTIONS = new Option[]{
            SOFT_REBOOT, NORMAL_REBOOT, RECOVERY, BOOTLOADER, DOWNLOAD, EDL
    };

    private static final AtomicBoolean PENDING = new AtomicBoolean(false);

    private RebootManager() {
    }

    /** KSU only shows the userspace entry on devices whose PowerManager supports it. */
    static Option[] options(MainActivity a) {
        boolean userspace = false;
        if (a != null && Build.VERSION.SDK_INT >= 30) {
            try {
                PowerManager pm = (PowerManager) a.getSystemService(Context.POWER_SERVICE);
                userspace = pm != null && pm.isRebootingUserspaceSupported();
            } catch (Exception ignored) {
            }
        }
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
        // Same wording as KSU's jailbreak_reboot_warning for a plain reboot in late-load mode.
        if (option == NORMAL_REBOOT && a.currentMaskMode() == StealthManager.MODE_JAILBREAK) {
            message += "\n\n笨蛋，当前处于越狱模式，重启后将失去 Root 权限，开机后需要重新越狱。确定要重启吗？";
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
            return Shell.quote(new File(a.getApplicationInfo().nativeLibraryDir,
                    "libksud.so").getAbsolutePath()) + " soft-reboot";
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
                    Shell.Result check = Shell.run("id -u", 6000L);
                    if (check == null || !check.ok() || !"0".equals(check.out.trim())) {
                        message = option.label + " 失败：su 授权已失效";
                    } else {
                        if (option.preCommand != null) {
                            // KSU uses this to hide the "Factory data reset" prompt in recovery.
                            Shell.Result pre = Shell.run(option.preCommand, 6000L);
                            LogStore.add(a, option.label + " 预处理：" + (pre != null && pre.ok()
                                    ? "已执行" : "跳过/失败"));
                        }
                        String cmd = option.soft
                                ? Shell.quote(new File(a.getApplicationInfo().nativeLibraryDir,
                                        "libksud.so").getAbsolutePath()) + " soft-reboot"
                                : option.command;
                        Shell.Result r = Shell.run(cmd, 12000L);
                        String out = r == null ? "" : r.out;
                        // A reboot can kill the shell before waitFor() returns, so a non-zero
                        // code is expected. Only a clear execution error means "not delivered".
                        boolean hardError = r == null
                                || (r.code == -1 && out.startsWith("EXEC_ERROR"))
                                || (r.code == -1 && out.startsWith("TIMEOUT"))
                                || out.contains("Permission denied")
                                || out.contains("invalid argument")
                                || (option.soft && out.contains("not found"));
                        message = hardError ? option.label + " 失败：" + out.trim() : null;
                        LogStore.add(a, "重启操作 " + option.label
                                + "：" + (hardError ? "失败" : "已下发") + " · " + cmd);
                        if (out != null && !out.trim().isEmpty() && !hardError) {
                            LogStore.add(a, "重启输出：" + out.trim());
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

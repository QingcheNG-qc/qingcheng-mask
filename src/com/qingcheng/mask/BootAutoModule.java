package com.qingcheng.mask;

import android.content.Context;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Builds a tiny user-installable root module whose service.sh runs during the boot animation.
 * It only waits for Android to become ready and pings our own broadcast receiver. No boot image,
 * cmdline/bootconfig, AVC, maps, mount, kprobe or kernel-module changes are performed.
 */
final class BootAutoModule {

    private static final String ID = "qingcheng_boot_auto";

    static final class Result {
        final boolean ok;
        final String log;

        Result(boolean ok, String log) {
            this.ok = ok;
            this.log = log;
        }
    }

    private static final String SERVICE_SH = ""
            + "#!/system/bin/sh\n"
            + "# Qingcheng boot-autostart hint. Started by the active root backend during boot.\n"
            + "# Waits for Android, then pings the app to recheck root/hide state in background.\n"
            + "# No boot image, cmdline/bootconfig, AVC, maps, mount, kprobe or kernel module changes.\n"
            + "P=com.qingcheng.mask\n"
            + "A=com.qingcheng.mask.action.BOOT_ROOT_READY\n"
            + "# Embedded token is only a first-boot fallback; the app's current token is\n"
            + "# re-read from its root-readable private file on every retry so a rotated\n"
            + "# token (data clear / reinstall) cannot leave the module permanently stale.\n"
            + "T='__QC_TOKEN__'\n"
            + "i=0\n"
            + "while [ $i -lt 90 ]; do\n"
            + "  [ \"$(getprop sys.boot_completed 2>/dev/null)\" = \"1\" ] && break\n"
            + "  sleep 2\n"
            + "  i=$((i+1))\n"
            + "done\n"
            + "i=0\n"
            + "while [ $i -lt 15 ]; do\n"
            + "  F=$(cat /data/data/$P/files/root_signal_token 2>/dev/null)\n"
            + "  [ -n \"$F\" ] && T=\"$F\"\n"
            + "  R=$(am broadcast -a \"$A\" -n \"$P/.RootSignalReceiver\" --es qc_token \"$T\" 2>&1) || { sleep 2; i=$((i+1)); continue; }\n"
            + "  printf '%s\\n' \"$R\" | grep -q 'result=1' && break\n"
            + "  sleep 2\n"
            + "  i=$((i+1))\n"
            + "done\n";

    private BootAutoModule() {
    }

    static Result install(Context c, RootManager.Info info) {
        if (c == null || info == null || !info.granted) {
            return new Result(false, "还没有 Root 授权，装不了开机脚本，笨蛋。");
        }
        File dir = new File(c.getFilesDir(), "boot_auto");
        if (!dir.exists() && !dir.mkdirs()) {
            return new Result(false, "无法创建临时目录，检查应用存储权限。");
        }
        File zip = new File(dir, ID + ".zip");
        try {
            writeZip(zip, RootSignalBus.token(c));
        } catch (IOException e) {
            return new Result(false, "生成开机模块失败：" + e.getMessage());
        }
        ModuleManager.InstallResult r = ModuleManager.install(c, info, zip);
        String log = "模块包：" + zip.getAbsolutePath() + "\n\n" + r.log;
        if (r.ok) {
            log += "\n重启后由 " + r.backend + " 在开机阶段执行 service.sh；"
                    + "它只等系统就绪后发一个本地广播，不刷机、不改启动参数。\n";
        }
        return new Result(r.ok, log);
    }

    private static void writeZip(File out, String token) throws IOException {
        ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(out));
        try {
            put(zos, "module.prop",
                    "id=" + ID + "\n"
                            + "name=倾城开机后台自启\n"
                            + "version=1.0\n"
                            + "versionCode=1\n"
                            + "author=Qingcheng\n"
                            + "description=Boot-time background hint for Qingcheng Mask. "
                            + "No boot image or system changes.\n");
            put(zos, "service.sh", SERVICE_SH.replace("__QC_TOKEN__", token == null ? "" : token));
            put(zos, "README.txt",
                    "开机阶段由当前 Root 后端执行 service.sh。\n"
                            + "它只等待 Android 就绪，然后通知倾城做后台复查；\n"
                            + "不修改 boot 镜像、cmdline/bootconfig、AVC、maps、mount、kprobe。\n");
        } finally {
            zos.close();
        }
    }

    private static void put(ZipOutputStream zos, String name, String content) throws IOException {
        ZipEntry e = new ZipEntry(name);
        zos.putNextEntry(e);
        zos.write(content.getBytes("UTF-8"));
        zos.closeEntry();
    }
}

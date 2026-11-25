package com.qingcheng.mask;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Parcel;
import android.os.ParcelFileDescriptor;
import android.os.RemoteException;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import moe.shizuku.server.IRemoteProcess;
import moe.shizuku.server.IShizukuApplication;
import moe.shizuku.server.IShizukuService;

/**
 * Minimal Shizuku/Stellar client used only to borrow the shell credential that an external
 * privilege tool has already elevated.
 *
 * 月虹 loads KernelSU with {@code --allow-shell}, so its shell process can use su without granting
 * root to the caller's app UID. A normal app process cannot enter that shell, which is why the old
 * su-only probe reported "没有检查到root". This bridge speaks the standard Shizuku v13 binder
 * protocol, so it also works with other compatible managers.
 */
final class ShizukuBridge {

    private static final String BINDER_DESCRIPTOR = "moe.shizuku.server.IShizukuService";
    private static final String STELLAR_REQUEST_BINDER = "roro.stellar.intent.action.REQUEST_BINDER";
    private static final String SHIZUKU_MANAGER = "moe.shizuku.privileged.api";
    private static final String STELLAR_MANAGER = "roro.stellar.yuehong";
    private static final int API_VERSION = 13;
    private static final int PERMISSION_REQUEST_CODE = 0x5143;
    private static final long REQUEST_INTERVAL_MS = 30_000L;
    private static final int MAX_OUTPUT = 512 * 1024;

    private static final String[] SU_CANDIDATES = new String[]{
            "/system/bin/su", "/system/xbin/su", "/sbin/su", "/vendor/bin/su",
            "/data/local/tmp/su", "/data/adb/su", "/data/adb/magisk/su",
            "/data/adb/ksu/bin/su", "/data/adb/ap/bin/su", "/data/adb/apatch/bin/su",
            "/data/adb/kernelpatch/su", "/su", "/system/su"
    };

    private static volatile IBinder binder;
    private static volatile IShizukuService service;
    private static volatile int serverUid = -1;
    private static volatile boolean permissionGranted;
    private static volatile long lastPermissionRequestAt;
    private static volatile String lastInfo = "";

    private static final IBinder.DeathRecipient DEATH = new IBinder.DeathRecipient() {
        @Override
        public void binderDied() {
            IBinder old = binder;
            if (old != null) old.unlinkToDeath(this, 0);
            binder = null;
            service = null;
            serverUid = -1;
            permissionGranted = false;
            lastInfo = "Shizuku/Stellar binder 已断开";
        }
    };

    private static final IShizukuApplication APPLICATION = new IShizukuApplication.Stub() {
        @Override
        public void bindApplication(Bundle data) {
            if (data == null) return;
            serverUid = data.getInt("shizuku:attach-reply-uid", -1);
            permissionGranted = data.getBoolean("shizuku:attach-reply-permission-granted", false);
        }

        @Override
        public void dispatchRequestPermissionResult(int requestCode, Bundle data) {
            if (data != null) {
                permissionGranted = data.getBoolean("shizuku:request-permission-reply-allowed", false);
            }
        }

        @Override
        public void showPermissionConfirmation(int requestCode, int uid, String label, int userId) {
        }
    };

    private ShizukuBridge() {
    }

    static void init(Context context) {
        if (context == null) return;
        // A compatible manager normally discovers our exported provider itself. Nudging the two
        // known managers makes the binder arrive immediately after the app is installed/opened.
        nudge(context, STELLAR_REQUEST_BINDER, STELLAR_MANAGER);
        nudge(context, STELLAR_REQUEST_BINDER, SHIZUKU_MANAGER);
    }

    private static void nudge(Context context, String action, String target) {
        try {
            Intent intent = new Intent(action).setPackage(target);
            intent.addFlags(Intent.FLAG_RECEIVER_FOREGROUND);
            context.sendBroadcast(intent);
        } catch (Exception ignored) {
        }
    }

    static IBinder binder() {
        return binder;
    }

    static String lastInfo() {
        return lastInfo == null ? "" : lastInfo;
    }

    static boolean isAvailable() {
        IBinder b = binder;
        if (b == null || service == null) return false;
        try {
            return b.pingBinder();
        } catch (Exception e) {
            return false;
        }
    }

    /** Called by ShizukuProvider when a compatible manager sends us its binder. */
    static void onBinderReceived(IBinder received, String packageName) {
        if (received == null || received == binder) return;
        try {
            if (!received.pingBinder()) return;
        } catch (Exception e) {
            return;
        }
        binder = received;
        service = IShizukuService.Stub.asInterface(received);
        try {
            received.linkToDeath(DEATH, 0);
        } catch (RemoteException ignored) {
        }
        attach(received, packageName == null ? "com.qingcheng.mask" : packageName);
        lastInfo = "Shizuku/Stellar binder 已连接";
    }

    private static void attach(IBinder remote, String packageName) {
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(BINDER_DESCRIPTOR);
            data.writeStrongBinder(APPLICATION.asBinder());
            data.writeInt(1);
            Bundle extras = new Bundle();
            extras.putInt("shizuku:attach-api-version", API_VERSION);
            extras.putString("shizuku:attach-package-name", packageName);
            extras.putInt("moe.shizuku.privileged.api.intent.extra.API_VERSION", API_VERSION);
            extras.putString("moe.shizuku.privileged.api.intent.extra.PACKAGE_NAME", packageName);
            extras.writeToParcel(data, 0);
            remote.transact(18, data, reply, 0);
            reply.readException();
        } catch (Exception e) {
            lastInfo = "Shizuku/Stellar attach 失败: " + e.getMessage();
        } finally {
            reply.recycle();
            data.recycle();
        }
    }

    private static boolean ensurePermission(boolean request) {
        if (!isAvailable()) return false;
        IShizukuService s = service;
        if (s == null) return false;
        if (permissionGranted) return true;
        try {
            if (s.checkSelfPermission()) {
                permissionGranted = true;
                return true;
            }
        } catch (Exception e) {
            lastInfo = "Shizuku/Stellar 权限检查失败: " + e.getMessage();
            return false;
        }
        if (request) {
            long now = System.currentTimeMillis();
            if (now - lastPermissionRequestAt >= REQUEST_INTERVAL_MS) {
                lastPermissionRequestAt = now;
                try {
                    s.requestPermission(PERMISSION_REQUEST_CODE);
                    lastInfo = "已请求 Shizuku/Stellar 授权";
                } catch (Exception e) {
                    lastInfo = "Shizuku/Stellar 请求授权失败: " + e.getMessage();
                }
            }
        }
        return false;
    }

    /**
     * @return null when no elevated shell is available; otherwise the command result.
     */
    static Shell.Result run(String cmd, long timeoutMs) {
        if (!isAvailable()) {
            lastInfo = "Shizuku/Stellar binder 未连接";
            return null;
        }
        if (!ensurePermission(true)) {
            lastInfo = "Shizuku/Stellar 尚未授权给倾城";
            return null;
        }

        Shell.Result uid = execRemote(new String[]{"/system/bin/sh", "-c", "id -u"},
                Math.min(timeoutMs, 8000L), null);
        if (launchFailure(uid)) {
            lastInfo = "Shizuku/Stellar 创建进程失败: " + uid.out;
            return null;
        }
        String uidText = findRootId(uid.out);
        lastInfo = "Shizuku/Stellar shell id=" + uid.out.trim();
        if ("0".equals(uidText)) {
            Shell.Result r = execRemote(new String[]{"/system/bin/sh", "-c", cmd}, timeoutMs, null);
            lastInfo += "; 直接 root shell";
            return r;
        }

        for (String su : SU_CANDIDATES) {
            Shell.Result probe = execRemote(new String[]{su, "-c", "id -u"},
                    Math.min(timeoutMs, 8000L), null);
            String probeId = findRootId(probe.out);
            if (probe.ok() && "0".equals(probeId)) {
                Shell.Result r = execRemote(new String[]{su, "-c", cmd}, timeoutMs, null);
                lastInfo += "; su=" + su;
                return r;
            }
            if (launchFailure(probe) || probe.out.trim().isEmpty()) {
                String stdin = "echo '__QC_BEGIN__'\n" + cmd
                        + "\necho '__QC_END__'\nexit\n";
                Shell.Result viaStdin = execRemote(new String[]{su},
                        Math.min(timeoutMs, 8000L), stdin);
                if (viaStdin.ok() && viaStdin.out.contains("__QC_END__")) {
                    int b = viaStdin.out.indexOf("__QC_BEGIN__") + "__QC_BEGIN__".length();
                    int e = viaStdin.out.indexOf("__QC_END__");
                    lastInfo += "; su=" + su + "(stdin)";
                    return new Shell.Result(0, viaStdin.out.substring(b, e).trim());
                }
            }
        }
        return null;
    }

    private static boolean launchFailure(Shell.Result r) {
        return r != null && r.code == -1 && r.out != null && r.out.startsWith("EXEC_ERROR");
    }

    private static String findRootId(String text) {
        if (text == null) return "";
        String[] lines = text.split("\\n");
        for (String line : lines) {
            String t = line.trim();
            if ("0".equals(t) || t.startsWith("uid=0(")) return "0";
        }
        return "";
    }

    private static Shell.Result execRemote(String[] argv, long timeoutMs, String stdin) {
        IShizukuService s = service;
        if (s == null) return new Shell.Result(-1, "EXEC_ERROR: Shizuku/Stellar service 不可用");
        IRemoteProcess process;
        try {
            process = s.newProcess(argv, null, null);
        } catch (Exception e) {
            lastInfo = "Shizuku/Stellar newProcess 失败: " + e.getMessage();
            return new Shell.Result(-1, "EXEC_ERROR: " + e.getMessage());
        }
        if (process == null) {
            return new Shell.Result(-1, "EXEC_ERROR: remote process is null");
        }

        final StringBuilder sb = new StringBuilder(8192);
        Thread outThread = drain(process, true, sb);
        Thread errThread = drain(process, false, sb);

        try {
            OutputStream os = new ParcelFileDescriptor.AutoCloseOutputStream(
                    process.getOutputStream());
            try {
                if (stdin != null) {
                    os.write(stdin.getBytes("UTF-8"));
                    os.flush();
                }
            } finally {
                os.close();
            }
        } catch (Exception ignored) {
        }

        boolean finished;
        try {
            finished = process.waitForTimeout(timeoutMs, TimeUnit.MILLISECONDS.name());
        } catch (Exception e) {
            finished = waitFallback(process, timeoutMs);
        }
        if (!finished) {
            try {
                process.destroy();
            } catch (Exception ignored) {
            }
            join(outThread, 1500L);
            join(errThread, 1500L);
            return new Shell.Result(-1, "TIMEOUT: 远程命令超过 " + timeoutMs + "ms\n" + snapshot(sb));
        }

        int code;
        try {
            code = process.exitValue();
        } catch (Exception e) {
            code = -1;
        }
        join(outThread, 2000L);
        join(errThread, 2000L);
        return new Shell.Result(code, snapshot(sb));
    }

    private static Thread drain(final IRemoteProcess process, final boolean stdout,
                                final StringBuilder sink) {
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                InputStream in = null;
                try {
                    ParcelFileDescriptor pfd = stdout ? process.getInputStream()
                            : process.getErrorStream();
                    if (pfd == null) return;
                    in = new ParcelFileDescriptor.AutoCloseInputStream(pfd);
                    BufferedReader reader = new BufferedReader(new InputStreamReader(in, "UTF-8"));
                    char[] buf = new char[4096];
                    int n;
                    int total = 0;
                    while ((n = reader.read(buf)) > 0) {
                        synchronized (sink) {
                            if (total < MAX_OUTPUT) {
                                int take = Math.min(n, MAX_OUTPUT - total);
                                sink.append(buf, 0, take);
                                total += take;
                            }
                        }
                    }
                } catch (Exception ignored) {
                } finally {
                    if (in != null) {
                        try {
                            in.close();
                        } catch (Exception ignored) {
                        }
                    }
                }
            }
        }, stdout ? "qingcheng-shizuku-out" : "qingcheng-shizuku-err");
        t.setDaemon(true);
        t.start();
        return t;
    }

    private static boolean waitFallback(final IRemoteProcess process, long timeoutMs) {
        final CountDownLatch latch = new CountDownLatch(1);
        Thread waiter = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    process.waitFor();
                } catch (Exception ignored) {
                } finally {
                    latch.countDown();
                }
            }
        }, "qingcheng-shizuku-wait");
        waiter.setDaemon(true);
        waiter.start();
        try {
            return latch.await(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private static void join(Thread t, long ms) {
        if (t == null) return;
        try {
            t.join(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static String snapshot(StringBuilder sb) {
        synchronized (sb) {
            return sb.toString();
        }
    }
}

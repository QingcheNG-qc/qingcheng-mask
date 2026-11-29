package com.qingcheng.mask;

import android.content.Context;
import android.content.Intent;
import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import android.os.IInterface;
import android.os.Parcel;
import android.os.ParcelFileDescriptor;
import android.os.RemoteException;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.lang.ref.WeakReference;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import moe.shizuku.server.IRemoteProcess;
import moe.shizuku.server.IShizukuApplication;
import moe.shizuku.server.IShizukuService;

/**
 * Minimal Shizuku / Stellar client. It only borrows a shell credential that an external privilege
 * tool has already elevated; it never grants Root by itself.
 *
 * 月虹 (Stellar) is not a plain Shizuku clone. It uses its own interface token, callback descriptor,
 * API version, parcelable wrapper and attach extras, although the remote-process wire layout stays
 * the same. v1.0.6 speaks both protocols and records why a binder could not be used. DF/DirtyFrag,
 * GhostKey CVE98260 and GhostLock hand off to KernelSU without a binder, so the direct su probe
 * below is the authoritative channel for those escalation methods.
 */
final class ShizukuBridge {

    private static final String SHIZUKU_SERVICE = "moe.shizuku.server.IShizukuService";
    private static final String STELLAR_SERVICE = "com.stellar.server.IStellarService";
    private static final String STELLAR_APPLICATION = "com.stellar.server.IStellarApplication";
    private static final String STELLAR_PROCESS = "com.stellar.server.IRemoteProcess";

    private static final String STELLAR_REQUEST_BINDER = "roro.stellar.intent.action.REQUEST_BINDER";
    private static final String SHIZUKU_REQUEST_BINDER =
            "moe.shizuku.manager.action.REQUEST_BINDER";
    private static final String SHIZUKU_MANAGER = "moe.shizuku.privileged.api";
    private static final String STELLAR_MANAGER = "roro.stellar.yuehong";
    private static final String STELLAR_AUTHORITY = "roro.stellar.yuehong.stellar";
    private static final String SHIZUKU_AUTHORITY = "roro.stellar.yuehong.shizuku";

    private static final String EXTRA_SHIZUKU_BINDER =
            "moe.shizuku.privileged.api.intent.extra.BINDER";
    private static final String EXTRA_STELLAR_BINDER =
            "roro.stellar.manager.intent.extra.BINDER";

    private static final int SHIZUKU_API_VERSION = 13;
    private static final int STELLAR_API_VERSION = 103;
    private static final int TRANSACT_ATTACH = 18;
    private static final int TRANSACT_NEW_PROCESS = 8;
    private static final int STELLAR_TRANSACT_ALLOWED = 112;
    private static final int PERMISSION_REQUEST_CODE = 0x5143;
    private static final long REQUEST_INTERVAL_MS = 30_000L;
    private static final int MAX_OUTPUT = 512 * 1024;
    private static final int MAX_LOG = 6000;

    private static final String[] SU_CANDIDATES = new String[]{
            "/system/bin/su", "/system/xbin/su", "/sbin/su", "/vendor/bin/su",
            "/odm/bin/su", "/product/bin/su", "/apex/com.android.virt/bin/su",
            "/debug_ramdisk/su", "/data/local/tmp/su", "/data/adb/su",
            "/data/adb/magisk/su", "/data/adb/ksu/bin/su", "/data/adb/ap/bin/su",
            "/data/adb/apatch/bin/su", "/data/adb/kernelpatch/su",
            "/data/local/tmp/ksu/bin/su", "/data/local/tmp/kernelpatch/su",
            "/data/local/tmp/magisk/su", "/data/local/tmp/apatch/su",
            "/data/local/tmp/yuehong/su", "/data/adb/yuehong/su",
            "/data/local/tmp/cve98260-app/su", "/data/local/tmp/ghostlock-app/su",
            "/su", "/system/su"
    };

    private static volatile IBinder binder;
    private static volatile IShizukuService service;
    private static volatile IBinder stellarService;
    private static volatile String kind = "";
    private static volatile int serverUid = -1;
    private static volatile boolean permissionGranted;
    private static volatile long lastPermissionRequestAt;
    private static volatile String lastInfo = "";
    private static volatile String detail = "";
    private static WeakReference<Context> appContext = new WeakReference<Context>(null);

    private static final IBinder.DeathRecipient DEATH = new IBinder.DeathRecipient() {
        @Override
        public void binderDied() {
            IBinder old = binder;
            if (old != null) {
                try {
                    old.unlinkToDeath(this, 0);
                } catch (Exception ignored) {
                }
            }
            binder = null;
            service = null;
            stellarService = null;
            serverUid = -1;
            permissionGranted = false;
            kind = "";
            lastInfo = "Shizuku/Stellar binder 已断开";
            log("binder died");
        }
    };

    private static final IShizukuApplication APPLICATION = new IShizukuApplication.Stub() {
        @Override
        public void bindApplication(Bundle data) {
            if (data == null) return;
            serverUid = data.getInt("moe.shizuku.privileged.api.intent.extra.SERVER_UID",
                    data.getInt("shizuku:attach-reply-uid", -1));
            permissionGranted = data.getBoolean(
                    "moe.shizuku.privileged.api.intent.extra.PERMISSION_GRANTED",
                    data.getBoolean("shizuku:attach-reply-permission-granted", false));
            log("shizuku reply uid=" + serverUid + ", granted=" + permissionGranted);
        }

        @Override
        public void dispatchRequestPermissionResult(int requestCode, Bundle data) {
            if (data == null) return;
            permissionGranted = data.getBoolean(
                    "moe.shizuku.privileged.api.intent.extra.ALLOWED",
                    data.getBoolean("shizuku:request-permission-reply-allowed", false));
            log("shizuku permission result=" + permissionGranted);
        }

        @Override
        public void showPermissionConfirmation(int requestCode, int uid, String label, int userId) {
            log("shizuku showPermissionConfirmation uid=" + uid);
        }
    };

    /** Callback used by Stellar's native (non-compat) attach transaction. */
    private static final class StellarApplicationCallback extends Binder implements IInterface {
        StellarApplicationCallback() {
            attachInterface(this, STELLAR_APPLICATION);
        }

        @Override
        public IBinder asBinder() {
            return this;
        }

        @Override
        protected boolean onTransact(int code, Parcel data, Parcel reply, int flags)
                throws RemoteException {
            if (code == INTERFACE_TRANSACTION) {
                reply.writeString(STELLAR_APPLICATION);
                return true;
            }
            if (data != null) data.enforceInterface(STELLAR_APPLICATION);
            if (code == 2) {
                Bundle bundle = readBundle(data);
                if (bundle != null) {
                    serverUid = bundle.getInt("stellar:attach-reply-uid",
                            bundle.getInt("shizuku:attach-reply-uid", -1));
                    permissionGranted = bundle.getBoolean(
                            "stellar:attach-reply-permission-granted",
                            bundle.getBoolean("shizuku:attach-reply-permission-granted", false));
                    int version = bundle.getInt("stellar:attach-reply-version",
                            bundle.getInt("shizuku:attach-reply-version", -1));
                    String secontext = bundle.getString("stellar:attach-reply-secontext");
                    log("stellar reply uid=" + serverUid + ", version=" + version
                            + ", granted=" + permissionGranted
                            + (secontext == null ? "" : ", ctx=" + secontext));
                }
                return true;
            }
            if (code == 3) {
                int requestCode = data == null ? -1 : data.readInt();
                Bundle bundle = readBundle(data);
                if (bundle != null) {
                    permissionGranted = bundle.getBoolean(
                            "stellar:request-permission-reply-allowed",
                            bundle.getBoolean("shizuku:request-permission-reply-allowed", false));
                }
                log("stellar permission result request=" + requestCode
                        + ", granted=" + permissionGranted);
                return true;
            }
            if (code == 4) {
                log("stellar callback disconnected");
                return true;
            }
            return super.onTransact(code, data, reply, flags);
        }
    }

    private static final IInterface STELLAR_APPLICATION_CALLBACK =
            new StellarApplicationCallback();

    private ShizukuBridge() {
    }

    static void init(Context context) {
        if (context == null) return;
        appContext = new WeakReference<Context>(context.getApplicationContext());
        nudge(context);
    }

    /** Silent discovery hint. Sending a broadcast never auto-grants anything. */
    static void nudge(Context context) {
        if (context == null) context = appContext.get();
        if (context == null) return;
        log("nudge managers");
        Intent intent = new Intent(STELLAR_REQUEST_BINDER).setPackage(STELLAR_MANAGER);
        intent.addFlags(Intent.FLAG_RECEIVER_FOREGROUND);
        try {
            context.sendBroadcast(intent);
        } catch (Exception e) {
            log("stellar nudge failed: " + e.getMessage());
        }
        intent = new Intent(SHIZUKU_REQUEST_BINDER).setPackage(SHIZUKU_MANAGER);
        try {
            context.sendBroadcast(intent);
        } catch (Exception e) {
            log("shizuku nudge failed: " + e.getMessage());
        }
        // 月虹/Shizuku manager providers are protected by INTERACT_ACROSS_USERS_FULL, so a
        // third-party client cannot call getBinder/getShizukuCompat itself. The binder must be
        // pushed to our exported com.qingcheng.mask.stellar/.shizuku providers by the manager
        // after the user grants Root to this package there. DF/DirtyFrag hand-off uses KernelSU
        // instead, which is detected through a direct su probe below; no binder is expected.
        log("waiting for manager to push binder to " + context.getPackageName());
    }

    private static IBinder unwrapBinder(Object value) {
        if (value instanceof com.stellar.api.BinderContainer) {
            return ((com.stellar.api.BinderContainer) value).e;
        }
        if (value instanceof moe.shizuku.api.BinderContainer) {
            return ((moe.shizuku.api.BinderContainer) value).binder;
        }
        return null;
    }

    static IBinder binder() {
        return binder;
    }

    static String kind() {
        return kind == null ? "" : kind;
    }

    static String lastInfo() {
        return lastInfo == null ? "" : lastInfo;
    }

    static String diagnostics() {
        String d = detail;
        return d == null ? "" : d;
    }

    static void log(String message) {
        if (message == null || message.isEmpty()) return;
        String old = detail == null ? "" : detail;
        String next = old + message + "\n";
        if (next.length() > MAX_LOG) next = next.substring(next.length() - MAX_LOG);
        detail = next;
    }

    static boolean isAvailable() {
        IBinder b = binder;
        if (b == null) return false;
        try {
            return b.pingBinder();
        } catch (Exception e) {
            return false;
        }
    }

    /** Called by ShizukuProvider when a compatible manager hands us its service binder. */
    static void onBinderReceived(IBinder received, String packageName, boolean stellar) {
        if (received == null || received == binder) return;
        try {
            if (!received.pingBinder()) {
                log("received dead binder");
                return;
            }
        } catch (Exception e) {
            log("received binder ping failed: " + e.getMessage());
            return;
        }
        IBinder old = binder;
        if (old != null && old != received) {
            try {
                old.unlinkToDeath(DEATH, 0);
            } catch (Exception ignored) {
            }
        }
        binder = received;
        service = null;
        stellarService = null;
        serverUid = -1;
        permissionGranted = false;
        try {
            received.linkToDeath(DEATH, 0);
        } catch (RemoteException ignored) {
        }
        String app = packageName == null ? "com.qingcheng.mask" : packageName;
        boolean attached;
        if (stellar) {
            stellarService = received;
            attached = attachStellar(received, app);
        } else {
            service = IShizukuService.Stub.asInterface(received);
            attached = attachShizuku(received, app);
        }
        if (attached) {
            kind = stellar ? "stellar" : "shizuku";
            lastInfo = (stellar ? "Stellar" : "Shizuku") + " binder 已连接";
        } else {
            // Do not overwrite the precise attach failure with a healthy-looking label.
            kind = "";
        }
        log(lastInfo + " from " + app);
        // A binder arriving after the first detection is the exact evidence the mode check
        // was waiting for. Re-detect instead of staying on "未安装" until the next resume.
        // A binder that failed to attach is not evidence; only a working bridge is.
        Context ctx = attached ? appContext.get() : null;
        if (ctx != null) RootSignalBus.onExternalEvidence(ctx);
    }

    private static boolean attachShizuku(IBinder remote, String packageName) {
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        boolean ok = false;
        try {
            data.writeInterfaceToken(SHIZUKU_SERVICE);
            data.writeStrongBinder(APPLICATION.asBinder());
            data.writeInt(1);
            Bundle extras = new Bundle();
            extras.putInt("shizuku:attach-api-version", SHIZUKU_API_VERSION);
            extras.putString("shizuku:attach-package-name", packageName);
            extras.putInt("moe.shizuku.privileged.api.intent.extra.API_VERSION",
                    SHIZUKU_API_VERSION);
            extras.putString("moe.shizuku.privileged.api.intent.extra.PACKAGE_NAME", packageName);
            extras.writeToParcel(data, 0);
            remote.transact(TRANSACT_ATTACH, data, reply, 0);
            reply.readException();
            ok = true;
            log("shizuku attach ok");
        } catch (Exception e) {
            lastInfo = "Shizuku attach 失败: " + e.getMessage();
            log(lastInfo);
        } finally {
            reply.recycle();
            data.recycle();
        }
        return ok;
    }

    private static boolean attachStellar(IBinder remote, String packageName) {
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        boolean ok = false;
        try {
            data.writeInterfaceToken(STELLAR_SERVICE);
            data.writeStrongBinder(STELLAR_APPLICATION_CALLBACK.asBinder());
            data.writeInt(1);
            Bundle extras = new Bundle();
            extras.putInt("stellar:attach-api-version", STELLAR_API_VERSION);
            extras.putString("stellar:attach-package-name", packageName);
            extras.writeToParcel(data, 0);
            remote.transact(TRANSACT_ATTACH, data, reply, 0);
            reply.readException();
            ok = true;
            log("stellar attach ok (api=" + STELLAR_API_VERSION + ")");
        } catch (Exception e) {
            lastInfo = "Stellar attach 失败: " + e.getMessage();
            log(lastInfo);
        } finally {
            reply.recycle();
            data.recycle();
        }
        return ok;
    }

    private static boolean ensurePermission(boolean request) {
        if (permissionGranted) return true;
        if (stellarService != null) {
            boolean allowed = stellarAllowed();
            if (allowed) {
                permissionGranted = true;
                return true;
            }
            // Stellar does not expose a third-party requestPermission() transaction. The real
            // id -u probe below is authoritative; continue so a shell with --allow-shell still
            // works even when the attach reply omits the permission boolean.
            log("stellar permission reply absent; relying on shell id -u probe");
            return true;
        }
        IShizukuService s = service;
        if (s == null) return false;
        try {
            if (s.checkSelfPermission()) {
                permissionGranted = true;
                return true;
            }
        } catch (Exception e) {
            lastInfo = "Shizuku 权限检查失败: " + e.getMessage();
            log(lastInfo);
            return false;
        }
        if (request) {
            long now = System.currentTimeMillis();
            if (now - lastPermissionRequestAt >= REQUEST_INTERVAL_MS) {
                lastPermissionRequestAt = now;
                try {
                    s.requestPermission(PERMISSION_REQUEST_CODE);
                    lastInfo = "已请求 Shizuku 授权";
                    log(lastInfo);
                } catch (Exception e) {
                    lastInfo = "Shizuku 请求授权失败: " + e.getMessage();
                    log(lastInfo);
                }
            }
        }
        return false;
    }

    /** transact 112 is a feature flag ("stellar" / "follow_stellar_startup"), not a per-app check. */
    private static boolean stellarAllowed() {
        IBinder remote = stellarService;
        if (remote == null) return false;
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(STELLAR_SERVICE);
            data.writeString("stellar");
            remote.transact(STELLAR_TRANSACT_ALLOWED, data, reply, 0);
            reply.readException();
            boolean allowed = reply.readInt() != 0;
            log("stellar feature 'stellar'=" + allowed);
            return allowed;
        } catch (Exception e) {
            log("stellar feature query failed: " + e.getMessage());
            return false;
        } finally {
            reply.recycle();
            data.recycle();
        }
    }

    /**
     * @return null when no elevated shell is available; otherwise the command result.
     */
    static Shell.Result run(String cmd, long timeoutMs) {
        // One deadline for every candidate: a hung su must not consume the caller's full timeout
        // several times over (direct su already has the same 50s global budget in Shell.java).
        final long deadline = System.currentTimeMillis() + timeoutMs;
        if (!isAvailable()) {
            // DF/DirtyFrag hands off to KernelSU and never creates a Shizuku/Stellar binder.
            // This is an expected state, not a Root failure; the direct su probe below is the
            // channel that matters for those escalation methods.
            lastInfo = "外部 Binder 未推送（DF/KSU/APatch 走直接 su），继续探测已授权 su";
            log(lastInfo);
            return null;
        }
        if (!ensurePermission(true)) {
            lastInfo = "Shizuku/Stellar 尚未授权给倾城";
            return null;
        }

        Shell.Result uid = execRemote(new String[]{"/system/bin/sh", "-c", "id -u"},
                Math.min(8000L, remaining(deadline)), null);
        if (launchFailure(uid)) {
            lastInfo = "远程进程创建失败: " + uid.out;
            log(lastInfo);
            return null;
        }
        String uidText = findRootId(uid.out);
        lastInfo = (stellarService != null ? "Stellar" : "Shizuku") + " shell id="
                + text(uid.out);
        log(lastInfo);
        if (uid.ok() && "0".equals(uidText)) {
            Shell.Result r = execRemote(new String[]{"/system/bin/sh", "-c", cmd}, remaining(deadline), null);
            if (remoteUsable(r)) {
                lastInfo += "; 直接 root shell";
                return r;
            }
            log("远程 root shell 返回无效结果，回退直接 su：" + text(r == null ? null : r.out));
        }

        for (String su : SU_CANDIDATES) {
            Shell.Result probe = execRemote(new String[]{su, "-c", "id -u"},
                    Math.min(8000L, remaining(deadline)), null);
            String probeId = findRootId(probe.out);
            log("su=" + su + " id=" + text(probe.out));
            if (probe.ok() && "0".equals(probeId)) {
                Shell.Result r = execRemote(new String[]{su, "-c", cmd}, remaining(deadline), null);
                if (remoteUsable(r)) {
                    lastInfo += "; su=" + su;
                    return r;
                }
                log("su=" + su + " 远程执行通道无效，继续探测其他候选");
            }
            if (launchFailure(probe) || text(probe.out).isEmpty()) {
                // Short stdin probe first: a candidate that is not a stdin-driven su must not
                // consume the caller's entire 600s deadline. The real command below keeps it.
                Shell.Result stdinProbe = execRemote(new String[]{su},
                        Math.min(8000L, remaining(deadline)),
                        "QC_UID=$(id -u 2>/dev/null)\n"
                                + "echo \"__QC_PROBE_UID=$QC_UID\"\nexit 0\n");
                if (!text(stdinProbe.out).contains("__QC_PROBE_UID=0")) continue;
                // Markers alone are not proof of elevation: a fake su shim could print them.
                // Demand the uid check inside the very shell that runs the command.
                String stdin = "QC_UID=$(id -u 2>/dev/null)\n"
                        + "if [ \"$QC_UID\" != 0 ]; then\n"
                        + "  echo \"__QC_NO_ROOT_UID=$QC_UID\"\n"
                        + "  exit 1\n"
                        + "fi\n"
                        + "echo '__QC_BEGIN__'\n( " + cmd + " )\n"
                        + "__QC_RC=$?\necho '__QC_END__'\n"
                        + "echo \"__QC_RC=$__QC_RC\"\nexit $__QC_RC\n";
                // Never clamp the caller's deadline here: a 600s flash through a
                // stdin-only su must not be killed at 8s mid-dd.
                if (remaining(deadline) <= 0) {
                    log("su=" + su + " 探测预算用尽，回退直接 su");
                    break;
                }
                Shell.Result viaStdin = execRemote(new String[]{su}, remaining(deadline), stdin);
                String stdinOut = text(viaStdin.out);
                int b = stdinOut.indexOf("__QC_BEGIN__");
                int e = stdinOut.indexOf("__QC_END__");
                int code = -1;
                boolean rcSeen = false;
                String marker = "__QC_RC=";
                // Only the wrapper's post-__QC_END__ line is authoritative; command output may
                // contain a decoy "__QC_RC=0" (e.g. cat of a module.prop).
                String tail = e >= 0 ? stdinOut.substring(e + "__QC_END__".length()) : "";
                for (String line : tail.split("\\n")) {
                    if (line.startsWith(marker)) {
                        try { code = Integer.parseInt(line.substring(marker.length()).trim()); }
                        catch (Exception ignored) { code = -1; }
                        rcSeen = true;
                        break;
                    }
                }
                // The wrapper exits with the command's real (often non-zero) code: do not gate
                // on viaStdin.ok(), but the in-shell uid probe must have proved root.
                boolean rootProven = !stdinOut.contains("__QC_NO_ROOT_UID=");
                if (rootProven && rcSeen && b >= 0 && e > b + "__QC_BEGIN__".length()) {
                    lastInfo += "; su=" + su + "(stdin)";
                    return new Shell.Result(code,
                            stdinOut.substring(b + "__QC_BEGIN__".length(), e).trim());
                }
            }
        }
        return null;
    }

    private static long remaining(long deadline) {
        return Math.max(0L, deadline - System.currentTimeMillis());
    }

    private static boolean launchFailure(Shell.Result r) {
        // Same two launch-failure markers as Shell.java: a short probe timeout is a failed
        // candidate too, otherwise stdin-only su never gets its stdin retry.
        if (r == null || r.code != -1 || r.out == null) return false;
        return r.out.startsWith("EXEC_ERROR") || r.out.startsWith("TIMEOUT");
    }

    /** A broken binder channel must fall through to direct su, never shadow it. */
    private static boolean remoteUsable(Shell.Result r) {
        if (r == null) return false;
        if (r.ok()) return true;
        String out = text(r.out);
        // Same rule as Shell.bridgeUsable(): a real shell exit code proves the command ran.
        // HideManager's exit 2 = "skipped" and RC=1 = "partial failure" are designed results,
        // not channel failures; falling back would erase their logs behind an EXEC_ERROR.
        if (r.code > 0 && !out.startsWith("EXEC_ERROR") && !out.startsWith("TIMEOUT")) return true;
        return out.contains("__QC_REBOOT_SENT__")
                && (out.startsWith("TIMEOUT") || out.contains("__QC_REBOOT_DONE_"));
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

    private static String text(String value) {
        return value == null ? "" : value.trim();
    }

    private static Bundle readBundle(Parcel parcel) {
        if (parcel == null || parcel.readInt() == 0) return null;
        return Bundle.CREATOR.createFromParcel(parcel);
    }

    private static Shell.Result execRemote(String[] argv, long timeoutMs, String stdin) {
        IRemoteProcess process = newRemoteProcess(argv);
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

    private static IRemoteProcess newRemoteProcess(String[] argv) {
        IBinder stellar = stellarService;
        if (stellar != null) {
            Parcel data = Parcel.obtain();
            Parcel reply = Parcel.obtain();
            try {
                data.writeInterfaceToken(STELLAR_SERVICE);
                data.writeStringArray(argv);
                data.writeStringArray(null);
                data.writeString(null);
                stellar.transact(TRANSACT_NEW_PROCESS, data, reply, 0);
                reply.readException();
                return IRemoteProcess.Stub.asInterface(reply.readStrongBinder(), STELLAR_PROCESS);
            } catch (Exception e) {
                lastInfo = "Stellar newProcess 失败: " + e.getMessage();
                log(lastInfo);
                return null;
            } finally {
                reply.recycle();
                data.recycle();
            }
        }
        IShizukuService s = service;
        if (s == null) return null;
        try {
            return s.newProcess(argv, null, null);
        } catch (Exception e) {
            lastInfo = "Shizuku newProcess 失败: " + e.getMessage();
            log(lastInfo);
            return null;
        }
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

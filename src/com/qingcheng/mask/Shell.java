package com.qingcheng.mask;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Root shell helper with a hard timeout that cannot block the calling thread.
 *
 * The su binary is discovered instead of assumed: a plain ProcessBuilder("su", ...) only finds a
 * binary that is on PATH. Magisk / KernelSU / APatch put su on PATH, but standalone escalation
 * tools frequently push it to /data/local/tmp/su or /data/adb/su. In that case every command used
 * to fail with EXEC_ERROR before the detection script ran, leaving the app stuck at "未安装".
 */
final class Shell {

    static final class Result {
        final int code;
        final String out;
        /** Diagnostic snapshot taken while the shell lock is held, so concurrent runs cannot mix it. */
        final String suExec;
        final String channel;
        final String attempt;
        final String permissionHint;
        final String bridgeKind;
        final String bridgeState;
        final String bridgeDetail;

        Result(int code, String out) {
            this(code, out, lastSu(), channel(), lastAttemptInfo(), lastPermissionHint(),
                    ShizukuBridge.kind(), ShizukuBridge.lastInfo(), ShizukuBridge.diagnostics());
        }

        Result(int code, String out, String suExec, String channel, String attempt,
               String permissionHint, String bridgeKind, String bridgeState,
               String bridgeDetail) {
            this.code = code;
            this.out = out;
            this.suExec = suExec == null ? "" : suExec;
            this.channel = channel == null ? "" : channel;
            this.attempt = attempt == null ? "" : attempt;
            this.permissionHint = permissionHint == null ? "" : permissionHint;
            this.bridgeKind = bridgeKind == null ? "" : bridgeKind;
            this.bridgeState = bridgeState == null ? "" : bridgeState;
            this.bridgeDetail = bridgeDetail == null ? "" : bridgeDetail;
        }

        boolean ok() {
            return code == 0;
        }
    }

    private static final int MAX_OUTPUT = 512 * 1024;

    /**
     * su locations used by Magisk / KernelSU / APatch and by external escalation tools.
     * 月虹 DF/DirtyFrag, GhostKey CVE98260 and GhostLock all stage su/ksud under
     * /data/local/tmp before handing off to KernelSU, so that prefix is a first-class candidate.
     */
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
            "/data/local/tmp/dfsu/su", "/data/local/tmp/dfroot/su",
            "/data/user_de/0/df.root/su",
            "/su", "/system/su"
    };

    private static volatile String workingSu;
    private static volatile boolean workingStdin;
    private static volatile long workingSuAt;
    private static volatile String lastAttempt;
    private static volatile String lastChannel;
    private static volatile String lastPermissionHint;

    private Shell() {
    }

    static Result run(String cmd) {
        return run(cmd, 25000L);
    }

    /** Run a command through a verified su session, trying every plausible su location. */
    static synchronized Result run(String cmd, long timeoutMs) {
        lastChannel = "";
        lastPermissionHint = "";
        // External tools such as 月虹 elevate a shell process, not our app UID. Borrow that shell
        // through the Shizuku/Stellar binder before falling back to a direct su binary.
        Result bridged = ShizukuBridge.run(cmd, timeoutMs);
        if (bridgeUsable(bridged)) {
            lastChannel = ShizukuBridge.lastInfo();
            lastAttempt = "shizuku: " + lastChannel + "\n";
            return diag(new Result(bridged.code, bridged.out));
        }
        lastAttempt = "binder: " + ShizukuBridge.lastInfo() + "\n"
                + ShizukuBridge.diagnostics() + "\n";

        Result cached = cachedRun(cmd, timeoutMs);
        if (cached != null) return cached;

        Result last = null;
        List<String> launchFailures = new ArrayList<>();
        StringBuilder attempts = new StringBuilder();
        String tmpEaccesHint = "普通应用不能执行 /data/local/tmp 下的 su（SELinux EACCES 13）；"
                + "v1.0.10 的 KSU 资产已信任倾城证书，请在 DF/GhostLock 里选择倾城面具"
                + "（com.qingcheng.mask）为 SU 管理器；"
                + "若使用月虹 shell 通道，则在月虹里把 Stellar/Shizuku 权限授权给倾城。";
        // A su waiting on a grant prompt can burn its whole timeout. Keep probes short and the
        // global budget bounded so one hung binary cannot starve the remaining candidates.
        long probeDeadline = System.currentTimeMillis() + 50000L;
        for (String su : suCandidates()) {
            long remaining = probeDeadline - System.currentTimeMillis();
            if (remaining <= 0) {
                attempts.append("su 探测预算已用尽，部分候选未检测\n");
                break;
            }
            Result probe = exec(new String[]{su, "-c", "id -u"}, null,
                    Math.min(2500L, remaining), null);
            String out = probe.out == null ? "" : probe.out.trim();
            attempts.append(su).append(" -> ").append(probe.code).append(":")
                    .append(out.length() > 60 ? out.substring(0, 60) : out).append('\n');
            // A su binary may print a banner before the uid; scan every line, not just line one.
            if (uidOk(probe)) {
                lastAttempt += attempts.toString();
                workingSu = su;
                workingStdin = false;
                workingSuAt = System.currentTimeMillis();
                return diag(exec(new String[]{su, "-c", cmd}, null, timeoutMs, null));
            }
            // DF/GhostLock stage su/ksud in /data/local/tmp. untrusted_app cannot execute
            // shell_data_file, so EACCES there is definitive; a stdin retry cannot help.
            boolean tmpEacces = su.startsWith("/data/local/tmp/")
                    && probe.out != null && probe.out.contains("Permission denied");
            if (tmpEacces) {
                lastPermissionHint = tmpEaccesHint;
                if (last == null) last = probe;
                continue;
            }
            if (launchFailure(probe)) {
                launchFailures.add(su);
                last = probe;
            }
        }
        lastAttempt += attempts.toString();
        if (lastPermissionHint != null && !lastPermissionHint.isEmpty()) {
            lastAttempt += lastPermissionHint + "\n";
        }

        // Some standalone su builds ignore -c and read commands from stdin instead. Only try
        // binaries that failed to launch or timed out with -c (a refused grant needs no retry).
        for (String su : launchFailures) {
            // Verify the stdin channel with a SHORT probe first. The real command then gets
            // the caller's full budget (a 600s partition flash must never be killed at 10s),
            // but a candidate that is not actually a stdin-only su cannot burn 600s per try.
            Result quick = viaStdin(su, "id -u", Math.min(timeoutMs, 8000L));
            if (!uidOk(quick)) continue;
            Result r = viaStdin(su, cmd, timeoutMs);
            if (stdinOk(r)) {
                workingSu = su;
                workingStdin = true;
                workingSuAt = System.currentTimeMillis();
                return diag(stdinPayload(r));
            }
        }

        // Nothing verified. Return the last launch error so RootManager can log why detection
        // failed (missing su vs. su present but grant refused).
        if (last != null) return diag(last);
        return diag(exec(new String[]{"su", "-c", cmd}, null, timeoutMs, null));
    }

    /** Re-use a cached su only after a fresh uid probe; never trust a stale grant or stdin suffix. */
    private static Result cachedRun(String cmd, long timeoutMs) {
        String cached = workingSu;
        if (cached == null || cached.isEmpty()
                || System.currentTimeMillis() - workingSuAt >= 120000L) return null;
        Result verify = workingStdin
                ? viaStdin(cached, "id -u", Math.min(timeoutMs, 10000L))
                : exec(new String[]{cached, "-c", "id -u"}, null,
                        Math.min(timeoutMs, 12000L), null);
        if (!uidOk(verify)) {
            clearWorkingSu();
            return null;
        }
        if (workingStdin) {
            Result r = viaStdin(cached, cmd, timeoutMs);
            if (stdinOk(r)) return diag(stdinPayload(r));
        } else {
            Result r = exec(new String[]{cached, "-c", cmd}, null, timeoutMs, null);
            if (!launchFailure(r)) return diag(r);
        }
        clearWorkingSu();
        return null;
    }

    private static void clearWorkingSu() {
        workingSu = null;
        workingStdin = false;
        workingSuAt = 0L;
    }

    /** Snapshot diagnostics while the static state is still owned by this run. */
    private static Result diag(Result base) {
        return new Result(base.code, base.out, lastSu(), channel(), lastAttemptInfo(),
                lastPermissionHint(), ShizukuBridge.kind(), ShizukuBridge.lastInfo(),
                ShizukuBridge.diagnostics());
    }

    static boolean uidOk(Result r) {
        // A TIMEOUT or EXEC_ERROR result may carry a partial `uid=0` line; without a complete,
        // successful shell run that line is not evidence of a usable Root session.
        if (r == null || r.out == null || !r.ok()) return false;
        String head = r.out.trim();
        if (head.startsWith("TIMEOUT") || head.startsWith("EXEC_ERROR")) return false;
        String[] lines = r.out.split("\\n");
        for (String line : lines) {
            String t = line.trim();
            if ("0".equals(t) || t.startsWith("uid=0(")) return true;
        }
        return false;
    }

    private static boolean stdinOk(Result r) {
        return r != null && r.out != null && r.out.contains("__QC_BEGIN__")
                && r.out.contains("__QC_END__");
    }

    private static Result stdinPayload(Result r) {
        int b = r.out.indexOf("__QC_BEGIN__") + "__QC_BEGIN__".length();
        int e = r.out.indexOf("__QC_END__");
        if (b > e) return new Result(-1, "stdin 输出缺少结束标记");
        // The wrapper emits __QC_RC= only AFTER __QC_END__. Command output (e.g. cat of a
        // module.prop) may contain the same text, so never read a marker from the payload.
        int code = -1;
        String marker = "__QC_RC=";
        String tail = r.out.substring(e + "__QC_END__".length());
        for (String line : tail.split("\\n")) {
            if (line.startsWith(marker)) {
                try {
                    code = Integer.parseInt(line.substring(marker.length()).trim());
                } catch (Exception ignored) {
                    code = -1;
                }
                break;
            }
        }
        return new Result(code, r.out.substring(b, e).trim());
    }

    private static Result viaStdin(String su, String cmd, long timeoutMs) {
        // Subshell keeps a script's internal `exit` from killing the wrapper before __QC_END__.
        String wrapped = "echo '__QC_BEGIN__'\n( " + cmd + " )\n"
                + "__QC_RC=$?\n"
                + "echo '__QC_END__'\n"
                + "echo \"__QC_RC=$__QC_RC\"\n"
                + "exit $__QC_RC\n";
        return exec(new String[]{su}, null, timeoutMs, wrapped);
    }

    /** The channel that actually worked, for diagnostics in the Root panel. */
    static String lastSu() {
        String channel = lastChannel;
        if (channel != null && !channel.isEmpty()) return channel;
        String s = workingSu;
        if (s == null || s.isEmpty()) return "su(PATH)";
        return workingStdin ? s + " (stdin)" : s;
    }

    /** Non-empty only when Root came from an external Shizuku/Stellar shell. */
    static String channel() {
        String s = lastChannel;
        return s == null ? "" : s;
    }

    static String lastAttemptInfo() {
        String s = lastAttempt;
        return s == null ? "" : s;
    }

    /** Clear guidance when DF/GhostLock staged su cannot be executed by an untrusted_app. */
    static String lastPermissionHint() {
        String s = lastPermissionHint;
        return s == null ? "" : s;
    }

    /** Call after the user changes Root state so a stale cached path is not reused. */
    static synchronized void resetSu() {
        clearWorkingSu();
        lastAttempt = "";
        lastChannel = "";
        lastPermissionHint = "";
    }

    private static boolean launchFailure(Result r) {
        if (r == null || r.code != -1 || r.out == null) return false;
        return r.out.startsWith("EXEC_ERROR") || r.out.startsWith("TIMEOUT");
    }

    /** Never let a half-dead binder channel shadow a working direct su binary. */
    private static boolean bridgeUsable(Result r) {
        if (r == null) return false;
        if (r.ok()) return true;
        String out = r.out == null ? "" : r.out;
        // A real shell exit code -- including DESIGNED non-zero codes such as
        // exit 2 = "nothing to do / skipped" and RC=1 = "partial failure" --
        // proves the command actually ran on the bridge. Keep its log and code
        // instead of falling back to a direct su attempt that reports
        // EXEC_ERROR and erases the real diagnosis.
        if (r.code > 0 && !out.startsWith("EXEC_ERROR") && !out.startsWith("TIMEOUT")) return true;
        return out.contains("__QC_REBOOT_SENT__")
                && (out.startsWith("TIMEOUT") || out.contains("__QC_REBOOT_DONE_"));
    }

    /** PATH lookup first, then concrete locations that actually exist on this device. */
    private static List<String> suCandidates() {
        List<String> out = new ArrayList<>();
        String pref = workingSu;
        if (pref != null && !out.contains(pref)) out.add(pref);
        Result r = exec(new String[]{"sh", "-c", "command -v su 2>/dev/null"}, null, 4000L, null);
        String p = firstLine(r.out);
        if (p != null && p.startsWith("/") && !out.contains(p)) out.add(p);
        for (String c : SU_CANDIDATES) {
            if (!out.contains(c) && new File(c).exists()) out.add(c);
        }
        if (out.isEmpty()) out.add("su"); // last resort: dynamic linker PATH search
        return out;
    }

    /** Execute an argv directly with an explicit working directory, no root wrapper. */
    static Result execAt(String[] command, File dir, long timeoutMs) {
        return exec(command, dir, timeoutMs, null);
    }

    static Result runNoRoot(String cmd) {
        return runNoRoot(cmd, 10000L);
    }

    static Result runNoRoot(String cmd, long timeoutMs) {
        return exec(new String[]{"sh", "-c", cmd}, null, timeoutMs, null);
    }

    static String quote(String value) {
        if (value == null) return "''";
        return "'" + value.replace("'", "'\\''") + "'";
    }

    /** Process.isAlive()/destroyForcibly() are API 26+ but minSdk is 24. */
    static boolean alive(Process p) {
        if (android.os.Build.VERSION.SDK_INT >= 26) return p.isAlive();
        try {
            p.exitValue();
            return false;
        } catch (IllegalThreadStateException e) {
            return true;
        }
    }

    static void kill(Process p) {
        if (android.os.Build.VERSION.SDK_INT >= 26) p.destroyForcibly();
        else p.destroy();
    }

    private static Result exec(String[] command, File dir, long timeoutMs, String stdinCmd) {
        Process p = null;
        Thread reader = null;
        Thread waiter = null;
        final CountDownLatch exited = new CountDownLatch(1);
        final CountDownLatch readDone = new CountDownLatch(1);
        final AtomicInteger code = new AtomicInteger(-1);
        final StringBuilder sb = new StringBuilder(8192);
        try {
            ProcessBuilder pb = new ProcessBuilder(command).redirectErrorStream(true);
            if (dir != null && dir.isDirectory()) pb.directory(dir);
            p = pb.start();
            try {
                if (stdinCmd != null) {
                    OutputStream os = p.getOutputStream();
                    os.write(stdinCmd.getBytes("UTF-8"));
                    os.flush();
                    os.close();
                } else {
                    p.getOutputStream().close();
                }
            } catch (Exception ignored) {
            }

            final InputStream pipe = p.getInputStream();
            reader = new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        BufferedReader br = new BufferedReader(new InputStreamReader(pipe, "UTF-8"));
                        char[] buf = new char[4096];
                        int n;
                        int total = 0;
                        while ((n = br.read(buf)) > 0) {
                            synchronized (sb) {
                                if (total < MAX_OUTPUT) {
                                    int take = Math.min(n, MAX_OUTPUT - total);
                                    sb.append(buf, 0, take);
                                    total += take;
                                }
                            }
                        }
                        br.close();
                    } catch (Exception ignored) {
                        // Stream may be closed by the timeout path; partial output is still useful.
                    } finally {
                        readDone.countDown();
                    }
                }
            }, "qingcheng-shell-reader");
            reader.setDaemon(true);
            reader.start();

            final Process fp = p;
            waiter = new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        code.set(fp.waitFor());
                    } catch (Exception ignored) {
                    } finally {
                        exited.countDown();
                    }
                }
            }, "qingcheng-shell-wait");
            waiter.setDaemon(true);
            waiter.start();

            if (!exited.await(timeoutMs, TimeUnit.MILLISECONDS)) {
                kill(fp);
                try {
                    pipe.close();
                } catch (Exception ignored) {
                }
                await(readDone, 2000L);
                return new Result(-1, "TIMEOUT: 命令超过 " + timeoutMs
                        + "ms 未结束\n" + snapshot(sb));
            }
            // The process can exit while the reader still holds the tail. RootManager needs the
            // trailing @@END marker, so wait for EOF instead of a short fixed thread join.
            await(readDone, 4000L);
            return new Result(code.get(), snapshot(sb));
        } catch (Exception e) {
            return new Result(-1, "EXEC_ERROR: " + e.getMessage() + "\n" + snapshot(sb));
        } finally {
            if (p != null && alive(p)) kill(p);
            if (waiter != null) waiter.interrupt();
            if (reader != null) reader.interrupt();
        }
    }

    /** First non-empty diagnostic line; package-visible for device kernel reads. */
    static String firstLine(String s) {
        if (s == null) return "";
        String[] lines = s.split("\\n");
        for (String line : lines) {
            String t = line.trim();
            if (!t.isEmpty()) return t;
        }
        return "";
    }

    private static void await(CountDownLatch latch, long ms) {
        try {
            latch.await(ms, TimeUnit.MILLISECONDS);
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

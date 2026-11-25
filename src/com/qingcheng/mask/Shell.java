package com.qingcheng.mask;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Minimal root shell helper with a hard timeout that cannot block the calling thread. */
final class Shell {

    static final class Result {
        final int code;
        final String out;

        Result(int code, String out) {
            this.code = code;
            this.out = out;
        }

        boolean ok() {
            return code == 0;
        }
    }

    private static final int MAX_OUTPUT = 512 * 1024;

    private Shell() {
    }

    static Result run(String cmd) {
        return run(cmd, 25000L);
    }

    static Result run(String cmd, long timeoutMs) {
        return exec(new String[]{"su", "-c", cmd}, timeoutMs);
    }

    /** Execute an argv directly with an explicit working directory, no root wrapper. */
    static Result execAt(String[] command, File dir, long timeoutMs) {
        return exec(command, dir, timeoutMs);
    }

    static Result runNoRoot(String cmd) {
        return runNoRoot(cmd, 10000L);
    }

    static Result runNoRoot(String cmd, long timeoutMs) {
        return exec(new String[]{"sh", "-c", cmd}, timeoutMs);
    }

    static boolean hasRoot() {
        Result r = run("id -u", 12000L);
        return r.ok() && "0".equals(r.out.trim());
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

    private static Result exec(String[] command, long timeoutMs) {
        return exec(command, null, timeoutMs);
    }

    private static Result exec(final String[] command, File dir, long timeoutMs) {
        Process p = null;
        Thread reader = null;
        Thread waiter = null;
        final CountDownLatch exited = new CountDownLatch(1);
        final AtomicInteger code = new AtomicInteger(-1);
        final StringBuilder sb = new StringBuilder(8192);
        try {
            ProcessBuilder pb = new ProcessBuilder(command).redirectErrorStream(true);
            if (dir != null && dir.isDirectory()) pb.directory(dir);
            p = pb.start();
            try {
                p.getOutputStream().close();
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
                join(reader, 1500L);
                return new Result(-1, "TIMEOUT: 命令超过 " + timeoutMs
                        + "ms 未结束\n" + snapshot(sb));
            }
            join(reader, 2000L);
            return new Result(code.get(), snapshot(sb));
        } catch (Exception e) {
            return new Result(-1, "EXEC_ERROR: " + e.getMessage() + "\n" + snapshot(sb));
        } finally {
            if (p != null && alive(p)) kill(p);
            if (waiter != null) waiter.interrupt();
            if (reader != null) reader.interrupt();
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

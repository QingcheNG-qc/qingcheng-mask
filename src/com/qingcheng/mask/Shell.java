package com.qingcheng.mask;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.concurrent.atomic.AtomicBoolean;

/** Minimal, timeout-safe root shell helper. */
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

    private static Result exec(String[] command, File dir, long timeoutMs) {
        Process p = null;
        Thread watchdog = null;
        BufferedReader reader = null;
        final AtomicBoolean done = new AtomicBoolean(false);
        final StringBuilder sb = new StringBuilder(8192);
        try {
            ProcessBuilder pb = new ProcessBuilder(command).redirectErrorStream(true);
            if (dir != null && dir.isDirectory()) pb.directory(dir);
            p = pb.start();
            try {
                p.getOutputStream().close();
            } catch (Exception ignored) {
            }

            final Process fp = p;
            final InputStream[] pipe = new InputStream[1];
            pipe[0] = p.getInputStream();
            watchdog = new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        Thread.sleep(timeoutMs);
                    } catch (InterruptedException ignored) {
                        return;
                    }
                    if (done.get()) return;
                    if (alive(fp)) fp.destroy();
                    try {
                        Thread.sleep(1500L);
                    } catch (InterruptedException ignored) {
                        return;
                    }
                    if (done.get()) return;
                    if (alive(fp)) kill(fp);
                    try {
                        pipe[0].close();
                    } catch (Exception ignored) {
                    }
                }
            });
            watchdog.setDaemon(true);
            watchdog.start();

            reader = new BufferedReader(new InputStreamReader(pipe[0], "UTF-8"));
            char[] buf = new char[4096];
            int n;
            int total = 0;
            while ((n = reader.read(buf)) > 0) {
                if (total < 512 * 1024) {
                    sb.append(buf, 0, n);
                    total += n;
                }
            }
            int code = p.waitFor();
            done.set(true);
            return new Result(code, sb.toString());
        } catch (Exception e) {
            return new Result(-1, "EXEC_ERROR: " + e.getMessage() + "\n" + sb);
        } finally {
            done.set(true);
            if (watchdog != null) watchdog.interrupt();
            if (reader != null) {
                try {
                    reader.close();
                } catch (Exception ignored) {
                }
            }
            if (p != null && alive(p)) kill(p);
        }
    }
}

package com.qingcheng.mask;

import android.content.Context;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Tiny rotating operation log, visible in Settings. */
final class LogStore {

    private static final long MAX_BYTES = 180 * 1024L;
    private static volatile String writeError = "";

    private LogStore() {
    }

    /** Rotation must either succeed or truncate: never grow the log without bound. */
    private static void rotateOrTruncate(File f, File old) {
        if (old.exists() && !old.delete()) {
            truncate(f);
            return;
        }
        if (!f.renameTo(old)) truncate(f);
    }

    private static void truncate(File f) {
        FileOutputStream out = null;
        try {
            out = new FileOutputStream(f);
            out.write("日志轮转失败，已截断以避免无限增长\n".getBytes("UTF-8"));
        } catch (Exception ignored) {
        } finally {
            if (out != null) {
                try {
                    out.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    static synchronized void add(Context c, String line) {
        File f = new File(c.getFilesDir(), "qingcheng.log");
        try {
            if (f.length() > MAX_BYTES) {
                rotateOrTruncate(f, new File(c.getFilesDir(), "qingcheng.old.log"));
            }
            String time = new SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(new Date());
            String text = time + "  " + line + "\n";
            FileOutputStream out = new FileOutputStream(f, true);
            try {
                out.write(text.getBytes("UTF-8"));
                out.flush();
                writeError = "";
            } finally {
                out.close();
            }
        } catch (Exception e) {
            writeError = "日志写入失败：" + e.getMessage();
        }
    }

    static synchronized String read(Context c) {
        // A historic write error is a warning, never a replacement for the whole log.
        String err = writeError;
        String warning = err.isEmpty() ? "" : "\n\n" + err;
        File f = new File(c.getFilesDir(), "qingcheng.log");
        if (!f.exists()) return "暂无操作日志。" + warning;
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] data = new byte[(int) f.length()];
            int off = 0;
            int n;
            while (off < data.length && (n = in.read(data, off, data.length - off)) > 0) off += n;
            String s = new String(data, 0, off, "UTF-8");
            return (s.length() == 0 ? "暂无操作日志。" : s) + warning;
        } catch (Exception e) {
            return "读取日志失败：" + e.getMessage() + warning;
        }
    }

    static synchronized void clear(Context c) {
        new File(c.getFilesDir(), "qingcheng.log").delete();
        new File(c.getFilesDir(), "qingcheng.old.log").delete();
    }
}

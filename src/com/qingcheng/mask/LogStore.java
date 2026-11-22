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

    private LogStore() {
    }

    static synchronized void add(Context c, String line) {
        File f = new File(c.getFilesDir(), "qingcheng.log");
        try {
            if (f.length() > MAX_BYTES) {
                File old = new File(c.getFilesDir(), "qingcheng.old.log");
                if (old.exists()) old.delete();
                f.renameTo(old);
            }
            String time = new SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(new Date());
            String text = time + "  " + line + "\n";
            FileOutputStream out = new FileOutputStream(f, true);
            out.write(text.getBytes("UTF-8"));
            out.flush();
            out.close();
        } catch (Exception ignored) {
        }
    }

    static String read(Context c) {
        File f = new File(c.getFilesDir(), "qingcheng.log");
        if (!f.exists()) return "暂无操作日志。";
        try {
            FileInputStream in = new FileInputStream(f);
            byte[] data = new byte[(int) f.length()];
            int off = 0;
            int n;
            while (off < data.length && (n = in.read(data, off, data.length - off)) > 0) off += n;
            in.close();
            String s = new String(data, 0, off, "UTF-8");
            return s.length() == 0 ? "暂无操作日志。" : s;
        } catch (Exception e) {
            return "读取日志失败：" + e.getMessage();
        }
    }

    static void clear(Context c) {
        new File(c.getFilesDir(), "qingcheng.log").delete();
        new File(c.getFilesDir(), "qingcheng.old.log").delete();
    }
}

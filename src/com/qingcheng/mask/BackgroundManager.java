package com.qingcheng.mask;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

/** User-supplied app background, kept in app-private storage and never uploaded. */
final class BackgroundManager {

    private static final String PREFS = "qingcheng_background";
    private static final String KEY_CUSTOM = "custom_enabled";
    private static final String FILE_NAME = "custom_background.img";
    private static final long MAX_BYTES = 12L * 1024 * 1024;
    private static final int MAX_DIMENSION = 8192;

    private static Bitmap cachedBitmap;
    private static String cachedPath;
    private static long cachedModified;

    private BackgroundManager() {
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static File file(Context c) {
        return new File(c.getFilesDir(), FILE_NAME);
    }

    static boolean enabled(Context c) {
        return prefs(c).getBoolean(KEY_CUSTOM, false) && file(c).isFile();
    }

    /**
     * Copy the picked image into app-private storage. The old background is replaced only after the
     * new file is fully written and proven decodable, so a cancelled/failed pick cannot blank the UI.
     */
    static boolean save(Context c, InputStream in) {
        if (in == null) return false;
        File target = file(c);
        File tmp = new File(target.getParentFile(), FILE_NAME + ".tmp." + System.currentTimeMillis());
        FileOutputStream out = null;
        try {
            out = new FileOutputStream(tmp);
            byte[] buf = new byte[8192];
            long total = 0;
            int n;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > MAX_BYTES) return false;
                out.write(buf, 0, n);
            }
            out.flush();
            out.close();
            out = null;
            BitmapFactory.Options probe = new BitmapFactory.Options();
            probe.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(tmp.getPath(), probe);
            if (probe.outWidth <= 0 || probe.outHeight <= 0
                    || probe.outWidth > MAX_DIMENSION || probe.outHeight > MAX_DIMENSION) return false;
            if (!tmp.renameTo(target)) return false;
            prefs(c).edit().putBoolean(KEY_CUSTOM, true).commit();
            invalidate();
            return true;
        } catch (Exception e) {
            return false;
        } finally {
            if (out != null) {
                try { out.close(); } catch (Exception ignored) { }
            }
            tmp.delete();
        }
    }

    static void clear(Context c) {
        prefs(c).edit().putBoolean(KEY_CUSTOM, false).commit();
        File f = file(c);
        if (f.exists() && !f.delete()) f.deleteOnExit();
        invalidate();
    }

    static void invalidate() {
        cachedBitmap = null;
        cachedPath = null;
        cachedModified = 0L;
    }

    /** Return a screen-sized decode; the raw gallery image is never kept in memory. */
    static Bitmap bitmap(Context c) {
        if (!enabled(c)) return null;
        File f = file(c);
        String path = f.getAbsolutePath();
        long modified = f.lastModified();
        if (cachedBitmap != null && path.equals(cachedPath) && modified == cachedModified) {
            return cachedBitmap;
        }
        BitmapFactory.Options probe = new BitmapFactory.Options();
        probe.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(path, probe);
        if (probe.outWidth <= 0 || probe.outHeight <= 0) return null;
        int target = Math.max(c.getResources().getDisplayMetrics().widthPixels,
                c.getResources().getDisplayMetrics().heightPixels);
        int sample = 1;
        while (Math.max(probe.outWidth, probe.outHeight) / sample > target && sample < 8) {
            sample *= 2;
        }
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sample;
        opts.inPreferredConfig = Bitmap.Config.RGB_565;
        Bitmap decoded = BitmapFactory.decodeFile(path, opts);
        if (decoded == null) return null;
        if (cachedBitmap != null) cachedBitmap.recycle();
        cachedBitmap = decoded;
        cachedPath = path;
        cachedModified = modified;
        return decoded;
    }
}

package com.qingcheng.mask;

import android.content.Context;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/** Cloud module repository (Gitee release assets) with direct install support. */
final class CloudManager {

    static final String PREF_CLOUD_BASE = "cloud_base";
    static final String DEFAULT_BASE = "https://gitee.com/z20121226/zzh/releases/download/v2.0/";

    interface Progress {
        void progress(String message);
    }

    static final class FileDef {
        final String title;
        final String file;
        final String desc;
        final String tag;

        FileDef(String title, String file, String desc, String tag) {
            this.title = title;
            this.file = file;
            this.desc = desc;
            this.tag = tag;
        }
    }

    static final FileDef[] FILES = new FileDef[]{
            new FileDef("Zygisk Next", "temp_1_zygisk.zip",
                    "独立 Zygisk 注入框架；隐藏模块的前置", "Zygisk"),
            new FileDef("HMA-OSS", "temp_2_hma.zip",
                    "应用列表隔离后端，内置 20 个检测软件配置", "隐藏"),
            new FileDef("Zygisk - FuseHide", "temp_3_fusehide.zip",
                    "按 UID 隐藏 /sdcard 路径，MediaProvider 级隐藏", "隐藏"),
            new FileDef("TrickyStore++", "perm_3_ts.zip",
                    "A 模式 target 列表，处理完整性认证", "认证"),
            new FileDef("隐藏 BL / KeyMint", "perm_4_keymint.zip",
                    "启动状态与密钥状态伪装，修正 BL 异常属性", "认证"),
            new FileDef("腾讯游戏清理", "clean_game.zip",
                    "清理环境标记与随机设备信息，适用于游戏检测", "工具"),
            new FileDef("永久 Zygisk", "perm_1_zygisk.zip",
                    "永久隐藏链路的 Zygisk 组件", "Zygisk"),
            new FileDef("永久 HMA-OSS", "perm_2_hma.zip",
                    "永久隐藏链路的应用列表隔离组件", "隐藏"),
            new FileDef("WebUI X v608", "webui_x608.zip",
                    "KSU / Magisk 模块 WebUI 管理器；按模块 ZIP 安装后在管理器内打开", "工具")
    };

    private CloudManager() {
    }

    static String base(Context c) {
        String b = StealthManager.prefs(c).getString(PREF_CLOUD_BASE, DEFAULT_BASE);
        if (b == null || b.trim().isEmpty()) b = DEFAULT_BASE;
        if (!b.endsWith("/")) b = b + "/";
        return b;
    }

    static void setBase(Context c, String base) {
        StealthManager.prefs(c).edit().putString(PREF_CLOUD_BASE, base == null ? "" : base.trim()).apply();
    }

    static String url(Context c, String file) {
        return base(c) + file;
    }

    static File download(Context c, FileDef def, Progress progress) throws Exception {
        File out = new File(c.getCacheDir(), "cloud_" + def.file);
        if (out.exists()) out.delete();
        final long MAX_BYTES = 100L * 1024 * 1024;
        boolean ok = false;
        HttpURLConnection conn = null;
        InputStream in = null;
        FileOutputStream fos = null;
        try {
            URL u = new URL(url(c, def.file));
            conn = (HttpURLConnection) u.openConnection();
            conn.setConnectTimeout(20000);
            conn.setReadTimeout(60000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", "QingchengManager/1.0");
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new Exception("下载失败，HTTP " + code);
            }
            long total = conn.getContentLength();
            in = conn.getInputStream();
            fos = new FileOutputStream(out);
            byte[] buf = new byte[16384];
            long got = 0;
            int last = -1;
            int n;
            while ((n = in.read(buf)) > 0) {
                fos.write(buf, 0, n);
                got += n;
                if (got > MAX_BYTES) throw new Exception("下载结果超过 100 MB 上限，已中止");
                if (total > 0) {
                    int pct = (int) (got * 100 / total);
                    if (pct / 5 != last / 5) {
                        last = pct;
                        if (progress != null) progress.progress("下载中 " + pct + "%");
                    }
                } else if (progress != null) {
                    progress.progress("下载中 " + (got / 1024) + " KB");
                }
            }
            fos.flush();
            if (out.length() < 4096) throw new Exception("下载结果过小，可能不是有效模块");
            byte[] magic = new byte[4];
            try (java.io.FileInputStream check = new java.io.FileInputStream(out)) {
                int m = check.read(magic);
                if (m < 4 || magic[0] != 'P' || magic[1] != 'K') {
                    throw new Exception("下载结果不是 ZIP，可能被云端拦截");
                }
            }
            ok = true;
            return out;
        } finally {
            try {
                if (fos != null) fos.close();
            } catch (Exception ignored) {
            }
            try {
                if (in != null) in.close();
            } catch (Exception ignored) {
            }
            if (conn != null) conn.disconnect();
            if (!ok) out.delete(); // never leave a partial/verification-failed ZIP behind
        }
    }
}

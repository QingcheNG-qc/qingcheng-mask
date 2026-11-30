package com.qingcheng.mask;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * KSU-style module updates driven by the optional {@code updateJson} field in module.prop.
 *
 * The JSON shape intentionally matches KernelSU's manager: {@code version}, {@code versionCode},
 * {@code zipUrl} and {@code changelog}. A root module ZIP executes arbitrary scripts, so this
 * implementation keeps KSU's version gate but adds an explicit HTTPS/code-host boundary and an
 * optional SHA-256 from the same JSON. Unknown hosts are refused instead of being silently trusted.
 */
final class ModuleUpdateManager {

    static final String PREF_AUTO_CHECK = "module_update_auto_check";
    static final String PREF_LAST_CHECK = "module_update_last_check_ms";

    private static final long MAX_JSON = 256L * 1024;
    private static final long MAX_ZIP = 100L * 1024 * 1024;
    private static final Pattern SAFE_ID = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9._-]*$");
    private static final Pattern HEX64 = Pattern.compile("^[0-9a-fA-F]{64}$");

    interface Progress {
        void onProgress(String message);
    }

    static final class Update {
        final ModuleInfo module;
        final String version;
        final int versionCode;
        final String zipUrl;
        final String changelog;
        final String sha256;

        Update(ModuleInfo module, String version, int versionCode, String zipUrl,
               String changelog, String sha256) {
            this.module = module;
            this.version = version == null || version.length() == 0 ? "" + versionCode : version;
            this.versionCode = versionCode;
            this.zipUrl = zipUrl;
            this.changelog = changelog == null ? "" : changelog;
            this.sha256 = sha256;
        }

        String title() {
            return module == null ? "模块更新" : module.displayName();
        }
    }

    private ModuleUpdateManager() {
    }

    static boolean autoCheck(Context c) {
        return c != null && StealthManager.prefs(c).getBoolean(PREF_AUTO_CHECK, true);
    }

    static void setAutoCheck(Context c, boolean on) {
        if (c == null) return;
        // commit(): the toggle must be durable before the UI reports a state change.
        StealthManager.prefs(c).edit().putBoolean(PREF_AUTO_CHECK, on).commit();
    }

    static long lastCheck(Context c) {
        return c == null ? 0L : StealthManager.prefs(c).getLong(PREF_LAST_CHECK, 0L);
    }

    static void markChecked(Context c) {
        if (c == null) return;
        StealthManager.prefs(c).edit().putLong(PREF_LAST_CHECK, System.currentTimeMillis()).commit();
    }

    /** Require enabled, pending-free modules and a strictly higher versionCode, exactly like KSU. */
    static Update check(ModuleInfo m) throws Exception {
        if (m == null) return null;
        if (m.disabled || m.removePending || m.updatePending) return null;
        if (m.updateJson == null || m.updateJson.trim().isEmpty()) return null;
        String url = m.updateJson.trim();
        String reason = validateUrl(url);
        if (reason != null) throw new Exception(reason);

        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(12000);
            conn.setReadTimeout(15000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", "QingchengManager/" + UpdateManager.VERSION);
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) throw new Exception("更新检查失败，HTTP " + code);
            reason = validateUrl(conn.getURL().toExternalForm());
            if (reason != null) throw new Exception("更新地址被重定向到不可信来源：" + reason);
            String body = new String(readLimited(conn.getInputStream(), MAX_JSON), "UTF-8");
            JSONObject json = new JSONObject(body);
            int remoteCode = json.optInt("versionCode", 0);
            String zipUrl = json.optString("zipUrl", "");
            if (remoteCode <= m.versionCode) return null;
            if (zipUrl.trim().isEmpty()) return null;
            reason = validateUrl(zipUrl.trim());
            if (reason != null) throw new Exception(reason);
            String digest = firstString(json, "sha256", "checksum_sha256", "checksum");
            if (digest != null) {
                digest = digest.trim().toLowerCase(Locale.ROOT);
                if (!HEX64.matcher(digest).matches()) throw new Exception("更新说明中的 SHA-256 格式不合法");
            }
            return new Update(m, sanitizeVersion(json.optString("version", "")), remoteCode,
                    zipUrl.trim(), json.optString("changelog", ""), digest);
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String firstString(JSONObject json, String... keys) {
        for (String k : keys) {
            String v = json.optString(k, "");
            if (v != null && !v.trim().isEmpty()) return v;
        }
        return null;
    }

    /**
     * Root module scripts are installed by ksud/Magisk, so an arbitrary URL is not acceptable.
     * Code-host HTTPS endpoints are allowed; the user still sees the exact URL before download.
     */
    static String validateUrl(String raw) {
        if (raw == null || raw.trim().isEmpty()) return "模块更新地址为空";
        try {
            URL u = new URL(raw.trim());
            if (!"https".equalsIgnoreCase(u.getProtocol())) return "模块更新地址必须使用 HTTPS";
            if (u.getUserInfo() != null) return "模块更新地址不能包含用户名或密码";
            if (u.getPort() != -1 && u.getPort() != 443) return "模块更新地址端口必须为 443";
            String host = u.getHost() == null ? "" : u.getHost().toLowerCase(Locale.ROOT);
            if (!(host.equals("gitee.com") || host.endsWith(".gitee.com")
                    || host.equals("github.com") || host.endsWith(".github.com")
                    || host.equals("raw.githubusercontent.com")
                    || host.equals("objects.githubusercontent.com"))) {
                return "模块更新地址只允许 Gitee / GitHub 官方 HTTPS 域名";
            }
            return null;
        } catch (Exception e) {
            return "模块更新地址不是合法 URL";
        }
    }

    static File download(Context c, Update u, Progress progress) throws Exception {
        if (c == null || u == null) throw new Exception("更新信息无效");
        String reason = validateUrl(u.zipUrl);
        if (reason != null) throw new Exception(reason);
        File dir = new File(c.getCacheDir(), "module_update");
        if (!dir.isDirectory() && !dir.mkdirs()) throw new Exception("无法创建模块更新目录");
        String id = u.module == null || u.module.id == null ? "module" : u.module.id;
        if (!SAFE_ID.matcher(id).matches()) id = "module";
        File out = new File(dir, id + "-" + u.versionCode + ".zip");
        File part = File.createTempFile("qcmod-" + id + "-", ".part", dir);

        HttpURLConnection conn = null;
        InputStream in = null;
        FileOutputStream fos = null;
        try {
            URL url = new URL(u.zipUrl);
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(20000);
            conn.setReadTimeout(60000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", "QingchengManager/" + UpdateManager.VERSION);
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) throw new Exception("下载失败，HTTP " + code);
            reason = validateUrl(conn.getURL().toExternalForm());
            if (reason != null) throw new Exception("下载地址被重定向到不可信来源：" + reason);

            long total = conn.getContentLength();
            in = conn.getInputStream();
            fos = new FileOutputStream(part);
            byte[] buf = new byte[16384];
            long got = 0;
            int lastPct = -1;
            int n;
            while ((n = in.read(buf)) > 0) {
                fos.write(buf, 0, n);
                got += n;
                if (got > MAX_ZIP) throw new Exception("模块包超过 100 MB 上限，已中止");
                if (total > 0 && progress != null) {
                    int pct = (int) (got * 100 / total);
                    if (pct / 5 != lastPct / 5) {
                        lastPct = pct;
                        progress.onProgress("哼，模块下载中 " + pct + "%");
                    }
                }
            }
            fos.flush();
            fos.close();
            fos = null;
            in.close();
            in = null;

            if (part.length() < 4096) throw new Exception("模块包过小，可能不是有效 ZIP");
            byte[] magic = new byte[2];
            FileInputStream check = new FileInputStream(part);
            try {
                if (check.read(magic) < 2 || magic[0] != 'P' || magic[1] != 'K') {
                    throw new Exception("下载结果不是 ZIP，已中止");
                }
            } finally {
                check.close();
            }
            if (u.sha256 != null && !sha256(part).equalsIgnoreCase(u.sha256)) {
                throw new Exception("模块包 SHA-256 与 updateJson 不一致，已中止");
            }
            if (out.exists() && !out.delete()) throw new Exception("无法覆盖旧模块包");
            if (!part.renameTo(out)) throw new Exception("无法保存模块包");
            if (progress != null) progress.onProgress("下载完成，准备安装");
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
            if (part.exists()) part.delete();
        }
    }

    static ModuleManager.InstallResult install(Context c, RootManager.Info info, File zip) {
        return ModuleManager.install(c, info, zip);
    }

    private static byte[] readLimited(InputStream in, long max) throws Exception {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        long got = 0;
        while ((n = in.read(buf)) > 0) {
            got += n;
            if (got > max) throw new Exception("更新说明过大，已中止");
            bo.write(buf, 0, n);
        }
        return bo.toByteArray();
    }

    private static String sha256(File f) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        FileInputStream in = new FileInputStream(f);
        try {
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
        } finally {
            in.close();
        }
        StringBuilder sb = new StringBuilder(64);
        for (byte b : md.digest()) sb.append(String.format(Locale.ROOT, "%02x", b & 0xff));
        return sb.toString();
    }

    /** Keep the KSU convention but tolerate version strings such as "v1.2.3 (42)". */
    static String sanitizeVersion(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        if (s.length() > 96) s = s.substring(0, 96);
        Matcher m = Pattern.compile("[0-9]+(?:\\.[0-9]+)*").matcher(s);
        if (m.find()) return m.group();
        return s;
    }

    static int parseInt(String raw) {
        try {
            if (raw == null || raw.trim().isEmpty()) return 0;
            Matcher m = Pattern.compile("\\d+").matcher(raw);
            return m.find() ? (int) Math.min(Integer.MAX_VALUE, Long.parseLong(m.group())) : 0;
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}

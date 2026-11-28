package com.qingcheng.mask;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.SharedPreferences;

import org.json.JSONArray;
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
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Checks the public Gitee release feed and downloads the published APK. */
final class UpdateManager {

    static final String VERSION = "1.0.18";
    private static final String API =
            "https://gitee.com/api/v5/repos/z20121226/qingcheng-mask/releases/latest";
    private static final long MAX_JSON = 256L * 1024;
    private static final long MAX_APK = 100L * 1024 * 1024;
    /** Digests of files that passed the full download check, so install/provider can re-verify. */
    private static final Map<String, String> TRUSTED_APKS = new ConcurrentHashMap<String, String>();
    /** Persist the same verdict across process restarts; fail-closed if absent. */
    private static final String UPDATE_PREFS = "qingcheng_update";
    private static final String TRUST_PREFIX = "apk_sha256_";

    static final class Info {
        String version;
        String url;
        String notes;
        String sha256;
    }

    interface Progress {
        void onProgress(String message);
    }

    static Info check() throws Exception {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(API).openConnection();
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(20000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", "QingchengManager/" + VERSION);
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) throw new Exception("检查失败，HTTP " + code);
            if (!trustedGitee(conn.getURL())) {
                throw new Exception("发布页被重定向到不可信来源，已中止");
            }
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            InputStream in = conn.getInputStream();
            byte[] buf = new byte[8192];
            int n;
            long got = 0;
            while ((n = in.read(buf)) > 0) {
                got += n;
                if (got > MAX_JSON) throw new Exception("发布信息过大，已中止");
                bo.write(buf, 0, n);
            }
            in.close();
            JSONObject o = new JSONObject(new String(bo.toByteArray(), "UTF-8"));
            Info info = new Info();
            info.version = o.optString("tag_name", "");
            info.notes = o.optString("body", "");
            String expectedName = "qingcheng-mask-v" + tagNumber(info.version) + ".apk";
            if (info.notes == null || !info.notes.contains(tagNumber(info.version))) {
                throw new Exception("发布说明与 tag 不匹配，已中止更新");
            }
            info.sha256 = boundSha256(info.notes, expectedName);
            JSONArray assets = o.optJSONArray("assets");
            if (assets != null) {
                for (int i = 0; i < assets.length(); i++) {
                    JSONObject a = assets.optJSONObject(i);
                    if (a == null) continue;
                    String name = a.optString("name", "");
                    if (!expectedName.equalsIgnoreCase(name)) continue;
                    info.url = a.optString("browser_download_url", "");
                    break;
                }
            }
            if (info.version.isEmpty() || info.url == null || info.url.isEmpty()) {
                throw new Exception("发布信息中没有可用安装包");
            }
            if (!trustedGitee(new URL(info.url))) {
                throw new Exception("安装包地址不是 Gitee HTTPS，已中止");
            }
            if (info.sha256 == null || info.sha256.isEmpty()) {
                throw new Exception("发布说明中缺少 SHA-256 校验值，已中止更新");
            }
            return info;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /**
     * Bind the digest to the selected asset/tag. Release notes may quote older hashes; taking the
     * first match can validate the wrong file. Require one unambiguous standalone digest or one
     * that explicitly names this asset; conflicting candidates are a hard failure.
     */
    private static String boundSha256(String notes, String asset) {
        Pattern p = Pattern.compile("(?i)SHA\\s*-\\s*256\\s*:\\s*[`*]*([0-9a-fA-F]{64})[`*]*");
        String standalone = null;
        String assetHash = null;
        boolean ambiguous = false;
        for (String raw : notes.split("\\n")) {
            Matcher m = p.matcher(raw);
            if (!m.find()) continue;
            String v = m.group(1).toLowerCase(Locale.ROOT);
            String line = raw.trim();
            if (line.matches("(?i)SHA\\s*-\\s*256\\s*:.*")) {
                if (standalone != null && !standalone.equals(v)) ambiguous = true;
                standalone = v;
            }
            if (line.contains(asset)) {
                if (assetHash != null && !assetHash.equals(v)) ambiguous = true;
                assetHash = v;
            }
        }
        // Cross-class conflicts matter too: a standalone digest and an asset-bound digest that
        // disagree must abort instead of silently letting the asset line win.
        if (standalone != null && assetHash != null && !standalone.equals(assetHash)) {
            ambiguous = true;
        }
        if (ambiguous) return null;
        return assetHash != null ? assetHash : standalone;
    }

    /** Shared prompt used by both the launch-time check and the settings button. */
    static void prompt(final MainActivity a, final Info info) {
        if (a == null || !a.alive() || StealthManager.isStealth(a)) return;
        String notes = info.notes == null ? "" : info.notes.trim();
        if (notes.length() > 600) notes = notes.substring(0, 600) + "…";
        AlertDialog dialog = new AlertDialog.Builder(a, R.style.QcDialog)
                .setTitle("发现新版本 " + info.version)
                .setMessage("当前 v" + VERSION + " → " + info.version
                        + (notes.isEmpty() ? "" : "\n\n" + notes)
                        + "\n\n安装包来自 Gitee 官方发布页，下载后会强制校验发布说明中的 SHA-256；"
                        + "覆盖安装时系统仍会校验签名证书。")
                .setNegativeButton("稍后", null)
                .setPositiveButton("下载并安装", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        a.startUpdateDownload(info);
                    }
                }).create();
        a.trackDialog(dialog);
        dialog.show();
    }

    /** True when the remote tag is newer than the locally compiled VERSION. */
    static boolean newer(String remote) {
        return compare(VERSION, remote) < 0;
    }

    /** Only the official Gitee host (or its subdomains) may serve release metadata or APKs. */
    private static boolean trustedGitee(URL u) {
        if (u == null || !"https".equalsIgnoreCase(u.getProtocol())
                || u.getUserInfo() != null) return false;
        if (u.getPort() != -1 && u.getPort() != 443) return false;
        String host = u.getHost() == null ? "" : u.getHost().toLowerCase(Locale.ROOT);
        return host.equals("gitee.com") || host.endsWith(".gitee.com");
    }

    private static String tagNumber(String tag) {
        String s = tag == null ? "" : tag.trim();
        if (s.startsWith("v") || s.startsWith("V")) s = s.substring(1);
        return s.replaceAll("[^A-Za-z0-9._-]", "_");
    }

    private static int compare(String a, String b) {
        int[] x = numbers(a);
        int[] y = numbers(b);
        int len = Math.max(x.length, y.length);
        for (int i = 0; i < len; i++) {
            int xi = i < x.length ? x[i] : 0;
            int yi = i < y.length ? y[i] : 0;
            if (xi != yi) return xi < yi ? -1 : 1;
        }
        return 0;
    }

    private static int[] numbers(String tag) {
        if (tag == null) return new int[0];
        String s = tag.trim();
        if (s.startsWith("v") || s.startsWith("V")) s = s.substring(1);
        int dash = s.indexOf('-');
        if (dash >= 0) s = s.substring(0, dash);
        String[] parts = s.split("\\.");
        int[] out = new int[parts.length];
        Pattern digits = Pattern.compile("\\d+");
        for (int i = 0; i < parts.length; i++) {
            Matcher m = digits.matcher(parts[i]);
            if (!m.find()) {
                out[i] = 0;
                continue;
            }
            try {
                out[i] = (int) Math.min(Integer.MAX_VALUE, Long.parseLong(m.group()));
            } catch (NumberFormatException e) {
                out[i] = Integer.MAX_VALUE; // absurd tag: treat as newer, never crash the check
            }
        }
        return out;
    }

    static File download(Context c, Info info, Progress progress) throws Exception {
        File dir = c.getExternalFilesDir("update");
        if (dir == null) dir = new File(c.getCacheDir(), "update");
        if (!dir.isDirectory() && !dir.mkdirs()) throw new Exception("无法创建更新目录");
        String clean = info.version.replaceAll("[^A-Za-z0-9._-]", "_").replace("..", "_");
        String name = "qingcheng-" + clean + ".apk";
        File out = new File(dir, name);
        // Unique temp name: concurrent checks must never write the same .part file.
        File part = new File(dir, name + "." + System.currentTimeMillis()
                + "-" + (int) (Math.random() * 1000000) + ".part");

        HttpURLConnection conn = null;
        InputStream in = null;
        FileOutputStream fos = null;
        try {
            URL u = new URL(info.url);
            if (!trustedGitee(u)) {
                throw new Exception("更新地址必须来自 Gitee 官方 HTTPS 发布页");
            }
            conn = (HttpURLConnection) u.openConnection();
            conn.setConnectTimeout(20000);
            conn.setReadTimeout(60000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", "QingchengManager/" + VERSION);
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) throw new Exception("下载失败，HTTP " + code);
            URL landed = conn.getURL();
            if (!trustedGitee(landed)) {
                throw new Exception("更新地址被重定向到不可信来源，已中止");
            }
            long total = conn.getContentLength();
            in = conn.getInputStream();
            fos = new FileOutputStream(part);
            byte[] buf = new byte[16384];
            long got = 0;
            int n;
            int lastPct = -1;
            while ((n = in.read(buf)) > 0) {
                fos.write(buf, 0, n);
                got += n;
                if (got > MAX_APK) throw new Exception("更新包超过 100 MB 上限，已中止");
                if (total > 0) {
                    int pct = (int) (got * 100 / total);
                    if (pct / 5 != lastPct / 5) {
                        lastPct = pct;
                        if (progress != null) progress.onProgress("已下载 " + pct + "%");
                    }
                }
            }
            fos.flush();
            if (part.length() < 1024 * 1024) throw new Exception("更新包过小，可能不是有效 APK");
            byte[] magic = new byte[4];
            try (FileInputStream check = new FileInputStream(part)) {
                if (check.read(magic) < 4 || magic[0] != 'P' || magic[1] != 'K') {
                    throw new Exception("更新包不是 ZIP/APK，已中止");
                }
            }
            if (info.sha256 == null || info.sha256.isEmpty()) {
                throw new Exception("发布说明中缺少 SHA-256，已中止更新");
            }
            if (!sha256(part).equalsIgnoreCase(info.sha256)) {
                throw new Exception("更新包 SHA-256 与发布说明不一致，已中止");
            }
            if (!part.renameTo(out)) {
                if (out.exists() && !out.delete()) throw new Exception("无法覆盖旧更新包");
                if (!part.renameTo(out)) throw new Exception("无法保存更新包");
            }
            trust(c, out, info.sha256);
            if (progress != null) progress.onProgress("下载完成");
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

    /** Remember the digest of a fully verified APK so the provider can re-check what it serves. */
    private static void trust(Context c, File f, String digest) {
        if (c == null || f == null || digest == null || digest.isEmpty()) return;
        String d = digest.toLowerCase(Locale.ROOT);
        TRUSTED_APKS.put(f.getName(), d);
        SharedPreferences prefs = c.getSharedPreferences(UPDATE_PREFS, Context.MODE_PRIVATE);
        prefs.edit().putString(TRUST_PREFIX + f.getName(), d).commit();
    }

    /**
     * Re-hash at install time; an in-place swap after rename can no longer pass. The memory table
     * is an optimization; the committed preference keeps an already-verified download installable
     * after a process restart instead of deleting it and forcing a second download.
     */
    static boolean trusted(Context c, File f) {
        if (f == null || !f.isFile()) return false;
        String expected = TRUSTED_APKS.get(f.getName());
        if (expected == null && c != null) {
            String saved = c.getSharedPreferences(UPDATE_PREFS, Context.MODE_PRIVATE)
                    .getString(TRUST_PREFIX + f.getName(), null);
            if (saved != null) {
                expected = saved.toLowerCase(Locale.ROOT);
                TRUSTED_APKS.put(f.getName(), expected);
            }
        }
        if (expected == null) return false;
        try {
            return sha256(f).equalsIgnoreCase(expected);
        } catch (Exception e) {
            return false;
        }
    }

    private static String sha256(File f) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
        }
        byte[] d = md.digest();
        StringBuilder sb = new StringBuilder(d.length * 2);
        for (byte b : d) sb.append(String.format("%02x", b & 0xff));
        return sb.toString();
    }
}

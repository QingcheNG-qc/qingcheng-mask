package com.qingcheng.mask;

import android.content.Context;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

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
        final String sha256;

        FileDef(String title, String file, String desc, String tag, String sha256) {
            this.title = title;
            this.file = file;
            this.desc = desc;
            this.tag = tag;
            this.sha256 = sha256;
        }
    }

    // Pinned from the official Gitee release v2.0 assets on 2026-11-28. Every one of these ZIPs
    // ships a customize.sh that runs as root: a size/PK-header check alone is not a trust boundary.
    // Any hash change must be reviewed and re-pinned here deliberately, never auto-accepted.
    static final FileDef[] FILES = new FileDef[]{
            new FileDef("Zygisk Next", "temp_1_zygisk.zip",
                    "独立 Zygisk 注入框架；隐藏模块的前置", "Zygisk",
                    "186a0a26c9fcb895af1954b42de831433c23d72d1bd0758b986069154359db67"),
            new FileDef("HMA-OSS", "temp_2_hma.zip",
                    "应用列表隔离后端，内置 20 个检测软件配置", "隐藏",
                    "b9041642adefb248ea9f2f9e2ab778bbb8db0eff0533979d944216ffbb537d80"),
            new FileDef("Zygisk - FuseHide", "temp_3_fusehide.zip",
                    "按 UID 隐藏 /sdcard 路径，MediaProvider 级隐藏", "隐藏",
                    "01bac69d6730001ab1f4b0f572449c1155b0ca9f5c28d623796d98837fa2edd5"),
            new FileDef("Ommega", "perm_3_ommega.zip",
                    "A 端远程 TEE 转发模块；配合用户自有 relay/token 一键配置", "认证",
                    "e276d60e3d9be9c44f8787fbec2beb494d9053c397f236ab6a81615ec36012ef"),
            new FileDef("隐藏 BL / KeyMint", "perm_4_keymint.zip",
                    "启动状态与密钥状态伪装，修正 BL 异常属性", "认证",
                    "b7b0691a98a9a6f45fbf39c8756bca455152c9fea6a7ac48242771342862bdc3"),
            new FileDef("Zygisk Assistant", "perm_5_assistant.zip",
                    "永久隐藏链路末尾的 Zygisk Assistant", "隐藏",
                    "9eca30a269dc676a66f67a9339185dee55cccd47dc1fc8eeea5416124626d67a"),
            new FileDef("HMA UID Fake", "temp_4_uidfake.zip",
                    "临时隐藏链路的按 UID 伪装组件", "隐藏",
                    "041e313e39b16693b765e8bd649234ee7b1594490a52603a65a8366cc44ed271"),
            new FileDef("Zygisk Assistant", "temp_5_assistant.zip",
                    "临时隐藏链路末尾的 Zygisk Assistant", "隐藏",
                    "9eca30a269dc676a66f67a9339185dee55cccd47dc1fc8eeea5416124626d67a"),
            new FileDef("腾讯游戏清理", "clean_game.zip",
                    "清理环境标记与随机设备信息，仅供本机环境自测", "工具",
                    "cfd4c47d013f0e175a02606268396eb611261c87b9aadae49a65a912c6bb2f4a"),
            new FileDef("永久 Zygisk", "perm_1_zygisk.zip",
                    "永久隐藏链路的 Zygisk 组件", "Zygisk",
                    "186a0a26c9fcb895af1954b42de831433c23d72d1bd0758b986069154359db67"),
            new FileDef("永久 HMA-OSS", "perm_2_hma.zip",
                    "永久隐藏链路的应用列表隔离组件", "隐藏",
                    "b9041642adefb248ea9f2f9e2ab778bbb8db0eff0533979d944216ffbb537d80"),
            new FileDef("WebUI X v608", "webui_x608.zip",
                    "KSU / Magisk 模块 WebUI 管理器；按模块 ZIP 安装后在管理器内打开", "工具",
                    "ae88a8cad10b7d7d2146e9b02726fe588595691ae1d9e95206e0c293deb2afb2")
    };

    /** Serializes every cloud ZIP download: temp-root install and settings install share this. */
    private static final AtomicBoolean BUSY = new AtomicBoolean(false);

    private CloudManager() {
    }

    static boolean busy() {
        return BUSY.get();
    }

    static String base(Context c) {
        String b = StealthManager.prefs(c).getString(PREF_CLOUD_BASE, DEFAULT_BASE);
        if (b == null || b.trim().isEmpty()) b = DEFAULT_BASE;
        if (!b.endsWith("/")) b = b + "/";
        return b;
    }

    /** Cloud ZIPs execute customize.sh as root: never accept an arbitrary HTTPS repository. */
    static String validateBase(String raw) {
        if (raw == null || raw.trim().isEmpty()) return "云端地址不能为空";
        try {
            String s = raw.trim();
            URL u = new URL(s.endsWith("/") ? s : s + "/");
            if (!"https".equalsIgnoreCase(u.getProtocol())) return "云端地址必须使用 HTTPS";
            if (u.getUserInfo() != null) return "云端地址不能包含用户名或密码";
            if (u.getPort() != -1 && u.getPort() != 443) return "云端地址端口必须为 443";
            String host = u.getHost() == null ? "" : u.getHost().toLowerCase(Locale.ROOT);
            if (!isGiteeHost(host)) return "云端仓库只允许 Gitee 官方域名";
            if (!u.getPath().startsWith("/z20121226/")) return "云端仓库只允许倾城官方 Gitee 仓库";
            return null;
        } catch (Exception e) {
            return "云端地址格式无效";
        }
    }

    /** @return true when stored; the caller must surface a rejected address to the user. */
    static boolean setBase(Context c, String base) {
        if (validateBase(base) != null) return false;
        StealthManager.prefs(c).edit().putString(PREF_CLOUD_BASE, base.trim()).apply();
        return true;
    }

    static String url(Context c, String file) {
        return base(c) + file;
    }

    /** Official Gitee host or any of its subdomains (release assets land on foruda.gitee.com). */
    private static boolean isGiteeHost(String host) {
        if (host == null) return false;
        return "gitee.com".equals(host) || host.endsWith(".gitee.com");
    }

    static File download(Context c, FileDef def, Progress progress) throws Exception {
        if (!BUSY.compareAndSet(false, true)) {
            throw new Exception("已有云端模块正在下载，请稍后重试");
        }
        // Unique temp file: two downloads can never delete/overwrite each other's ZIP.
        File out = File.createTempFile("qingcheng_cloud_", "_" + def.file, c.getCacheDir());
        final long MAX_BYTES = 100L * 1024 * 1024;
        boolean ok = false;
        HttpURLConnection conn = null;
        InputStream in = null;
        FileOutputStream fos = null;
        try {
            String target = url(c, def.file);
            String baseError = validateBase(base(c));
            if (baseError != null) throw new Exception("云端仓库不可信：" + baseError + "，已中止");
            URL u = new URL(target);
            if (!"https".equalsIgnoreCase(u.getProtocol())) {
                throw new Exception("云端地址必须使用 HTTPS；模块脚本会以 Root 执行，禁止明文传输");
            }
            String host = u.getHost() == null ? "" : u.getHost().toLowerCase(Locale.ROOT);
            if (target.startsWith(DEFAULT_BASE)
                    && !("gitee.com".equals(host) || host.endsWith(".gitee.com"))) {
                throw new Exception("默认云端地址被改写为非 Gitee 主机，已中止");
            }
            conn = (HttpURLConnection) u.openConnection();
            conn.setConnectTimeout(20000);
            conn.setReadTimeout(60000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", "QingchengManager/1.0");
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new Exception("下载失败，HTTP " + code);
            }
            URL landed = conn.getURL();
            if (landed != null && landed.getPort() != -1 && landed.getPort() != 443) {
                throw new Exception("云端地址被重定向到非 443 端口，已中止");
            }
            String landedHost = landed == null ? "" : landed.getHost();
            String landedHostLower = landedHost == null ? ""
                    : landedHost.toLowerCase(Locale.ROOT);
            // Gitee release assets always 302 to its CDN (foruda.gitee.com). Demanding the exact
            // same host made every cloud module download fail. Accept any Gitee subdomain when the
            // original host is Gitee; non-Gitee custom hosts still require an exact same-host landing.
            boolean sameHost = host.equals(landedHostLower);
            boolean giteeRedirect = isGiteeHost(host) && isGiteeHost(landedHostLower);
            if (landed == null || !"https".equalsIgnoreCase(landed.getProtocol())
                    || !(sameHost || giteeRedirect)) {
                throw new Exception("云端地址被重定向到不可信来源，已中止");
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
                        if (progress != null) progress.progress("哼，下载中 " + pct + "%");
                    }
                } else if (progress != null) {
                    progress.progress("哼，下载中 " + (got / 1024) + " KB");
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
            // The module script is executed as root. Only the exact reviewed asset SHA-256 is
            // trusted; size + PK magic can be forged by any host that passes the URL checks.
            String gotSha = PatchEngine.sha256(out);
            if (gotSha == null || gotSha.isEmpty()) {
                throw new Exception("无法计算下载结果 SHA-256，已中止");
            }
            if (!gotSha.equalsIgnoreCase(def.sha256)) {
                throw new Exception("云端资产 SHA-256 与内置固定值不一致，拒绝以 Root 执行："
                        + gotSha);
            }
            if (progress != null) progress.progress("云端资产 SHA-256 校验通过");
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
            BUSY.set(false);
        }
    }
}

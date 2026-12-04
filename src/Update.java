package cn.lanlan.yeche;

import android.app.DownloadManager;
import android.content.Context;
import android.net.Uri;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 查 GitHub 上的最新版本。
 *
 * 全软件只有这一处会联网，而且只在你按「检查更新」时发一次 GET，
 * 不带任何标识、不传任何本地内容。不按就一个字节都不往外发。
 *
 * 解析 JSON 没用第三方库：接口就三个字段，手找引号比拉一个 Gson 进来划算，
 * 也少 800 KB 包体。
 */
public class Update {

    public static final String REPO = "podcatcher962/NightCarriage";
    private static final String API =
            "https://api.github.com/repos/" + REPO + "/releases/latest";

    /**
     * release 的资源域（release-assets.githubusercontent.com）国内实测只有几十 KB/s，
     * 用户的感觉就是「页面进得去、包下不动」。下载统一走反代。
     */
    public static final String[] MIRRORS = {
            "https://hk.gh-proxy.com/",
            "https://ghfast.top/",
            "https://gh-proxy.com/",
    };

    public static class Info {
        public String tag = "";      // v1.2.0
        public String apk = "";      // 原始直链
        public String notes = "";    // 更新说明（截短）
    }

    public interface Cb {
        /** info 非空＝有可下载的包；err 非空＝没查到 */
        void done(Info info, String err);
    }

    public static void check(final Cb cb) {
        final Handler h = new Handler(Looper.getMainLooper());
        new Thread(new Runnable() {
            @Override
            public void run() {
                final Info info = new Info();
                String err = null;
                try {
                    String json = get(API);
                    if (json == null) {
                        err = "null";
                    } else if (json.contains("\"message\"") && !json.contains("\"tag_name\"")) {
                        err = str(json, "message");     // 404 时 GitHub 给的是 message
                    } else {
                        info.tag = str(json, "tag_name");
                        if (info.tag == null) info.tag = "";
                        info.apk = apkUrl(json);
                        String body = str(json, "body");
                        info.notes = shortNotes(body);
                        if (info.apk == null || info.apk.length() == 0) {
                            err = "noapk";
                        }
                    }
                } catch (Throwable e) {
                    err = e.getClass().getSimpleName();
                }
                final String e2 = err;
                h.post(new Runnable() {
                    @Override
                    public void run() {
                        cb.done(e2 == null ? info : null, e2);
                    }
                });
            }
        }).start();
    }

    /** 拉一个 URL，超时短一点，别让用户对着「正在检查」干等 */
    private static String get(String u) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(u).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(8000);
        c.setRequestProperty("User-Agent", "NightCarriage");
        c.setRequestProperty("Accept", "application/vnd.github+json");
        try {
            int code = c.getResponseCode();
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            if (in == null) return null;
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] b = new byte[4096];
            int n;
            while ((n = in.read(b)) > 0) bo.write(b, 0, n);
            in.close();
            return bo.toString("UTF-8");
        } finally {
            c.disconnect();
        }
    }

    /** 取一个字符串字段，顺手把 JSON 的转义还原 */
    static String str(String json, String key) {
        if (json == null) return null;
        int i = json.indexOf("\"" + key + "\"");
        if (i < 0) return null;
        int c = json.indexOf(':', i);
        if (c < 0) return null;
        int q = json.indexOf('"', c + 1);
        if (q < 0) return null;
        StringBuilder sb = new StringBuilder();
        for (int p = q + 1; p < json.length(); p++) {
            char ch = json.charAt(p);
            if (ch == '\\') {
                if (p + 1 >= json.length()) break;
                char n = json.charAt(p + 1);
                if (n == 'n') {
                    sb.append('\n');
                    p++;
                } else if (n == 't') {
                    sb.append('\t');
                    p++;
                } else if (n == 'u' && p + 5 < json.length()) {
                    try {
                        sb.append((char) Integer.parseInt(
                                json.substring(p + 2, p + 6), 16));
                    } catch (Throwable ignored) {
                    }
                    p += 5;
                } else {
                    sb.append(n);
                    p++;
                }
            } else if (ch == '"') {
                break;
            } else {
                sb.append(ch);
            }
        }
        return sb.toString();
    }

    /** assets 里第一个 .apk */
    private static String apkUrl(String json) {
        int from = 0;
        while (true) {
            int i = json.indexOf("\"browser_download_url\"", from);
            if (i < 0) return null;
            int c = json.indexOf(':', i);
            int q1 = json.indexOf('"', c + 1);
            int q2 = q1 < 0 ? -1 : json.indexOf('"', q1 + 1);
            if (q1 < 0 || q2 < 0) return null;
            String u = json.substring(q1 + 1, q2);
            if (u.endsWith(".apk")) return u;
            from = q2;
        }
    }

    /**
     * release 正文是 Markdown，直接塞进 TextView 会看到一堆 ## 和 **。
     * 这里只做「变成人话」的清理：去标题井号、去加粗星号、列表改成中点、
     * 链接只留文字。不做真正的渲染——弹窗里不需要。
     */
    private static String shortNotes(String b) {
        if (b == null) return "";
        b = b.replace("[English](README.md)", "").replace("**", "").replace("__", "");
        b = b.replaceAll("\\[([^\\]]*)\\]\\([^)]*\\)", "$1");

        StringBuilder sb = new StringBuilder();
        for (String line : b.split("\n")) {
            String t = line.trim();
            if (t.isEmpty()) {
                sb.append('\n');
                continue;
            }
            if (t.startsWith("#") || t.startsWith("---") || t.startsWith("===")) continue;
            if (t.startsWith("- ") || t.startsWith("* ")) t = "· " + t.substring(2);
            sb.append(t).append('\n');
        }
        String out = sb.toString().replaceAll("\n{3,}", "\n\n").trim();
        if (out.length() > 300) out = out.substring(0, 300) + "…";
        return out;
    }

    public static int[] nums(String s) {
        int[] r = new int[3];
        if (s == null) return r;
        Matcher m = Pattern.compile("(\\d+)").matcher(s);
        int i = 0;
        while (m.find() && i < 3) r[i++] = Integer.parseInt(m.group(1));
        return r;
    }

    /** a>b 返回 1，相等 0，a<b 返回 -1。只比前三段数字，v 前缀与后缀不管 */
    public static int cmp(String a, String b) {
        int[] x = nums(a), y = nums(b);
        for (int i = 0; i < 3; i++) {
            if (x[i] != y[i]) return x[i] > y[i] ? 1 : -1;
        }
        return 0;
    }

    /** 交给系统下载器：不申请存储权限，下完发通知 */
    public static long download(Context c, String url, String tag) {
        DownloadManager dm = (DownloadManager) c.getSystemService(Context.DOWNLOAD_SERVICE);
        if (dm == null) return -1;
        DownloadManager.Request r = new DownloadManager.Request(Uri.parse(url));
        r.setTitle("Night Carriage " + tag);
        r.setDescription("v" + tag);
        r.setMimeType("application/vnd.android.package-archive");
        r.setNotificationVisibility(
                DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
        r.setDestinationInExternalFilesDir(c, Environment.DIRECTORY_DOWNLOADS,
                "NightCarriage-" + tag + ".apk");
        try {
            return dm.enqueue(r);
        } catch (Throwable e) {
            return -1;
        }
    }

    /** 下完拉起系统安装器。DownloadManager 给的 content:// 本身就带读权限，不用 FileProvider */
    public static void install(Context c, long id) {
        DownloadManager dm = (DownloadManager) c.getSystemService(Context.DOWNLOAD_SERVICE);
        if (dm == null) return;
        Uri u = dm.getUriForDownloadedFile(id);
        if (u == null) return;
        Intent2.send(c, u);
    }

    /** 单独拎出来，仅为把 import 收在一处 */
    private static class Intent2 {
        static void send(Context c, Uri u) {
            android.content.Intent i =
                    new android.content.Intent(android.content.Intent.ACTION_VIEW);
            i.setDataAndType(u, "application/vnd.android.package-archive");
            i.addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
            i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                c.startActivity(i);
            } catch (Throwable ignored) {
            }
        }
    }
}

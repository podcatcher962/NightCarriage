package cn.lanlan.yeche;

import android.util.Xml;

import org.xmlpull.v1.XmlPullParser;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.StringReader;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URL;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * WebDAV 客户端。只用 PROPFIND 列目录 + GET 读文件，够夜车厢用。
 *
 * 为什么不用 HttpURLConnection：它只认那几种标准方法，PROPFIND 会被
 * 当成非法方法直接抛异常。手写一层 socket 反而短，还能把 Range 和
 * 认证头原样带过去 —— 后面本地代理要透传的就是这几样。
 *
 * 只支持 Basic 认证。WebDAV 服务端（群晖、飞牛、rclone、IIS）默认都是
 * Basic 或 Digest，Digest 需要多一轮握手，家里用不上，先不做。
 */
public class NetDav {

    public static class Entry {
        public String url;      // 完整地址，可直接拿去播
        public String name;     // 显示名（去掉目录部分）
        public boolean dir;
        public long size;
    }

    /** 连不上、认证失败、不是 WebDAV，分别给不同的话，用户才知道改哪儿 */
    public static class Err extends Exception {
        public static final int NET = 0;
        public static final int AUTH = 1;
        public static final int NOT_DAV = 2;
        public final int kind;

        public Err(int kind, String msg) {
            super(msg);
            this.kind = kind;
        }
    }

    private static final int CONNECT_MS = 8000;
    private static final int READ_MS = 20000;

    // ------------------------------------------------------------ 响应

    public static class Resp implements Closeable {
        public int code;
        public final Map<String, String> h = new HashMap<String, String>();
        public InputStream body;
        Socket sock;

        public void close() {
            try {
                if (body != null) body.close();
            } catch (Throwable ignored) {
            }
            try {
                if (sock != null) sock.close();
            } catch (Throwable ignored) {
            }
        }
    }

    /**
     * 发一个请求。from &gt; 0 时带 Range，用于拖进度条。
     * 返回的 body 是流式的，调用方自己负责关。
     */
    public static Resp request(String method, String url, String user, String pass,
                               long from, long to, String depth) throws Err {
        String enc = encode(url);
        Resp r = new Resp();
        try {
            URL u = new URL(enc);
            boolean tls = "https".equalsIgnoreCase(u.getProtocol());
            int port = u.getPort() > 0 ? u.getPort() : (tls ? 443 : 80);
            String host = u.getHost();
            String path = u.getFile();
            if (path == null || path.length() == 0) path = "/";

            Socket s;
            if (tls) {
                SSLSocket ss = (SSLSocket) SSLSocketFactory.getDefault()
                        .createSocket();
                ss.connect(new InetSocketAddress(host, port), CONNECT_MS);
                // 默认 SSLSocket 不校验证书主机名，要显式打开
                SSLParameters p = ss.getSSLParameters();
                p.setEndpointIdentificationAlgorithm("HTTPS");
                ss.setSSLParameters(p);
                ss.startHandshake();
                s = ss;
            } else {
                s = new Socket();
                s.connect(new InetSocketAddress(host, port), CONNECT_MS);
            }
            s.setSoTimeout(READ_MS);
            r.sock = s;

            StringBuilder req = new StringBuilder();
            req.append(method).append(' ').append(path).append(" HTTP/1.1\r\n");
            req.append("Host: ").append(host);
            if (port != (tls ? 443 : 80)) req.append(':').append(port);
            req.append("\r\n");
            req.append("User-Agent: NightCarriage/1.9\r\n");
            req.append("Accept: */*\r\n");
            req.append("Connection: close\r\n");
            if (user != null) {
                req.append("Authorization: Basic ")
                        .append(b64((user + ":" + (pass == null ? "" : pass))
                                .getBytes("UTF-8"))).append("\r\n");
            }
            if (depth != null) req.append("Depth: ").append(depth).append("\r\n");
            if (from > 0 || to >= 0) {
                req.append("Range: bytes=").append(from);
                if (to >= from) req.append('-').append(to);
                else req.append('-');
                req.append("\r\n");
            }
            if ("PROPFIND".equals(method)) {
                req.append("Content-Type: application/xml; charset=\"utf-8\"\r\n");
                req.append("Content-Length: 0\r\n");
            }
            req.append("\r\n");

            OutputStream os = s.getOutputStream();
            os.write(req.toString().getBytes("UTF-8"));
            os.flush();

            InputStream in = new BufferedInputStream(s.getInputStream());
            String status = readLine(in);
            if (status == null) throw new IOException("没有响应");
            // HTTP/1.1 200 OK
            String[] sp = status.split(" ", 3);
            if (sp.length < 2) throw new IOException("状态行看不懂：" + status);
            r.code = Integer.parseInt(sp[1].trim());

            while (true) {
                String line = readLine(in);
                if (line == null || line.length() == 0) break;
                int i = line.indexOf(':');
                if (i <= 0) continue;
                r.h.put(line.substring(0, i).trim().toLowerCase(Locale.US),
                        line.substring(i + 1).trim());
            }

            if (r.code == 401 || r.code == 403) {
                throw new Err(Err.AUTH, "HTTP " + r.code);
            }
            if (r.code >= 400) {
                throw new Err(Err.NET, "HTTP " + r.code);
            }

            String te = r.h.get("transfer-encoding");
            String cl = r.h.get("content-length");
            if (te != null && te.toLowerCase(Locale.US).contains("chunked")) {
                r.body = new Chunked(in);
            } else if (cl != null) {
                long n;
                try {
                    n = Long.parseLong(cl.trim());
                } catch (NumberFormatException e) {
                    n = -1;
                }
                r.body = n >= 0 ? new Fixed(in, n) : in;
            } else {
                r.body = in;
            }
            return r;
        } catch (Err e) {
            r.close();
            throw e;
        } catch (Throwable e) {
            r.close();
            String m = e.getMessage();
            if (m == null) m = e.getClass().getSimpleName();
            // 证书问题单独说一句，不然用户只看到 SSLHandshakeException
            if (m.contains("Trust") || m.contains("Cert") || m.contains("certificate")) {
                throw new Err(Err.NET, "证书不受信任：" + m);
            }
            throw new Err(Err.NET, m);
        }
    }

    // ------------------------------------------------------------ 列目录

    /**
     * 列出 base 下的音频文件。子目录递归进去，最多 maxDepth 层 ——
     * 大多数人的 NAS 是「一个文件夹一层歌」，再深就要自己整理一下了。
     *
     * 子目录里的名字带上目录前缀（`第二季/04 - 夜航`），跟本地导入的
     * 文件夹行为一致，重名也分得清。
     */
    public static List<Entry> listAll(String base, String user, String pass,
                                      int maxDepth) throws Err {
        List<Entry> out = new ArrayList<Entry>();
        walk(base, user, pass, maxDepth, "", out);
        return out;
    }

    private static void walk(String url, String user, String pass, int depth,
                             String prefix, List<Entry> out) throws Err {
        List<Entry> here = list(url, user, pass);
        List<String> dirs = new ArrayList<String>();
        List<String> dirNames = new ArrayList<String>();
        for (Entry e : here) {
            if (e.dir) {
                // 保险：万一服务端把父目录也列进来，别再钻进去
                if (depth > 1 && !norm(e.url).equals(norm(url))) {
                    dirs.add(e.url);
                    dirNames.add(e.name);
                }
            } else if (isAudio(e.name)) {
                e.name = prefix.length() == 0 ? e.name : prefix + "/" + e.name;
                out.add(e);
            }
        }
        for (int i = 0; i < dirs.size(); i++) {
            String sub = prefix.length() == 0 ? dirNames.get(i)
                    : prefix + "/" + dirNames.get(i);
            try {
                walk(dirs.get(i), user, pass, depth - 1, sub, out);
            } catch (Err ignored) {
                // 子目录没权限不该拖垮整棵树，跳过就行
            }
        }
    }

    /** 只列一层 */
    public static List<Entry> list(String base, String user, String pass) throws Err {
        Resp r = request("PROPFIND", base, user, pass, 0, -1, "1");
        String xml;
        try {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = r.body.read(buf)) > 0) bo.write(buf, 0, n);
            xml = bo.toString("UTF-8");
        } catch (IOException e) {
            throw new Err(Err.NET, e.getMessage() == null ? "读响应失败" : e.getMessage());
        } finally {
            r.close();
        }
        if (xml.indexOf("multistatus") < 0) {
            throw new Err(Err.NOT_DAV, "这个地址不是 WebDAV");
        }
        return parse(xml, base);
    }

    private static List<Entry> parse(String xml, String base) {
        List<Entry> out = new ArrayList<Entry>();
        String origin = originOf(base);
        try {
            XmlPullParser p = Xml.newPullParser();
            p.setInput(new StringReader(xml));
            Entry cur = null;
            boolean inResp = false;
            int ev;
            while ((ev = p.next()) != XmlPullParser.END_DOCUMENT) {
                if (ev == XmlPullParser.START_TAG) {
                    String n = p.getName();
                    if (n == null) continue;
                    // 各家前缀不一样（D: / d: / 无前缀），只看本地名
                    if ("response".equals(n)) {
                        cur = new Entry();
                        inResp = true;
                    } else if (inResp && cur != null) {
                        if ("href".equals(n)) {
                            String t = text(p);
                            if (t != null) cur.url = abs(origin, t.trim());
                        } else if ("displayname".equals(n)) {
                            String t = text(p);
                            if (t != null) cur.name = t.trim();
                        } else if ("collection".equals(n)) {
                            cur.dir = true;
                        } else if ("getcontentlength".equals(n)) {
                            String t = text(p);
                            try {
                                cur.size = Long.parseLong(t == null ? "0" : t.trim());
                            } catch (NumberFormatException ignored) {
                            }
                        }
                    }
                } else if (ev == XmlPullParser.END_TAG) {
                    String n = p.getName();
                    if ("response".equals(n) && cur != null) {
                        inResp = false;
                        finish(cur, base);
                        // 响应里第一个 response 是目录自己，不能当子目录再递归一遍，
                        // 否则自己包含自己，walk 会把同一批文件收好几遍
                        if (cur.url != null && !norm(cur.url).equals(norm(base))) out.add(cur);
                        cur = null;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    private static void finish(Entry e, String base) {
        if (e.url == null) return;
        if (e.name == null || e.name.length() == 0) {
            String p = e.url;
            if (p.endsWith("/")) p = p.substring(0, p.length() - 1);
            int i = p.lastIndexOf('/');
            e.name = i >= 0 ? p.substring(i + 1) : p;
            e.name = decode(e.name);
        }
        if (e.dir && !e.url.endsWith("/")) e.url = e.url + "/";
    }

    private static String text(XmlPullParser p) {
        try {
            return p.nextText();
        } catch (Throwable e) {
            return null;
        }
    }

    /** href 可能是 /path，也可能是完整 URL，统一拼成完整地址 */
    private static String abs(String origin, String href) {
        if (href.startsWith("http://") || href.startsWith("https://")) return href;
        if (href.startsWith("/")) return origin + href;
        return origin + "/" + href;
    }

    private static String originOf(String u) {
        try {
            URL x = new URL(encode(u));
            int port = x.getPort();
            return x.getProtocol() + "://" + x.getHost()
                    + (port > 0 && port != x.getDefaultPort() ? ":" + port : "");
        } catch (Throwable e) {
            return "";
        }
    }

    private static String norm(String u) {
        return u.endsWith("/") ? u.substring(0, u.length() - 1) : u;
    }

    public static boolean isAudio(String n) {
        String s = n.toLowerCase(Locale.US);
        return s.endsWith(".mp3") || s.endsWith(".ogg") || s.endsWith(".m4a")
                || s.endsWith(".aac") || s.endsWith(".flac") || s.endsWith(".wav")
                || s.endsWith(".opus") || s.endsWith(".wma") || s.endsWith(".mp4");
    }

    // ------------------------------------------------------------ 工具

    /** URL 里带中文和空格，URL 构造器不认，先按 UTF-8 转成 %XX */
    public static String encode(String url) {
        StringBuilder sb = new StringBuilder(url.length() + 32);
        for (int i = 0; i < url.length(); i++) {
            char c = url.charAt(i);
            if (c < 128 && c > 32 && " \"<>\\^`{|}".indexOf(c) < 0) {
                sb.append(c);
            } else {
                byte[] b;
                try {
                    b = String.valueOf(c).getBytes("UTF-8");
                } catch (Throwable e) {
                    continue;
                }
                for (byte x : b) sb.append('%')
                        .append(Character.toUpperCase(Character.forDigit((x >> 4) & 0xF, 16)))
                        .append(Character.toUpperCase(Character.forDigit(x & 0xF, 16)));
            }
        }
        return sb.toString();
    }

    static String decode(String s) {
        try {
            return java.net.URLDecoder.decode(s, "UTF-8");
        } catch (Throwable e) {
            return s;
        }
    }

    private static final char[] B64 =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/".toCharArray();

    static String b64(byte[] in) {
        StringBuilder sb = new StringBuilder(((in.length + 2) / 3) * 4);
        int i = 0;
        while (i + 2 < in.length) {
            int n = ((in[i] & 0xFF) << 16) | ((in[i + 1] & 0xFF) << 8) | (in[i + 2] & 0xFF);
            sb.append(B64[(n >> 18) & 63]).append(B64[(n >> 12) & 63])
                    .append(B64[(n >> 6) & 63]).append(B64[n & 63]);
            i += 3;
        }
        int left = in.length - i;
        if (left == 1) {
            int n = (in[i] & 0xFF) << 16;
            sb.append(B64[(n >> 18) & 63]).append(B64[(n >> 12) & 63]).append("==");
        } else if (left == 2) {
            int n = ((in[i] & 0xFF) << 16) | ((in[i + 1] & 0xFF) << 8);
            sb.append(B64[(n >> 18) & 63]).append(B64[(n >> 12) & 63])
                    .append(B64[(n >> 6) & 63]).append('=');
        }
        return sb.toString();
    }

    /** 读一行（\r\n 结尾），超长截断，别让畸形响应把内存吃光 */
    static String readLine(InputStream in) throws IOException {
        StringBuilder sb = new StringBuilder(64);
        int c;
        while ((c = in.read()) >= 0) {
            if (c == '\n') break;
            if (c != '\r') sb.append((char) c);
            if (sb.length() > 8192) break;
        }
        if (c < 0 && sb.length() == 0) return null;
        return sb.toString();
    }

    /** 定长流：读到 Content-Length 就停，剩下的交给 socket 关 */
    static class Fixed extends InputStream {
        private final InputStream in;
        private long left;

        Fixed(InputStream in, long n) {
            this.in = in;
            this.left = n;
        }

        @Override
        public int read() throws IOException {
            if (left <= 0) return -1;
            int c = in.read();
            if (c >= 0) left--;
            return c;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            if (left <= 0) return -1;
            int n = in.read(b, off, (int) Math.min(len, left));
            if (n > 0) left -= n;
            return n;
        }

        @Override
        public void close() throws IOException {
            in.close();
        }
    }

    /** chunked 流：很多服务端对 PROPFIND 用这个编码 */
    static class Chunked extends InputStream {
        private final InputStream in;
        private long left;
        private boolean done;

        Chunked(InputStream in) {
            this.in = in;
        }

        private boolean next() throws IOException {
            if (done) return false;
            String line = readLine(in);
            if (line == null) {
                done = true;
                return false;
            }
            int i = line.indexOf(';');
            if (i >= 0) line = line.substring(0, i);
            line = line.trim();
            if (line.length() == 0) return next();
            try {
                left = Long.parseLong(line, 16);
            } catch (NumberFormatException e) {
                done = true;
                return false;
            }
            if (left == 0) {
                while (true) {                 // 吃掉 trailer
                    String t = readLine(in);
                    if (t == null || t.length() == 0) break;
                }
                done = true;
                return false;
            }
            return true;
        }

        @Override
        public int read() throws IOException {
            if (left <= 0 && !next()) return -1;
            int c = in.read();
            if (c >= 0) {
                left--;
                if (left == 0) readLine(in);   // chunk 尾部的 CRLF
            }
            return c;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            if (left <= 0 && !next()) return -1;
            int n = in.read(b, off, (int) Math.min(len, left));
            if (n > 0) {
                left -= n;
                if (left == 0) readLine(in);
            }
            return n;
        }

        @Override
        public void close() throws IOException {
            in.close();
        }
    }
}

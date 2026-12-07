package cn.lanlan.yeche;

import android.content.Context;
import android.util.Log;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Locale;

/**
 * 本地 HTTP 代理：把 WebDAV 变成一个 MediaPlayer 认得的地址。
 *
 * MediaPlayer 能播 http://，但没法带 Authorization 头，WebDAV 的账号密码
 * 就递不进去。所以在这里起一个只监听 127.0.0.1 的小服务，路径里编着远端
 * 地址，收到请求后由我们去远端取，再把 Range 和状态码原样回给播放器。
 *
 * 只绑回环地址 + 路径里带一次性 token：同一个 WiFi 下的别人扫不到，
 * 就算扫到端口，没有 token 也取不到东西。
 */
public class LocalDav {

    private static final String TAG = "yeche";
    private static LocalDav I;

    private final Context app;
    private final String token;
    private ServerSocket server;
    private int port;

    private LocalDav(Context c) {
        this.app = c.getApplicationContext();
        this.token = Long.toHexString(Double.doubleToLongBits(Math.random()))
                + Long.toHexString(System.nanoTime());
    }

    public static synchronized LocalDav get(Context c) {
        if (I == null) I = new LocalDav(c);
        return I;
    }

    /** 懒启动，返回端口。起不来（端口被占之类）返回 0 */
    public synchronized int port() {
        if (port > 0) return port;
        try {
            server = new ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"));
            port = server.getLocalPort();
            Thread t = new Thread(new Runnable() {
                public void run() {
                    loop();
                }
            }, "dav-proxy");
            t.setDaemon(true);
            t.start();
            Log.i(TAG, "本地代理起来：" + port + " token=" + token);
        } catch (Throwable e) {
            Log.w(TAG, "本地代理起不来：" + e);
            port = 0;
        }
        return port;
    }

    /** 远端地址 → 给播放器用的本地地址。非 http(s)/smb 原样返回 */
    public String localize(String remote) {
        if (remote == null) return null;
        String r = remote.toLowerCase(Locale.US);
        boolean smb = r.startsWith("smb://");
        if (!smb && !r.startsWith("http://") && !r.startsWith("https://")) return remote;
        int p = port();
        if (p <= 0) return remote;          // 代理起不来就直连，能播不能带认证
        return "http://127.0.0.1:" + p + "/s/" + token + "/" + b64url(remote);
    }

    // ------------------------------------------------------------ 服务端

    private void loop() {
        while (true) {
            Socket s = null;
            try {
                s = server.accept();
            } catch (Throwable e) {
                Log.i(TAG, "代理停了：" + e);
                return;
            }
            final Socket cs = s;
            Thread t = new Thread(new Runnable() {
                public void run() {
                    serve(cs);
                }
            }, "dav-proxy-c");
            t.setDaemon(true);
            t.start();
        }
    }

    private void serve(Socket cs) {
        NetDav.Resp up = null;
        try {
            cs.setSoTimeout(15000);
            InputStream in = cs.getInputStream();
            String reqLine = NetDav.readLine(in);
            if (reqLine == null) return;
            String[] sp = reqLine.split(" ");
            if (sp.length < 2) return;
            String method = sp[0];
            String path = sp[1];

            long from = 0;
            long to = -1;
            while (true) {
                String line = NetDav.readLine(in);
                if (line == null || line.length() == 0) break;
                int i = line.indexOf(':');
                if (i <= 0) continue;
                String k = line.substring(0, i).trim().toLowerCase(Locale.US);
                String v = line.substring(i + 1).trim();
                if ("range".equals(k)) {
                    // bytes=12345-67890 或 bytes=12345-
                    int e = v.indexOf('=');
                    if (e > 0) {
                        String spec = v.substring(e + 1).trim();
                        int dash = spec.indexOf('-');
                        if (dash >= 0) {
                            try {
                                if (dash > 0) from = Long.parseLong(spec.substring(0, dash).trim());
                            } catch (NumberFormatException ignored) {
                            }
                            String tail = dash + 1 < spec.length()
                                    ? spec.substring(dash + 1).trim() : "";
                            if (tail.length() > 0) {
                                try {
                                    to = Long.parseLong(tail);
                                } catch (NumberFormatException ignored) {
                                }
                            }
                        }
                    }
                }
            }

            String pre = "/s/" + token + "/";
            if (!path.startsWith(pre)) {
                send(cs, 403, "no");
                return;
            }
            String remote = unb64url(path.substring(pre.length()));
            if (remote == null || remote.length() == 0) {
                send(cs, 400, "bad");
                return;
            }

            String[] auth = Library.authFor(app, remote);
            if (SmbNet.isSmb(remote)) {
                serveSmb(cs, remote, auth, from, to, method);
                return;
            }
            up = NetDav.request("GET", remote, auth == null ? null : auth[0],
                    auth == null ? null : auth[1], from, to, null);

            int code = up.code;
            long total = -1;
            String cr = up.h.get("content-range");
            if (cr != null) {
                int sl = cr.lastIndexOf('/');
                if (sl > 0) {
                    try {
                        total = Long.parseLong(cr.substring(sl + 1).trim());
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
            String lenH = up.h.get("content-length");

            // 远端不认 Range 时会回 200 全量：我们自己跳掉前面那段，再回 206，
            // 否则拖进度条就成了重新开始
            long skip = 0;
            if (from > 0 && code == 200) {
                skip = from;
                code = 206;
            }
            Log.i(TAG, "代理 " + (from > 0 || to >= 0 ? "Range " + from + "-" + to : "整段")
                    + " → 远端 " + up.code);

            StringBuilder h = new StringBuilder();
            h.append("HTTP/1.1 ").append(code)
                    .append(code == 206 ? " Partial Content" : " OK").append("\r\n");
            String ct = up.h.get("content-type");
            h.append("Content-Type: ").append(ct == null ? "audio/mpeg" : ct).append("\r\n");
            h.append("Accept-Ranges: bytes\r\n");
            h.append("Connection: close\r\n");
            if (code == 206) {
                long l = -1;
                if (lenH != null) {
                    try {
                        l = Long.parseLong(lenH.trim()) - skip;
                    } catch (NumberFormatException ignored) {
                    }
                }
                if (cr != null && skip == 0) {
                    h.append("Content-Range: ").append(cr).append("\r\n");
                } else if (total >= 0) {
                    h.append("Content-Range: bytes ").append(from).append('-')
                            .append(total - 1).append('/').append(total).append("\r\n");
                    if (l < 0) l = total - from;
                }
                if (l >= 0) h.append("Content-Length: ").append(l).append("\r\n");
            } else if (lenH != null) {
                h.append("Content-Length: ").append(lenH).append("\r\n");
            }
            h.append("\r\n");

            OutputStream os = cs.getOutputStream();
            os.write(h.toString().getBytes("UTF-8"));

            if ("HEAD".equals(method)) {
                os.flush();
                return;
            }

            byte[] buf = new byte[32 * 1024];
            long dropped = 0;
            int n;
            while ((n = up.body.read(buf)) > 0) {
                if (dropped < skip) {
                    long need = Math.min(n, skip - dropped);
                    dropped += need;
                    if (need == n) continue;
                    os.write(buf, (int) need, (int) (n - need));
                } else {
                    os.write(buf, 0, n);
                }
            }
            os.flush();
        } catch (Throwable e) {
            // 播放器拖进度条时会主动断开旧连接，这不是错，别刷日志
            String m = String.valueOf(e.getMessage());
            if (m.indexOf("Broken pipe") < 0 && m.indexOf("reset") < 0
                    && m.indexOf("Socket closed") < 0) {
                Log.i(TAG, "代理连接结束：" + e);
            }
        } finally {
            if (up != null) up.close();
            try {
                cs.close();
            } catch (Throwable ignored) {
            }
        }
    }

    /**
     * SMB 走这条路：远端不是 HTTP，没法像 WebDAV 那样把上游响应抄一遍，
     * 就自己组 206。SmbRandomAccessFile 能 seek，所以拖进度条只是换个偏移，
     * 不用把前面那段重新读一遍。
     */
    private void serveSmb(Socket cs, String remote, String[] auth,
                          long from, long to, String method) {
        SmbNet.Sess s = null;
        try {
            s = SmbNet.open(remote, auth == null ? null : auth[0],
                    auth == null ? null : auth[1], from < 0 ? 0 : from);
            long total = s.total;
            if (total <= 0) {
                send(cs, 404, "empty");
                return;
            }
            long start = from < 0 ? 0 : from;
            if (start > total) start = total;
            long end = to >= 0 ? Math.min(to, total - 1) : total - 1;
            long len = end - start + 1;

            StringBuilder h = new StringBuilder();
            h.append("HTTP/1.1 206 Partial Content\r\n");
            h.append("Content-Type: ").append(mimeOf(remote)).append("\r\n");
            h.append("Accept-Ranges: bytes\r\n");
            h.append("Content-Range: bytes ").append(start).append('-')
                    .append(end).append('/').append(total).append("\r\n");
            h.append("Content-Length: ").append(len).append("\r\n");
            h.append("Connection: close\r\n\r\n");

            OutputStream os = cs.getOutputStream();
            os.write(h.toString().getBytes("UTF-8"));
            if ("HEAD".equals(method)) {
                os.flush();
                return;
            }

            byte[] buf = new byte[32 * 1024];
            long sent = 0;
            while (sent < len) {
                int want = (int) Math.min(buf.length, len - sent);
                int n = s.read(buf, 0, want);
                if (n <= 0) break;
                os.write(buf, 0, n);
                sent += n;
            }
            os.flush();
            Log.i(TAG, "SMB 代理 " + start + "-" + end + " / " + total);
        } catch (Throwable e) {
            String m = String.valueOf(e.getMessage());
            if (m.indexOf("Broken pipe") < 0 && m.indexOf("reset") < 0
                    && m.indexOf("Socket closed") < 0) {
                Log.w(TAG, "SMB 代理失败：" + e);
                send(cs, 502, "smb");
            }
        } finally {
            if (s != null) s.close();
        }
    }

    /** 只判后缀，够用：播放器认 container 是看内容的，这里的 type 只是礼貌 */
    private static String mimeOf(String u) {
        String s = u == null ? "" : u.toLowerCase(Locale.US);
        if (s.endsWith(".m4a") || s.endsWith(".m4b") || s.endsWith(".aac")
                || s.endsWith(".mp4")) return "audio/mp4";
        if (s.endsWith(".flac")) return "audio/flac";
        if (s.endsWith(".wav")) return "audio/wav";
        if (s.endsWith(".ogg") || s.endsWith(".opus")) return "audio/ogg";
        return "audio/mpeg";
    }

    private void send(Socket cs, int code, String msg) {
        try {
            OutputStream os = cs.getOutputStream();
            byte[] b = msg.getBytes("UTF-8");
            os.write(("HTTP/1.1 " + code + " X\r\nContent-Length: " + b.length
                    + "\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));
            os.write(b);
            os.flush();
        } catch (Throwable ignored) {
        }
    }

    // ------------------------------------------------------------ base64url

    private static final char[] U =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_".toCharArray();

    static String b64url(String s) {
        byte[] in;
        try {
            in = s.getBytes("UTF-8");
        } catch (Throwable e) {
            return "";
        }
        StringBuilder sb = new StringBuilder(((in.length + 2) / 3) * 4);
        int i = 0;
        while (i + 2 < in.length) {
            int n = ((in[i] & 0xFF) << 16) | ((in[i + 1] & 0xFF) << 8) | (in[i + 2] & 0xFF);
            sb.append(U[(n >> 18) & 63]).append(U[(n >> 12) & 63])
                    .append(U[(n >> 6) & 63]).append(U[n & 63]);
            i += 3;
        }
        int left = in.length - i;
        if (left == 1) {
            int n = (in[i] & 0xFF) << 16;
            sb.append(U[(n >> 18) & 63]).append(U[(n >> 12) & 63]);
        } else if (left == 2) {
            int n = ((in[i] & 0xFF) << 16) | ((in[i + 1] & 0xFF) << 8);
            sb.append(U[(n >> 18) & 63]).append(U[(n >> 12) & 63]).append(U[(n >> 6) & 63]);
        }
        return sb.toString();
    }

    static String unb64url(String s) {
        if (s == null) return null;
        byte[] out = new byte[s.length() * 3 / 4 + 3];
        int oi = 0, buf = 0, bits = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            int v;
            if (c >= 'A' && c <= 'Z') v = c - 'A';
            else if (c >= 'a' && c <= 'z') v = c - 'a' + 26;
            else if (c >= '0' && c <= '9') v = c - '0' + 52;
            else if (c == '-') v = 62;
            else if (c == '_') v = 63;
            else continue;
            buf = (buf << 6) | v;
            bits += 6;
            if (bits >= 8) {
                bits -= 8;
                out[oi++] = (byte) ((buf >> bits) & 0xFF);
            }
        }
        try {
            return new String(out, 0, oi, "UTF-8");
        } catch (Throwable e) {
            return null;
        }
    }
}

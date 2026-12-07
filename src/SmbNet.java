package cn.lanlan.yeche;

import jcifs.CIFSContext;
import jcifs.Configuration;
import jcifs.config.BaseConfiguration;
import jcifs.context.BaseContext;
import jcifs.smb.NtlmPasswordAuthenticator;
import jcifs.smb.SmbAuthException;
import jcifs.smb.SmbException;
import jcifs.smb.SmbFile;
import jcifs.smb.SmbRandomAccessFile;

import java.io.Closeable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * SMB：走 jcifs-ng，SMB2 协商默认开着。
 *
 * 地址写成 smb://主机/共享名[/子目录]，列目录时末尾会补斜杠 —— 少了斜杠
 * jcifs 把它当文件，listFiles 直接返回 null。
 *
 * 播放不在这里return InputStream：走 SmbRandomAccessFile 随机读，
 * 交给 LocalDav 那个本地代理按 Range 吐给 MediaPlayer。拖进度条时
 * 只需 seek，不必从头再下一遍。
 */
public class SmbNet {

    /**
     * jcifs 算 NTLMv2 要 MD4，默认去 new BouncyCastleProvider()，Android 上没有这个类。
     * 把只带 MD4 的壳塞给它。必须早于任何 MD4 使用，所以放静态块。
     */
    static {
        try {
            jcifs.util.Crypto.initProvider(new MiniCrypto());
        } catch (Throwable ignore) {
            // 已经初始化过就算了
        }
    }

    /** 同一个账号密码复用一份上下文，别每列一层目录就重新握手一次 */
    private static final Map<String, CIFSContext> POOL = new HashMap<String, CIFSContext>();

    private static synchronized CIFSContext ctx(String user, String pass) {
        String u = user == null ? "" : user;
        String p = pass == null ? "" : pass;
        String k = u + "\u0000" + p;
        CIFSContext c = POOL.get(k);
        if (c != null) return c;

        Configuration cfg;
        try {
            cfg = new BaseConfiguration(true);
        } catch (Exception e) {
            // BaseConfiguration 的构造声明了受检异常，调用方统一按「连不上」处理
            throw new RuntimeException(e);
        }
        // 必须传 true：BaseConfiguration(false) 不给方言版本设默认值，
        // 连接时 getMinimumVersion() 返回 null，抛空指针，表现成 "Failed to connect: 0.0.0.0<00>"。
        // 另外 Android 自带 org.bouncycastle 只有 provider、没有 asn1，
        // 走 SPNEGO 会在 NegTokenInit 初始化时 NoClassDefFoundError，
        // 打开裸 NTLM 就不碰 SPNEGO。这两个字段没有 setter，只能反射。
        try {
            java.lang.reflect.Field uf = BaseConfiguration.class.getDeclaredField("useRawNTLM");
            uf.setAccessible(true);
            uf.setBoolean(cfg, true);
            java.lang.reflect.Field vf = BaseConfiguration.class.getDeclaredField("minimumVersion");
            vf.setAccessible(true);
            if (vf.get(cfg) == null) vf.set(cfg, jcifs.DialectVersion.SMB202);
        } catch (Throwable ignore) {
            // 反射失败就走默认，至少不比原来更差
        }
        c = new BaseContext(cfg).withCredentials(
                new NtlmPasswordAuthenticator("", u, p));
        if (POOL.size() > 4) POOL.clear();     // 换过几个账号就别攒着了
        POOL.put(k, c);
        return c;
    }

    // ------------------------------------------------------------ 列目录

    /** 递归列出音频。depth 是还能往下钻几层，1 表示只这一层 */
    public static List<NetDav.Entry> listAll(String base, String user, String pass,
                                            int maxDepth) throws NetDav.Err {
        List<NetDav.Entry> out = new ArrayList<NetDav.Entry>();
        walk(base, user, pass, maxDepth, "", out);
        return out;
    }

    private static void walk(String url, String user, String pass, int depth,
                             String prefix, List<NetDav.Entry> out) throws NetDav.Err {
        List<NetDav.Entry> here = list(url, user, pass);
        List<String> dirs = new ArrayList<String>();
        List<String> names = new ArrayList<String>();
        for (NetDav.Entry e : here) {
            if (e.dir) {
                if (depth > 0) {
                    dirs.add(e.url);
                    names.add(e.name);
                }
            } else if (NetDav.isAudio(e.name)) {
                e.name = prefix.length() == 0 ? e.name : prefix + "/" + e.name;
                out.add(e);
            }
        }
        for (int i = 0; i < dirs.size(); i++) {
            String sub = prefix.length() == 0 ? names.get(i) : prefix + "/" + names.get(i);
            try {
                walk(dirs.get(i), user, pass, depth - 1, sub, out);
            } catch (NetDav.Err e) {
                // 子目录没权限不该拖垮整棵树
                android.util.Log.i("yeche", "跳过子目录 " + dirs.get(i) + "：" + e.getMessage());
            }
        }
    }

    /** 只列一层 */
    public static List<NetDav.Entry> list(String url, String user, String pass)
            throws NetDav.Err {
        String base = dirUrl(url);
        List<NetDav.Entry> out = new ArrayList<NetDav.Entry>();
        SmbFile[] fs;
        try {
            // 不要自己转 %XX：实测 jcifs 的构造函数不 unescape，喂编码过的地址
            // 会把 %E5%A4%9C 当成文件名，服务端回 STATUS_OBJECT_NAME_NOT_FOUND。
            // 它自己的 getPath() 就是「原样地址」，两边对称。
            SmbFile d = new SmbFile(base, ctx(user, pass));
            fs = d.listFiles();
        } catch (SmbAuthException e) {
            throw new NetDav.Err(NetDav.Err.AUTH, "auth");
        } catch (SmbException e) {
            throw map(e);
        } catch (Throwable e) {
            throw new NetDav.Err(NetDav.Err.NET, msg(e));
        }
        if (fs == null) return out;
        for (SmbFile f : fs) {
            try {
                String name = f.getName();
                if (name.endsWith("/")) name = name.substring(0, name.length() - 1);
                if (name.length() == 0 || ".".equals(name) || "..".equals(name)) continue;
                boolean dir = f.isDirectory();
                // 名字按原样显示；万一 jcifs 给回的是编码过的，解一次
                if (name.indexOf('%') >= 0) {
                    try {
                        name = java.net.URLDecoder.decode(name, "UTF-8");
                    } catch (Throwable ignored) {
                    }
                }
                NetDav.Entry e = new NetDav.Entry();
                e.dir = dir;
                e.name = name;
                e.url = base + name + (dir ? "/" : "");
                e.size = dir ? 0 : f.length();
                out.add(e);
            } catch (Throwable ignored) {
                // 单个条目读属性失败就跳过，别整层报错
            }
        }
        return out;
    }

    // ------------------------------------------------------------ 随机读

    /** 给本地代理用：从 from 开始读，total 是全文件长度 */
    public static Sess open(String url, String user, String pass, long from)
            throws NetDav.Err {
        try {
            SmbFile f = new SmbFile(url, ctx(user, pass));
            long total = f.length();
            SmbRandomAccessFile raf = new SmbRandomAccessFile(f, "r");
            if (from > 0) raf.seek(from);
            return new Sess(raf, total);
        } catch (SmbAuthException e) {
            throw new NetDav.Err(NetDav.Err.AUTH, "auth");
        } catch (SmbException e) {
            throw map(e);
        } catch (Throwable e) {
            throw new NetDav.Err(NetDav.Err.NET, msg(e));
        }
    }

    public static class Sess implements Closeable {
        public final SmbRandomAccessFile raf;
        public final long total;

        Sess(SmbRandomAccessFile r, long t) {
            raf = r;
            total = t;
        }

        public int read(byte[] b, int off, int len) {
            try {
                return raf.read(b, off, len);
            } catch (Throwable e) {
                return -1;
            }
        }

        public void close() {
            try {
                raf.close();
            } catch (Throwable ignored) {
            }
        }
    }

    // ------------------------------------------------------------ 小工具

    /** 目录地址补尾斜杠 */
    static String dirUrl(String url) {
        String u = url == null ? "" : url.trim();
        if (u.length() == 0) return u;
        return u.endsWith("/") ? u : u + "/";
    }

    static boolean isSmb(String url) {
        return url != null && url.toLowerCase(java.util.Locale.US).startsWith("smb://");
    }

    /**
     * 把 jcifs 的异常翻成人能照着改的三种：密码不对 / 路径不对 / 连不上。
     *
     * 不能按 message 里有没有 "BAD_NETWORK" 这种字样判断 —— jcifs 抛出来的
     * 是给人看的本地化文本（"The network name cannot be found."），状态码才可靠。
     */
    private static NetDav.Err map(SmbException e) {
        String m = msg(e);
        int st = 0;
        try {
            st = e.getNtStatus();
        } catch (Throwable ignored) {
        }
        switch (st) {
            case 0xC0000022:            // ACCESS_DENIED
            case 0xC000006D:            // LOGON_FAILURE
            case 0xC000006E:            // ACCOUNT_RESTRICTION
            case 0xC000006F:            // INVALID_LOGON_HOURS
            case 0xC0000070:            // INVALID_WORKSTATION
            case 0xC0000071:            // PASSWORD_EXPIRED
            case 0xC0000072:            // ACCOUNT_DISABLED
            case 0xC0000234:            // ACCOUNT_LOCKED_OUT
                return new NetDav.Err(NetDav.Err.AUTH, m);
            case 0xC00000CC:            // BAD_NETWORK_NAME：共享名写错
            case 0xC0000034:            // OBJECT_NAME_NOT_FOUND
            case 0xC000003A:            // PATH_NOT_FOUND
            case 0xC00000A1:            // BAD_PATHNAME
            case 0xC000000F:            // NO_SUCH_FILE
                return new NetDav.Err(NetDav.Err.NOT_DAV, m);
            default:
                break;
        }
        if (e instanceof SmbAuthException) return new NetDav.Err(NetDav.Err.AUTH, m);
        return new NetDav.Err(NetDav.Err.NET, m);
    }

    private static String msg(Throwable e) {
        if (e == null) return "?";
        String s = e.getMessage();
        if (s == null || s.length() == 0) s = e.getClass().getSimpleName();
        return s;
    }
}

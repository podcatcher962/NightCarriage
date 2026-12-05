package cn.lanlan.yeche;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.provider.DocumentsContract;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 曲库：导入过的文件夹、散装单曲、收藏、排序方式。
 *
 * 1.5 之前这里只有一个 Set&lt;String&gt; trees，界面把所有文件夹里的曲目
 * 摊成一锅。1.6 起每个导入的文件夹是一个「列表」，散装单曲合成一个
 * 「单曲」列表，各自独立显示、独立排序。
 *
 * 存盘用 TSV 而不是 JSON：字段里不会出现制表符和换行，写的时候替换成
 * 空格就行；解析不用引号转义，出错也好人工看。
 *
 * 时长单独缓存一份。MediaMetadataRetriever 每条要几十毫秒，五百条就是
 * 二十多秒，每次启动重读一遍没人受得了。
 */
public class Library {

    /** 用户导入的两种来源。内置样本不在这里，它由 MainActivity 单独管。 */
    public static final int K_TREE = 1;
    public static final int K_FILES = 2;
    /** 自己攒的播放列表：存的是引用，不复制文件，顺序就是加入顺序 */
    public static final int K_LIST = 3;
    /** WebDAV 上的目录。曲目 uri 就是远端地址，播的时候由本地代理加认证 */
    public static final int K_NET = 4;

    public static final int SORT_NAME = 0;
    public static final int SORT_MTIME = 1;
    public static final int SORT_SIZE = 2;
    public static final int SORT_DUR = 3;
    public static final int SORT_ADD = 4;

    public static class Track {
        public String uri;
        public String name;
        public String desc;
        /** 所属列表的 key，播放历史与收藏靠它回指 */
        public String key;
        public int sec;
        public long size;
        public long added;
        public long mtime;
    }

    public static class Source {
        public String key;
        public String name;
        public int kind;
        /** 只有自定义列表用：收藏过的排到前面，夜里少找一次 */
        public boolean fav;
        /** 授权失效：不报错、不静默，列表上给一条能点的提示 */
        public boolean stale;
        public final List<Track> tracks = new ArrayList<Track>();
    }

    public final List<Source> sources = new ArrayList<Source>();
    public final Set<String> favs = new LinkedHashSet<String>();
    public int sort = SORT_NAME;

    /**
     * 网络来源的账号密码，key 是远端根地址。
     *
     * 单独存 net.tsv，不混进 library.tsv —— 那份会被导出、会被截图，
     * 而且清曲库时不该顺手把密码也清掉。
     */
    public final Map<String, String[]> net = new HashMap<String, String[]>();

    private final Map<String, Integer> durCache = new HashMap<String, Integer>();

    private File libFile;
    private File durFile;
    private File netFile;

    // ------------------------------------------------------------ 读写

    public void load(Context c) {
        File dir = c.getFilesDir();
        libFile = new File(dir, "library.tsv");
        durFile = new File(dir, "durations.tsv");
        netFile = new File(dir, "net.tsv");
        sources.clear();
        favs.clear();
        net.clear();
        loadDur();
        loadNet();
        if (!libFile.exists()) return;
        BufferedReader r = null;
        try {
            r = new BufferedReader(new InputStreamReader(new FileInputStream(libFile), "UTF-8"));
            String line;
            Source cur = null;
            while ((line = r.readLine()) != null) {
                String[] p = line.split("\t", -1);
                if (p.length < 2) continue;
                if ("S".equals(p[0]) && p.length >= 4) {
                    Source s = new Source();
                    s.kind = num(p[1], K_TREE);
                    s.key = p[2];
                    s.name = p[3];
                    // 第五列是 1.7 才加的；老文件只有四列，读出来当没收藏
                    s.fav = p.length >= 5 && "1".equals(p[4].trim());
                    sources.add(s);
                    cur = s;
                } else if ("T".equals(p[0]) && p.length >= 9 && cur != null) {
                    Track t = new Track();
                    t.key = p[1];
                    t.uri = p[2];
                    t.name = p[3];
                    t.desc = p[4];
                    t.sec = num(p[5], 0);
                    t.size = lng(p[6]);
                    t.added = lng(p[7]);
                    t.mtime = lng(p[8]);
                    cur.tracks.add(t);
                } else if ("F".equals(p[0]) && p.length >= 2) {
                    favs.add(p[1]);
                } else if ("P".equals(p[0]) && p.length >= 3) {
                    sort = num(p[1], SORT_NAME);
                }
            }
        } catch (Throwable ignored) {
        } finally {
            close(r);
        }
    }

    public void save() {
        if (libFile == null) return;
        StringBuilder sb = new StringBuilder();
        for (Source s : sources) {
            sb.append("S\t").append(s.kind).append('\t').append(esc(s.key))
                    .append('\t').append(esc(s.name)).append('\t')
                    .append(s.fav ? 1 : 0).append('\n');
            for (Track t : s.tracks) {
                sb.append("T\t").append(esc(t.key)).append('\t').append(esc(t.uri))
                        .append('\t').append(esc(t.name)).append('\t').append(esc(t.desc))
                        .append('\t').append(t.sec).append('\t').append(t.size)
                        .append('\t').append(t.added).append('\t').append(t.mtime).append('\n');
            }
        }
        for (String f : favs) sb.append("F\t").append(esc(f)).append('\n');
        sb.append("P\t").append(sort).append("\t0\n");
        write(libFile, sb.toString());
        saveDur();
        saveNet();
    }

    /** net.tsv：每行「根地址 \t 账号 \t 密码」。地址里不会有制表符，不用转义 */
    private void loadNet() {
        if (netFile == null || !netFile.exists()) return;
        BufferedReader r = null;
        try {
            r = new BufferedReader(new InputStreamReader(new FileInputStream(netFile), "UTF-8"));
            String line;
            while ((line = r.readLine()) != null) {
                String[] p = line.split("\t", -1);
                if (p.length < 3 || p[0].length() == 0) continue;
                net.put(p[0], new String[]{p[1], p[2]});
            }
        } catch (Throwable ignored) {
        } finally {
            close(r);
        }
    }

    private void saveNet() {
        if (netFile == null) return;
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String[]> e : net.entrySet()) {
            String[] v = e.getValue();
            sb.append(e.getKey()).append('\t').append(v[0]).append('\t').append(v[1]).append('\n');
        }
        write(netFile, sb.toString());
    }

    /**
     * 给本地代理用：这个远端地址该用哪套账号。
     * 按最长前缀匹配 —— 一个 NAS 上可能挂了两个账号能进的目录。
     */
    public static String[] authFor(Context c, String url) {
        File f = new File(c.getFilesDir(), "net.tsv");
        if (!f.exists()) return null;
        long mt = f.lastModified();
        if (cache == null || cacheAt != mt || !cacheFile.equals(f)) {
            Map<String, String[]> m = new HashMap<String, String[]>();
            BufferedReader r = null;
            try {
                r = new BufferedReader(new InputStreamReader(new FileInputStream(f), "UTF-8"));
                String line;
                while ((line = r.readLine()) != null) {
                    String[] p = line.split("\t", -1);
                    if (p.length >= 3) m.put(p[0], new String[]{p[1], p[2]});
                }
            } catch (Throwable ignored) {
            } finally {
                close(r);
            }
            cache = m;
            cacheAt = mt;
            cacheFile = f;
        }
        String best = null;
        String[] hit = null;
        for (Map.Entry<String, String[]> e : cache.entrySet()) {
            if (url.startsWith(e.getKey())
                    && (best == null || e.getKey().length() > best.length())) {
                best = e.getKey();
                hit = e.getValue();
            }
        }
        return hit;
    }

    private static Map<String, String[]> cache;
    private static long cacheAt;
    private static File cacheFile = new File("");

    private void loadDur() {
        durCache.clear();
        if (durFile == null || !durFile.exists()) return;
        BufferedReader r = null;
        try {
            r = new BufferedReader(new InputStreamReader(new FileInputStream(durFile), "UTF-8"));
            String line;
            while ((line = r.readLine()) != null) {
                int i = line.indexOf('\t');
                if (i <= 0) continue;
                durCache.put(line.substring(0, i), num(line.substring(i + 1), 0));
            }
        } catch (Throwable ignored) {
        } finally {
            close(r);
        }
    }

    private void saveDur() {
        if (durFile == null) return;
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Integer> e : durCache.entrySet()) {
            sb.append(e.getKey()).append('\t').append(e.getValue()).append('\n');
        }
        write(durFile, sb.toString());
    }

    // ------------------------------------------------------------ 增删

    public Source find(String key) {
        for (Source s : sources) if (s.key.equals(key)) return s;
        return null;
    }

    public Source addTree(String key, String name) {
        Source s = find(key);
        if (s != null) return s;
        s = new Source();
        s.kind = K_TREE;
        s.key = key;
        s.name = name == null || name.length() == 0 ? "未命名" : name;
        sources.add(s);
        return s;
    }

    /** 网络位置：key 就是远端根地址，同一个地址加两次还是同一张卡 */
    public Source addNet(String key, String name) {
        Source s = find(key);
        if (s != null) return s;
        s = new Source();
        s.kind = K_NET;
        s.key = key;
        s.name = name == null || name.length() == 0 ? "网络位置" : name;
        sources.add(s);
        return s;
    }

    /** 散装单曲合成一个列表，key 固定，免得导几次出来好几个「单曲」 */
    public Source filesSource() {
        Source s = find("files");
        if (s == null) {
            s = new Source();
            s.kind = K_FILES;
            s.key = "files";
            s.name = "单曲";
            sources.add(s);
        }
        return s;
    }

    /**
     * 新建一个自定义列表。
     *
     * key 用时间戳而不是名字：名字随时能改，key 是曲目回指的依据，
     * 改了名就对不上了。前缀 pl 也不会跟 content:// 的文件夹 key 撞。
     */
    public Source newList(String name) {
        Source s = new Source();
        s.kind = K_LIST;
        s.key = "pl" + System.currentTimeMillis();
        String n = name == null ? "" : name.trim();
        if (n.length() == 0) n = "新列表";
        // 两个同名的「睡前清单」在总览里分不出来，顺手加个序号
        String base = n;
        int i = 2;
        while (listNameTaken(n)) {
            n = base + " " + i;
            i++;
        }
        s.name = n;
        sources.add(s);
        return s;
    }

    private boolean listNameTaken(String n) {
        for (Source s : sources) {
            if (s.kind == K_LIST && n.equals(s.name)) return true;
        }
        return false;
    }

    /** 总览里的顺序：收藏过的先冒头，其余按建立的先后 */
    public List<Source> playlists() {
        List<Source> hit = new ArrayList<Source>();
        List<Source> rest = new ArrayList<Source>();
        for (Source s : sources) {
            if (s.kind != K_LIST) continue;
            if (s.fav) hit.add(s);
            else rest.add(s);
        }
        hit.addAll(rest);
        return hit;
    }

    public boolean listHas(Source s, String uri) {
        if (s == null || uri == null) return false;
        for (Track t : s.tracks) if (uri.equals(t.uri)) return true;
        return false;
    }

    /**
     * 把一条曲目加进自定义列表。
     *
     * 存的是引用（uri 加上当时的标题、时长），不复制文件：一个文件可以被
     * 好几个列表同时引用，也不占第二份空间。已经在这列表里就返回 null，
     * 界面据此提示「已经在里面了」，而不是默默加出两条一样的。
     */
    public Track addToList(Source s, Track from) {
        if (s == null || from == null || from.uri == null) return null;
        if (listHas(s, from.uri)) return null;
        Track t = new Track();
        t.key = s.key;
        t.uri = from.uri;
        t.name = from.name;
        t.desc = from.desc;
        t.sec = from.sec;
        t.size = from.size;
        t.mtime = from.mtime;
        t.added = System.currentTimeMillis();
        s.tracks.add(t);
        return t;
    }

    public void remove(Source s) {
        sources.remove(s);
        for (Track t : s.tracks) durCache.remove(t.uri);
    }

    /**
     * 从列表里去掉一条（只是不再显示，文件本身不动）。
     *
     * 自定义列表移出去不算「不要这条」——同一个文件可能还留在别的列表、
     * 还收在收藏里；只有从导入的来源里移出，才顺手把收藏也去掉。
     */
    public void removeTrack(Source s, Track t) {
        if (s == null) return;
        s.tracks.remove(t);
        if (s.kind != K_LIST) favs.remove(t.uri);
    }

    public boolean isFav(String uri) {
        return uri != null && favs.contains(uri);
    }

    public void toggleFav(String uri) {
        if (uri == null) return;
        if (!favs.remove(uri)) favs.add(uri);
    }

    /** 收藏按加入顺序倒着给，最近收的排前面 */
    public List<Track> favTracks() {
        List<Track> out = new ArrayList<Track>();
        List<String> keys = new ArrayList<String>(favs);
        for (int i = keys.size() - 1; i >= 0; i--) {
            Track t = byUri(keys.get(i));
            if (t != null) out.add(t);
        }
        return out;
    }

    public Track byUri(String uri) {
        if (uri == null) return null;
        for (Source s : sources) {
            for (Track t : s.tracks) if (uri.equals(t.uri)) return t;
        }
        return null;
    }

    // ------------------------------------------------------------ 扫描

    /**
     * 重扫一个文件夹。
     *
     * 先扫进临时列表，成功了再整体替换：界面每秒都在读 s.tracks，
     * 一边 clear 一边 add 会让它读到半截列表。
     * 扫不动时保留原来那批（只是标 stale），总比让用户看着空列表好。
     */
    public boolean scan(Context c, Source s) {
        if (s.kind == K_FILES || s.kind == K_LIST) {
            // 散装单曲没有目录可扫；自定义列表是引用，更不能重扫，
            // 一扫就把用户自己排的顺序和挑过的曲目全冲掉了
            s.stale = false;
            return true;
        }
        Source tmp = new Source();
        tmp.key = s.key;
        tmp.kind = s.kind;
        tmp.name = s.name;
        boolean ok;
        try {
            Uri tree = Uri.parse(s.key);
            ok = walk(c, tree, DocumentsContract.getTreeDocumentId(tree), tmp, 0);
        } catch (Throwable e) {
            ok = false;
        }
        if (ok) {
            s.tracks.clear();
            s.tracks.addAll(tmp.tracks);
        }
        s.stale = !ok;
        return ok;
    }

    /**
     * 返回 false 只代表「这个目录读不动」，不代表这里没有音频。
     * 两者要分开：权限失效可以说清楚，空文件夹不该报警。
     */
    private boolean walk(Context c, Uri tree, String docId, Source s, int depth) {
        if (depth > 6) return true;
        if (s.tracks.size() >= 2000) return true;
        Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId);
        Cursor cur = null;
        try {
            cur = c.getContentResolver().query(children, new String[]{
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE,
                    DocumentsContract.Document.COLUMN_SIZE,
                    DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            }, null, null, null);
            if (cur == null) return false;
            while (cur.moveToNext()) {
                String cid = cur.getString(0);
                String name = cur.getString(1);
                String mime = cur.getString(2);
                long size = cur.getLong(3);
                long mt = cur.getLong(4);
                if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) {
                    walk(c, tree, cid, s, depth + 1);
                    continue;
                }
                if (!isAudio(name, mime)) continue;
                Track t = new Track();
                t.key = s.key;
                t.uri = DocumentsContract.buildDocumentUriUsingTree(tree, cid).toString();
                t.name = cleanName(name);
                t.size = size;
                t.mtime = mt;
                t.added = System.currentTimeMillis();
                Rail.R rr = Rail.parse(name);
                if (rr != null) {
                    t.name = rr.title;
                    t.desc = rr.sub;
                }
                t.sec = durOf(c, t.uri);
                s.tracks.add(t);
            }
        } catch (Throwable ignored) {
            return false;
        } finally {
            if (cur != null) cur.close();
        }
        return true;
    }

    /** 单文件导入时用：把一个 content:// 直接做成一条曲目 */
    public Track one(Context c, Uri u, String display) {
        Track t = new Track();
        t.uri = u.toString();
        t.key = "files";
        t.name = cleanName(display);
        t.added = System.currentTimeMillis();
        t.sec = durOf(c, t.uri);
        Rail.R rr = Rail.parse(display);
        if (rr != null) {
            t.name = rr.title;
            t.desc = rr.sub;
        }
        return t;
    }

    private int durOf(Context c, String uri) {
        Integer got = durCache.get(uri);
        if (got != null) return got;
        int sec = readDuration(c, uri);
        durCache.put(uri, sec);
        return sec;
    }

    public static int readDuration(Context c, String uri) {
        MediaMetadataRetriever mm = new MediaMetadataRetriever();
        try {
            mm.setDataSource(c, Uri.parse(uri));
            String d = mm.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            return d == null ? 0 : (int) (Long.parseLong(d) / 1000);
        } catch (Throwable e) {
            return 0;
        } finally {
            try { mm.release(); } catch (Throwable ignored) {}
        }
    }

    public static boolean isAudio(String name, String mime) {
        if (mime != null && mime.startsWith("audio/")) return true;
        if (name == null) return false;
        String n = name.toLowerCase(Locale.US);
        return n.endsWith(".mp3") || n.endsWith(".m4a") || n.endsWith(".aac")
                || n.endsWith(".ogg") || n.endsWith(".oga") || n.endsWith(".opus")
                || n.endsWith(".flac") || n.endsWith(".wav") || n.endsWith(".wma")
                || n.endsWith(".mp4") || n.endsWith(".mkv") || n.endsWith(".m4b");
    }

    public static String cleanName(String n) {
        if (n == null) return "未命名";
        int i = n.lastIndexOf('.');
        if (i > 0) n = n.substring(0, i);
        return n.replace('_', ' ').trim();
    }

    // ------------------------------------------------------------ 排序

    /** 排完返回新列表，不动原顺序：原顺序是用户导入的顺序，删掉再排就回不去了 */
    public List<Track> sorted(List<Track> in) {
        List<Track> out = new ArrayList<Track>(in);
        final Collator col = Collator.getInstance(Locale.CHINA);
        Comparator<Track> byName = new Comparator<Track>() {
            @Override
            public int compare(Track a, Track b) {
                return col.compare(a.name == null ? "" : a.name, b.name == null ? "" : b.name);
            }
        };
        if (sort == SORT_MTIME) {
            Collections.sort(out, new Comparator<Track>() {
                @Override
                public int compare(Track a, Track b) {
                    return Long.valueOf(b.mtime).compareTo(a.mtime);
                }
            });
        } else if (sort == SORT_SIZE) {
            Collections.sort(out, new Comparator<Track>() {
                @Override
                public int compare(Track a, Track b) {
                    return Long.valueOf(b.size).compareTo(a.size);
                }
            });
        } else if (sort == SORT_DUR) {
            Collections.sort(out, new Comparator<Track>() {
                @Override
                public int compare(Track a, Track b) {
                    return Integer.valueOf(b.sec).compareTo(a.sec);
                }
            });
        } else if (sort == SORT_ADD) {
            // 保持导入顺序，什么都不做
        } else {
            Collections.sort(out, byName);
        }
        return out;
    }

    public static String sortName(int s) {
        if (s == SORT_MTIME) return T.s("sort_time");
        if (s == SORT_SIZE) return T.s("sort_size");
        if (s == SORT_DUR) return T.s("sort_dur");
        if (s == SORT_ADD) return T.s("sort_add");
        return T.s("sort_name");
    }

    // ------------------------------------------------------------ 历史

    /** 最近播放：服务写，界面读。一行一条，新的在前 */
    public static List<Track> history(Context c) {
        List<Track> out = new ArrayList<Track>();
        SharedPreferences sp = c.getSharedPreferences("yeche", Context.MODE_PRIVATE);
        String all = sp.getString("hist", "");
        for (String line : all.split("\n")) {
            if (line.trim().length() == 0) continue;
            String[] p = line.split("\t", -1);
            if (p.length < 2) continue;
            Track t = new Track();
            t.uri = p[0];
            t.name = p[1];
            t.sec = p.length > 2 ? num(p[2], 0) : 0;
            t.key = "hist";
            out.add(t);
        }
        return out;
    }

    /** 服务调用：把当前这条挪到历史最前面，最多留一百条 */
    public static void pushHistory(Context c, String uri, String title, int sec) {
        if (uri == null || uri.length() == 0) return;
        SharedPreferences sp = c.getSharedPreferences("yeche", Context.MODE_PRIVATE);
        String old = sp.getString("hist", "");
        StringBuilder sb = new StringBuilder();
        sb.append(uri).append('\t').append(esc(title)).append('\t').append(sec).append('\n');
        int n = 0;
        for (String line : old.split("\n")) {
            if (line.trim().length() == 0) continue;
            if (line.startsWith(uri + "\t")) continue;
            sb.append(line).append('\n');
            if (++n >= 99) break;
        }
        sp.edit().putString("hist", sb.toString()).apply();
    }

    public static void clearHistory(Context c) {
        c.getSharedPreferences("yeche", Context.MODE_PRIVATE).edit()
                .remove("hist").apply();
    }

    // ------------------------------------------------------------ 小工具

    static String esc(String s) {
        if (s == null) return "";
        return s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ');
    }

    private static int num(String s, int def) {
        try { return Integer.parseInt(s.trim()); } catch (Throwable e) { return def; }
    }

    private static long lng(String s) {
        try { return Long.parseLong(s.trim()); } catch (Throwable e) { return 0L; }
    }

    private static void write(File f, String s) {
        FileOutputStream o = null;
        try {
            o = new FileOutputStream(f);
            o.write(s.getBytes("UTF-8"));
        } catch (Throwable ignored) {
        } finally {
            try { if (o != null) o.close(); } catch (Throwable ignored) {}
        }
    }

    private static void close(BufferedReader r) {
        try { if (r != null) r.close(); } catch (Throwable ignored) {}
    }
}

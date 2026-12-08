package cn.lanlan.yeche;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.app.Dialog;
import android.content.BroadcastReceiver;
import android.content.ContentValues;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.res.AssetManager;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.graphics.Color;
import android.widget.FrameLayout;
import android.view.Window;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.Typeface;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.PowerManager;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 夜车厢 · 躺着听完的长录音。
 *
 * 界面只有两页：
 *   样本库 —— 随包带来的试听样本，第一次打开就能听
 *   我的录音 —— 用户自己点「导入文件夹」选的，没选过就是空的
 *
 * 两页分开是有意的：样本只是让人先试试，用户导了自己的录音之后不该混淆。
 *
 * 不扫全盘、不要存储权限、不联网。
 */
public class MainActivity extends Activity {

    private static final int REQ_DIR = 21;
    private static final int REQ_FILES = 22;

    private LinearLayout listBox;
    private TextView headSub;
    private TextView tabS, tabM;
    private TextView barTitle, barTime, timerBtn, prevBtn, playBtn, nextBtn;
    private TextView markBtn, modeBtn;
    private SeekBar prog;
    private int wantSleep = -1;        // 冷启动带 --ei sleep 时，服务还没起，得随意图带过去
    private boolean dragging = false;   // 手指按在进度条上时，别让每秒的 tick 把它拽回去
    private LinearLayout bar;

    /** 曲库：导入过的文件夹、散装单曲、收藏、排序方式 */
    private final Library lib = new Library();
    /** 当前打开的列表；null 表示停在「列表总览」 */
    private String openKey = null;
    /** 当前页正在显示的曲目，已经按 lib.sort 排过 */
    private final List<Library.Track> view = new ArrayList<Library.Track>();
    /** 内置样本。随包展开，不进曲库文件，卸载才清 */
    private final List<Library.Track> samples = new ArrayList<Library.Track>();

    private final Handler ui = new Handler();
    private int tab = 0;
    /** 自测用：加完网络位置后要接着播的那一条，等 PROPFIND 回来再起 */
    private int pendingNetPlay = -1;
    /** 自测用：起播几秒后自动跳到第 N 秒，验 Range 透传（-1 表示不跳） */
    private int pendingSeekAt = -1;

    private final Runnable tickRun = new Runnable() {
        @Override
        public void run() {
            refreshBar();
            ui.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Theme.load(this);
        // 调试 / 支持用：adb shell am start -n cn.lanlan.yeche/.MainActivity \
        //   -e open help -e theme light -e lang en
        // 只会开对话框，不改别的。做截图和远程答疑都用它。
        Intent in = getIntent();
        String lt = in == null ? null : in.getStringExtra("theme");
        String lg = in == null ? null : in.getStringExtra("lang");
        if (lt != null || lg != null) {
            Theme.save(this, lt == null ? Theme.dark : !"light".equals(lt),
                    lg == null ? Theme.lang : lg);
        }
        paintSystemBars();
        buildUi();
        lib.load(this);
        migrateOldTrees();
        // 播放历史是 1.6.0 才有的；早期测试版把毫秒当秒写进去过，
        // 会显示成「1000 小时」。正式版第一次跑时清一遍，反正之前没有历史。
        SharedPreferences hp = getSharedPreferences("yeche", MODE_PRIVATE);
        if (!hp.getBoolean("hist_ok", false)) {
            hp.edit().remove("hist").putBoolean("hist_ok", true).apply();
        }
        installIfNeeded();
        loadSamples();
        render();
        rescanAll();
        regDownload();
        ui.postDelayed(tickRun, 500);
    }

    private boolean ready = false;

    /**
     * 内置样本 94 MB，第一次启动要展开到应用目录。原来是同步做的，
     * 主线程一堵十几秒，系统直接判无响应。改成后台线程，先给个提示。
     */
    private void installIfNeeded() {
        File mark = new File(sampleDir(), MARK);
        if (mark.exists()) {
            ready = true;
            afterInit();
            return;
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                installSamples();
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        ready = true;
                        loadSamples();
                        render();
                        afterInit();
                    }
                });
            }
        }).start();
    }

    /** 样本就位之后才处理的入口参数：播放某条、开某篇文档、指定定时 */
    private void afterInit() {
        Intent in = getIntent();
        final int play = in == null ? -1 : in.getIntExtra("play", -1);
        final int sleep = in == null ? -1 : in.getIntExtra("sleep", -1);
        final String open = in == null ? null : in.getStringExtra("open");
        // 外部送来一个音频文件直接播（Sextant 里长按「用夜车厢打开」就是这么进来的）
        final String playFile = in == null ? null : in.getStringExtra("playfile");
        final String imp = in == null ? null : in.getStringExtra("imp");
        // 自测用：--ei seek 1188000 --ei stoptrack 1，省得为了验结尾等二十分钟
        final int seek = in == null ? -1 : in.getIntExtra("seek", -1);
        final boolean st = in != null && in.getIntExtra("stoptrack", 0) == 1;
        final int mk = in == null ? -1 : in.getIntExtra("mark", -1);
        // 自测用：--ei mode 0..3，省得为了验顺序播放去点按钮
        final int md = in == null ? -1 : in.getIntExtra("mode", -1);
        // 自测用：--ei fav 0，MIUI 把 adb 的点击封了，收藏只能从参数进
        final int favIdx = in == null ? -1 : in.getIntExtra("fav", -1);
        // 自测用：--ei mklist 0 建一个列表并放进去；--ei addlist 1 再加一条；
        // --ei listfav 1 收藏它。播放列表这条线全靠这三个参数验
        final int mkList = in == null ? -1 : in.getIntExtra("mklist", -1);
        final int addList = in == null ? -1 : in.getIntExtra("addlist", -1);
        final int listFav = in == null ? -1 : in.getIntExtra("listfav", -1);
        // 自测用：--ei plname 1 换个名字（adb 传中文参数会乱码，只好给几档现成的）
        final int plName = in == null ? -1 : in.getIntExtra("plname", -1);
        final int cleanLists = in == null ? -1 : in.getIntExtra("cleanlists", -1);
        final int plPlay = in == null ? -1 : in.getIntExtra("plplay", -1);
        // 自测用：--ei exp 0 导出样本第 N 条；--es expsrc samples 导出整个来源。
        // MIUI 把 adb 的点击封了，导出这条线只能从参数进。
        final int expIdx = in == null ? -1 : in.getIntExtra("exp", -1);
        final String expSrc = in == null ? null : in.getStringExtra("expsrc");
        // 自测用：--ei expall 0 导出「我的录音」里第 N 个来源的全部曲目。
        // 来源 key 是 content:// 长串，adb 传不进去，只好按序号。
        final int expAll = in == null ? -1 : in.getIntExtra("expall", -1);
        // 自测用：--es neturl http://ip:port/ --es netuser u --es netpass p 直接加网络位置；
        // --ei netplay 0 加完立刻播第 0 条（异步，等 PROPFIND 回来再起播）
        final String netUrl = in == null ? null : in.getStringExtra("neturl");
        final String netUser = in == null ? "" : (in.getStringExtra("netuser") == null
                ? "" : in.getStringExtra("netuser"));
        final String netPass = in == null ? "" : (in.getStringExtra("netpass") == null
                ? "" : in.getStringExtra("netpass"));
        final int netPlay = in == null ? -1 : in.getIntExtra("netplay", -1);
        // 自测用：--ei seekat 600 起播 3 秒后跳到 10:00，看代理有没有收到 Range
        pendingSeekAt = in == null ? -1 : in.getIntExtra("seekat", -1);
        wantSleep = sleep;
        ui.postDelayed(new Runnable() {
            @Override
            public void run() {
                int tb = getIntent() == null ? -1 : getIntent().getIntExtra("tab", -1);
                if (cleanLists == 1) {
                    for (int i = lib.sources.size() - 1; i >= 0; i--) {
                        if (lib.sources.get(i).kind == Library.K_LIST) lib.sources.remove(i);
                    }
                    lib.save();
                    render();
                }
                if (mkList >= 0 && mkList < samples.size()) {
                    String[] nm = {"睡前清单", "雨夜那几条", "评书从第三回", "夜里听过的"};
                    int pi = plName < 0 ? 0 : Math.min(plName, nm.length - 1);
                    Library.Source s = lib.newList(nm[pi]);
                    lib.addToList(s, samples.get(mkList));
                    lib.save();
                    render();
                }
                if (addList >= 0 && addList < samples.size()) {
                    List<Library.Source> pls = lib.playlists();
                    if (!pls.isEmpty()) {
                        lib.addToList(pls.get(0), samples.get(addList));
                        lib.save();
                        render();
                    }
                }
                if (listFav >= 0) {
                    List<Library.Source> pls = lib.playlists();
                    if (!pls.isEmpty()) {
                        pls.get(0).fav = listFav == 1;
                        lib.save();
                        render();
                    }
                }
                if (tb == 1) {
                    tab = 1;
                    paintTabs();
                    render();
                }
                // 先定模式再起播：startTrack 会把当前模式塞进意图，
                // 顺序反了的话服务会拿旧模式把刚设的覆盖掉
                if (md >= 0) setMode(md);
                if (favIdx >= 0 && favIdx < samples.size()) {
                    lib.toggleFav(samples.get(favIdx).uri);
                    lib.save();
                    render();
                }
                if (play >= 0 && play < samples.size()) startTrack(samples.get(play));
                // 外部文件：不进曲库，放完就完，免得库里多出来历不明的一条
                if (playFile != null) playExternal(playFile);
                // 自测用：--ei plplay 0 打开第一个播放列表并从第 0 条起播
                if (plPlay >= 0) {
                    List<Library.Source> pls = lib.playlists();
                    if (!pls.isEmpty()) {
                        tab = 1;
                        openKey = pls.get(0).key;
                        paintTabs();
                        render();
                        if (plPlay < view.size()) startTrack(view.get(plPlay));
                    }
                }
                if (seek >= 0 || st) {
                    Intent si = new Intent(MainActivity.this, PlayerService.class);
                    si.putExtra("cmd", st ? "stoptrack" : "");
                    if (seek >= 0) si.putExtra("seek", seek);
                    if (Build.VERSION.SDK_INT >= 26) startForegroundService(si);
                    else startService(si);
                }
                if (imp != null) scanPath(imp);   // 支持 / 截图用：-e imp /sdcard/Download/xxx
                android.util.Log.i("yeche", "afterInit exp=" + expIdx + " src=" + expSrc
                        + " samples=" + samples.size());
                if (expIdx >= 0 && expIdx < samples.size()) exportTrack(samples.get(expIdx));
                if (expSrc != null) {
                    Library.Source es = lib.find(expSrc);
                    if (es != null) exportSource(es);
                }
                if (expAll >= 0) {
                    StringBuilder sl = new StringBuilder();
                    for (int i = 0; i < lib.sources.size(); i++) {
                        Library.Source q = lib.sources.get(i);
                        sl.append(i).append(':').append(q.name).append('(')
                                .append(q.kind).append(',').append(q.tracks.size()).append(") ");
                    }
                    android.util.Log.i("yeche", "expall=" + expAll + " 共 " + lib.sources.size()
                            + " 个来源 → " + sl);
                    if (expAll < lib.sources.size()) exportSource(lib.sources.get(expAll));
                }
                android.util.Log.i("yeche", "neturl=" + netUrl + " user=" + netUser
                        + " play=" + netPlay);
                if (netUrl != null) {
                    pendingNetPlay = netPlay;
                    doAddNet(netUrl, netUser, netPass);
                } else if (netPlay >= 0) {
                    List<Library.Source> ns = new ArrayList<Library.Source>();
                    for (Library.Source s : lib.sources) {
                        if (s.kind == Library.K_NET) ns.add(s);
                    }
                    if (!ns.isEmpty() && netPlay < ns.get(0).tracks.size()) {
                        tab = 1;
                        openKey = ns.get(0).key;
                        paintTabs();
                        render();
                        startTrack(ns.get(0).tracks.get(netPlay));
                        autoSeek();
                    }
                }
                if (sleep > 0) {
                    if (PlayerService.I != null) PlayerService.I.setSleep(sleep);
                    refreshBar();
                }
                if (open != null || mk >= 0) {
                    // 播放是异步拉起服务的；标记要读服务里的当前曲目，
                    // 排在同一批里就会扑空，所以晚一点
                    final String op = open;
                    ui.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            if (mk >= 0) toggleMark();
                            if (op != null) openPanel(op);
                        }
                    }, play >= 0 ? 900 : 300);
                }
            }
        }, 600);
    }

    /**
     * Sextant 用 CLEAR_TOP 拉起本应用时会走到这里：已有实例被复用，
     * onCreate 不会再跑，所以 playfile 得在这里再接一次。
     */
    @Override
    protected void onNewIntent(Intent in) {
        super.onNewIntent(in);
        setIntent(in);
        String pf = in == null ? null : in.getStringExtra("playfile");
        if (pf != null) playExternal(pf);
    }

    /** 支持 / 截图用的入口：am start -e open menu|timer|dock|marks|battery|update|help */
    private void openPanel(String open) {
        if ("menu".equals(open)) showMenu();
        else if ("timer".equals(open)) showTimer();
        else if ("dock".equals(open)) showDock();
        else if ("marks".equals(open)) showMarks();
        else if ("battery".equals(open)) batterySetup();
        else if ("update".equals(open)) checkUpdate();
        // 自测用：MIUI 封了 adb 模拟点击，验证「打开 GitHub 仓库」只能靠参数
        else if ("repo".equals(open)) openUrl(REPO_PAGE);
        // 同上，验证「兰兰软件集」那个按钮
        else if ("site".equals(open)) openUrl(SITE_PAGE);
        // 截图与自测用：MIUI 把 adb 的模拟点击封了，只能靠参数直接进页
        else if ("tracks".equals(open)) {
            if (!lib.sources.isEmpty()) openSource(lib.sources.get(0).key);
        } else if ("sort".equals(open)) showSortSheet();
        else if ("mode".equals(open)) showModeSheet();
        // 自测用：MIUI 封了 adb 的模拟点击，这些面板只能靠参数打开
        else if ("addlist".equals(open)) {
            ensureView();
            if (!view.isEmpty()) showAddToList(view.get(0));
            else if (!samples.isEmpty()) showAddToList(samples.get(0));
        } else if ("newlist".equals(open)) newList(null);
        else if ("delconfirm".equals(open)) {
            List<Library.Source> pls = lib.playlists();
            if (!pls.isEmpty()) confirmRemove(pls.get(0));
        } else if ("picksrc".equals(open)) {
            List<Library.Source> pls = lib.playlists();
            if (!pls.isEmpty()) showPickSource(pls.get(0));
        } else if ("picktracks".equals(open)) {
            List<Library.Source> pls = lib.playlists();
            if (!pls.isEmpty()) showPickTracks(pls.get(0), samples, T.s("src_samples"));
        } else if ("netmenu".equals(open)) {
            List<Library.Source> ns = new ArrayList<Library.Source>();
            for (Library.Source s : lib.sources) {
                if (s.kind == Library.K_NET) ns.add(s);
            }
            if (!ns.isEmpty()) showSrcMenu(ns.get(0));
        } else if ("trackmenu".equals(open)) {
            ensureView();
            if (!view.isEmpty()) showTrackMenu(view.get(0));
        } else if ("srcmenu".equals(open)) {
            // 截图用：来源菜单里的「全部导出」进不去就只能靠参数
            if (!lib.sources.isEmpty()) showSrcMenu(lib.sources.get(0));
        } else if ("list".equals(open)) {
            List<Library.Source> pls = lib.playlists();
            if (!pls.isEmpty()) {
                tab = 1;
                openKey = pls.get(0).key;
                paintTabs();
                render();
            }
        } else showDoc(open);
    }

    /** 自测入口用：手上没站在某个列表里时，先站到第一个播放列表里 */
    private void ensureView() {
        // 不能只判 view 空：停在总览页时 view 里还留着上一次样本页的 16 条，
        // 那样会把样本当成列表里的曲目，菜单也会少一项
        if (openKey != null && tab == 1) return;
        List<Library.Source> pls = lib.playlists();
        if (!pls.isEmpty()) {
            tab = 1;
            openKey = pls.get(0).key;
            paintTabs();
            render();
        }
    }

    // ---------------------------------------------------------------- 界面

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Theme.BG);

        // 标题
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(20), dp(18), dp(8), dp(6));

        LinearLayout hleft = new LinearLayout(this);
        hleft.setOrientation(LinearLayout.VERTICAL);
        head.addView(hleft, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout trow = new LinearLayout(this);
        trow.setOrientation(LinearLayout.HORIZONTAL);
        trow.setGravity(Gravity.BOTTOM);

        TextView t = new TextView(this);
        t.setText(Theme.lang.equals("en") ? "Night Carriage" : "夜车厢");
        t.setTextColor(Theme.TXT);
        t.setTextSize(Theme.lang.equals("en") ? 20 : 22);
        t.setSingleLine(true);
        t.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        trow.addView(t);

        // 版本号就挂在标题右边，不用进「关于」才知道自己是哪一版
        TextView vt = new TextView(this);
        vt.setText("v" + versionName());
        vt.setTextSize(11);
        vt.setSingleLine(true);
        vt.setTextColor(Theme.DIM);
        vt.setPadding(dp(6), 0, 0, dp(4));
        trow.addView(vt);
        hleft.addView(trow);

        headSub = new TextView(this);
        headSub.setTextColor(Theme.SUB);
        headSub.setTextSize(12);
        headSub.setPadding(0, dp(3), 0, 0);
        hleft.addView(headSub);

        // 语言切换从「≡」里搬出来：显示的不是当前语言，而是「点了会变成什么」。
        // 原来只用 DIM 写字，深色底（#0A0A0C）上对比度不到 3:1，几乎看不出来；
        // 加一圈描边当底，深浅两套都能一眼认出这是个能点的地方。
        TextView lgb = new TextView(this);
        lgb.setText(Theme.lang.equals("en") ? "中" : "EN");
        lgb.setTextSize(12);
        lgb.setTextColor(Theme.ACC);       // 和「导入文件夹」同一个色，一眼就知道能点
        lgb.setGravity(Gravity.CENTER);
        lgb.setPadding(dp(9), dp(3), dp(9), dp(3));
        GradientDrawable lgd = new GradientDrawable();
        lgd.setCornerRadius(dp(20));
        lgd.setColor(Color.TRANSPARENT);
        // 描边跟着文字一起走 ACC：LINE 在深色下几乎和底色一样，
        // 单独用一种灰也压不住，不如整体做成绿色系的一枚小按钮
        lgd.setStroke(Math.max(1, dp(1)), (Theme.ACC & 0x00FFFFFF) | 0x88000000);
        lgb.setBackground(lgd);
        lgb.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Theme.save(MainActivity.this, Theme.dark,
                        Theme.lang.equals("en") ? "zh" : "en");
                recreate();
            }
        });
        LinearLayout.LayoutParams lgp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lgp.rightMargin = dp(5);
        head.addView(lgb, lgp);

        Button imp = flat(T.s("imp"), Theme.ACC, 12);
        imp.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pickTree();
            }
        });
        head.addView(imp);

        Button menu = flat("≡", Theme.SUB, 20);
        menu.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showMenu();
            }
        });
        head.addView(menu);
        root.addView(head);

        // 两个页签：样本库 / 我的录音
        LinearLayout tabs = new LinearLayout(this);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        tabs.setPadding(dp(16), 0, dp(16), dp(8));

        tabS = tabBtn(T.s("tab_s"), 0);
        tabM = tabBtn(T.s("tab_m"), 1);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tp.rightMargin = dp(6);
        tabs.addView(tabS, tp);
        tabs.addView(tabM, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(tabs);

        ScrollView sc = new ScrollView(this);
        sc.setFillViewport(true);
        // 这台机器（MIUI）会把滚动条画在左边，浅底上就是一道莫名其妙的白线；
        // 列表本来就不长，关掉更干净。三种都设一遍，不同 ROM 认的不一样。
        sc.setVerticalScrollBarEnabled(false);
        sc.setHorizontalScrollBarEnabled(false);
        sc.setScrollbarFadingEnabled(true);
        sc.setScrollBarStyle(View.SCROLLBARS_OUTSIDE_OVERLAY);
        root.addView(sc, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        listBox.setPadding(dp(12), dp(2), dp(12), dp(16));
        sc.addView(listBox);

        // 播放条：浅色主题下和列表同为白底，需要一条细线分开
        View line = new View(this);
        line.setBackgroundColor(Theme.LINE);
        root.addView(line, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1))));

        bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.VERTICAL);
        bar.setBackgroundColor(Theme.CARD);
        bar.setPadding(dp(14), dp(9), dp(14), dp(4));
        bar.setVisibility(View.GONE);
        root.addView(bar);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        bar.addView(top);

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        top.addView(info, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        barTitle = new TextView(this);
        barTitle.setTextColor(Theme.TXT);
        barTitle.setTextSize(13);
        barTitle.setSingleLine(true);
        barTitle.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        info.addView(barTitle);

        barTime = new TextView(this);
        barTime.setTextColor(Theme.SUB);
        barTime.setTextSize(11);
        barTime.setPadding(0, dp(2), 0, 0);
        info.addView(barTime);

        // 播放模式：单曲 / 列表 / 顺序 / 随机。放在标题右边，
        // 不用为了换模式去翻菜单——睡前手上一般只有一根手指是清醒的。
        modeBtn = flat(modeLabel(modeFromPref()), Theme.SUB, 11);
        modeBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                PlayerService s = PlayerService.I;
                int cur = s == null ? modeFromPref() : s.mode();
                setMode((cur + 1) % 4);
            }
        });
        top.addView(modeBtn);

        // 收藏：一条二十来分钟，总有那么几分钟想留着。点一下记当前位置，
        // 长按列出这条上所有的标记。☆ / ★ 的区别就是「这里有没有」。
        markBtn = flat("☆", Theme.ACC, 19);
        markBtn.setMinWidth(dp(36));
        markBtn.setMinimumWidth(dp(36));
        markBtn.setMinHeight(0);
        markBtn.setMinimumHeight(0);
        markBtn.setPadding(dp(6), 0, dp(2), 0);
        markBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleMark();
            }
        });
        markBtn.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                showMarks();
                return true;
            }
        });
        top.addView(markBtn);

        LinearLayout ctl = new LinearLayout(this);
        ctl.setOrientation(LinearLayout.HORIZONTAL);
        ctl.setGravity(Gravity.CENTER_VERTICAL);
        bar.addView(ctl);

        prevBtn = flat(T.s("prev"), Theme.ACC, 12);
        prevBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                cmd("prev");
            }
        });
        ctl.addView(prevBtn, weight());

        playBtn = flat(T.s("pause"), Theme.ACC, 13);
        playBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                cmd("toggle");
            }
        });
        ctl.addView(playBtn, weight());

        nextBtn = flat(T.s("next"), Theme.ACC, 12);
        nextBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                cmd("next");
            }
        });
        ctl.addView(nextBtn, weight());

        timerBtn = flat(T.s("timer"), Theme.SUB, 12);
        timerBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showTimer();
            }
        });
        ctl.addView(timerBtn, weight());

        prog = new SeekBar(this);
        prog.setMax(1000);
        try {
            prog.setProgressTintList(ColorStateList.valueOf(Theme.ACC));
            prog.setThumbTintList(ColorStateList.valueOf(Theme.ACC));
            prog.setProgressBackgroundTintList(ColorStateList.valueOf(Theme.LINE));
        } catch (Throwable ignored) {
        }
        prog.setPadding(dp(2), 0, dp(2), 0);
        prog.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                if (!fromUser) return;
                // 拖的时候时间跟着走，松手再真正跳
                PlayerService s = PlayerService.I;
                if (s == null) return;
                int dur = s.duration();
                if (dur > 0) barTime.setText(mmss((long) dur * p / 1000L) + " / " + mmss(dur));
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) {
                dragging = true;
            }

            @Override
            public void onStopTrackingTouch(SeekBar sb) {
                dragging = false;
                PlayerService s = PlayerService.I;
                if (s == null) return;
                int dur = s.duration();
                if (dur > 0) s.seekTo((int) ((long) dur * sb.getProgress() / 1000L));
                refreshBar();
            }
        });
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(26));
        pp.topMargin = 0;
        pp.bottomMargin = dp(2);
        bar.addView(prog, pp);

        rootView = root;
        setContentView(root);
    }

    private LinearLayout.LayoutParams weight() {
        return new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
    }

    /** 统一的扁平文字按钮：透明底、单色字、不是大写 */
    /** 一行字 */
    private TextView text(String txt, int sp, int color) {
        TextView v = new TextView(this);
        v.setText(txt);
        v.setTextSize(sp);
        v.setTextColor(color);
        return v;
    }

    private Button flat(String text, int color, int sp) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(sp);
        b.setAllCaps(false);
        b.setTextColor(color);
        b.setBackgroundColor(Color.TRANSPARENT);
        b.setPadding(dp(8), dp(4), dp(8), dp(4));
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        return b;
    }

    private TextView tabBtn(String text, final int which) {
        TextView v = new TextView(this);
        v.setText(text);
        v.setTextSize(13);
        v.setGravity(Gravity.CENTER);
        v.setPadding(0, dp(9), 0, dp(9));
        v.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View x) {
                if (tab == which) return;
                tab = which;
                paintTabs();
                render();
            }
        });
        return v;
    }

    private void paintTabs() {
        paintTab(tabS, tab == 0);
        paintTab(tabM, tab == 1);
    }

    private void paintTab(TextView v, boolean on) {
        v.setTextColor(on ? Theme.TXT : Theme.SUB);
        v.setBackgroundColor(on ? Theme.CUR : Color.TRANSPARENT);
    }

    private void showBar(boolean on) {
        if (bar != null) bar.setVisibility(on ? View.VISIBLE : View.GONE);
    }

    // ---------------------------------------------------------------- 列表

    /** 收藏与历史是虚拟列表，没有对应的导入来源 */
    private static final String FAV_KEY = "__fav";
    private static final String HIST_KEY = "__hist";
    private static final String SAMP_KEY = "__samples";

    private void render() {
        if (listBox == null) return;
        paintTabs();
        listBox.removeAllViews();
        int mineN = 0;
        for (Library.Source s : lib.sources) {
            // 播放列表里是引用，同一条会被算第二遍，别让它把「我的 N 条」吹大
            if (s.kind == Library.K_LIST) continue;
            mineN += s.tracks.size();
        }
        headSub.setText(T.f("stat", samples.size(), mineN));
        if (tab == 0) renderSamples();
        else renderMine();
        addFooter();
    }

    private void renderSamples() {
        note(T.s("hint_s"));
        if (samples.isEmpty()) {
            note(ready ? T.s("empty_m") : T.s("preparing"));
            return;
        }
        head(T.s("head_s"));
        view.clear();
        view.addAll(samples);
        for (Library.Track t : view) listBox.addView(row(t));
    }

    private void renderMine() {
        if (openKey != null) {
            renderTracks();
            return;
        }
        renderSources();
    }

    /**
     * 总览：先「导入的」（文件夹 + 单曲），再「我的播放列表」
     * （自己攒的 + 收藏 + 最近播放）。
     *
     * 分成两区是有必要的：前者是「文件在哪」，后者是「我想怎么听」。
     * 混在一起的话，用户攒了五六个列表之后，找一个文件夹要往下翻。
     */
    private void renderSources() {
        boolean any = false;
        if (!samples.isEmpty()) {
            listBox.addView(srcRow(SAMP_KEY, T.s("src_samples"), samples.size()));
            any = true;
        }

        List<Library.Source> trees = new ArrayList<Library.Source>();
        for (Library.Source s : lib.sources) {
            if (s.kind == Library.K_LIST) continue;
            if (s.kind == Library.K_NET) continue;   // 网络位置单独一区，别跟本地文件夹混
            if (s.tracks.isEmpty() && !s.stale) continue;
            trees.add(s);
        }
        if (!trees.isEmpty()) {
            head(T.s("imp_head"));
            for (Library.Source s : trees) {
                listBox.addView(srcRow(s, s.name, s.tracks.size()));
                any = true;
            }
        }

        List<Library.Source> nets = new ArrayList<Library.Source>();
        for (Library.Source s : lib.sources) {
            if (s.kind == Library.K_NET) nets.add(s);
        }
        if (!nets.isEmpty()) {
            head(T.s("net_head"));
            for (Library.Source s : nets) {
                listBox.addView(srcRow(s, s.name, s.tracks.size()));
                any = true;
            }
        }

        List<Library.Source> pls = lib.playlists();
        if (!pls.isEmpty() || favList().size() > 0 || Library.history(this).size() > 0) {
            head(T.s("pl_head"));
        }
        for (Library.Source s : pls) {
            listBox.addView(srcRow(s, s.name, s.tracks.size()));
            any = true;
        }
        int favN = favList().size();
        if (favN > 0) listBox.addView(srcRow(FAV_KEY, T.s("fav"), favN));
        int histN = Library.history(this).size();
        if (histN > 0) listBox.addView(srcRow(HIST_KEY, T.s("history"), histN));

        // 新建放在列表区末尾：想建的时候手就在这儿，不用回顶部
        Button nb = flat("＋ " + T.s("new_list"), Theme.ACC, 12);
        nb.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                newList(null);
            }
        });
        listBox.addView(nb);

        if (!any) {
            note(T.s("empty_m"));
        }
        boolean stale = false;
        for (Library.Source s : lib.sources) if (s.stale) stale = true;
        if (stale) note(T.s("stale_tree"));

        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        btns.setPadding(0, dp(10), 0, 0);
        Button b1 = flat(T.s("import_files"), Theme.ACC, 12);
        b1.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pickTree();
            }
        });
        btns.addView(b1, weight());
        Button b2 = flat(T.s("import_file"), Theme.ACC, 12);
        b2.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pickFiles();
            }
        });
        btns.addView(b2, weight());
        listBox.addView(btns);

        // 网络位置单独一行：跟「导入文件夹」不是同一件事，混在一排会点错
        Button b3 = flat("＋ " + T.s("net_add"), Theme.DIM, 12);
        b3.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                addNetFlow();
            }
        });
        listBox.addView(b3);
    }

    // ---------------------------------------------------------------- 网络位置

    private String lastNetUrl() {
        return getSharedPreferences("yeche", MODE_PRIVATE).getString("net_url", "");
    }

    private String lastNetUser() {
        return getSharedPreferences("yeche", MODE_PRIVATE).getString("net_user", "");
    }

    private void addNetFlow() {
        askText(T.s("net_url"), T.s("net_url_hint"),
                lastNetUrl().length() > 0 ? lastNetUrl() : "http://", new OnText() {
                    @Override
                    public void on(final String url) {
                        final String u = url == null ? "" : url.trim();
                        if (u.length() == 0) {
                            toast(T.s("net_need_url"));
                            return;
                        }
                        askText(T.s("net_user"), T.s("net_user_hint"), lastNetUser(),
                                new OnText() {
                                    @Override
                                    public void on(final String user) {
                                        askText(T.s("net_pass"), T.s("net_pass_hint"), "",
                                                new OnText() {
                                                    @Override
                                                    public void on(String pass) {
                                                        doAddNet(u,
                                                                user == null ? "" : user.trim(),
                                                                pass == null ? "" : pass);
                                                    }
                                                });
                                    }
                                });
                    }
                });
    }

    /** 连远端列目录。网络操作一律放后台，主线程只负责显示 */
    private void doAddNet(final String url, final String user, final String pass) {
        android.util.Log.i("yeche", "开始连 " + url);
        toast(T.s("net_connecting"));
        new Thread(new Runnable() {
            public void run() {
                List<NetDav.Entry> es = null;
                NetDav.Err err = null;
                try {
                    es = listNet(url, user, pass);
                } catch (NetDav.Err e) {
                    err = e;
                } catch (Throwable e) {
                    err = new NetDav.Err(NetDav.Err.NET, String.valueOf(e.getMessage()));
                }
                final List<NetDav.Entry> fes = es;
                final NetDav.Err ferr = err;
                runOnUiThread(new Runnable() {
                    public void run() {
                        netDone(url, user, pass, fes, ferr);
                    }
                });
            }
        }, "dav-add").start();
    }

    private void netDone(String url, String user, String pass,
                         List<NetDav.Entry> es, NetDav.Err err) {
        android.util.Log.i("yeche", "连完了 err=" + err + " kind=" + (err == null ? -1 : err.kind)
                + " 条目=" + (es == null ? -1 : es.size()));
        if (err != null) {
            if (err.kind == NetDav.Err.AUTH) toast(T.s("net_bad_auth"));
            else if (err.kind == NetDav.Err.NOT_DAV) toast(T.s("net_not_dav"));
            else toast(T.f("net_unreach", err.getMessage() == null ? "?" : err.getMessage()));
            return;
        }
        if (es == null || es.isEmpty()) {
            toast(T.s("net_empty"));
            return;
        }
        String key = trimUrl(url);
        getSharedPreferences("yeche", MODE_PRIVATE).edit()
                .putString("net_url", key).putString("net_user", user).apply();
        Library.Source s = lib.addNet(key, nameOfUrl(key));
        fillNet(s, es);
        lib.net.put(key, new String[]{user, pass});
        lib.save();
        tab = 1;
        openKey = key;
        paintTabs();
        render();
        toast(T.f("added_n", s.tracks.size()));
        if (pendingNetPlay >= 0 && pendingNetPlay < s.tracks.size()) {
            startTrack(s.tracks.get(pendingNetPlay));
            autoSeek();
        }
        pendingNetPlay = -1;
    }

    /** 把一次 PROPFIND 的结果灌进来源；刷新也走这里 */
    private void fillNet(Library.Source s, List<NetDav.Entry> es) {
        s.tracks.clear();
        s.stale = false;
        long now = System.currentTimeMillis();
        for (NetDav.Entry e : es) {
            Library.Track t = new Library.Track();
            t.key = s.key;
            t.uri = e.url;
            t.name = stripAudioExt(e.name);
            t.desc = "";
            t.size = e.size;
            t.added = now;
            t.mtime = now;
            s.tracks.add(t);
        }
    }

    /** 自测用：起播 3 秒后跳到 pendingSeekAt 秒，验证 Range 透传 */
    private void autoSeek() {
        if (pendingSeekAt < 0) return;
        final int at = pendingSeekAt;
        ui.postDelayed(new Runnable() {
            public void run() {
                if (PlayerService.I != null) {
                    android.util.Log.i("yeche", "自动跳到 " + at + " 秒");
                    PlayerService.I.seekTo(at * 1000);
                }
            }
        }, 3000);
    }

    private void refreshNet(final Library.Source s) {
        String[] a = lib.net.get(s.key);
        final String user = a == null ? "" : a[0];
        final String pass = a == null ? "" : a[1];
        toast(T.s("net_connecting"));
        new Thread(new Runnable() {
            public void run() {
                List<NetDav.Entry> es = null;
                NetDav.Err err = null;
                try {
                    es = listNet(s.key, user, pass);
                } catch (NetDav.Err e) {
                    err = e;
                } catch (Throwable e) {
                    err = new NetDav.Err(NetDav.Err.NET, String.valueOf(e.getMessage()));
                }
                final List<NetDav.Entry> fes = es;
                final NetDav.Err ferr = err;
                runOnUiThread(new Runnable() {
                    public void run() {
                        if (ferr != null) {
                            if (ferr.kind == NetDav.Err.AUTH) toast(T.s("net_bad_auth"));
                            else toast(T.f("net_unreach",
                                    ferr.getMessage() == null ? "?" : ferr.getMessage()));
                            return;
                        }
                        if (fes == null || fes.isEmpty()) {
                            toast(T.s("net_empty"));
                            return;
                        }
                        fillNet(s, fes);
                        lib.save();
                        render();
                        toast(T.f("added_n", s.tracks.size()));
                    }
                });
            }
        }, "dav-refresh").start();
    }

    /**
     * 网络位置两种协议：http(s) 走 WebDAV，smb:// 走 SMB。
     * 返回的 Entry 是同一个结构，上层不用分叉。
     */
    private static List<NetDav.Entry> listNet(String url, String user, String pass)
            throws NetDav.Err {
        if (SmbNet.isSmb(url)) return SmbNet.listAll(url, user, pass, 3);
        return NetDav.listAll(url, user, pass, 3);
    }

    private static String trimUrl(String u) {
        String s = u == null ? "" : u.trim();
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        return s;
    }

    /** 地址末段当名字；根目录就用主机名 */
    private static String nameOfUrl(String key) {
        String k = key;
        int q = k.indexOf('?');
        if (q > 0) k = k.substring(0, q);
        int sl = k.lastIndexOf('/');
        String tail = sl >= 0 ? k.substring(sl + 1) : k;
        if (tail.length() == 0) {
            int p = k.indexOf("://");
            tail = p > 0 ? k.substring(p + 3) : k;
        }
        try {
            tail = java.net.URLDecoder.decode(tail, "UTF-8");
        } catch (Throwable ignored) {
        }
        return tail.length() == 0 ? T.s("net_head") : tail;
    }

    private static String stripAudioExt(String n) {
        if (n == null) return "";
        int d = n.lastIndexOf('.');
        if (d > 0 && n.length() - d <= 6) return n.substring(0, d);
        return n;
    }

    /**
     * 列表卡片。src 为 null 表示内置样本，为 FAV_KEY / HIST_KEY 时是虚拟列表。
     * 副标题给「N 首 · 总时长」——一个文件夹值不值得睡前打开，这两项最直观。
     */
    private View srcRow(final Object src, String name, int n) {
        List<Library.Track> ts = tracksOf(src);
        long sec = 0;
        for (Library.Track t : ts) sec += t.sec;

        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setBackgroundColor(Theme.CARD);
        r.setPadding(dp(14), dp(13), dp(12), dp(13));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(6);
        r.setLayoutParams(lp);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        r.addView(col, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView t1 = new TextView(this);
        t1.setText(name);
        t1.setTextColor(Theme.TXT);
        t1.setTextSize(15);
        t1.setMaxLines(1);
        t1.setEllipsize(android.text.TextUtils.TruncateAt.END);
        col.addView(t1);

        TextView t2 = new TextView(this);
        String cnt = T.cnt(n);
        t2.setText(sec > 0 ? cnt + "  ·  " + human(sec) : cnt);
        t2.setTextColor(Theme.DIM);
        t2.setTextSize(11);
        t2.setPadding(0, dp(4), 0, 0);
        col.addView(t2);

        // 自己的列表能收藏：收过的排到列表区最前面，夜里不用翻
        if (src instanceof Library.Source && ((Library.Source) src).kind == Library.K_LIST) {
            final Library.Source ls = (Library.Source) src;
            final TextView st = new TextView(this);
            st.setText(ls.fav ? "★" : "☆");
            st.setTextColor(ls.fav ? Theme.ACC : Theme.DIM);
            st.setTextSize(17);
            st.setGravity(Gravity.CENTER);
            st.setPadding(dp(10), dp(6), dp(4), dp(6));
            st.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    ls.fav = !ls.fav;
                    lib.save();
                    toast(T.s(ls.fav ? "fav_add" : "fav_del"));
                    render();
                    scrollTop();
                }
            });
            r.addView(st);
        }

        TextView ar = new TextView(this);
        ar.setText("›");
        ar.setTextSize(20);
        ar.setTextColor(Theme.DIM);
        ar.setPadding(dp(8), 0, dp(2), 0);
        r.addView(ar);

        final String key = src == null ? null
                : (src instanceof String ? (String) src : ((Library.Source) src).key);
        r.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openSource(key);
            }
        });
        if (src instanceof Library.Source) {
            r.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    showSrcMenu((Library.Source) src);
                    return true;
                }
            });
        }
        return r;
    }

    /**
     * 收藏的曲目。
     *
     * 曲库里存的是 uri，回指时先查导入的列表，再查内置样本——样本不在
     * 曲库里，只查 sources 的话「收藏了样本却看不到」。
     */
    private List<Library.Track> favList() {
        List<Library.Track> out = new ArrayList<Library.Track>();
        List<String> keys = new ArrayList<String>(lib.favs);
        for (int i = keys.size() - 1; i >= 0; i--) {
            String u = keys.get(i);
            Library.Track t = lib.byUri(u);
            if (t == null) {
                for (Library.Track s : samples) {
                    if (s.uri != null && s.uri.equals(u)) { t = s; break; }
                }
            }
            if (t != null) out.add(t);
        }
        return out;
    }

    /** 一个列表里的曲目。虚拟列表每次现取，导入列表取缓存 */
    private List<Library.Track> tracksOf(Object src) {
        List<Library.Track> out = new ArrayList<Library.Track>();
        if (src == null || SAMP_KEY.equals(src)) {
            out.addAll(samples);
        } else if (FAV_KEY.equals(src)) {
            out.addAll(favList());
        } else if (HIST_KEY.equals(src)) {
            out.addAll(Library.history(this));
        } else if (src instanceof Library.Source) {
            out.addAll(((Library.Source) src).tracks);
        } else if (src instanceof String) {
            Library.Source s = lib.find((String) src);
            if (s != null) out.addAll(s.tracks);
        }
        return out;
    }

    private void openSource(String key) {
        openKey = key;
        render();
        scrollTop();
    }

    private void closeSource() {
        openKey = null;
        render();
        scrollTop();
    }

    private void scrollTop() {
        try {
            ((ScrollView) listBox.getParent()).scrollTo(0, 0);
        } catch (Throwable ignored) {
        }
    }

    /** 曲目页：一条返回、一行工具（排序 / 模式 / 全部播放）、然后是曲目 */
    private void renderTracks() {
        List<Library.Track> raw;
        String title;
        Library.Source src = null;
        if (FAV_KEY.equals(openKey)) {
            raw = favList();
            title = T.s("fav");
        } else if (HIST_KEY.equals(openKey)) {
            raw = Library.history(this);
            title = T.s("history");
        } else if (SAMP_KEY.equals(openKey)) {
            raw = samples;
            title = T.s("src_samples");
        } else {
            src = lib.find(openKey);
            raw = src == null ? new ArrayList<Library.Track>() : src.tracks;
            title = src == null ? "" : src.name;
            if (src != null && src.stale) note(T.s("stale_tree"));
        }
        final boolean isList = src != null && src.kind == Library.K_LIST;

        // 历史按播放顺序、样本按设计好的顺序，自定义列表按加入顺序：
        // 那个顺序是用户自己挑出来的，拿全局排序一冲就白挑了
        boolean sortable = !HIST_KEY.equals(openKey) && !SAMP_KEY.equals(openKey) && !isList;
        view.clear();
        view.addAll(sortable ? lib.sorted(raw) : raw);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(0, dp(4), 0, dp(6));
        // 用 TextView 不用 Button：MIUI 上 Button 会在左侧留一道一像素的
        // 背景边，浅底上看就是一条莫名其妙的竖线
        TextView back = new TextView(this);
        back.setText("‹ " + T.s("back"));
        back.setTextColor(Theme.ACC);
        back.setTextSize(13);
        back.setPadding(dp(2), dp(7), dp(12), dp(7));
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closeSource();
            }
        });
        top.addView(back);

        TextView tt = new TextView(this);
        tt.setText(title);
        tt.setTextColor(Theme.TXT);
        tt.setTextSize(15);
        tt.setSingleLine(true);
        tt.setEllipsize(android.text.TextUtils.TruncateAt.END);
        tt.setPadding(dp(6), 0, 0, 0);
        top.addView(tt, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        listBox.addView(top);

        LinearLayout tools = new LinearLayout(this);
        tools.setOrientation(LinearLayout.HORIZONTAL);
        tools.setPadding(0, 0, 0, dp(8));

        TextView sortB = flat(isList ? T.cnt(view.size())
                : T.s("sort") + "：" + Library.sortName(lib.sort), Theme.SUB, 11);
        if (!isList) {
            sortB.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    showSortSheet();
                }
            });
        }
        tools.addView(sortB, weight());

        final PlayerService ps = PlayerService.I;
        int md = ps == null ? modeFromPref() : ps.mode();
        TextView modeB = flat(modeLabel(md), Theme.SUB, 11);
        modeB.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showModeSheet();
            }
        });
        tools.addView(modeB, weight());

        TextView playAll = flat("▶ " + T.s("all_play"), Theme.ACC, 11);
        playAll.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!view.isEmpty()) startTrack(view.get(0));
            }
        });
        tools.addView(playAll, weight());
        listBox.addView(tools);

        if (view.isEmpty()) {
            if ("files".equals(openKey)) {
                // 「单曲」空了就给个直接导入的按钮，不然用户只能退回去找
                note(T.s("empty_m"));
                Button b = flat(T.s("import_file"), Theme.ACC, 12);
                b.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        pickFiles();
                    }
                });
                listBox.addView(b);
            } else if (isList) {
                // 自己建的列表，空着的时候得告诉人怎么往里放，并且给个能点的入口
                note(T.s("empty_list"));
                final Library.Source empty = src;
                Button add = flat(T.s("add_tracks"), Theme.ACC, 12);
                add.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        showPickSource(empty);
                    }
                });
                listBox.addView(add);
            } else {
                note(T.s(FAV_KEY.equals(openKey) ? "empty_fav"
                        : HIST_KEY.equals(openKey) ? "empty_hist" : "empty_m"));
            }
            return;
        }
        for (Library.Track t : view) listBox.addView(row(t));

        if (HIST_KEY.equals(openKey)) {
            Button cl = flat(T.s("clear_hist"), Theme.DIM, 11);
            cl.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    confirmClearHist();
                }
            });
            listBox.addView(cl);
        }

        // 从列表出发也能往里加：不用先跑去别的页面找那条曲目
        if (isList) {
            final Library.Source dst = src;
            Button add = flat(T.s("add_tracks"), Theme.ACC, 12);
            add.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    showPickSource(dst);
                }
            });
            listBox.addView(add);
        }
    }

    // ---------------------------------------------------------------- 模式与排序

    private int modeFromPref() {
        return getSharedPreferences("yeche", MODE_PRIVATE)
                .getInt("mode", PlayerService.M_LIST);
    }

    private String modeLabel(int m) {
        if (m == PlayerService.M_ONE) return T.s("mode_one");
        if (m == PlayerService.M_ORDER) return T.s("mode_order");
        if (m == PlayerService.M_SHUFFLE) return T.s("mode_shuffle");
        return T.s("mode_list");
    }

    private void setMode(int m) {
        getSharedPreferences("yeche", MODE_PRIVATE).edit()
                .putInt("mode", m).apply();
        if (modeBtn != null) modeBtn.setText(modeLabel(m));
        PlayerService s = PlayerService.I;
        if (s != null) s.setMode(m);
        toast(modeLabel(m));
        render();
    }

    private void showModeSheet() {
        LinearLayout card = panel();
        card.addView(sheetTitle(T.s("mode")));
        int cur = PlayerService.I == null ? modeFromPref() : PlayerService.I.mode();
        String[] ks = {"mode_one", "mode_list", "mode_order", "mode_shuffle"};
        for (int i = 0; i < ks.length; i++) {
            final int m = i;
            card.addView(mrow(T.s(ks[i]) + (cur == i ? "　✓" : ""), cur == i,
                    new Runnable() {
                        public void run() {
                            close();
                            setMode(m);
                        }
                    }));
        }
        sheet(card, false);
    }

    private void showSortSheet() {
        LinearLayout card = panel();
        card.addView(sheetTitle(T.s("sort")));
        int[] modes = {Library.SORT_NAME, Library.SORT_MTIME, Library.SORT_SIZE,
                Library.SORT_DUR, Library.SORT_ADD};
        for (int i = 0; i < modes.length; i++) {
            final int m = modes[i];
            card.addView(mrow(Library.sortName(m) + (lib.sort == m ? "　✓" : ""),
                    lib.sort == m, new Runnable() {
                        public void run() {
                            lib.sort = m;
                            lib.save();
                            close();
                            render();
                        }
                    }));
        }
        sheet(card, false);
    }

    private void showSrcMenu(final Library.Source s) {
        final boolean pl = s.kind == Library.K_LIST;
        LinearLayout card = panel();
        card.addView(sheetTitle(s.name));
        card.addView(mrow(T.s("rename"), false, new Runnable() {
            public void run() {
                renameSource(s);
            }
        }));
        // 网络上的曲目本来就在服务器上，没有「导出到电脑」这回事
        if (s.kind != Library.K_NET) {
            card.addView(mrow(T.s("exp_src"), false, new Runnable() {
                public void run() {
                    close();
                    exportSource(s);
                }
            }));
        }
        if (pl) {
            card.addView(mrow(T.s(s.fav ? "list_unfav" : "list_fav"), false, new Runnable() {
                public void run() {
                    s.fav = !s.fav;
                    lib.save();
                    close();
                    toast(T.s(s.fav ? "fav_add" : "fav_del"));
                    render();
                    scrollTop();
                }
            }));
        } else if (s.kind == Library.K_NET) {
            card.addView(mrow(T.s("net_refresh"), false, new Runnable() {
                public void run() {
                    close();
                    refreshNet(s);
                }
            }));
        } else {
            card.addView(mrow(T.s("rescan"), false, new Runnable() {
                public void run() {
                    close();
                    rescanAll();
                }
            }));
        }
        card.addView(mrow(T.s(pl ? "del_list" : "remove"), true, new Runnable() {
            public void run() {
                confirmRemove(s);
            }
        }));
        sheet(card, false);
    }

    private void renameSource(final Library.Source s) {
        askText(T.s("rename_q"), s.name, s.name, new OnText() {
            @Override
            public void on(String n) {
                if (n.length() > 0) s.name = n;
                lib.save();
                render();
            }
        });
    }

    private void confirmRemove(final Library.Source s) {
        final boolean pl = s.kind == Library.K_LIST;
        askYes(T.s(pl ? "del_list" : "remove"), T.s(pl ? "del_list_q" : "remove_q"),
                T.s(pl ? "del_list" : "remove"), new Runnable() {
                    public void run() {
                        lib.remove(s);
                        lib.save();
                        // 正站在这个列表里删的，得退回总览，否则页面指向一个不存在的 key
                        if (s.key.equals(openKey)) openKey = null;
                        render();
                    }
                });
    }

    private void showTrackMenu(final Library.Track t) {
        LinearLayout card = panel();
        card.addView(sheetTitle(t.name));
        boolean fav = lib.isFav(t.uri);
        card.addView(mrow(T.s(fav ? "del_from_fav" : "add_to_fav"), !fav,
                new Runnable() {
                    public void run() {
                        lib.toggleFav(t.uri);
                        lib.save();
                        close();
                        render();
                    }
                }));
        card.addView(mrow(T.s("add_to_list"), true, new Runnable() {
            public void run() {
                showAddToList(t);
            }
        }));
        // 网络曲目读不了 ContentResolver，导出这条路走不通，菜单里就不摆
        boolean netTrack = t.uri != null && (t.uri.startsWith("http://")
                || t.uri.startsWith("https://"));
        if (!netTrack) {
            card.addView(mrow(T.s("exp_track"), false, new Runnable() {
                public void run() {
                    close();
                    exportTrack(t);
                }
            }));
        }
        // 自定义列表里移出，只是从这一组拿掉，文件和收藏都还在
        boolean inList = t.key != null && !"samples".equals(t.key) && !"hist".equals(t.key);
        if (inList) {
            card.addView(mrow(T.s("remove"), false, new Runnable() {
                public void run() {
                    Library.Source s = lib.find(t.key);
                    if (s != null) lib.removeTrack(s, t);
                    lib.save();
                    close();
                    render();
                }
            }));
        }
        card.addView(mrow(T.s("cancel"), false, new Runnable() {
            public void run() {
                close();
            }
        }));
        sheet(card, false);
    }

    /**
     * 新建一个播放列表。
     *
     * seed 不为空时是「加入列表 → 新建」，建完顺手把这条放进去 ——
     * 让用户先建空列表再回去找这条，纯属多走一趟。
     */
    private void newList(final Library.Track seed) {
        askText(T.s("rename_q"), T.s("new_list"), null, new OnText() {
            @Override
            public void on(String n) {
                if (n.length() == 0) n = T.s("new_list");
                Library.Source s = lib.newList(n);
                if (seed != null) lib.addToList(s, seed);
                lib.save();
                // 留在总览：新卡片就在「我的播放列表」里，看得见建好了
                if (openKey != null) openKey = null;
                render();
                scrollTop();
                // 空列表说「已建好」，带种子说「已加入」，别混
                toast(T.f(seed != null ? "added_to_list" : "list_added", s.name));
            }
        });
    }

    /**
     * 从列表出发往里加：先选一个来源（文件夹 / 单曲 / 样本），
     * 再逐条点 ＋。另一条路是长按曲目选「加入列表」，两个方向都通。
     */
    private void showPickSource(final Library.Source dest) {
        close();
        LinearLayout card = panel();
        card.addView(sheetTitle(T.s("pick_src")));
        if (!samples.isEmpty()) {
            card.addView(mrow(T.s("src_samples") + " · " + T.cnt(samples.size()), false,
                    new Runnable() {
                        public void run() {
                            showPickTracks(dest, samples, T.s("src_samples"));
                        }
                    }));
        }
        int n = 0;
        for (final Library.Source s : lib.sources) {
            if (s.kind == Library.K_LIST || s.tracks.isEmpty()) continue;
            n++;
            card.addView(mrow(s.name + " · " + T.cnt(s.tracks.size()), false,
                    new Runnable() {
                        public void run() {
                            showPickTracks(dest, s.tracks, s.name);
                        }
                    }));
        }
        if (n == 0 && samples.isEmpty()) note2(card, T.s("empty_m"));
        sheet(card, n > 6);
    }

    /** 某个来源里的曲目，右边一个 ＋，点一下进列表，进去后变 ✓ */
    private void showPickTracks(final Library.Source dest, List<Library.Track> src, String title) {
        close();
        LinearLayout card = panel();
        card.addView(sheetTitle(title));

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        for (final Library.Track t : src) {
            LinearLayout r = new LinearLayout(this);
            r.setOrientation(LinearLayout.HORIZONTAL);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setPadding(dp(18), dp(9), dp(10), dp(9));

            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            TextView nm = new TextView(this);
            nm.setText(t.name);
            nm.setTextColor(Theme.TXT);
            nm.setTextSize(14);
            nm.setMaxLines(1);
            nm.setEllipsize(android.text.TextUtils.TruncateAt.END);
            col.addView(nm);
            TextView mt = new TextView(this);
            mt.setText(t.sec > 0 ? human(t.sec) : "…");
            mt.setTextColor(Theme.DIM);
            mt.setTextSize(11);
            mt.setPadding(0, dp(2), 0, 0);
            col.addView(mt);
            r.addView(col, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            final TextView plus = new TextView(this);
            final boolean has = lib.listHas(dest, t.uri);
            plus.setText(has ? "✓" : "＋");
            plus.setTextColor(has ? Theme.DIM : Theme.ACC);
            plus.setTextSize(has ? 16 : 18);
            plus.setGravity(Gravity.CENTER);
            plus.setPadding(dp(14), dp(6), dp(10), dp(6));
            plus.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (lib.listHas(dest, t.uri)) {
                        toast(T.f("already_in_list", dest.name));
                        return;
                    }
                    lib.addToList(dest, t);
                    lib.save();
                    plus.setText("✓");
                    plus.setTextColor(Theme.DIM);
                    plus.setTextSize(16);
                    toast(T.s("added_one"));
                    render();
                }
            });
            r.addView(plus);
            box.addView(r);
        }

        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.addView(box);
        card.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        sheet(card, true);
    }

    /** 加入列表：列出现有的自定义列表，已经收过的打勾 */
    private void showAddToList(final Library.Track t) {
        LinearLayout card = panel();
        card.addView(sheetTitle(T.s("add_to_list")));
        List<Library.Source> pls = lib.playlists();
        for (final Library.Source s : pls) {
            final boolean has = lib.listHas(s, t.uri);
            card.addView(mrow(s.name + (has ? "　✓" : ""), !has, new Runnable() {
                public void run() {
                    if (lib.listHas(s, t.uri)) {
                        close();
                        toast(T.f("already_in_list", s.name));
                        return;
                    }
                    lib.addToList(s, t);
                    lib.save();
                    close();
                    toast(T.f("added_to_list", s.name));
                    render();
                }
            }));
        }
        if (pls.isEmpty()) note2(card, T.s("empty_list"));
        card.addView(mrow("＋ " + T.s("new_list"), true, new Runnable() {
            public void run() {
                newList(t);
            }
        }));
        sheet(card, pls.size() > 6);
    }

    /** 面板里的一行灰字说明（sheet 内没有 listBox 的 note） */
    private void note2(LinearLayout card, String s) {
        TextView h = new TextView(this);
        h.setText(s);
        h.setTextColor(Theme.SUB);
        h.setTextSize(12);
        h.setLineSpacing(dp(4), 1f);
        h.setPadding(dp(18), dp(4), dp(18), dp(12));
        card.addView(h);
    }

    /**
     * 输入框与确认框也走自绘面板。
     *
     * 系统的 AlertDialog 在 MIUI 上不看应用自己的明暗，浅色界面里会弹一块
     * 中灰底 + 深色字（实测 #666666 底 #0d0e10 字），几乎看不清。既然列表、
     * 菜单都是自绘的，这两个也一并自绘，风格才统一。
     */
    private interface OnText {
        void on(String s);
    }

    private void askText(String title, String hint, String init, final OnText cb) {
        close();
        LinearLayout card = panel();
        card.addView(sheetTitle(title));
        final android.widget.EditText ed = new android.widget.EditText(this);
        ed.setSingleLine(true);
        ed.setTextColor(Theme.TXT);
        ed.setHintTextColor(Theme.DIM);
        ed.setTextSize(15);
        ed.setHint(hint == null ? "" : hint);
        if (init != null && init.length() > 0) {
            ed.setText(init);
            try { ed.setSelection(init.length()); } catch (Throwable ignored) {}
        }
        ed.setPadding(dp(18), dp(10), dp(18), dp(10));
        // 打完字直接按回车就确认，不用抬手去点按钮
        ed.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        ed.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, android.view.KeyEvent ev) {
                boolean done = actionId == android.view.inputmethod.EditorInfo.IME_ACTION_DONE
                        || (ev != null && ev.getKeyCode() == android.view.KeyEvent.KEYCODE_ENTER);
                if (!done) return false;
                String s = ed.getText().toString().trim();
                close();
                cb.on(s);
                return true;
            }
        });
        card.addView(ed);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(dp(6), dp(6), dp(6), dp(2));
        TextView cancel = flat(T.s("cancel"), Theme.SUB, 13);
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                close();
            }
        });
        row.addView(cancel, weight());
        TextView ok = flat(T.s("ok"), Theme.ACC, 13);
        ok.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String s = ed.getText().toString().trim();
                close();
                cb.on(s);
            }
        });
        row.addView(ok, weight());
        card.addView(row);

        sheet(card, false);
        ed.requestFocus();
        try {
            if (dlg != null && dlg.getWindow() != null) {
                dlg.getWindow().setSoftInputMode(
                        android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
            }
        } catch (Throwable ignored) {
        }
    }

    private void askYes(String title, String msg, String yes, final Runnable onYes) {
        close();
        LinearLayout card = panel();
        card.addView(sheetTitle(title));
        note2(card, msg);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(dp(6), dp(4), dp(6), dp(2));
        TextView cancel = flat(T.s("cancel"), Theme.SUB, 13);
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                close();
            }
        });
        row.addView(cancel, weight());
        TextView ok = flat(yes, Theme.ACC, 13);
        ok.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                close();
                onYes.run();
            }
        });
        row.addView(ok, weight());
        card.addView(row);
        sheet(card, false);
    }

    private void confirmClearHist() {
        askYes(T.s("clear_hist"), T.s("clear_q"), T.s("ok"), new Runnable() {
            public void run() {
                Library.clearHistory(MainActivity.this);
                closeSource();
            }
        });
    }

    private void addFooter() {
        Button cr = flat(T.s("doc_credits"), Theme.DIM, 11);
        cr.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showDoc("credits");
            }
        });
        listBox.addView(cr);
    }

    private void head(String s) {
        TextView h = new TextView(this);
        h.setText(s);
        h.setTextColor(Theme.ACC);
        h.setTextSize(12);
        h.setPadding(dp(6), dp(14), dp(4), dp(8));
        listBox.addView(h);
    }

    private void note(String s) {
        TextView h = new TextView(this);
        h.setText(s);
        h.setTextColor(Theme.SUB);
        h.setTextSize(12);
        h.setLineSpacing(dp(4), 1f);
        h.setPadding(dp(8), dp(8), dp(8), dp(10));
        listBox.addView(h);
    }

    private View row(final Library.Track tr) {
        LinearLayout outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.HORIZONTAL);
        outer.setGravity(Gravity.CENTER_VERTICAL);
        outer.setBackgroundColor(Theme.CARD);
        outer.setPadding(dp(14), dp(11), dp(8), dp(11));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(6);
        outer.setLayoutParams(lp);

        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.VERTICAL);
        outer.addView(r, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        // 按 uri 比，不按标题比：两个文件夹里各有一条「未命名」是常事
        boolean cur = PlayerService.I != null && tr.uri != null
                && tr.uri.equals(PlayerService.I.currentUri());

        TextView name = new TextView(this);
        name.setText(tr.name);
        name.setTextColor(cur ? Theme.ACC : Theme.TXT);
        name.setTextSize(15);
        name.setMaxLines(1);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        r.addView(name);

        if (tr.desc != null && tr.desc.length() > 0) {
            TextView d = new TextView(this);
            d.setText(tr.desc);
            d.setTextColor(Theme.SUB);
            d.setTextSize(12);
            d.setMaxLines(2);
            d.setEllipsize(android.text.TextUtils.TruncateAt.END);
            d.setPadding(0, dp(3), 0, 0);
            r.addView(d);
        }

        TextView meta = new TextView(this);
        String mt = tr.sec > 0 ? human(tr.sec) : (tr.size > 0 ? sizeText(tr.size) : "…");
        int nm = marksOf(tr.uri).size();
        if (nm > 0) mt = mt + "  ·  ★ " + nm;
        meta.setText(mt);
        meta.setTextColor(Theme.DIM);
        meta.setTextSize(11);
        meta.setPadding(0, dp(5), 0, 0);
        r.addView(meta);

        // 收藏是「整条留着」，跟播放条上那个「记下这一分钟」的标记不是一回事
        final TextView star = new TextView(this);
        star.setText(lib.isFav(tr.uri) ? "★" : "☆");
        star.setTextColor(lib.isFav(tr.uri) ? Theme.ACC : Theme.DIM);
        star.setTextSize(17);
        star.setGravity(Gravity.CENTER);
        star.setPadding(dp(10), dp(6), dp(6), dp(6));
        star.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                lib.toggleFav(tr.uri);
                lib.save();
                star.setText(lib.isFav(tr.uri) ? "★" : "☆");
                star.setTextColor(lib.isFav(tr.uri) ? Theme.ACC : Theme.DIM);
                toast(T.s(lib.isFav(tr.uri) ? "fav_add" : "fav_del"));
            }
        });
        outer.addView(star);

        outer.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startTrack(tr);
            }
        });
        outer.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                showTrackMenu(tr);
                return true;
            }
        });
        return outer;
    }

    // ---------------------------------------------------------------- 设置菜单

    private void showMenu() {
        LinearLayout card = panel();
        card.addView(sheetTitle(T.s("menu")));
        card.addView(mrow(T.s("appearance") + "：" + T.s(Theme.dark ? "theme_dark" : "theme_light"),
                true, new Runnable() {
                    public void run() {
                        close();
                        Theme.save(MainActivity.this, !Theme.dark, Theme.lang);
                        recreate();
                    }
                }));
        card.addView(mrow(T.s("language") + "：" + (Theme.lang.equals("en") ? "English" : "中文"),
                true, new Runnable() {
                    public void run() {
                        close();
                        Theme.save(MainActivity.this, Theme.dark,
                                Theme.lang.equals("en") ? "zh" : "en");
                        recreate();
                    }
                }));
        card.addView(divider());
        card.addView(mrow(T.s("flip") + "：" + T.s(flipOn() ? "on" : "off"),
                true, new Runnable() {
                    public void run() {
                        close();
                        toggleFlip();
                    }
                }));
        card.addView(mrow(T.s("dock"), true, new Runnable() {
            public void run() {
                close();
                showDock();
            }
        }));
        card.addView(mrow(T.s("battery"), false, new Runnable() {
            public void run() {
                close();
                batterySetup();
            }
        }));
        card.addView(divider());
        card.addView(mrow(T.s("doc_help"), false, new Runnable() {
            public void run() {
                close();
                showDoc("help");
            }
        }));
        card.addView(mrow(T.s("doc_about"), false, new Runnable() {
            public void run() {
                close();
                showDoc("about");
            }
        }));
        card.addView(mrow(T.s("doc_legal"), false, new Runnable() {
            public void run() {
                close();
                showDoc("legal");
            }
        }));
        card.addView(mrow(T.s("doc_mit"), false, new Runnable() {
            public void run() {
                close();
                showDoc("mit");
            }
        }));
        card.addView(mrow(T.s("doc_credits"), false, new Runnable() {
            public void run() {
                close();
                showDoc("credits");
            }
        }));
        // 1.5 起菜单有十三项，小屏上会顶到边，装在滚动容器里
        sheetScroll(card);
    }

    /** 和 sheet() 一样，但内容可滚，高度按屏高七成封顶 */
    private void sheetScroll(LinearLayout card) {
        dlg = new Dialog(this);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        FrameLayout wrap = new FrameLayout(this);
        wrap.setPadding(dp(16), dp(22), dp(16), dp(22));
        ScrollView sv = new ScrollView(this);
        sv.addView(card);
        int h = (int) (getResources().getDisplayMetrics().heightPixels * 0.82f);
        wrap.addView(sv, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, h));
        dlg.setContentView(wrap);
        Window w = dlg.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        dlg.show();
    }

    // ---------------------------------------------------------------- 弹窗
    // 不用系统的 AlertDialog：它在深色主题下是灰底、浅色下还是灰底，
    // 和界面对不上。统一自绘圆角面板，底色跟着 Theme.CARD 走。

    private Dialog dlg;

    private LinearLayout panel() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable g = new GradientDrawable();
        g.setColor(Theme.CARD);
        g.setCornerRadius(dp(16));
        card.setBackground(g);
        card.setPadding(dp(4), dp(8), dp(4), dp(6));
        return card;
    }

    private void sheet(LinearLayout card, boolean tall) {
        dlg = new Dialog(this);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        FrameLayout wrap = new FrameLayout(this);
        wrap.setPadding(dp(16), dp(22), dp(16), dp(22));
        if (tall) {
            int h = (int) (getResources().getDisplayMetrics().heightPixels * 0.78f);
            wrap.addView(card, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, h));
        } else {
            wrap.addView(card, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        dlg.setContentView(wrap);
        Window w = dlg.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        dlg.show();
    }

    private void close() {
        try {
            if (dlg != null) dlg.dismiss();
        } catch (Throwable ignored) {
        }
        dlg = null;
    }

    private TextView sheetTitle(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextColor(Theme.TXT);
        t.setTextSize(16);
        t.setPadding(dp(18), dp(10), dp(18), dp(10));
        return t;
    }

    private View mrow(String text, boolean accent, final Runnable act) {
        TextView v = new TextView(this);
        v.setText(text);
        v.setTextSize(15);
        v.setTextColor(accent ? Theme.ACC : Theme.TXT);
        v.setPadding(dp(18), dp(11), dp(18), dp(11));
        v.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View x) {
                act.run();
            }
        });
        return v;
    }

    /** 能长按的一行：标记弹窗里用它，点跳转、长按删掉 */
    private View mrowL(String text, boolean accent, final Runnable act, final Runnable hold) {
        TextView v = new TextView(this);
        v.setText(text);
        v.setTextSize(15);
        v.setTextColor(accent ? Theme.ACC : Theme.TXT);
        v.setPadding(dp(18), dp(13), dp(18), dp(13));
        v.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View x) {
                act.run();
            }
        });
        if (hold != null) {
            v.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View x) {
                    hold.run();
                    return true;
                }
            });
        }
        return v;
    }

    private View divider() {
        View v = new View(this);
        v.setBackgroundColor(Theme.LINE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1)));
        lp.topMargin = dp(8);
        lp.bottomMargin = dp(8);
        lp.leftMargin = dp(14);
        lp.rightMargin = dp(14);
        v.setLayoutParams(lp);
        return v;
    }

    private void showTimer() {
        final int[] opts = {0, 15, 30, 45, 60, 90};
        PlayerService s = PlayerService.I;
        int cur = s == null ? 0 : s.sleepMinutes();
        boolean stopTrack = s != null && s.isStopAfter();

        LinearLayout card = panel();
        card.addView(sheetTitle(T.s("timer")));
        // 放在最前面：一条本来就是二十来分钟，「听完这段」比「十五分钟后」更常用
        card.addView(mrow(T.s("timer_track"), stopTrack, new Runnable() {
            public void run() {
                close();
                if (PlayerService.I != null) PlayerService.I.setSleepStopTrack();
                refreshBar();
            }
        }));
        card.addView(divider());
        for (int i = 0; i < opts.length; i++) {
            String label = opts[i] == 0 ? T.s("timer_off") : T.min(opts[i]);
            final int pick = opts[i];
            card.addView(mrow(label, !stopTrack && opts[i] == cur, new Runnable() {
                public void run() {
                    close();
                    if (PlayerService.I != null) PlayerService.I.setSleep(pick);
                    refreshBar();
                }
            }));
        }
        sheet(card, false);
    }

    // ---------------------------------------------------------------- 睡前那几件

    private boolean flipOn() {
        return getSharedPreferences("yeche", MODE_PRIVATE).getBoolean("flip", true);
    }

    private void toggleFlip() {
        boolean on = !flipOn();
        getSharedPreferences("yeche", MODE_PRIVATE).edit().putBoolean("flip", on).apply();
        if (PlayerService.I != null) PlayerService.I.setFlip(on);
        toast(T.s("flip") + "：" + T.s(on ? "on" : "off"));
    }

    /**
     * 国产 ROM 在后台清进程比原生狠得多。「放着放着没声了」十有八九是这里，
     * 而不是代码。系统允许我们自己弹一次授权框，比让用户去设置里翻三层强。
     */
    private void batterySetup() {
        boolean ok = false;
        try {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            ok = pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
        } catch (Throwable ignored) {
        }
        if (ok) {
            toast(T.s("battery_on"));
            return;
        }
        LinearLayout card = panel();
        card.addView(sheetTitle(T.s("battery")));
        TextView tv = text(T.s("battery_off"), 13, Theme.SUB);
        tv.setLineSpacing(dp(4), 1f);
        tv.setPadding(dp(18), dp(4), dp(18), dp(16));
        card.addView(tv);
        card.addView(divider());
        card.addView(mrow(T.s("go_settings"), true, new Runnable() {
            public void run() {
                close();
                requestBatteryExempt();
            }
        }));
        card.addView(mrow(T.s("cancel"), false, new Runnable() {
            public void run() {
                close();
            }
        }));
        sheet(card, false);
    }

    private void requestBatteryExempt() {
        try {
            startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:" + getPackageName())));
            return;
        } catch (Throwable ignored) {
        }
        try {
            // 机型不给直接弹框时，退到「电池优化」列表页
            startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
        } catch (Throwable ignored) {
        }
    }

    private final Handler dockH = new Handler();
    private TextView dockClock, dockLeft;
    private View rootView;
    private boolean inDock = false;

    /**
     * 床头钟：整屏近黑，只有时间和还剩多久，亮度压到 4%。
     *
     * 不用 Dialog：它盖不住导航栏（夜里那三条发光的键最刺眼），
     * 窗口边缘还会留一条说不清的竖线。直接换 Activity 的内容视图，
     * 退出时换回来，导航栏也能一起藏掉。
     */
    private void showDock() {
        if (inDock || rootView == null) return;
        inDock = true;

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setBackgroundColor(0xFF000000);
        box.setPadding(dp(24), dp(24), dp(24), dp(24));

        dockClock = new TextView(this);
        dockClock.setTextColor(0xFF3A414C);
        dockClock.setTextSize(64);
        dockClock.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        dockClock.setGravity(Gravity.CENTER);
        box.addView(dockClock);

        dockLeft = new TextView(this);
        dockLeft.setTextColor(0xFF252B33);
        dockLeft.setTextSize(14);
        dockLeft.setGravity(Gravity.CENTER);
        dockLeft.setPadding(0, dp(8), 0, 0);
        box.addView(dockLeft);

        TextView hint = new TextView(this);
        hint.setText(T.s("dock_hint"));
        hint.setTextColor(0xFF1D222A);
        hint.setTextSize(11);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(0, dp(40), 0, 0);
        box.addView(hint);

        box.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                stopDock();
            }
        });

        setContentView(box);

        try {
            Window w = getWindow();
            w.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            w.getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                            | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        } catch (Throwable ignored) {
        }

        dockTick.run();
    }

    private void stopDock() {
        if (!inDock) return;
        inDock = false;
        dockH.removeCallbacks(dockTick);
        try {
            setContentView(rootView);
            Window w = getWindow();
            w.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_VISIBLE);
            paintSystemBars();
        } catch (Throwable ignored) {
        }
        refreshBar();
    }

    private final Runnable dockTick = new Runnable() {
        @Override
        public void run() {
            if (!inDock) return;
            java.util.Calendar c = java.util.Calendar.getInstance();
            int hh = c.get(java.util.Calendar.HOUR_OF_DAY);
            int mm = c.get(java.util.Calendar.MINUTE);
            if (dockClock != null) {
                dockClock.setText((hh < 10 ? "0" : "") + hh + ":" + (mm < 10 ? "0" : "") + mm);
            }
            PlayerService s = PlayerService.I;
            int left = s == null ? -1 : s.sleepLeft();
            if (dockLeft != null) {
                if (left > 0) dockLeft.setText(T.s("sleep_left") + mmss(left * 1000L));
                else if (s != null && s.isPlayingNow()) dockLeft.setText(T.s("loop"));
                else dockLeft.setText("");
            }
            dockH.postDelayed(this, 2000);
        }
    };

    // ---------------------------------------------------------------- 检查更新

    /** 系统下载器的任务号；0 表示没有正在等的下载 */
    private long dlId = -1;

    private final BroadcastReceiver dlDone = new BroadcastReceiver() {
        @Override
        public void onReceive(Context ctx, Intent in) {
            if (in == null) return;
            long id = in.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1);
            if (dlId < 0 || id != dlId) return;
            dlId = -1;
            Update.install(MainActivity.this, id);
        }
    };

    private void regDownload() {
        IntentFilter f = new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE);
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                // Android 13 起不写这个标志会直接抛 SecurityException
                registerReceiver(dlDone, f, Context.RECEIVER_EXPORTED);
            } else {
                registerReceiver(dlDone, f);
            }
        } catch (Throwable ignored) {
        }
    }

    private void checkUpdate() {
        final LinearLayout card = panel();
        card.addView(sheetTitle(T.s("check_update")));
        TextView tv = text(T.s("checking"), 14, Theme.SUB);
        tv.setPadding(dp(18), dp(6), dp(18), dp(18));
        card.addView(tv);
        card.addView(divider());
        card.addView(mrow(T.s("cancel"), false, new Runnable() {
            public void run() {
                close();
            }
        }));
        sheet(card, false);

        Update.check(new Update.Cb() {
            @Override
            public void done(Update.Info info, String err) {
                close();
                if (err == null && info != null) {
                    String tag = info.tag.replaceAll("^[vV]", "");
                    int d = Update.cmp(tag, versionName());
                    if (d > 0) showNew(tag, info);
                    else if (d < 0) showAhead(tag);   // 比官方还新 = 多半不是官方包
                    else showSame();
                } else {
                    showUpdateFail();
                }
            }
        });
    }

    private void showNew(final String tag, final Update.Info info) {
        LinearLayout card = panel();
        card.addView(sheetTitle(T.s("update_new")));

        TextView tv = text(T.f("update_from", "v" + versionName(), "v" + tag), 15, Theme.TXT);
        tv.setPadding(dp(18), dp(2), dp(18), dp(8));
        card.addView(tv);

        if (info.notes.length() > 0) {
            TextView nt = text(info.notes, 12, Theme.SUB);
            nt.setLineSpacing(dp(4), 1f);
            nt.setPadding(dp(18), 0, dp(18), dp(10));
            ScrollView sv = new ScrollView(this);
            sv.addView(nt);
            card.addView(sv, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        }

        card.addView(divider());
        card.addView(mrow(T.s("download_install"), true, new Runnable() {
            public void run() {
                startDownload(info.apk, tag);
            }
        }));
        card.addView(mrow(T.s("later"), false, new Runnable() {
            public void run() {
                close();
            }
        }));
        sheet(card, true);

        // 支持/截图用：带 --ei dl 1 就直接开始下载，省得在真机上点
        if (getIntent() != null && getIntent().getIntExtra("dl", 0) == 1) {
            ui.postDelayed(new Runnable() {
                public void run() {
                    startDownload(info.apk, tag);
                }
            }, 800);
        }
    }

    /** 官方仓库页。写死在这里，不接受任何外部传进来的地址 */
    private static final String REPO_PAGE =
            "https://github.com/" + Update.REPO;

    /** 兰兰软件集（作者写的全部小工具）。同样写死，不接外部传参 */
    private static final String SITE_PAGE =
            "https://podcatcher962.github.io/";

    /**
     * 只放行自家两个域：仓库页与软件集。
     * 地址全部写死在代码里，不接任何外部传进来的参数——否则改过的包可以把
     * 「打开 GitHub 仓库」指向任意站点，用户看不出差别。
     */
    private static boolean ownUrl(String u) {
        if (u == null) return false;
        return u.startsWith("https://github.com/podcatcher962/")
                || u.startsWith("https://podcatcher962.github.io/");
    }

    /** 交给浏览器打开官方页面。装回官方版靠它 */
    private void openUrl(String u) {
        if (!ownUrl(u)) {
            toast(T.s("err"));
            return;
        }
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(u));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Throwable e) {
            toast(T.s("err"));
        }
    }

    /** 手上这版比官方最新还高：提示可能不是官方包，给一条回官方的路 */
    private void showAhead(final String tag) {
        LinearLayout card = panel();
        card.addView(sheetTitle(T.s("check_update")));
        TextView tv = text(T.s("update_ahead"), 14, Theme.TXT);
        tv.setLineSpacing(dp(4), 1f);
        tv.setPadding(dp(18), dp(6), dp(18), dp(16));
        card.addView(tv);
        card.addView(divider());
        card.addView(mrow(T.s("open_repo"), false, new Runnable() {
            public void run() {
                close();
                openUrl(REPO_PAGE);
            }
        }));
        card.addView(mrow(T.s("ok"), true, new Runnable() {
            public void run() {
                close();
            }
        }));
        sheet(card, true);
    }

    private void showSame() {
        LinearLayout card = panel();
        card.addView(sheetTitle(T.s("check_update")));
        TextView tv = text(T.s("update_same") + "v" + versionName(), 15, Theme.TXT);
        tv.setPadding(dp(18), dp(6), dp(18), dp(20));
        card.addView(tv);
        card.addView(divider());
        card.addView(mrow(T.s("ok"), true, new Runnable() {
            public void run() {
                close();
            }
        }));
        sheet(card, false);
    }

    private void showUpdateFail() {
        LinearLayout card = panel();
        card.addView(sheetTitle(T.s("check_update")));
        TextView tv = text(T.s("update_fail"), 13, Theme.SUB);
        tv.setLineSpacing(dp(4), 1f);
        tv.setPadding(dp(18), dp(6), dp(18), dp(16));
        card.addView(tv);
        card.addView(divider());
        card.addView(mrow(T.s("open_browser"), true, new Runnable() {
            public void run() {
                close();
                open("https://github.com/" + Update.REPO + "/releases/latest");
            }
        }));
        card.addView(mrow(T.s("cancel"), false, new Runnable() {
            public void run() {
                close();
            }
        }));
        sheet(card, false);
    }

    private void startDownload(String url, final String tag) {
        close();
        // Android 8 起装外部 APK 要先允许「安装未知应用」，不然装到一半就没了反应
        if (Build.VERSION.SDK_INT >= 26) {
            boolean ok = true;
            try {
                ok = getPackageManager().canRequestPackageInstalls();
            } catch (Throwable ignored) {
            }
            if (!ok) {
                LinearLayout card = panel();
                card.addView(sheetTitle(T.s("download_install")));
                TextView tv = text(T.s("need_install_perm"), 13, Theme.SUB);
                tv.setLineSpacing(dp(4), 1f);
                tv.setPadding(dp(18), dp(6), dp(18), dp(16));
                card.addView(tv);
                card.addView(divider());
                card.addView(mrow(T.s("go_settings"), true, new Runnable() {
                    public void run() {
                        close();
                        try {
                            startActivity(new Intent(
                                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                    Uri.parse("package:" + getPackageName())));
                        } catch (Throwable ignored) {
                        }
                    }
                }));
                card.addView(mrow(T.s("cancel"), false, new Runnable() {
                    public void run() {
                        close();
                    }
                }));
                sheet(card, false);
                return;
            }
        }
        // 直连那个域名国内太慢，第一档就走加速；它挂了再由用户改走浏览器
        String u = Update.MIRRORS[0] + url;
        dlId = Update.download(this, u, tag);
        if (dlId < 0) {
            dlId = Update.download(this, url, tag);
        }
        if (dlId < 0) {
            open(url);
        } else {
            toast(T.s("downloading"));
        }
    }

    private void open(String url) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Throwable ignored) {
        }
    }

    private void toast(String s) {
        try {
            android.widget.Toast.makeText(this, s, android.widget.Toast.LENGTH_SHORT).show();
        } catch (Throwable ignored) {
        }
    }

    private void showDoc(String which) {
        String txt = "credits".equals(which)
                ? readAsset("samples/CREDITS.md")
                : Txt.body(which, versionName());
        LinearLayout card = panel();
        card.addView(sheetTitle(Txt.title(which)));

        TextView tv = new TextView(this);
        tv.setText(txt);
        tv.setTextSize(12);
        tv.setTextColor(Theme.TXT);
        tv.setTextIsSelectable(true);
        tv.setLineSpacing(dp(5), 1f);
        tv.setPadding(dp(18), dp(4), dp(18), dp(10));
        ScrollView sv = new ScrollView(this);
        sv.addView(tv);
        card.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        card.addView(divider());
        if ("about".equals(which)) {
            // 地址要能点：光把 github.com/... 写成一行字，用户没法复制、也没法点，
            // 被转发改过的包就再也回不到官方版本了。
            card.addView(mrow(T.s("open_repo"), false, new Runnable() {
                public void run() {
                    close();
                    openUrl(REPO_PAGE);
                }
            }));
            // 作者还写了别的小工具，给一条能点的路
            card.addView(mrow(T.s("open_site"), false, new Runnable() {
                public void run() {
                    close();
                    openUrl(SITE_PAGE);
                }
            }));
            card.addView(mrow(T.s("check_update"), true, new Runnable() {
                public void run() {
                    close();
                    checkUpdate();
                }
            }));
        }
        card.addView(mrow(T.s("ok"), "about".equals(which), new Runnable() {
            public void run() {
                close();
            }
        }));
        sheet(card, true);
    }

    /** 状态栏 / 导航栏跟着主题走，浅色模式下文字转深色 */
    private void paintSystemBars() {
        try {
            Window w = getWindow();
            w.setStatusBarColor(Theme.BG);
            w.setNavigationBarColor(Theme.BG);
            View dv = w.getDecorView();
            int f = dv.getSystemUiVisibility();
            if (Theme.dark) {
                f &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                f &= ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            } else {
                f |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                f |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            }
            dv.setSystemUiVisibility(f);
        } catch (Throwable ignored) {
        }
    }

    private String readAsset(String name) {
        try {
            InputStream in = getAssets().open(name);
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            in.close();
            return bo.toString("UTF-8");
        } catch (Throwable e) {
            return "读不到这个文件：" + name;
        }
    }

    private String versionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Throwable e) {
            return "?";
        }
    }

    // ---------------------------------------------------------------- 内置样本

    private File sampleDir() {
        return new File(getExternalFilesDir(null), "samples");
    }

    /** 内置内容换代时要换这个名，否则老用户永远停在旧的那批 */
    private static final String MARK = ".installed_r7";

    private void installSamples() {
        try {
            File dir = sampleDir();
            File mark = new File(dir, MARK);
            if (mark.exists()) return;
            dir.mkdirs();
            AssetManager am = getAssets();
            String[] cats = am.list("samples");
            if (cats == null) return;
            for (String c : cats) {
                File cd = new File(dir, c);
                if (!cd.exists() && !cd.mkdirs()) continue;
                String[] fs = am.list("samples/" + c);
                if (fs == null) continue;
                for (String f : fs) {
                    File out = new File(cd, f);
                    if (out.exists() && out.length() > 0) continue;
                    InputStream in = null;
                    OutputStream os = null;
                    try {
                        in = am.open("samples/" + c + "/" + f);
                        os = new FileOutputStream(out);
                        byte[] buf = new byte[8192];
                        int n;
                        while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
                    } finally {
                        if (in != null) try { in.close(); } catch (Exception ignored) {}
                        if (os != null) try { os.close(); } catch (Exception ignored) {}
                    }
                }
            }
            // 清掉上一个版本留下的旧目录：以索引里真正列着的为准
            Set<String> keep = new HashSet<String>();
            try {
                BufferedReader br = new BufferedReader(new InputStreamReader(
                        am.open("samples/_index.tsv"), "UTF-8"));
                String line;
                while ((line = br.readLine()) != null) {
                    String[] p = line.split("\t");
                    if (p.length >= 4 && p[3].indexOf('/') > 0) {
                        keep.add(p[3].substring(0, p[3].indexOf('/')));
                    }
                }
                br.close();
            } catch (Throwable ignored) {
            }
            File[] subs = dir.listFiles();
            if (subs != null) {
                for (File s : subs) {
                    if (!s.isDirectory()) continue;
                    if (!keep.contains(s.getName())) wipe(s);
                }
            }
            mark.createNewFile();
        } catch (Throwable ignored) {
        }
    }

    private void wipe(File f) {
        File[] cs = f.listFiles();
        if (cs != null) for (File c : cs) { if (c.isDirectory()) wipe(c); else c.delete(); }
        f.delete();
    }

    /** 索引列：0 中文名 1 中文描述 2 秒数 3 相对路径 4 英文名 5 英文描述 */
    private void loadSamples() {
        samples.clear();
        File dir = sampleDir();
        if (!dir.exists()) return;
        boolean en = Theme.lang.equals("en");
        BufferedReader br = null;
        try {
            br = new BufferedReader(new InputStreamReader(
                    getAssets().open("samples/_index.tsv"), "UTF-8"));
            String line;
            while ((line = br.readLine()) != null) {
                if (line.trim().length() == 0) continue;
                String[] p = line.split("\t");
                if (p.length < 4) continue;
                File f = new File(dir, p[3]);
                if (!f.exists()) continue;
                Library.Track t = new Library.Track();
                t.key = "samples";
                t.name = pick(p, 4, 0, en);
                t.desc = pick(p, 5, 1, en);
                try { t.sec = Integer.parseInt(p[2].trim()); } catch (Exception e) { t.sec = 0; }
                t.size = f.length();
                t.uri = Uri.fromFile(f).toString();
                samples.add(t);
            }
        } catch (Throwable ignored) {
        } finally {
            if (br != null) try { br.close(); } catch (Exception ignored) {}
        }
    }

    private String pick(String[] p, int enIdx, int zhIdx, boolean en) {
        if (en && p.length > enIdx && p[enIdx].trim().length() > 0) return p[enIdx];
        return p[zhIdx];
    }

    // ---------------------------------------------------------------- 导入

    private void pickTree() {
        try {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                    | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
            startActivityForResult(i, REQ_DIR);
        } catch (Throwable e) {
            android.widget.Toast.makeText(this, T.s("nopicker"),
                    android.widget.Toast.LENGTH_LONG).show();
        }
    }

    /**
     * 单文件导入，可多选。
     *
     * type 只写 audio 通配，有的机型会把 .m4b、.opus 灰掉，所以放开成任意
     * 类型，再用 EXTRA_MIME_TYPES 提示；真是不是音频，进来之后按扩展名筛。
     */
    private void pickFiles() {
        try {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                    "audio/*", "video/mp4", "application/octet-stream"});
            i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                    | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
            startActivityForResult(i, REQ_FILES);
        } catch (Throwable e) {
            toast(T.s("nopicker"));
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK || data == null) return;
        if (req == REQ_DIR) {
            Uri tree = data.getData();
            if (tree == null) return;
            try {
                getContentResolver().takePersistableUriPermission(tree,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Throwable ignored) {
            }
            lib.addTree(tree.toString(), treeName(tree));
            lib.save();
            if (tab != 1) {
                tab = 1;
                paintTabs();
            }
            rescanAll();
        } else if (req == REQ_FILES) {
            takeFiles(data);
        }
    }

    /** 文件夹显示名。有的 DocumentProvider 不给根目录的名字，退回去用路径末段 */
    private String treeName(Uri tree) {
        Cursor c = null;
        try {
            Uri doc = DocumentsContract.buildDocumentUriUsingTree(tree,
                    DocumentsContract.getTreeDocumentId(tree));
            c = getContentResolver().query(doc, new String[]{
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME}, null, null, null);
            if (c != null && c.moveToFirst()) {
                String n = c.getString(0);
                if (n != null && n.length() > 0) return n;
            }
        } catch (Throwable ignored) {
        } finally {
            if (c != null) c.close();
        }
        try {
            String id = DocumentsContract.getTreeDocumentId(tree);
            int i = id.indexOf(':');
            String path = i >= 0 ? id.substring(i + 1) : id;
            int j = path.lastIndexOf('/');
            String nm = j >= 0 ? path.substring(j + 1) : path;
            if (nm != null && nm.length() > 0) return nm;
        } catch (Throwable ignored) {
        }
        return T.s("lists");
    }

    /** 多选结果：ClipData 里可能有十几条，一条一条拿到授权再加进「单曲」 */
    private void takeFiles(Intent data) {
        final List<Uri> picked = new ArrayList<Uri>();
        final List<String> names = new ArrayList<String>();
        try {
            android.content.ClipData cd = data.getClipData();
            if (cd != null) {
                for (int i = 0; i < cd.getItemCount(); i++) {
                    picked.add(cd.getItemAt(i).getUri());
                }
            } else if (data.getData() != null) {
                picked.add(data.getData());
            }
        } catch (Throwable ignored) {
        }
        if (picked.isEmpty()) return;
        for (Uri u : picked) {
            try {
                getContentResolver().takePersistableUriPermission(u,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Throwable ignored) {
            }
            names.add(displayName(u));
        }
        final List<String> nm = names;
        new Thread(new Runnable() {
            @Override
            public void run() {
                // 先在后台把时长读好，回到界面线程再一次性加进去：
                // 边加边重绘会让列表闪，也可能读到半截
                final List<Library.Track> add = new ArrayList<Library.Track>();
                for (int i = 0; i < picked.size(); i++) {
                    Uri u = picked.get(i);
                    String name = nm.get(i);
                    if (!Library.isAudio(name, null)) continue;
                    add.add(lib.one(MainActivity.this, u, name));
                }
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        Library.Source fs = lib.filesSource();
                        int n = 0;
                        for (Library.Track t : add) {
                            boolean dup = false;
                            for (Library.Track old : fs.tracks) {
                                if (old.uri.equals(t.uri)) { dup = true; break; }
                            }
                            if (!dup) { fs.tracks.add(t); n++; }
                        }
                        lib.save();
                        if (tab != 1) {
                            tab = 1;
                            paintTabs();
                        }
                        render();
                        toast(n > 0 ? T.f("added_n", n) : T.s("no_audio"));
                    }
                });
            }
        }).start();
    }

    private String displayName(Uri u) {
        Cursor c = null;
        try {
            c = getContentResolver().query(u, new String[]{
                    android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null);
            if (c != null && c.moveToFirst()) {
                String n = c.getString(0);
                if (n != null && n.length() > 0) return n;
            }
        } catch (Throwable ignored) {
        } finally {
            if (c != null) c.close();
        }
        return u.getLastPathSegment();
    }

    /**
     * 1.5 及以前只把选过的文件夹存成一个字符串集合，界面把里面的曲目
     * 摊成一锅。升级后要变成一个个独立列表，否则老用户打开会看到
     * 「我的录音」空了，以为文件被删。
     */
    private void migrateOldTrees() {
        if (!lib.sources.isEmpty()) return;
        SharedPreferences sp = getSharedPreferences("yeche", MODE_PRIVATE);
        String all = sp.getString("trees", "");
        if (all == null || all.trim().length() == 0) return;
        for (String line : all.split("\n")) {
            String s = line.trim();
            if (s.length() == 0) continue;
            try {
                lib.addTree(s, treeName(Uri.parse(s)));
            } catch (Throwable ignored) {
            }
        }
        lib.save();
        sp.edit().remove("trees").apply();
    }

    /**
     * 重扫所有文件夹。散装单曲不重扫：它们本来就没有目录可扫，
     * 文件被用户删了也只是打不开，不该悄悄从列表里消失。
     */
    private void rescanAll() {
        if (lib.sources.isEmpty()) {
            render();
            return;
        }
        final List<Library.Source> todo = new ArrayList<Library.Source>();
        for (Library.Source s : lib.sources) {
            if (s.kind == Library.K_TREE) todo.add(s);
        }
        if (todo.isEmpty()) {
            render();
            return;
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                for (Library.Source s : todo) lib.scan(MainActivity.this, s);
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        lib.save();
                        render();
                    }
                });
            }
        }).start();
    }

    /**
     * 按绝对路径直接读一个目录，绕过系统的文件夹选择器。
     *
     * 只给调试与截图用（`am start -e imp /sdcard/xxx`）：有些机型把 adb 的
     * 模拟点击封掉了，选择器点不动，用它把列表铺出来看渲染结果。
     */
    private void scanPath(final String dir) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                final List<Library.Track> out = new ArrayList<Library.Track>();
                walkFile(new File(dir), out, 0);
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        Library.Source fs = lib.filesSource();
                        fs.tracks.clear();
                        fs.tracks.addAll(out);
                        lib.save();
                        tab = 1;
                        openKey = "files";
                        paintTabs();
                        render();
                    }
                });
            }
        }).start();
    }

    private void walkFile(File d, List<Library.Track> out, int depth) {
        if (d == null || depth > 6) return;
        File[] fs = d.listFiles();
        if (fs == null) return;
        Arrays.sort(fs);
        for (File f : fs) {
            if (f.isDirectory()) {
                walkFile(f, out, depth + 1);
                continue;
            }
            String name = f.getName();
            if (!Library.isAudio(name, null)) continue;
            Library.Track t = new Library.Track();
            t.key = "files";
            t.uri = Uri.fromFile(f).toString();
            t.name = Library.cleanName(name);
            t.size = f.length();
            t.mtime = f.lastModified();
            t.added = System.currentTimeMillis();
            Rail.R rr = Rail.parse(name);
            if (rr != null) {
                t.name = rr.title;
                t.desc = rr.sub;
            }
            t.sec = Library.readDuration(this, t.uri);
            out.add(t);
        }
    }

    // 目录遍历、时长读取、扩展名判断都在 Library.java：
    // 曲库要按列表分别存，扫描逻辑跟着一起搬过去了。

    // ---------------------------------------------------------------- 标记

    /**
     * 标记只存秒数，键是 uri 的 hashCode，跟断点续听同一套。
     * 不写文件名、不写路径，列表里只认位置。
     */
    private List<Integer> marksOf(String uri) {
        List<Integer> r = new ArrayList<Integer>();
        if (uri == null) return r;
        String s = getSharedPreferences("yeche", MODE_PRIVATE)
                .getString("mk_" + uri.hashCode(), "");
        for (String p : s.split(",")) {
            p = p.trim();
            if (p.length() == 0) continue;
            try {
                r.add(Integer.parseInt(p));
            } catch (Throwable ignored) {
            }
        }
        Collections.sort(r);
        return r;
    }

    private void saveMarks(String uri, List<Integer> mk) {
        if (uri == null) return;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < mk.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(mk.get(i));
        }
        getSharedPreferences("yeche", MODE_PRIVATE).edit()
                .putString("mk_" + uri.hashCode(), sb.toString()).apply();
    }

    /** 当前位置八秒内算同一个标记，避免手抖记出一串 */
    private int markHit(List<Integer> mk, int sec) {
        for (int i = 0; i < mk.size(); i++) {
            if (Math.abs(mk.get(i) - sec) <= 8) return i;
        }
        return -1;
    }

    private void toggleMark() {
        PlayerService s = PlayerService.I;
        if (s == null) return;
        String u = s.currentUri();
        if (u == null) return;
        int sec = s.position() / 1000;
        List<Integer> mk = marksOf(u);
        int hit = markHit(mk, sec);
        if (hit >= 0) {
            mk.remove(hit);
            toast(T.s("mark_del"));
        } else {
            mk.add(sec);
            Collections.sort(mk);
            toast(T.f("mark_add", mmss(sec * 1000L)));
        }
        saveMarks(u, mk);
        refreshBar();
        if (tab == 1) render();
    }

    private void showMarks() {
        PlayerService s = PlayerService.I;
        if (s == null) return;
        final String u = s.currentUri();
        final List<Integer> mk = marksOf(u);

        LinearLayout card = panel();
        card.addView(sheetTitle(T.s("marks")));
        if (mk.isEmpty()) {
            TextView tv = text(T.s("mark_none"), 13, Theme.SUB);
            tv.setLineSpacing(dp(4), 1f);
            tv.setPadding(dp(18), dp(4), dp(18), dp(16));
            card.addView(tv);
        } else {
            for (final int t : mk) {
                card.addView(mrowL(mmss(t * 1000L), true,
                        new Runnable() {
                            public void run() {
                                close();
                                if (PlayerService.I != null) {
                                    PlayerService.I.seekTo(t * 1000);
                                    if (!PlayerService.I.isPlayingNow()) {
                                        PlayerService.I.resume();
                                    }
                                }
                                refreshBar();
                            }
                        },
                        new Runnable() {
                            public void run() {
                                // 长按删掉这个标记，然后重新弹一次，看得见结果
                                List<Integer> now = marksOf(u);
                                int at = markHit(now, t);
                                if (at >= 0) now.remove(at);
                                saveMarks(u, now);
                                close();
                                toast(T.s("mark_del"));
                                showMarks();
                                if (tab == 1) render();
                            }
                        }));
            }
        }
        card.addView(divider());
        card.addView(mrow(T.s("cancel"), false, new Runnable() {
            public void run() {
                close();
            }
        }));
        sheet(card, false);
    }

    // ---------------------------------------------------------------- 导出给言札
    /*
     * 为什么要有这个：手机里的录音，电脑那边读不到。想转写就得先把音频
     * 搬到一个两边都能到的地方。言札在电脑上、夜车厢在手机上，中间没有
     * 账号也没有云端 —— 那就用一个文件夹当中转站：
     *
     *     Download/夜车厢/导出/<来源名>/
     *
     * 用户用数据线或网盘把这个文件夹带走，在言札里点「文件夹」选它，
     * 整批就排进转写队列了。清单.txt 里记着每条的名字、时长和标记点，
     * 稿子对不上耳朵时能拿它回头找。
     *
     * Android 10 起不能直接往 Download 写（分区存储），所以走 MediaStore；
     * 更老的机器退回直接写文件，manifest 里那条权限限定了 maxSdkVersion=28。
     */
    private static final String EXP_DIR = "夜车厢/导出";

    private void exportTrack(final Library.Track t) {
        List<Library.Track> one = new ArrayList<Library.Track>();
        one.add(t);
        exportTo(one, safeName(t.name));
    }

    private void exportSource(final Library.Source s) {
        if (s == null || s.tracks.isEmpty()) {
            toast(T.s("exp_none"));
            return;
        }
        exportTo(new ArrayList<Library.Track>(s.tracks), safeName(s.name));
    }

    /** 文件名里不能有斜杠冒号之类，统一换下划线；太长截断，别撑爆某些文件系统 */
    private String safeName(String s) {
        if (s == null || s.trim().length() == 0) return "未命名";
        String r = s.replaceAll("[\\\\/:*?\"<>|\\r\\n\\t]", "_").trim();
        if (r.length() == 0) r = "未命名";
        return r.length() > 60 ? r.substring(0, 60) : r;
    }

    private void exportTo(final List<Library.Track> ts, final String folder) {
        final int n = ts.size();
        android.util.Log.i("yeche", "导出开始：" + folder + " 共 " + n + " 条");
        toast(T.f("exp_doing", 0, n));
        new Thread(new Runnable() {
            public void run() {
                int ok = 0;
                String err = null;
                StringBuilder man = new StringBuilder();
                man.append("夜车厢 · 导出清单\n");
                man.append("来源：").append(folder).append('\n');
                man.append("时间：").append(new SimpleDateFormat("yyyy-MM-dd HH:mm",
                        Locale.CHINA).format(new Date())).append('\n');
                man.append("共 ").append(n).append(" 条\n\n");

                for (int i = 0; i < n; i++) {
                    Library.Track t = ts.get(i);
                    // 序号前缀：同名曲目不会互相覆盖，顺序也跟播放列表一致
                    String base = String.format(Locale.US, "%02d - %s", i + 1, safeName(t.name));
                    try {
                        String wrote = copyOut(t.uri, folder, base);
                        if (wrote == null) throw new Exception("读不到文件");
                        ok++;
                        man.append(i + 1).append(". ").append(wrote);
                        if (t.sec > 0) man.append('\t').append(mmss(t.sec * 1000L));
                        List<Integer> mk = marksOf(t.uri);
                        if (!mk.isEmpty()) {
                            man.append('\t');
                            for (int k = 0; k < mk.size(); k++) {
                                if (k > 0) man.append(", ");
                                man.append(T.f("exp_mark", mmss(mk.get(k) * 1000L)));
                            }
                        }
                        man.append('\n');
                    } catch (Throwable e) {
                        android.util.Log.e("yeche", "export " + t.name + " 失败", e);
                        man.append(i + 1).append(". ").append(t.name)
                                .append("\t导出失败：").append(e.getMessage()).append('\n');
                        if (err == null) err = String.valueOf(e.getMessage());
                    }
                    final int done = i + 1;
                    if (done == n || done % 5 == 0) {
                        runOnUiThread(new Runnable() {
                            public void run() {
                                toast(T.f("exp_doing", done, n));
                            }
                        });
                    }
                }

                try {
                    writeText(folder, "清单.txt", man.toString());
                } catch (Throwable ignored) {
                }

                final int fok = ok;
                final String ferr = err;
                runOnUiThread(new Runnable() {
                    public void run() {
                        if (fok == 0) {
                            toast(T.f("exp_fail", ferr == null ? "?" : ferr));
                            return;
                        }
                        showExportDone(fok, expWhere(folder));
                    }
                });
            }
        }).start();
    }

    /**
     * 复制一条音频出去，返回落盘的文件名（带扩展名）；读不到返回 null。
     * 扩展名只从原文件名取，不从我们自己拼的 base 里找 —— 「第1.5回」这种
     * 名字里的点会把扩展名认错。
     */
    private String copyOut(String uriStr, String folder, String base) throws Exception {
        Uri u = Uri.parse(uriStr);
        String ext = "";
        String src = queryName(u);
        if (src != null) {
            int d = src.lastIndexOf('.');
            if (d > 0 && d < src.length() - 1) ext = src.substring(d).toLowerCase(Locale.US);
        }
        String name = base + ext;

        // 样本是 file://（内置解压出来的），用户导入的是 content://。
        // ContentResolver 只认后者，对 file:// 会直接抛 FileNotFoundException ——
        // 所以这里分开走，别指望一条路通吃。
        InputStream in;
        if ("file".equals(u.getScheme())) {
            File f = new File(u.getPath());
            if (!f.exists()) return null;
            in = new java.io.FileInputStream(f);
        } else {
            in = getContentResolver().openInputStream(u);
        }
        if (in == null) return null;
        OutputStream out = null;
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues cv = new ContentValues();
                cv.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
                cv.put(MediaStore.MediaColumns.MIME_TYPE, mimeOf(ext));
                cv.put(MediaStore.MediaColumns.RELATIVE_PATH,
                        Environment.DIRECTORY_DOWNLOADS + "/" + EXP_DIR + "/" + folder);
                cv.put(MediaStore.MediaColumns.IS_PENDING, 1);
                Uri item = getContentResolver().insert(
                        MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                if (item == null) throw new Exception("系统不让写 Download");
                out = getContentResolver().openOutputStream(item);
                if (out == null) throw new Exception("打不开目标文件");
                pump(in, out);
                out.close();
                out = null;
                // IS_PENDING 归零，文件才对其他应用可见（电脑、网盘才看得到）
                ContentValues cv2 = new ContentValues();
                cv2.put(MediaStore.MediaColumns.IS_PENDING, 0);
                getContentResolver().update(item, cv2, null, null);
                return name;
            }
            File dir = expDir(folder);
            out = new FileOutputStream(new File(dir, name));
            pump(in, out);
            out.close();
            out = null;
            return name;
        } finally {
            try {
                in.close();
            } catch (Throwable ignored) {
            }
            try {
                if (out != null) out.close();
            } catch (Throwable ignored) {
            }
        }
    }

    private void pump(InputStream in, OutputStream out) throws Exception {
        byte[] buf = new byte[64 * 1024];
        int r;
        while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
        out.flush();
    }

    private File expDir(String folder) throws Exception {
        // 老系统（API 28 及以下）没有分区存储，写公共 Download 要存储权限。
        // 这个 App 一条存储权限都不要，所以退回应用自己的外部目录 ——
        // 数据线连电脑同样能拷走，只是网盘 App 一般扫不到。
        File base = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
        if (base == null) base = getFilesDir();
        File d = new File(base, EXP_DIR + "/" + folder);
        if (!d.exists() && !d.mkdirs() && !d.exists()) throw new Exception("建不了目录");
        return d;
    }

    /** 给人看的落点路径，两条分支不一样，别让用户照着提示找不到 */
    private String expWhere(String folder) {
        if (Build.VERSION.SDK_INT >= 29) {
            return "Download/" + EXP_DIR + "/" + folder;
        }
        return "Android/data/" + getPackageName() + "/files/Download/"
                + EXP_DIR + "/" + folder;
    }

    private void writeText(String folder, String name, String text) throws Exception {
        byte[] b = text.getBytes("UTF-8");
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues cv = new ContentValues();
            cv.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
            cv.put(MediaStore.MediaColumns.MIME_TYPE, "text/plain");
            cv.put(MediaStore.MediaColumns.RELATIVE_PATH,
                    Environment.DIRECTORY_DOWNLOADS + "/" + EXP_DIR + "/" + folder);
            Uri item = getContentResolver().insert(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
            if (item == null) return;
            OutputStream o = getContentResolver().openOutputStream(item);
            if (o != null) {
                o.write(b);
                o.flush();
                o.close();
            }
            return;
        }
        FileOutputStream o = new FileOutputStream(new File(expDir(folder), name));
        o.write(b);
        o.flush();
        o.close();
    }

    private String queryName(Uri u) {
        Cursor c = null;
        try {
            c = getContentResolver().query(u, null, null, null, null);
            if (c != null && c.moveToFirst()) {
                int i = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME);
                if (i >= 0) return c.getString(i);
            }
        } catch (Throwable ignored) {
        } finally {
            try {
                if (c != null) c.close();
            } catch (Throwable ignored) {
            }
        }
        String p = u.getLastPathSegment();
        if (p == null) return null;
        int s = p.lastIndexOf('/');
        return s >= 0 ? p.substring(s + 1) : p;
    }

    private String mimeOf(String ext) {
        if (".mp3".equals(ext)) return "audio/mpeg";
        if (".m4a".equals(ext)) return "audio/mp4";
        if (".aac".equals(ext)) return "audio/aac";
        if (".wav".equals(ext)) return "audio/wav";
        if (".flac".equals(ext)) return "audio/flac";
        if (".ogg".equals(ext) || ".opus".equals(ext)) return "audio/ogg";
        if (".wma".equals(ext)) return "audio/x-ms-wma";
        if (".mp4".equals(ext)) return "video/mp4";
        if (".mkv".equals(ext)) return "video/x-matroska";
        return "application/octet-stream";
    }

    private void showExportDone(int n, String folder) {
        LinearLayout card = panel();
        card.addView(sheetTitle(T.s("exp_head")));
        TextView tv = text(T.f("exp_tip", n, folder), 13, Theme.SUB);
        tv.setLineSpacing(dp(4), 1f);
        tv.setPadding(dp(18), dp(4), dp(18), dp(16));
        card.addView(tv);
        card.addView(divider());
        card.addView(mrow(T.s("ok"), true, new Runnable() {
            public void run() {
                close();
            }
        }));
        sheet(card, false);
    }

    // ---------------------------------------------------------------- 播放

    /** 把当前页的整个清单交给服务：上一段/下一段就在这清单里走 */
    /**
     * 播一个外部送进来的文件（Sextant 长按「用夜车厢打开」）。
     *
     * 不进曲库、不记来源：用户只是要听这一条，没必要在库多出一份
     * 来历不明的东西，删的时候还要再找一遍。
     */
    private void playExternal(String path) {
        if (path == null || path.length() == 0) return;
        // Sextant 递过来的是 content:// URI（带着一次性读授权）。
        // 夜车厢自己没有整盘读取权限——它一直走 SAF——所以给绝对路径反而读不到，
        // 只有 URI 这条路拿得到别人的文件。
        String u;
        String nm;
        if (path.startsWith("content://") || path.startsWith("file://")) {
            u = path;
            nm = Uri.decode(u);
            int sl = nm.lastIndexOf('/');
            if (sl >= 0) nm = nm.substring(sl + 1);
        } else {
            java.io.File f = new java.io.File(path);
            if (!f.isFile() || !f.canRead()) {
                toast(Theme.lang.equals("en") ? "That file is gone" : "那个文件已经不在了");
                return;
            }
            u = Uri.fromFile(f).toString();
            nm = f.getName();
        }
        if (nm == null || nm.length() == 0) nm = path;
        askNotify();
        ArrayList<String> us = new ArrayList<String>();
        ArrayList<String> ts = new ArrayList<String>();
        us.add(u);
        ts.add(nm);
        Intent si = new Intent(this, PlayerService.class);
        si.putStringArrayListExtra("uris", us);
        si.putStringArrayListExtra("titles", ts);
        si.putExtra("index", 0);
        si.putExtra("mode", modeFromPref());
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(si);
        else startService(si);
        // 服务是异步起来的，条子上的标题晚一拍才读得到
        ui.postDelayed(new Runnable() {
            @Override
            public void run() { refreshBar(); }
        }, 600);
    }

    private void startTrack(Library.Track tr) {
        askNotify();
        List<Library.Track> src = new ArrayList<Library.Track>(view);
        if (src.isEmpty()) src = samples;
        ArrayList<String> us = new ArrayList<String>();
        ArrayList<String> ts = new ArrayList<String>();
        int at = 0;
        for (int i = 0; i < src.size(); i++) {
            Library.Track t = src.get(i);
            us.add(t.uri);
            ts.add(t.name);
            if (t.uri != null && t.uri.equals(tr.uri)) at = i;
        }
        Intent si = new Intent(this, PlayerService.class);
        si.putStringArrayListExtra("uris", us);
        si.putStringArrayListExtra("titles", ts);
        si.putExtra("index", at);
        si.putExtra("mode", modeFromPref());
        // 服务是这一行之后才起来的，所以定时不能在界面里直接调 —— 随意图带过去
        if (wantSleep > 0) {
            si.putExtra("sleep", wantSleep);
            wantSleep = -1;      // 只给第一次，别让后面换歌又把定时重置回去
        }
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(si);
        else startService(si);

        showBar(true);
        barTitle.setText(tr.name);
        barTime.setText((tr.sec > 0 ? human(tr.sec) : "") + "  ·  " + modeLabel(modeFromPref()));
        ui.removeCallbacks(tickRun);
        ui.postDelayed(tickRun, 400);
        ui.postDelayed(new Runnable() {
            @Override
            public void run() {
                render();
            }
        }, 600);
    }

    /** 安卓 13 起，通知要用户点头才显示；陪播放条走的那条不能被静默吞掉 */
    private void askNotify() {
        if (Build.VERSION.SDK_INT < 33) return;
        try {
            if (checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                    == android.content.pm.PackageManager.PERMISSION_GRANTED) return;
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 31);
        } catch (Throwable ignored) {
        }
    }

    private void cmd(String c) {
        PlayerService s = PlayerService.I;
        if (s == null) return;   // 服务没起就别去唤，否则会空起一个通知
        Intent i = new Intent(this, PlayerService.class);
        i.putExtra("cmd", c);
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(i);
        else startService(i);
        ui.postDelayed(new Runnable() {
            @Override
            public void run() {
                refreshBar();
            }
        }, 250);
    }

    private void refreshBar() {
        PlayerService s = PlayerService.I;
        if (s == null) {
            showBar(false);
            return;
        }
        String title = s.currentTitle();
        if (title == null || title.isEmpty()) {
            showBar(false);
            return;
        }
        showBar(true);
        barTitle.setText(title);
        int pos = s.position(), dur = s.duration();
        // 模式名交给右边那枚按钮显示，这里只放时间，省得一行里说两遍
        barTime.setText(mmss(pos) + " / " + mmss(dur));
        if (modeBtn != null) {
            modeBtn.setText(modeLabel(s.mode()));
            modeBtn.setTextColor(Theme.SUB);
        }
        playBtn.setText(T.s(s.isPlayingNow() ? "pause" : "play"));
        int left = s.sleepLeft();
        // mmss 收的是毫秒，sleepLeft 给的是秒，别直接塞进去（会显示成 0:00）
        timerBtn.setText(left > 0 ? T.s("timer") + " " + mmss(left * 1000L) : T.s("timer"));
        timerBtn.setTextColor(left > 0 ? Theme.ACC : Theme.SUB);
        // 星标只反映「当前位置八秒内有没有标记」，不是整条有没有
        if (markBtn != null) {
            boolean here = markHit(marksOf(s.currentUri()), pos / 1000) >= 0;
            markBtn.setText(here ? "★" : "☆");
            markBtn.setTextColor(here ? Theme.ACC : Theme.SUB);
        }
        if (!dragging) {
            try {
                prog.setProgress(dur > 0 ? (int) (1000L * pos / dur) : 0);
            } catch (Throwable ignored) {
            }
        }
    }

    @Override
    protected void onDestroy() {
        ui.removeCallbacks(tickRun);
        stopDock();
        try {
            unregisterReceiver(dlDone);
        } catch (Throwable ignored) {
        }
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        // 钟开着的时候，返回是「出钟」，不是「退出软件」
        if (inDock) {
            stopDock();
            return;
        }
        // 在某个列表里，返回先回到总览，再按一次才退出
        if (openKey != null && tab == 1) {
            closeSource();
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onPause() {
        // 退到后台就别留着全屏的钟，否则切回来还要多点一下
        stopDock();
        super.onPause();
    }

    // ---------------------------------------------------------------- 工具

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private String mmss(long ms) {
        long s = ms / 1000L;
        long m = s / 60L;
        long r = s % 60L;
        if (m >= 60) return (m / 60) + ":" + pad(m % 60) + ":" + pad(r);
        return m + ":" + pad(r);
    }

    private String pad(long v) {
        return v < 10 ? "0" + v : "" + v;
    }

    /** 网络曲目还读不到时长，就先显示文件大小，别让那一行孤零零一个「…」 */
    private static String sizeText(long b) {
        if (b <= 0) return "";
        if (b < 1024) return b + " B";
        if (b < 1024L * 1024L) return (b / 1024) + " KB";
        return String.format(java.util.Locale.US, "%.1f MB", b / 1048576.0);
    }

    private String human(long sec) {
        if (sec <= 0) return "0";
        long h = sec / 3600;
        long m = (sec % 3600) / 60;
        boolean en = Theme.lang.equals("en");
        if (h > 0) {
            return en ? (h + " h " + (m > 0 ? m + " min" : "")).trim()
                      : (h + " 小时" + (m > 0 ? " " + m + " 分" : ""));
        }
        if (m > 0) {
            return en ? (m + " min") : (m + " 分");
        }
        return en ? (sec + " s") : (sec + " 秒");
    }
}

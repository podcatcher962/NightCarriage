package cn.lanlan.yeche;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.app.Dialog;
import android.content.BroadcastReceiver;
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
import android.os.Handler;
import android.provider.DocumentsContract;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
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

    private LinearLayout listBox;
    private TextView headSub;
    private TextView tabS, tabM;
    private TextView barTitle, barTime, timerBtn, prevBtn, playBtn, nextBtn;
    private SeekBar prog;
    private int wantSleep = -1;        // 冷启动带 --ei sleep 时，服务还没起，得随意图带过去
    private boolean dragging = false;   // 手指按在进度条上时，别让每秒的 tick 把它拽回去
    private LinearLayout bar;

    private final List<Track> samples = new ArrayList<Track>();
    private final List<Track> mine = new ArrayList<Track>();
    private final Set<String> trees = new HashSet<String>();

    private final Handler ui = new Handler();
    private boolean scanning = false;
    private int tab = 0;

    private final Runnable tickRun = new Runnable() {
        @Override
        public void run() {
            refreshBar();
            ui.postDelayed(this, 1000);
        }
    };

    static class Track {
        Uri uri;
        String name;
        String desc;
        int sec;
        long size;
        String cat;
    }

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
        loadTreeList();
        installIfNeeded();
        loadSamples();
        render();
        rescanTrees();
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
        final String imp = in == null ? null : in.getStringExtra("imp");
        wantSleep = sleep;
        ui.postDelayed(new Runnable() {
            @Override
            public void run() {
                int tb = getIntent() == null ? -1 : getIntent().getIntExtra("tab", -1);
                if (tb == 1) {
                    tab = 1;
                    paintTabs();
                    render();
                }
                if (play >= 0 && play < samples.size()) startTrack(samples.get(play));
                if (imp != null) scanPath(imp);   // 支持 / 截图用：-e imp /sdcard/Download/xxx
                if (sleep > 0) {
                    if (PlayerService.I != null) PlayerService.I.setSleep(sleep);
                    refreshBar();
                }
                if (open != null) {
                    if ("menu".equals(open)) showMenu();
                    else if ("update".equals(open)) checkUpdate();   // 支持 / 截图用
                    else showDoc(open);
                }
            }
        }, 600);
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

    private void render() {
        if (listBox == null) return;
        paintTabs();
        listBox.removeAllViews();
        headSub.setText(T.f("stat", samples.size(), mine.size()));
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
        for (Track t : samples) listBox.addView(row(t));
    }

    private void renderMine() {
        if (mine.isEmpty()) {
            note(T.s("empty_m"));
            Button b = flat(T.s("imp"), Theme.ACC, 13);
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    pickTree();
                }
            });
            listBox.addView(b);
            return;
        }
        head(T.s("head_m"));
        boolean anyRail = false;
        for (Track t : mine) {
            if (t.desc != null && t.desc.length() > 0) {
                anyRail = true;
                break;
            }
        }
        if (anyRail) note(T.s("note_rail"));
        for (Track t : mine) listBox.addView(row(t));
        Button other = flat(T.s("imp2"), Theme.ACC, 12);
        other.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pickTree();
            }
        });
        listBox.addView(other);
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

    private View row(final Track tr) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.VERTICAL);
        r.setBackgroundColor(Theme.CARD);
        r.setPadding(dp(14), dp(11), dp(14), dp(11));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(6);
        r.setLayoutParams(lp);

        boolean cur = PlayerService.I != null && tr.name != null
                && tr.name.equals(PlayerService.I.currentTitle());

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
        meta.setText(tr.sec > 0 ? human(tr.sec) : "…");
        meta.setTextColor(Theme.DIM);
        meta.setTextSize(11);
        meta.setPadding(0, dp(5), 0, 0);
        r.addView(meta);

        r.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startTrack(tr);
            }
        });
        return r;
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
        sheet(card, false);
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
        v.setPadding(dp(18), dp(13), dp(18), dp(13));
        v.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View x) {
                act.run();
            }
        });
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
        int cur = PlayerService.I == null ? 0 : PlayerService.I.sleepMinutes();
        LinearLayout card = panel();
        card.addView(sheetTitle(T.s("timer")));
        for (int i = 0; i < opts.length; i++) {
            String label = opts[i] == 0 ? T.s("timer_off") : T.min(opts[i]);
            final int pick = opts[i];
            card.addView(mrow(label, opts[i] == cur, new Runnable() {
                public void run() {
                    close();
                    if (PlayerService.I != null) PlayerService.I.setSleep(pick);
                    refreshBar();
                }
            }));
        }
        sheet(card, false);
    }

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
                    if (Update.cmp(tag, versionName()) > 0) showNew(tag, info);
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
                Track t = new Track();
                t.cat = p[0];
                t.name = pick(p, 4, 0, en);
                t.desc = pick(p, 5, 1, en);
                try { t.sec = Integer.parseInt(p[2].trim()); } catch (Exception e) { t.sec = 0; }
                t.size = f.length();
                t.uri = Uri.fromFile(f);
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

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_DIR || res != RESULT_OK || data == null || data.getData() == null) return;
        Uri tree = data.getData();
        try {
            getContentResolver().takePersistableUriPermission(tree,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (Throwable ignored) {
        }
        trees.add(tree.toString());
        saveTreeList();
        if (tab != 1) {
            tab = 1;
            paintTabs();
        }
        rescanTrees();
    }

    private void loadTreeList() {
        SharedPreferences sp = getSharedPreferences("yeche", MODE_PRIVATE);
        String all = sp.getString("trees", "");
        trees.clear();
        for (String s : all.split("\n")) {
            if (s.trim().length() > 0) trees.add(s.trim());
        }
    }

    private void saveTreeList() {
        StringBuilder sb = new StringBuilder();
        for (String s : trees) sb.append(s).append('\n');
        getSharedPreferences("yeche", MODE_PRIVATE).edit()
                .putString("trees", sb.toString()).apply();
    }

    private void rescanTrees() {
        if (trees.isEmpty()) {
            mine.clear();
            render();
            return;
        }
        scanning = true;
        final List<String> list = new ArrayList<String>(trees);
        new Thread(new Runnable() {
            @Override
            public void run() {
                final List<Track> out = new ArrayList<Track>();
                for (String s : list) {
                    try {
                        Uri tree = Uri.parse(s);
                        walk(tree, DocumentsContract.getTreeDocumentId(tree), out, 0);
                    } catch (Throwable ignored) {
                    }
                }
                for (Track t : out) t.sec = readDuration(t.uri);
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        mine.clear();
                        mine.addAll(out);
                        scanning = false;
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
     * 正常使用仍然走 walk() 那条 SAF 路径，权限留在系统那边。
     */
    private void scanPath(final String dir) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                final List<Track> out = new ArrayList<Track>();
                walkFile(new File(dir), out, 0);
                for (Track t : out) t.sec = readDuration(t.uri);
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        mine.clear();
                        mine.addAll(out);
                        tab = 1;
                        paintTabs();
                        render();
                    }
                });
            }
        }).start();
    }

    private void walkFile(File d, List<Track> out, int depth) {
        if (d == null || depth > 6 || out.size() >= 500) return;
        File[] fs = d.listFiles();
        if (fs == null) return;
        Arrays.sort(fs);
        for (File f : fs) {
            if (f.isDirectory()) {
                walkFile(f, out, depth + 1);
                continue;
            }
            String name = f.getName();
            if (!isAudio(name, null)) continue;
            Track t = new Track();
            t.uri = Uri.fromFile(f);
            t.name = cleanName(name);
            t.size = f.length();
            Rail.R rr = Rail.parse(name);
            if (rr != null) {
                t.name = rr.title;
                t.desc = rr.sub;
            }
            out.add(t);
            if (out.size() >= 500) break;
        }
    }

    private void walk(Uri tree, String docId, List<Track> out, int depth) {        if (depth > 6 || out.size() >= 500) return;
        Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId);
        Cursor c = null;
        try {
            c = getContentResolver().query(children, new String[]{
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE,
                    DocumentsContract.Document.COLUMN_SIZE,
            }, null, null, null);
            if (c == null) return;
            while (c.moveToNext()) {
                String cid = c.getString(0);
                String name = c.getString(1);
                String mime = c.getString(2);
                long size = c.getLong(3);
                if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) {
                    walk(tree, cid, out, depth + 1);
                    continue;
                }
                if (!isAudio(name, mime)) continue;
                Track t = new Track();
                t.uri = DocumentsContract.buildDocumentUriUsingTree(tree, cid);
                t.name = cleanName(name);
                t.size = size;
                // 文件名里有车次和起讫就整理成「G3073 · 上海虹桥—广州东」，
                // 少一个字都不动，见 Rail.java
                Rail.R rr = Rail.parse(name);
                if (rr != null) {
                    t.name = rr.title;
                    t.desc = rr.sub;
                }
                out.add(t);
                if (out.size() >= 500) break;
            }
        } catch (Throwable ignored) {
        } finally {
            if (c != null) c.close();
        }
    }

    private boolean isAudio(String name, String mime) {
        if (mime != null && mime.startsWith("audio/")) return true;
        if (name == null) return false;
        String n = name.toLowerCase();
        return n.endsWith(".mp3") || n.endsWith(".m4a") || n.endsWith(".aac")
                || n.endsWith(".ogg") || n.endsWith(".oga") || n.endsWith(".opus")
                || n.endsWith(".flac") || n.endsWith(".wav") || n.endsWith(".wma");
    }

    private int readDuration(Uri u) {
        MediaMetadataRetriever mm = new MediaMetadataRetriever();
        try {
            mm.setDataSource(this, u);
            String d = mm.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            return d == null ? 0 : (int) (Long.parseLong(d) / 1000);
        } catch (Throwable e) {
            return 0;
        } finally {
            try { mm.release(); } catch (Throwable ignored) {}
        }
    }

    private String cleanName(String n) {
        if (n == null) return "未命名";
        int i = n.lastIndexOf('.');
        if (i > 0) n = n.substring(0, i);
        return n.replace('_', ' ').trim();
    }

    // ---------------------------------------------------------------- 播放

    /** 把当前页的整个清单交给服务：上一段/下一段就在这清单里走 */
    private void startTrack(Track tr) {
        List<Track> src = (tab == 0) ? samples : mine;
        if (src.isEmpty()) src = samples;
        ArrayList<String> us = new ArrayList<String>();
        ArrayList<String> ts = new ArrayList<String>();
        int at = 0;
        for (int i = 0; i < src.size(); i++) {
            Track t = src.get(i);
            us.add(t.uri.toString());
            ts.add(t.name);
            if (t == tr) at = i;
        }
        Intent si = new Intent(this, PlayerService.class);
        si.putStringArrayListExtra("uris", us);
        si.putStringArrayListExtra("titles", ts);
        si.putExtra("index", at);
        // 服务是这一行之后才起来的，所以定时不能在界面里直接调 —— 随意图带过去
        if (wantSleep > 0) {
            si.putExtra("sleep", wantSleep);
            wantSleep = -1;      // 只给第一次，别让后面换歌又把定时重置回去
        }
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(si);
        else startService(si);

        showBar(true);
        barTitle.setText(tr.name);
        barTime.setText((tr.sec > 0 ? human(tr.sec) : "") + "  ·  " + T.s("loop"));
        ui.removeCallbacks(tickRun);
        ui.postDelayed(tickRun, 400);
        ui.postDelayed(new Runnable() {
            @Override
            public void run() {
                render();
            }
        }, 600);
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
        barTime.setText(mmss(pos) + " / " + mmss(dur) + (s.isLooping() ? "  ·  " + T.s("loop") : ""));
        playBtn.setText(T.s(s.isPlayingNow() ? "pause" : "play"));
        int left = s.sleepLeft();
        // mmss 收的是毫秒，sleepLeft 给的是秒，别直接塞进去（会显示成 0:00）
        timerBtn.setText(left > 0 ? T.s("timer") + " " + mmss(left * 1000L) : T.s("timer"));
        timerBtn.setTextColor(left > 0 ? Theme.ACC : Theme.SUB);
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
        try {
            unregisterReceiver(dlDone);
        } catch (Throwable ignored) {
        }
        super.onDestroy();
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

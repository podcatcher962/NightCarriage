package cn.lanlan.yeche;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.MediaPlayer;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

import java.util.ArrayList;
import java.util.List;

/**
 * 后台播放服务。
 *
 * ★ 第一件事就是 startForeground()：安卓规定 startForegroundService() 之后
 *   5 秒内必须报到，否则 ForegroundServiceDidNotStartYet 的异常直接杀进程。
 *
 * ★ 数据源统一用 Uri：内置样本是 file://，用户导入的是 SAF 的 content://，
 *   MediaPlayer.setDataSource(Context, Uri) 两种都吃。
 *
 * ★ 清单（上一段/下一段）放在服务里而不是界面里：界面 recreate()（切主题、
 *   切语言）之后服务还在放，清单不能跟着界面一起丢。
 *
 * ★ 1.4.0 起它不再只是「自己能放」，而是「系统认得的播放器」：
 *   MediaSession 让锁屏、蓝牙耳机、车机都能按，音频焦点让来电和导航能插话，
 *   耳机一拔就停。这三件事用户不会夸你，但缺了会被卸载。
 */
public class PlayerService extends Service {

    static PlayerService I;

    private static final String CH = "play";
    private static final int NID = 1;

    /** 播放模式。单曲循环是老版本唯一的行为，现在只是其中一种 */
    public static final int M_ONE = 0;
    public static final int M_LIST = 1;
    public static final int M_ORDER = 2;
    public static final int M_SHUFFLE = 3;

    private MediaPlayer mp;
    private String curTitle = "";
    private int mode = M_LIST;
    private boolean playing = false;
    private PowerManager.WakeLock wl;
    private SharedPreferences sp;

    /** 到点前多少秒开始收音量 */
    private static final int FADE_SEC = 20;

    private final List<String> uris = new ArrayList<String>();
    private final List<String> titles = new ArrayList<String>();
    private int idx = 0;

    private final Handler h = new Handler(Looper.getMainLooper());
    private int sleepMin = 0;
    private long sleepAt = 0L;

    /** 「这段播完就停」：播放到本条结尾时停，不续下一条 */
    private boolean stopAfter = false;

    // ------------------------------------------------------------ 系统那一边

    private AudioManager am;
    private AudioFocusRequest focusReq;
    /** 0 = 没丢过焦点，1 = 短暂丢失（来电/导航），2 = 被别的播放器永久抢走 */
    private int focusLoss = 0;

    private MediaSession session;

    private SensorManager sm;
    private boolean flipOn = true;
    /** 刚恢复播放的两秒半里不判翻面，免得扣着手机点播放立刻又被自己停掉 */
    private long flipArmAt = 0L;
    private long faceDownAt = 0L;
    private boolean faceStopped = false;

    private final Runnable sleepRun = new Runnable() {
        @Override
        public void run() {
            sleepMin = 0;
            sleepAt = 0L;
            stopAfter = false;
            pause();
            setVol(1f);
            push();
        }
    };

    /** 每五秒把位置落一次盘：被系统杀掉也有得续 */
    private final Runnable posRun = new Runnable() {
        @Override
        public void run() {
            if (playing) {
                savePos();
                syncSession();
            }
            h.postDelayed(this, 5000);
        }
    };

    /**
     * 到点前的淡出。二十秒线性降到 0.02，不是降到 0 ——
     * 有的机器降到 0 之后再 setVolume 回来会不生效，留一点底更稳。
     */
    private final Runnable fadeRun = new Runnable() {
        @Override
        public void run() {
            int left = sleepLeft();
            if (left < 0) {
                setVol(1f);
                return;
            }
            if (left <= FADE_SEC) {
                setVol(Math.max(0.02f, left / (float) FADE_SEC));
                h.postDelayed(this, 250);
            } else {
                setVol(1f);
                h.postDelayed(this, 500);
            }
        }
    };

    // ------------------------------------------------------------ 焦点与插拔

    /**
     * 别人要说话就让路。区分「暂时」和「永久」：
     * 来电、导航播报是暂时的，说完了接着放；被另一个播放器抢走就是永久的，
     * 别跟人抢，等用户自己点。
     */
    private final AudioManager.OnAudioFocusChangeListener afListener =
            new AudioManager.OnAudioFocusChangeListener() {
                @Override
                public void onAudioFocusChange(int f) {
                    if (f == AudioManager.AUDIOFOCUS_LOSS) {
                        focusLoss = 2;
                        pause();
                    } else if (f == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                        focusLoss = 1;
                        pause();
                    } else if (f == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
                        setVol(0.25f);
                    } else if (f == AudioManager.AUDIOFOCUS_GAIN) {
                        setVol(1f);
                        if (focusLoss == 1) {
                            focusLoss = 0;
                            resume();
                        } else {
                            focusLoss = 0;
                        }
                    }
                }
            };

    private boolean grabFocus() {
        if (am == null) return true;
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                if (focusReq == null) {
                    focusReq = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                            .setAudioAttributes(new AudioAttributes.Builder()
                                    .setUsage(AudioAttributes.USAGE_MEDIA)
                                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                                    .build())
                            .setOnAudioFocusChangeListener(afListener)
                            .setWillPauseWhenDucked(false)
                            .build();
                }
                return am.requestAudioFocus(focusReq) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
            }
            return am.requestAudioFocus(afListener, AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
        } catch (Throwable e) {
            return false;
        }
    }

    private void dropFocus() {
        try {
            if (am == null) return;
            if (Build.VERSION.SDK_INT >= 26) {
                if (focusReq != null) am.abandonAudioFocusRequest(focusReq);
            } else {
                am.abandonAudioFocus(afListener);
            }
        } catch (Throwable ignored) {
        }
        focusLoss = 0;
    }

    /**
     * 耳机一拔，声音就转到外放。夜里这一点特别要命：
     * 一屋子人都会被吵醒。收到这个广播直接停。
     */
    private final BroadcastReceiver noisy = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent in) {
            if (in == null) return;
            if (!AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(in.getAction())) return;
            if (playing) {
                faceStopped = true;   // 别让翻面逻辑接着把它当成「用户扣下了手机」
                pause();
            }
        }
    };

    private void regNoisy() {
        try {
            IntentFilter f = new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(noisy, f, Context.RECEIVER_NOT_EXPORTED);
            } else {
                registerReceiver(noisy, f);
            }
        } catch (Throwable ignored) {
        }
    }

    // ------------------------------------------------------------ 翻面就停

    /**
     * 睡前把手机往枕边一扣就停，比摸黑找那个暂停键好。
     *
     * 只在播放时监听（五赫兹，几乎不耗电），停下就摘掉，所以不会通宵采样。
     * 判断用重力 z 轴：屏幕朝下约 -9.8，朝上约 +9.8；要连续朝下 1.5 秒才算，
     * 拿起来翻个身的瞬间不会被误判。
     */
    private final SensorEventListener flipLis = new SensorEventListener() {
        @Override
        public void onSensorChanged(SensorEvent e) {
            if (e == null || e.values == null || e.values.length < 3) return;
            float z = e.values[2];
            long now = System.currentTimeMillis();
            if (now < flipArmAt) {
                faceDownAt = 0L;
                return;
            }
            if (z < -8.0f) {
                if (faceDownAt == 0L) {
                    faceDownAt = now;
                } else if (!faceStopped && playing && now - faceDownAt > 1500L) {
                    faceStopped = true;
                    pause();
                }
            } else {
                faceDownAt = 0L;
                // 翻回来（屏幕朝上）才允许下一次触发
                if (z > 4.0f) faceStopped = false;
            }
        }

        @Override
        public void onAccuracyChanged(Sensor s, int a) {
        }
    };

    private void flipStart() {
        faceDownAt = 0L;
        flipArmAt = System.currentTimeMillis() + 2500L;
        if (!flipOn || sm == null) return;
        try {
            Sensor s = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
            if (s != null) sm.registerListener(flipLis, s, SensorManager.SENSOR_DELAY_NORMAL);
        } catch (Throwable ignored) {
        }
    }

    private void flipStop() {
        faceDownAt = 0L;
        if (sm == null) return;
        try {
            sm.unregisterListener(flipLis);
        } catch (Throwable ignored) {
        }
    }

    // ------------------------------------------------------------ 生命周期

    @Override
    public void onCreate() {
        super.onCreate();
        I = this;
        Theme.load(this);
        sp = getSharedPreferences("yeche", MODE_PRIVATE);
        am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        sm = (SensorManager) getSystemService(Context.SENSOR_SERVICE);
        flipOn = sp.getBoolean("flip", true);
        mode = sp.getInt("mode", M_LIST);
        makeChannel();
        mkSession();
        regNoisy();
        try {
            startForeground(NID, notif("夜车厢", ""));
        } catch (Throwable ignored) {
        }
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (pm != null) {
            wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "yeche:play");
            wl.setReferenceCounted(false);
        }
        h.postDelayed(posRun, 5000);
    }

    @Override
    public int onStartCommand(Intent it, int flags, int startId) {
        if (it != null) {
            String cmd = it.getStringExtra("cmd");
            if ("toggle".equals(cmd)) {
                toggle();
            } else if ("next".equals(cmd)) {
                next();
            } else if ("prev".equals(cmd)) {
                prev();
            } else if ("stop".equals(cmd)) {
                sleepMin = 0;
                sleepAt = 0L;
                stopAfter = false;
                h.removeCallbacks(sleepRun);
                release();
                playing = false;
                curTitle = "";
                stopForeground(true);
                stopSelf();
                return START_NOT_STICKY;
            } else if ("stoptrack".equals(cmd)) {
                // 自测用：不必等二十分钟，配合下面的 seek 就能验「播完就停」
                setSleepStopTrack();
            } else if ("mode".equals(cmd)) {
                setMode(it.getIntExtra("mode", M_LIST));
            }

            // 界面换了模式后点某一首：模式要跟着这次播放走，不然得等下一次
            if (it.hasExtra("mode")) {
                int m = it.getIntExtra("mode", mode);
                if (m >= M_ONE && m <= M_SHUFFLE) {
                    mode = m;
                    if (sp != null) sp.edit().putInt("mode", m).apply();
                }
            }

            // 自测用：直接跳到一个位置，验证淡出和结尾停止
            int seek = it.getIntExtra("seek", -1);
            if (seek >= 0) seekTo(seek);

            int sl = it.getIntExtra("sleep", -1);
            if (it.hasExtra("stoptrack")) {
                stopAfter = true;
            }

            ArrayList<String> us = it.getStringArrayListExtra("uris");
            ArrayList<String> ts = it.getStringArrayListExtra("titles");
            if (us != null && us.size() > 0) {
                uris.clear();
                uris.addAll(us);
                titles.clear();
                if (ts != null) titles.addAll(ts);
                while (titles.size() < uris.size()) titles.add("");
                int at = it.getIntExtra("index", 0);
                if (at < 0 || at >= uris.size()) at = 0;
                playAt(at);
            } else {
                String u = it.getStringExtra("uri");
                if (u != null) {
                    uris.clear();
                    uris.add(u);
                    titles.clear();
                    titles.add(it.getStringExtra("title") == null
                            ? "" : it.getStringExtra("title"));
                    playAt(0);
                }
            }
            // 放在播放之后：定时一开就会启动淡出的巡检
            if (sl > 0) setSleep(sl);
        }
        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent it) {
        return null;
    }

    // ------------------------------------------------------------ 播放

    private void playAt(int i) {
        if (i < 0 || i >= uris.size()) return;
        savePos();          // 切走之前先把上一条听到哪儿记下来
        idx = i;
        String u = uris.get(i);
        String title = titles.get(i);
        try {
            release();
            grabFocus();
            mp = new MediaPlayer();
            mp.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build());
            // 网络曲目走本地代理：MediaPlayer 带不了 Authorization 头，
            // 由 127.0.0.1 那一层替我们加。曲库里存的仍是远端地址，
            // 断点续听、收藏、历史都按远端地址记，端口变了也不会错位
            String src = LocalDav.get(this).localize(u);
            if (src != null && (src.startsWith("http://") || src.startsWith("https://"))) {
                mp.setDataSource(src);
            } else {
                mp.setDataSource(this, Uri.parse(u));
            }
            // 设了「这段播完就停」就别循环，否则 onCompletion 永远不会来
            // 单曲循环才交给 MediaPlayer 自己转；别的模式要等 onCompletion
            // 来决定下一条是谁，交给它循环就永远不会回调
            mp.setLooping(mode == M_ONE && !stopAfter);
            mp.prepare();
            mp.setVolume(1f, 1f);   // 上一条可能正淡出到一半，别让新的一条跟着小
            int at = resumeAt(u);
            if (at > 0) mp.seekTo(at);
            mp.start();
            curTitle = title;
            playing = true;
            if (wl != null) wl.acquire(12L * 3600 * 1000);
            // duration() 给的是毫秒，历史里存秒，别混着记
            Library.pushHistory(this, u, title, duration() / 1000);
            mp.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                @Override
                public void onCompletion(MediaPlayer m) {
                    if (stopAfter) {
                        stopAfter = false;
                        playing = false;
                        setVol(1f);
                        savePos();
                        push();
                        return;
                    }
                    if (mode == M_ONE) {
                        // 正常情况下 setLooping 已经接管，走不到这里；
                        // 万一机型不认，至少别静悄悄停掉
                        try { m.seekTo(0); m.start(); } catch (Throwable ignored) {}
                        return;
                    }
                    if (mode == M_ORDER) {
                        if (idx + 1 < uris.size()) {
                            playAt(idx + 1);
                        } else {
                            playing = false;
                            savePos();
                            push();
                        }
                        return;
                    }
                    if (mode == M_SHUFFLE && uris.size() > 1) {
                        playAt(randOther());
                        return;
                    }
                    if (uris.size() > 1) {
                        playAt((idx + 1) % uris.size());
                    } else {
                        playing = false;
                        push();
                    }
                }
            });
            flipStart();
            push();
        } catch (Throwable e) {
            android.util.Log.w("YeChe", "playAt " + u + " : " + e, e);
            curTitle = T.s("err") + ": " + title;
            playing = false;
            push();
        }
    }

    public void play(Uri uri, String title) {
        uris.clear();
        uris.add(uri.toString());
        titles.clear();
        titles.add(title == null ? "" : title);
        playAt(0);
    }

    /** 随机模式挑一条不是当前的。只有一条时还是它自己 */
    private int randOther() {
        if (uris.size() <= 1) return 0;
        int n = idx;
        for (int i = 0; i < 8 && n == idx; i++) {
            n = (int) (Math.random() * uris.size());
        }
        return n == idx ? (idx + 1) % uris.size() : n;
    }

    public void next() {
        if (uris.size() <= 1) {
            playAt(idx);
        } else if (mode == M_SHUFFLE) {
            playAt(randOther());
        } else {
            playAt((idx + 1) % uris.size());
        }
    }

    public void prev() {
        if (uris.size() <= 1) {
            playAt(idx);
        } else if (mode == M_SHUFFLE) {
            playAt(randOther());
        } else {
            playAt((idx - 1 + uris.size()) % uris.size());
        }
    }

    public int mode() {
        return mode;
    }

    public void setMode(int m) {
        if (m < M_ONE || m > M_SHUFFLE) m = M_LIST;
        mode = m;
        if (sp != null) sp.edit().putInt("mode", m).apply();
        try {
            if (mp != null) mp.setLooping(mode == M_ONE && !stopAfter);
        } catch (Throwable ignored) {
        }
        push();
    }

    /** 通知与播放条上显示的模式名 */
    public String modeName() {
        if (mode == M_ONE) return T.s("mode_one");
        if (mode == M_ORDER) return T.s("mode_order");
        if (mode == M_SHUFFLE) return T.s("mode_shuffle");
        return T.s("mode_list");
    }

    public int index() {
        return idx;
    }

    public void toggle() {
        if (playing) pause();
        else resume();
    }

    public void pause() {
        try {
            if (mp != null && mp.isPlaying()) mp.pause();
        } catch (Throwable ignored) {
        }
        playing = false;
        flipStop();
        savePos();
        push();
    }

    public void resume() {
        grabFocus();
        try {
            if (mp != null) {
                mp.start();
                playing = true;
            }
        } catch (Throwable ignored) {
        }
        if (playing) flipStart();
        push();
    }

    public boolean isPlayingNow() {
        return playing;
    }

    public boolean isLooping() {
        return mode == M_ONE || mode == M_LIST;
    }

    /** 当前这条的 Uri，界面要靠它找标记 */
    public String currentUri() {
        if (idx < 0 || idx >= uris.size()) return null;
        return uris.get(idx);
    }

    /** 翻面暂停开关，改了立刻生效 */
    public void setFlip(boolean on) {
        flipOn = on;
        if (on && playing) flipStart();
        else flipStop();
    }

    /**
     * 记下这一条听到哪儿。
     * 键用 uri 的 hashCode：内置样本是 file://、导入的是 content://，
     * 两者都稳定，且不把长路径塞进偏好文件。
     */
    public void savePos() {
        if (sp == null) return;
        try {
            if (idx < 0 || idx >= uris.size()) return;
            String u = uris.get(idx);
            int p = position();
            if (p <= 0) return;
            sp.edit().putString("last_uri", u)
                    .putInt("pos_" + u.hashCode(), p).apply();
        } catch (Throwable ignored) {
        }
    }

    /** 上次听到哪儿；不值得续（前 4 秒、最后 8 秒）就返回 0 */
    private int resumeAt(String u) {
        if (sp == null) return 0;
        int at = 0;
        try {
            at = sp.getInt("pos_" + u.hashCode(), 0);
        } catch (Throwable ignored) {
            return 0;
        }
        if (at < 4000) return 0;
        int dur = duration();
        if (dur > 0 && at > dur - 8000) return 0;
        return at;
    }

    /** 拖进度条 */
    public void seekTo(int ms) {
        try {
            if (mp != null) mp.seekTo(ms);
        } catch (Throwable ignored) {
        }
        if (sp != null && idx >= 0 && idx < uris.size()) {
            try {
                sp.edit().putInt("pos_" + uris.get(idx).hashCode(), ms).apply();
            } catch (Throwable ignored) {
            }
        }
        syncSession();
    }

    private void setVol(float v) {
        try {
            if (mp != null) mp.setVolume(v, v);
        } catch (Throwable ignored) {
        }
    }

    public int position() {
        try {
            return mp == null ? 0 : mp.getCurrentPosition();
        } catch (Throwable e) {
            return 0;
        }
    }

    public int duration() {
        try {
            return mp == null ? 0 : mp.getDuration();
        } catch (Throwable e) {
            return 0;
        }
    }

    public String currentTitle() {
        return curTitle;
    }

    // ------------------------------------------------------------ 定时

    /** minutes <= 0 表示关掉 */
    public void setSleep(int minutes) {
        h.removeCallbacks(sleepRun);
        h.removeCallbacks(fadeRun);
        stopAfter = false;
        try {
            if (mp != null) mp.setLooping(mode == M_ONE);
        } catch (Throwable ignored) {
        }
        if (minutes <= 0) {
            sleepMin = 0;
            sleepAt = 0L;
            setVol(1f);
        } else {
            sleepMin = minutes;
            sleepAt = System.currentTimeMillis() + minutes * 60000L;
            h.postDelayed(sleepRun, minutes * 60000L);
            h.postDelayed(fadeRun, 400);
        }
        push();
    }

    /**
     * 这段播完就停。比「十五分钟后」更贴合实际：
     * 一条本来就二十来分钟，谁也不想在最后三分钟被掐掉。
     */
    public void setSleepStopTrack() {
        h.removeCallbacks(sleepRun);
        h.removeCallbacks(fadeRun);
        sleepMin = 0;
        sleepAt = 0L;
        stopAfter = true;
        try {
            if (mp != null) mp.setLooping(false);
        } catch (Throwable ignored) {
        }
        setVol(1f);
        h.postDelayed(fadeRun, 400);
        push();
    }

    public boolean isStopAfter() {
        return stopAfter;
    }

    public int sleepMinutes() {
        return sleepMin;
    }

    /** 剩余秒数；没开定时返回 -1。「这段播完」按本条还剩多久算 */
    public int sleepLeft() {
        if (stopAfter) {
            int d = duration(), p = position();
            if (d > 0) return Math.max(0, (d - p) / 1000);
            return -1;
        }
        if (sleepAt <= 0L) return -1;
        long d = (sleepAt - System.currentTimeMillis()) / 1000L;
        return (int) Math.max(0L, d);
    }

    // ------------------------------------------------------------ 系统集成

    private void mkSession() {
        try {
            session = new MediaSession(this, "yeche");
            session.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS
                    | MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS);
            Intent open = new Intent(this, MainActivity.class);
            open.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
            session.setSessionActivity(PendingIntent.getActivity(this, 30, open,
                    Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0));
            session.setCallback(new MediaSession.Callback() {
                @Override
                public void onPlay() {
                    resume();
                }

                @Override
                public void onPause() {
                    pause();
                }

                @Override
                public void onSkipToNext() {
                    next();
                }

                @Override
                public void onSkipToPrevious() {
                    prev();
                }

                @Override
                public void onSeekTo(long pos) {
                    seekTo((int) pos);
                }

                @Override
                public void onStop() {
                    pause();
                }
            });
            session.setActive(true);
        } catch (Throwable ignored) {
        }
    }

    /** 锁屏和系统媒体卡片读的是这里，不是通知本身 */
    private void syncSession() {
        if (session == null) return;
        try {
            long acts = PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE
                    | PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_SEEK_TO
                    | PlaybackState.ACTION_STOP;
            if (uris.size() > 1) {
                acts |= PlaybackState.ACTION_SKIP_TO_NEXT
                        | PlaybackState.ACTION_SKIP_TO_PREVIOUS;
            }
            int st = playing ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED;
            session.setPlaybackState(new PlaybackState.Builder()
                    .setActions(acts)
                    .setState(st, position(), playing ? 1f : 0f)
                    .build());
            MediaMetadata.Builder m = new MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE,
                            curTitle == null || curTitle.isEmpty() ? "夜车厢" : curTitle)
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, "夜车厢");
            int d = duration();
            if (d > 0) m.putLong(MediaMetadata.METADATA_KEY_DURATION, d);
            session.setMetadata(m.build());
        } catch (Throwable ignored) {
        }
    }

    // ------------------------------------------------------------ 通知

    private void push() {
        try {
            syncSession();
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm == null) return;
            nm.notify(NID, notif(curTitle == null || curTitle.isEmpty()
                    ? "夜车厢" : curTitle,
                    playing ? (sleepLeft() > 0
                            ? T.s("sleep_left") + mmss(sleepLeft())
                            : modeName()) : T.s("pause")));
        } catch (Throwable ignored) {
        }
    }

    private String mmss(int sec) {
        int m = sec / 60, s = sec % 60;
        return m + ":" + (s < 10 ? "0" : "") + s;
    }

    private void release() {
        try {
            if (mp != null) {
                mp.stop();
                mp.release();
            }
        } catch (Throwable ignored) {
        }
        mp = null;
        if (wl != null && wl.isHeld()) wl.release();
    }

    @Override
    public void onDestroy() {
        h.removeCallbacks(sleepRun);
        h.removeCallbacks(fadeRun);
        h.removeCallbacks(posRun);
        savePos();
        release();
        flipStop();
        dropFocus();
        try {
            unregisterReceiver(noisy);
        } catch (Throwable ignored) {
        }
        try {
            if (session != null) {
                session.setActive(false);
                session.release();
            }
        } catch (Throwable ignored) {
        }
        I = null;
        super.onDestroy();
    }

    private void makeChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null && nm.getNotificationChannel(CH) == null) {
                NotificationChannel c = new NotificationChannel(CH, "播放",
                        NotificationManager.IMPORTANCE_LOW);
                c.setShowBadge(false);
                c.setSound(null, null);
                nm.createNotificationChannel(c);
            }
        }
    }

    private PendingIntent selfPi(String cmd, int code) {
        Intent i = new Intent(this, PlayerService.class);
        i.putExtra("cmd", cmd);
        return PendingIntent.getService(this, code, i,
                Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
    }

    private Notification notif(String title, String text) {
        Intent i = new Intent(this, MainActivity.class);
        i.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pi = PendingIntent.getActivity(this, 0, i,
                Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);

        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CH)
                : new Notification.Builder(this);
        b.setContentTitle(title == null || title.isEmpty() ? "夜车厢" : title)
                .setContentText(text)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentIntent(pi)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setVisibility(Notification.VISIBILITY_PUBLIC);

        int n = 0;
        if (uris.size() > 1) {
            b.addAction(android.R.drawable.ic_media_previous, T.s("prev"),
                    selfPi("prev", 11));
            n++;
        }
        b.addAction(playing ? android.R.drawable.ic_media_pause
                        : android.R.drawable.ic_media_play,
                T.s(playing ? "pause" : "play"), selfPi("toggle", 12));
        n++;
        if (uris.size() > 1) {
            b.addAction(android.R.drawable.ic_media_next, T.s("next"),
                    selfPi("next", 13));
            n++;
        }
        try {
            Notification.MediaStyle st = new Notification.MediaStyle();
            if (session != null) st.setMediaSession(session.getSessionToken());
            if (n >= 3) st.setShowActionsInCompactView(0, 1, 2);
            b.setStyle(st);
        } catch (Throwable ignored) {
        }
        return b.build();
    }
}

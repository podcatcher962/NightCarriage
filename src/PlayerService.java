package cn.lanlan.yeche;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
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
 */
public class PlayerService extends Service {

    static PlayerService I;

    private static final String CH = "play";
    private static final int NID = 1;

    private MediaPlayer mp;
    private String curTitle = "";
    private boolean looping = true;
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

    private final Runnable sleepRun = new Runnable() {
        @Override
        public void run() {
            sleepMin = 0;
            sleepAt = 0L;
            pause();
            setVol(1f);
            push();
        }
    };

    /** 每五秒把位置落一次盘：被系统杀掉也有得续 */
    private final Runnable posRun = new Runnable() {
        @Override
        public void run() {
            if (playing) savePos();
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

    @Override
    public void onCreate() {
        super.onCreate();
        I = this;
        Theme.load(this);
        sp = getSharedPreferences("yeche", MODE_PRIVATE);
        makeChannel();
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
                h.removeCallbacks(sleepRun);
                release();
                playing = false;
                curTitle = "";
                stopForeground(true);
                stopSelf();
                return START_NOT_STICKY;
            }

            int sl = it.getIntExtra("sleep", -1);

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

    // ---------------------------------------------------------------- 播放

    private void playAt(int i) {
        if (i < 0 || i >= uris.size()) return;
        savePos();          // 切走之前先把上一条听到哪儿记下来
        idx = i;
        String u = uris.get(i);
        String title = titles.get(i);
        try {
            release();
            mp = new MediaPlayer();
            mp.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build());
            mp.setDataSource(this, Uri.parse(u));
            mp.setLooping(looping);
            mp.prepare();
            mp.setVolume(1f, 1f);   // 上一条可能正淡出到一半，别让新的一条跟着小
            int at = resumeAt(u);
            if (at > 0) mp.seekTo(at);
            mp.start();
            curTitle = title;
            playing = true;
            if (wl != null) wl.acquire(12L * 3600 * 1000);
            mp.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                @Override
                public void onCompletion(MediaPlayer m) {
                    if (!looping) {
                        playing = false;
                        push();
                    }
                }
            });
            push();
        } catch (Throwable e) {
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

    public void next() {
        if (uris.size() <= 1) {
            playAt(idx);
        } else {
            playAt((idx + 1) % uris.size());
        }
    }

    public void prev() {
        if (uris.size() <= 1) {
            playAt(idx);
        } else {
            playAt((idx - 1 + uris.size()) % uris.size());
        }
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
        push();
    }

    public void resume() {
        try {
            if (mp != null) {
                mp.start();
                playing = true;
            }
        } catch (Throwable ignored) {
        }
        push();
    }

    public boolean isPlayingNow() {
        return playing;
    }

    public boolean isLooping() {
        return looping;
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

    // ---------------------------------------------------------------- 定时

    /** minutes <= 0 表示关掉 */
    public void setSleep(int minutes) {
        h.removeCallbacks(sleepRun);
        h.removeCallbacks(fadeRun);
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

    public int sleepMinutes() {
        return sleepMin;
    }

    /** 剩余秒数；没开定时返回 -1 */
    public int sleepLeft() {
        if (sleepAt <= 0L) return -1;
        long d = (sleepAt - System.currentTimeMillis()) / 1000L;
        return (int) Math.max(0L, d);
    }

    // ---------------------------------------------------------------- 通知

    private void push() {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm == null) return;
            nm.notify(NID, notif(curTitle == null || curTitle.isEmpty()
                    ? "夜车厢" : curTitle,
                    playing ? (sleepLeft() > 0
                            ? T.s("sleep_left") + mmss(sleepLeft())
                            : T.s("loop")) : T.s("pause")));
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
                .setOnlyAlertOnce(true);
        if (uris.size() > 1) {
            b.addAction(android.R.drawable.ic_media_previous, T.s("prev"),
                    selfPi("prev", 11));
        }
        b.addAction(playing ? android.R.drawable.ic_media_pause
                        : android.R.drawable.ic_media_play,
                T.s(playing ? "pause" : "play"), selfPi("toggle", 12));
        if (uris.size() > 1) {
            b.addAction(android.R.drawable.ic_media_next, T.s("next"),
                    selfPi("next", 13));
        }
        return b.build();
    }
}

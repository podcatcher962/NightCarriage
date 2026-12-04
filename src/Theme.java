package cn.lanlan.yeche;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * 配色与语言。
 *
 * 只做两套：深色（默认，睡着前用）、浅色（白天看清单用）。
 * 没有「跟随系统」——夜间助眠软件，跟随系统往往在半夜被系统切成浅色，刺眼。
 *
 * 改动后 Activity 直接 recreate()，不去做逐控件换色，省得漏。
 */
public class Theme {

    public static boolean dark = true;
    public static String lang = "zh";

    /** 换算出来的颜色，Activity 直接读 */
    public static int BG, CARD, TXT, SUB, ACC, DIM, LINE, CUR, HOVER;

    public static void load(Context c) {
        SharedPreferences sp = c.getSharedPreferences("yeche", Context.MODE_PRIVATE);
        dark = sp.getBoolean("dark", true);
        lang = sp.getString("lang", "zh");
        apply();
    }

    public static void save(Context c, boolean d, String l) {
        dark = d;
        lang = l;
        apply();
        c.getSharedPreferences("yeche", Context.MODE_PRIVATE).edit()
                .putBoolean("dark", d).putString("lang", l).apply();
    }

    private static void apply() {
        if (dark) {
            BG = 0xFF0A0A0C;
            CARD = 0xFF14151A;
            TXT = 0xFFCFD2D8;
            SUB = 0xFF7A7F8A;
            ACC = 0xFF7FA6B8;
            DIM = 0xFF565B66;
            LINE = 0xFF23242B;
            CUR = 0xFF1E2029;
            HOVER = 0xFF191A21;
        } else {
            BG = 0xFFF7F6F3;
            CARD = 0xFFFFFFFF;
            TXT = 0xFF202329;
            SUB = 0xFF6E7480;
            ACC = 0xFF2F6E85;
            DIM = 0xFF9AA0AA;
            LINE = 0xFFE3E1DC;
            CUR = 0xFFEDEAE3;
            HOVER = 0xFFF0EEE9;
        }
    }
}

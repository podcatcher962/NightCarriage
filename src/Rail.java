package cn.lanlan.yeche;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 从录音文件名里抽车次、起讫站、年月和线路。
 *
 * 起因：那批火车录音的文件名本身就是完整的行车信息，例如
 *   G3073上海虹桥-广州东2026年2月沪苏湖+合杭+杭昌+昌赣+ 赣深+甬广.mp3
 * 整串四十多个字，在手机上挤成两行还看不全。这里拆成
 *   标题：G3073 · 上海虹桥—广州东
 *   副行：2026年2月 · 沪苏湖 + 合杭 + 杭昌 + 昌赣 + 赣深 + 甬广
 *
 * 规矩：抽不准就返回 null，界面退回原来的文件名，绝不硬猜。
 * 宁可保持原样，也不要拼出一个看着专业、其实是错的卡片。
 */
public class Rail {

    public static class R {
        public String title;
        public String sub;
    }

    /** 车次：G/D/C/Z/T/K/Y/S 加 1~6 位数字。前面不能紧贴字母数字，免得把英文词里的当车次。 */
    private static final Pattern P_NO =
            Pattern.compile("(?<![A-Za-z0-9])([GDCZTKYSgdcztkys])(\\d{1,6})(?!\\d)");

    /** 起讫：两个中文地名，中间一个连字符。 */
    private static final Pattern P_PAIR =
            Pattern.compile("([\\u4e00-\\u9fa5]{2,9})\\s*-\\s*([\\u4e00-\\u9fa5]{2,9})");

    /** 年月：2026年2月 / 2026年。 */
    private static final Pattern P_YM =
            Pattern.compile("(20\\d{2})\\s*年\\s*(\\d{1,2})?\\s*月?");

    /** 版本：2024版。 */
    private static final Pattern P_VER =
            Pattern.compile("(20\\d{2})\\s*版");

    /** 括号（全角已在 norm 里归一成半角）。 */
    private static final Pattern P_BR =
            Pattern.compile("\\(([^()]*)\\)");

    /** 加号串：沪苏湖+合杭+杭昌+昌赣。 */
    private static final Pattern P_LINE =
            Pattern.compile("([\\u4e00-\\u9fa5]{2,12}(?:\\s*\\+\\s*[\\u4e00-\\u9fa5]{2,12}){1,12})");

    /** 车次后面直接跟的线路名：京云高铁 / 京九铁路 / 沪宁城际。 */
    private static final Pattern P_LINE2 =
            Pattern.compile("([\\u4e00-\\u9fa5]{2,8}(?:高铁|铁路|城际|高速|专线))");

    /** 站名尾巴上的行政/设施后缀，按长度从长到短试。 */
    private static final String[] TAIL = {
            "汽车客运站", "汽车站", "客运站", "火车站", "高铁站", "全程", "联络线", "线路", "站"
    };

    private static final String[] AUDIO = {
            ".mp3", ".m4a", ".aac", ".ogg", ".oga", ".opus", ".flac", ".wav", ".wma"
    };

    /** 解析不出东西就返回 null。raw 可以带扩展名。 */
    public static R parse(String raw) {
        if (raw == null) return null;
        String s = norm(raw);
        if (s.length() < 3) return null;

        // 年月先从串里挖掉：「2026年2月沪苏湖」会把「月」带进线路名
        String when = null;
        Matcher my = P_YM.matcher(s);
        if (my.find()) {
            String y = my.group(1);
            String m = my.group(2);
            when = (m == null || m.length() == 0) ? y + "年" : y + "年" + m + "月";
        } else {
            Matcher mv = P_VER.matcher(s);
            if (mv.find()) when = mv.group(1) + "版";
        }
        String t = P_YM.matcher(s).replaceAll(" ");
        t = P_VER.matcher(t).replaceAll(" ");

        // 车次
        String no = null;
        int noAt = -1;
        Matcher mn = P_NO.matcher(t);
        if (mn.find()) {
            String letter = mn.group(1).toUpperCase();
            String digits = mn.group(2);
            // 高铁动车 4 位，普速 3 位。多打的数字（Z306303）按位截掉，别把车次截歪
            int want = ("GDCY".indexOf(letter) >= 0) ? 4 : 3;
            if (digits.length() > want) digits = digits.substring(0, want);
            no = letter + digits;
            noAt = mn.start();
        }

        // 起讫：先看括号里，再看全文
        String from = null;
        String to = null;
        int pairAt = -1;
        Matcher mb = P_BR.matcher(t);
        while (mb.find()) {
            Matcher mp = P_PAIR.matcher(mb.group(1));
            if (mp.find()) {
                String a = site(mp.group(1));
                String b = site(mp.group(2));
                if (ok2(a, b)) {
                    from = a;
                    to = b;
                    pairAt = mb.start();
                }
                break;
            }
        }
        if (from == null) {
            Matcher mp = P_PAIR.matcher(t);
            if (mp.find()) {
                String a = site(mp.group(1));
                String b = site(mp.group(2));
                if (ok2(a, b)) {
                    from = a;
                    to = b;
                    pairAt = mp.start();
                }
            }
        }

        // 线路：加号串优先，其次开头那段（京沪高铁全程G130 → 京沪高铁）
        String line = null;
        Matcher ml = P_LINE.matcher(t);
        if (ml.find()) {
            line = plus(ml.group(1));
        }
        if (line == null) {
            // 车次后面紧跟的线路名（G1234云岭-雪原2026年1月京云高铁 → 京云高铁）。
            // 命中的串里要是含着起讫站名，说明切歪了，宁可不写也不猜。
            Matcher ml2 = P_LINE2.matcher(t);
            while (ml2.find()) {
                String cand = ml2.group(1).trim();
                if (from != null && (cand.contains(from) || cand.contains(to))) continue;
                if (cand.length() >= 2) {
                    line = cand;
                    break;
                }
            }
        }
        if (line == null) {
            // 车次前面的那截，没有车次就用起讫前面那截（公交线路名常在这里）
            int cut = noAt >= 0 ? noAt : pairAt;
            if (cut > 0) {
                String head = t.substring(0, cut);
                head = P_BR.matcher(head).replaceAll(" ");
                head = head.replace("全程", " ").trim();
                // 只认像线路名的前缀：「曲阜K01路」的「曲阜」是地名，不要
                if (head.length() >= 2 && head.length() <= 14 && looksLine(head)) line = head;
            }
        }
        if (line == null) {
            // 括号里既不是起讫也不是加号串的短标签，比如「63路公交」
            Matcher mb2 = P_BR.matcher(t);
            while (mb2.find()) {
                String in = mb2.group(1).trim();
                if (in.length() >= 2 && in.length() <= 12 && !P_PAIR.matcher(in).find()) {
                    line = in;
                    break;
                }
            }
        }

        String title = null;
        if (no != null && from != null) title = no + " · " + from + "—" + to;
        else if (no != null) title = no;
        else if (from != null) title = from + "—" + to;
        else return null;   // 既没车次也没起讫，当普通录音，用原名

        StringBuilder sb = new StringBuilder();
        if (when != null) sb.append(when);
        if (line != null) {
            if (sb.length() > 0) sb.append(" · ");
            sb.append(line);
        }

        R r = new R();
        r.title = title;
        r.sub = sb.length() > 0 ? sb.toString() : null;
        return r;
    }

    /** 全角括号、书名号、各种连字符统一成半角，去掉扩展名。 */
    private static String norm(String raw) {
        String s = raw.trim();
        int dot = s.lastIndexOf('.');
        if (dot > 0 && dot > s.length() - 6) {
            String ext = s.substring(dot).toLowerCase();
            for (String a : AUDIO) {
                if (ext.equals(a)) {
                    s = s.substring(0, dot);
                    break;
                }
            }
        }
        s = s.replace('（', '(').replace('）', ')')
             .replace('《', '(').replace('》', ')')
             .replace('〔', '(').replace('〕', ')')
             .replace('【', '(').replace('】', ')')
             .replace('—', '-').replace('－', '-').replace('–', '-')
             .replace('─', '-').replace('～', '-').replace('~', '-')
             .replace('\u3000', ' ').replace('\u00a0', ' ');
        return s;
    }

    /** 站名去掉尾巴上的「火车站」「联络线」之类。 */
    private static String site(String s) {
        if (s == null) return "";
        String x = s.trim();
        for (String t : TAIL) {
            if (x.length() > t.length() + 1 && x.endsWith(t)) {
                x = x.substring(0, x.length() - t.length());
                break;
            }
        }
        return x;
    }

    /** 两端都像站名才算数：「杭昌高铁杭温联络线」是线路，不是站。 */
    private static boolean ok2(String a, String b) {
        if (a == null || b == null) return false;
        if (a.length() < 2 || b.length() < 2) return false;
        return !looksLine(a) && !looksLine(b);
    }

    /** 里面带这些字的多半是线路名，不是站名。 */
    private static boolean looksLine(String s) {
        if (s == null) return false;
        String[] k = {"铁路", "高铁", "城际", "高速", "联络线", "线路", "地铁", "线", "路", "公交"};
        for (String x : k) {
            if (s.indexOf(x) >= 0) return true;
        }
        return false;
    }

    /** 「合杭+合宁+合武」→「合杭 + 合宁 + 合武」。 */
    private static String plus(String s) {
        String[] p = s.split("\\s*\\+\\s*");
        StringBuilder sb = new StringBuilder();
        for (String x : p) {
            String y = x.trim();
            if (y.length() == 0) continue;
            if (sb.length() > 0) sb.append(" + ");
            sb.append(y);
        }
        return sb.toString();
    }
}

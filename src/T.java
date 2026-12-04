package cn.lanlan.yeche;

/**
 * 双语字符串。没有用 Android 的 res/values-zh 那一套，原因是
 * 界面全部由代码拼装，走一套 key 表反而少一层间接，切语言时
 * 只要 recreate() 就整体换掉。
 *
 * 加一条的规矩：K / ZH / EN 三个数组必须等长，否则会错位。
 */
public class T {

    private static final String[] K = {
            "sub", "tab_s", "tab_m", "imp", "imp2", "head_s", "head_m",
            "hint_s", "empty_m", "scanning", "prev", "next", "play", "pause",
            "timer", "timer_off", "sleep_left", "loop", "menu", "doc_help",
            "doc_about", "doc_legal", "doc_mit", "doc_credits", "appearance",
            "theme_dark", "theme_light", "language", "ok", "cancel", "stat",
            "err", "nopicker", "close", "now", "preparing",
            "check_update", "checking", "update_new", "update_same",
            "update_fail", "download_install", "later", "open_browser",
            "update_from", "downloading", "need_install_perm", "go_settings",
            "note_rail", "timer_track", "mark_add", "mark_del", "marks",
            "mark_none", "stale_tree", "reselect", "truncated",
            "battery", "battery_on", "battery_off", "flip", "dock",
            "dock_hint", "on", "off",
    };

    private static final String[] ZH = {
            "躺着听完的长录音",
            "样本库", "我的录音", "导入文件夹", "再选一个文件夹",
            "试听样本", "我的录音",
            "这些是随软件带来的试听样本，每条都混成了一整段，点开就放。"
                    + "平时用的话，导入你自己的录音更合适——样本只是让你先试试。",
            "还没有导入。点右上角「导入文件夹」，选一个放着长录音的文件夹——火车、地铁、评书、有声书都行。\n\n"
                    + "只读你选的那几个文件夹：不扫全盘、不改名、不移动、不上传。"
                    + "导入的录音，版权始终是你自己的。",
            "正在读取你选的文件夹…",
            "上一段", "下一段", "播放", "暂停",
            "定时", "关", "还剩 ", "循环", "菜单", "使用说明",
            "关于", "免责声明", "开源许可（MIT）", "素材来源与授权", "外观",
            "深色", "浅色", "语言", "知道了", "取消", "内置 %1$d 段 · 我的 %2$d 条",
            "打不开", "这台设备没有文件选择器", "关闭", "正在播放",
            "首次启动，正在展开内置音频，十几秒就好…",
            "检查更新", "正在查最新版本…", "有新版本", "已经是最新版 ",
            "没能连上 GitHub。可能是网络的事，也可能我还没发布过版本。\n\n"
                    + "你也可以直接用浏览器打开下载页。",
            "下载并安装", "稍后", "用浏览器打开",
            "当前 %1$s　→　最新 %2$s",
            "开始下载，下完会跳出来让你安装",
            "系统要先允许「安装未知应用」。去设置里打开，回来再点一次就行。",
            "去设置",
            "认得出车次和起讫的，标题会自动整理；认不出的照原样。",
            "这段播完",
            "已记下 %1$s",
            "已删掉这个标记",
            "标记",
            "这条还没有标记。播放到想记住的地方，点播放条右上角的 ☆。",
            "有个文件夹的授权失效了，下面的列表可能不全。重新选一次就好。",
            "重新选择",
            "条目太多，只列出了前 500 条。",
            "后台播放",
            "已经在白名单里，系统不会在后台清掉它。",
            "有些机型会在后台把播放清掉。允许它后台运行，通宵放才不断。",
            "翻面暂停",
            "床头钟",
            "轻触任意处退出",
            "开",
            "关",
    };

    private static final String[] EN = {
            "Long recordings to lie down with",
            "Samples", "My audio", "Import", "Add another folder",
            "Trial samples", "My audio",
            "These samples ship with the app. Each one is already mixed into a single "
                    + "long take — tap and it plays. For everyday use, import your own "
                    + "recordings instead; the samples are only here to try things out.",
            "Nothing imported yet. Tap \"Import folder\" at the top right and pick a "
                    + "folder with long recordings in it — trains, metro, audiobooks, "
                    + "anything.\n\n"
                    + "Only the folders you pick are ever read: no full-disk scan, no "
                    + "renaming, no moving, no uploading. Your recordings stay yours.",
            "Reading the folders you picked…",
            "Prev", "Next", "Play", "Pause",
            "Timer", "Off", "", "Loop", "Menu", "How to use",
            "About", "Disclaimer", "License (MIT)", "Credits & licences", "Appearance",
            "Dark", "Light", "Language", "Got it", "Cancel",
            "%1$d samples · %2$d mine",
            "Can't open", "No file picker on this device", "Close", "Now playing",
            "First launch: unpacking the built-in audio, a few seconds…",
            "Check for updates", "Looking for a newer version…", "A newer version is out",
            "You're up to date ",
            "Couldn't reach GitHub - either the network, or nothing has been released "
                    + "yet.\n\nYou can also open the download page in a browser.",
            "Download and install", "Later", "Open in browser",
            "You have %1$s　→　latest %2$s",
            "Downloading - the installer will open when it finishes",
            "Android needs permission to install apps from this source. Open Settings, "
                    + "allow it, then come back and tap Download and install again.",
            "Open settings",
            "Where a train number and two stations are recognised, the title is tidied up.",
            "This track",
            "Saved %1$s",
            "Mark removed",
            "Marks",
            "No marks on this track yet. Tap ☆ at the top right of the player when you reach a spot worth keeping.",
            "Access to one folder has expired, so the list below may be incomplete. Pick it again.",
            "Pick again",
            "Too many items - showing the first 500.",
            "Background play",
            "Already exempt - the system won't clear it in the background.",
            "Some phones clear playback in the background. Let it keep running, or it goes quiet halfway through the night.",
            "Stop face down",
            "Bedside clock",
            "Tap anywhere to exit",
            "On",
            "Off",
    };

    public static String s(String k) {
        int i = idx(k);
        return i < 0 ? k : (Theme.lang.equals("en") ? EN[i] : ZH[i]);
    }

    public static String f(String k, Object... a) {
        try {
            return String.format(s(k), a);
        } catch (Throwable e) {
            return s(k);
        }
    }

    // 自带英文，不走 key 表
    public static String min(int m) {
        return Theme.lang.equals("en") ? (m + " min") : (m + " 分");
    }

    private static int idx(String k) {
        for (int i = 0; i < K.length; i++) if (K[i].equals(k)) return i;
        return -1;
    }
}

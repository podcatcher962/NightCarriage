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
            "open_repo", "update_ahead",
            "update_from", "downloading", "need_install_perm", "go_settings",
            "note_rail", "timer_track", "mark_add", "mark_del", "marks",
            "mark_none", "stale_tree", "reselect", "truncated",
            "battery", "battery_on", "battery_off", "flip", "dock",
            "dock_hint", "on", "off",
            "mode_one", "mode_list", "mode_order", "mode_shuffle",
            "sort", "sort_name", "sort_time", "sort_size", "sort_dur", "sort_add",
            "lists", "fav", "history", "all_play", "import_file", "import_files",
            "cnt", "back", "rescan", "rename", "remove", "remove_q", "rename_q",
            "fav_add", "fav_del", "clear_hist", "clear_q", "empty_fav", "empty_hist",
            "src_files", "src_samples", "added_n", "no_audio", "pick_fail",
            "src_tracks", "playing_now", "add_to_fav", "del_from_fav", "more",
            "mode",
            "imp_head", "pl_head", "new_list", "add_to_list", "added_to_list",
            "already_in_list", "empty_list", "del_list", "del_list_q",
            "list_fav", "list_unfav", "list_added", "pl_cnt",
            "add_tracks", "pick_src", "added_one",
            "exp_track", "exp_src", "exp_doing", "exp_done", "exp_none",
            "exp_fail", "exp_tip", "exp_head", "exp_mark",
            "net_head", "net_add", "net_url", "net_url_hint", "net_user", "net_user_hint",
            "net_pass", "net_pass_hint", "net_connecting", "net_bad_auth", "net_unreach",
            "net_not_dav", "net_empty", "net_refresh", "net_need_url", "net_hint",
            "open_site",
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
            "打开 GitHub 仓库",
            "你这一版比官方最新版还新——可能不是官方发布的包。"
                    + "点下面的「打开 GitHub 仓库」，从官方页面重新下载就回到官方版本。",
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
            "单曲循环", "列表循环", "顺序播放", "随机播放",
            "排序", "名称", "修改时间", "文件大小", "时长", "导入顺序",
            "列表", "收藏", "最近播放", "全部播放", "导入文件", "导入文件夹",
            "%1$d 首", "返回", "重新扫描", "重命名", "移出列表",
            "把这个列表从「我的」里去掉？文件本身不会被删。",
            "给这个列表起个名字",
            "已收藏", "已取消收藏", "清空最近播放",
            "清空最近播放？只是不显示，文件不受影响。",
            "还没有收藏。在曲目上长按，就能收进来。",
            "还没有播放记录。",
            "单曲", "内置样本", "已加入 %1$d 首", "选中的东西里没有能放的音频",
            "没能读到选中的文件",
            "共 %1$d 首 · %2$s", "正在播放", "收藏", "取消收藏", "更多",
            "播放模式",
            "导入的", "我的播放列表", "新建列表", "加入列表", "已加入「%1$s」",
            "「%1$s」里已经有了", "这个列表还是空的。在任意曲目上长按，选「加入列表」就能放进来。",
            "删除列表", "删掉这个列表？里面的曲目和文件都不动，只是不再显示这一组。",
            "收藏这个列表", "取消收藏这个列表", "已建好「%1$s」", "%1$d 首",
            "＋ 添加曲目", "从哪儿挑", "已加入",
            "导出这段", "全部导出",
            "正在导出 %1$d/%2$d",
            "已导出 %1$d 个",
            "这里没有能导出的文件",
            "导出失败：%1$s",
            "已导出 %1$d 个到\n%2$s\n\n"
                    + "用数据线或网盘把这个文件夹带到电脑，在言札里选中里面的音频，"
                    + "就会整批排队转写。\n\n"
                    + "同时写了一份「清单.txt」，记着每条的名字、时长和标记点。",
            "导出到电脑",
            "标记 %1$s",
            "网络位置", "网络位置", "网络地址", "http://… 或 smb://主机/共享名",
            "账号（没有就留空）", "账号", "密码（没有就留空）", "密码",
            "正在连接…", "账号或密码不对", "连不上：%1$s",
            "这个地址既不是 WebDAV，也不是 SMB 共享", "这个目录里没有音频文件", "刷新",
            "地址不能为空",
            "音频留在服务器上，不占手机空间；拖进度条也能跳。",
            "兰兰软件集 · 看更多小工具",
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
            "Open the GitHub repository",
            "This build is newer than the official release - it is probably not an official package. Open the GitHub repository below and download it again from the official page.",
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
            "Repeat one", "Repeat all", "Play in order", "Shuffle",
            "Sort", "Name", "Date modified", "File size", "Duration", "Import order",
            "Lists", "Favourites", "Recently played", "Play all", "Import files",
            "Import folder",
            "%1$d tracks", "Back", "Rescan", "Rename", "Remove from list",
            "Remove this list from My audio? The files themselves are not deleted.",
            "Name this list",
            "Added to favourites", "Removed from favourites", "Clear history",
            "Clear the list of recently played? Files are not affected.",
            "No favourites yet. Long-press a track to add one.",
            "Nothing played yet.",
            "Singles", "Built-in samples", "Added %1$d tracks",
            "Nothing playable in what you picked",
            "Couldn't read the files you picked",
            "%1$d tracks · %2$s", "Now playing", "Favourite", "Unfavourite", "More",
            "Play mode",
            "Imported", "My playlists", "New playlist", "Add to playlist",
            "Added to \"%1$s\"", "Already in \"%1$s\"",
            "This playlist is empty. Long-press any track and choose \"Add to playlist\".",
            "Delete playlist",
            "Delete this playlist? The tracks and files stay put; only this grouping goes away.",
            "Favourite this playlist", "Unfavourite this playlist",
            "Created \"%1$s\"", "%1$d tracks",
            "+ Add tracks", "Pick from", "Added",
            "Export this track", "Export all",
            "Exporting %1$d/%2$d",
            "Exported %1$d",
            "Nothing here to export",
            "Export failed: %1$s",
            "Exported %1$d to\n%2$s\n\n"
                    + "Take that folder to your computer - by cable or a cloud drive - "
                    + "then in YanZha select the audio files in it. The whole batch queues up "
                    + "for transcription.\n\n"
                    + "A 清单.txt is written alongside it, listing each name, length and "
                    + "the marks you left.",
            "Export to PC",
            "Mark %1$s",
            "Network", "Network", "Network address", "http://… or smb://HOST/SHARE",
            "Username (leave empty if none)", "Username",
            "Password (leave empty if none)", "Password",
            "Connecting…", "Wrong username or password", "Can't reach it: %1$s",
            "That address is neither a WebDAV server nor an SMB share", "No audio files in that folder", "Refresh",
            "The address can't be empty",
            "Audio stays on the server, so it takes no space on the phone. Seeking works too.",
            "More apps by Lanlan",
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

    /** 英文里 1 track 不加 s；中文「1 首」不用管 */
    public static String cnt(int n) {
        if (n == 1 && Theme.lang.equals("en")) return "1 track";
        return f("cnt", n);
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

package cn.lanlan.yeche;

/**
 * 四份文本：使用说明 / 关于 / 免责声明 / MIT 许可。
 *
 * 放在代码里而不是 assets，是为了它们跟着语言一起切。
 * 素材授权那篇是数据（逐条列着作者和链接），仍从 assets 读。
 *
 * ★ 正文不要手动折行。屏幕宽度不由我们决定，硬加的 \n 会在宽屏上
 *   留下半行，很难看。只在段落之间用 \n\n。
 */
public class Txt {

    public static String title(String which) {
        if ("help".equals(which)) return T.s("doc_help");
        if ("about".equals(which)) return T.s("doc_about");
        if ("legal".equals(which)) return T.s("doc_legal");
        if ("mit".equals(which)) return T.s("doc_mit");
        return T.s("doc_credits");
    }

    public static String body(String which, String ver) {
        if (Theme.lang.equals("en")) return en(which, ver);
        return zh(which, ver);
    }

    // ------------------------------------------------------------------ 中文

    private static String zh(String w, String ver) {
        if ("help".equals(w)) {
            return "一、先听一段\n\n"
                 + "打开就是「样本库」，点任意一条开始放。这些样本是随软件带来的，"
                 + "每条都已经混成一整段，二十分钟到底，中途不用管。\n\n"
                 + "二、听自己的录音\n\n"
                 + "点右上角「导入文件夹」，选一个放着长录音的文件夹。"
                 + "火车、地铁、评书、有声书、雨声录音都行——一条越长越好，半小时以上最舒服。\n\n"
                 + "选完它就变成「我的录音」里的一张卡，写清几首、一共多长。"
                 + "再导入第二个文件夹，是第二张卡，两个不会混在一起。"
                 + "长按卡片可以改名、重扫、移出——移出只是不再显示，文件本身不动。\n\n"
                 + "一两首散曲用「导入文件」，可以多选，都归到「单曲」里。\n\n"
                 + "点开一张卡就是曲目页。顶部三个按钮：排序（名称、修改时间、文件大小、时长、"
                 + "导入顺序）、播放模式、全部播放。\n\n"
                 + "三、播放条\n\n"
                 + "上一段 / 暂停 / 下一段：在当前清单里换。\n\n"
                 + "播放模式：播放条右上角那个写着模式名的小按钮，点一下就换一种，选过就记住。"
                 + "单曲循环是一条放到底再从这条开头接上；列表循环是放完接下一首、最后回到第一首；"
                 + "顺序播放放到最后一条就停，不绕回开头；随机播放不会连着放同一条。\n\n"
                 + "定时：十五到九十分钟，到点自动停，睡着不用管，也不用半夜醒来关。"
                 + "最后二十秒声音会慢慢收掉，不会一下子断，不至于被那一下惊醒。\n\n"
                 + "定时里还有一档「这段播完」：把当前这条放到底就停，同样有二十秒淡出。"
                 + "一条本来就二十来分钟，用这一档不会在最后三分钟被掐掉。\n\n"
                 + "进度条：拖一下就能跳到这条的任何位置。想回到刚才那段听着舒服的地方，直接拖过去。\n\n"
                 + "断点续听：每条听到哪儿都记着。关掉软件、手机重启、系统清掉后台，"
                 + "下次点开同一条，从上次的地方接着放，不用再从头听一遍。\n\n"
                 + "标记：播放条右上角的 ☆ 就是。播到想记住的地方点一下，记下当前位置，星变实心；"
                 + "再点一次取消。长按它会列出这条上所有标记，点一个跳回去，长按删掉。"
                 + "标记只存在你手机上，不上传。\n\n"
                 + "收藏与最近播放：曲目右边那颗星收的是整条，和上面那个 ☆ 不是一回事——"
                 + "那个记的是「这一分钟」，这个记的是「这一条」。点一下变实心，再点取消。"
                 + "放过的自动进「最近播放」，最多留一百条，同一个文件不会重复占位，列表底部能清空。\n\n"
                 + "自己的播放列表：把不同文件夹里的几条挑出来，攒成一个清单——"
                 + "比如「雨夜那几条」「评书从第三回开始」。在「我的录音」最下面点「＋ 新建列表」，"
                 + "起个名字；之后在任意曲目上长按，选「加入列表」就放进去，样本也能加。\n\n"
                 + "列表按你加入的先后排，不跟着上面的排序走——你排的顺序，就是你听它的顺序。"
                 + "列表本身也能收藏（卡片右边那颗星），收过的排在最前面。"
                 + "长按列表卡可以改名、收藏、删除；删除只是不再显示这一组，曲目和文件都不动。\n\n"
                 + "锁屏和耳机：戴着耳机听的时候，锁屏上有播放卡片，可以直接暂停；"
                 + "蓝牙耳机的播放键、上一段下一段也能用。拔掉耳机会自己停，不会突然转到外放。"
                 + "有人打来电话、导航开始说话，它会让开，说完接着放。\n\n"
                 + "四、联网这件事\n\n"
                 + "平时它是离线的。播放、导入、看文档全都不用网，飞行模式、断网、没插卡照常用。\n\n"
                 + "唯一会联网的地方是「关于 → 检查更新」：你点了，它才去 GitHub 查一次版本号，"
                 + "不带任何标识，也不传你手机上的任何东西。不点，它就一直是离线的。\n\n"
                 + "五、它不做什么\n\n"
                 + "不要存储权限。只用系统自带的文件夹选择器读你指定的目录，装的时候不弹权限框。"
                 + "第一次播放会问一次通知权限，那是安卓十三起的规矩——不给也能播，"
                 + "只是锁屏和通知栏上看不到播放控制。"
                 + "不扫全盘、不改名、不移动、不删你的文件、不上传。\n\n"
                 + "不注册、无广告、无内购。\n\n"
                 + "六、换语言、看版本、升级\n\n"
                 + "右上角的「EN」是切换语言，点一下整屏变英文，再点一下变回来。"
                 + "切完还是停在原来的页，播放不受影响。\n\n"
                 + "标题右边那行小字就是当前版本号，不用进「关于」去翻。\n\n"
                 + "「关于 → 检查更新」会对比 GitHub 上最新的一版：有新的就列出来，"
                 + "点「下载并安装」，下完系统会问你要不要装。第一次装会要求允许「安装未知应用」，"
                 + "那是安卓的规定，允许一次就行。\n\n"
                 + "七、睡前那几件小事\n\n"
                 + "翻面暂停：把手机屏幕朝下扣在枕边就停，不用摸黑找按钮。翻个身不会误触发——"
                 + "要连续朝下一点五秒才算数。不想用可以在菜单里关掉。\n\n"
                 + "床头钟：菜单里的「床头钟」是一整屏近黑的钟，只有时间和还剩多久，"
                 + "底下的导航栏也一起藏起来，轻触任意处退出。夜里想看时间不必解锁。\n\n"
                 + "后台播放：菜单里的「后台播放」可以把它加进系统的电池白名单。"
                 + "有些机型会在后台清掉正在播放的应用，那多半不是软件的问题——"
                 + "允许它后台运行，通宵放才不会半路没声。\n\n"
                 + "八、听多久都行\n\n"
                 + "样本和录音都是循环播放的，一段二十分钟可以一直放到天亮。"
                 + "长时间播放费电，建议插上电源；戴耳机时把音量放低一点。\n";
        }
        if ("about".equals(w)) {
            return "夜车厢  v" + ver + "\n"
                 + "躺着听完的长录音\n\n"
                 + "做这个软件的原因很简单：睡觉前想听点一直响、又不用管的东西。"
                 + "现有的播放器要么放完就停，要么一首一首地跳，要么顺手推荐给你一堆东西。\n\n"
                 + "所以这里只有一件事：一条够长的声音，放到底。"
                 + "不注册、不收集、没有广告、没有内购。\n\n"
                 + "平时它是离线的。只有你点「检查更新」的时候，它会去 GitHub 查一次版本号——"
                 + "就这一次，不带任何标识，也不传任何本地内容。你不点，它就一直是离线的。\n\n"
                 + "作者：永远的兰兰\n"
                 + "© 2026 永远的兰兰\n\n"
                 + "本软件以 MIT 协议开源；内置样本的逐条授权见「素材来源与授权」。\n";
        }
        if ("legal".equals(w)) {
            return "一、软件按「现状」提供\n\n"
                 + "本软件是免费的助眠工具，按现状提供，不附带任何明示或暗示的担保。"
                 + "使用本软件产生的任何直接或间接损失，作者不承担责任。\n\n"
                 + "二、助眠音频不能替代医疗\n\n"
                 + "这里的音频只是环境声，不是治疗手段，也不能诊断任何问题。"
                 + "长期失眠、睡眠呼吸暂停、耳鸣或其他睡眠障碍，请去看医生，不要靠听录音解决。\n\n"
                 + "三、内置样本的来源\n\n"
                 + "内置样本分两类：一类来自 Freesound 的 CC0 公有领域素材——可商用、可改编、无需署名；"
                 + "另一类由作者本人录制。每一条的来源、作者、许可证都列在「素材来源与授权」里，可以逐条核对。\n\n"
                 + "四、你导入的音频\n\n"
                 + "你导入的文件，版权归你或原权利人所有，署名权也在你这边。"
                 + "软件只读取、只播放：不复制、不改动、不上传、不收集文件名。卸载软件后，那些文件仍在原处。\n\n"
                 + "五、使用建议\n\n"
                 + "长时间播放建议接电源。戴耳机时把音量放低，睡着之后持续的大音量对听力不好。\n";
        }
        return "本软件以 MIT 协议开源：可以免费使用、修改、再发布，商业使用也可以，"
             + "条件是保留下面这段版权与许可声明。\n\n"
             + "换句话说：拿走代码没问题，但版权声明和作者署名（永远的兰兰 / Lanlan Eternal）"
             + "不能删，也不能改成别人的名字。\n\n"
             + "内置音频素材不在这个协议范围内，各自遵循原有许可证，见「素材来源与授权」。\n\n"
             + "————————\n\n" + MIT;
    }

    // ------------------------------------------------------------------ English

    private static String en(String w, String ver) {
        if ("help".equals(w)) {
            return "1. Listen to a sample\n\n"
                 + "The app opens on the Samples tab. Tap any entry and it plays. Each sample ships "
                 + "with the app and is already mixed into one continuous twenty-minute take, so you "
                 + "do not have to set anything up.\n\n"
                 + "2. Listen to your own recordings\n\n"
                 + "Tap \"Import folder\" at the top right and pick a folder with long recordings in "
                 + "it. Trains, metro rides, audiobooks, rain recordings - anything goes, and "
                 + "longer is better: half an hour or more is the sweet spot.\n\n"
                 + "The folder becomes a card under \"My audio\" showing how many tracks and how "
                 + "long. Import a second folder and it gets its own card; the two never mix. "
                 + "Long-press a card to rename it, rescan it, or take it out - taking it out only "
                 + "hides it, the files stay where they are.\n\n"
                 + "One or two loose tracks go in through \"Import files\", which takes multiple "
                 + "selections and collects them as Singles.\n\n"
                 + "Tap a card to open its tracks. Three buttons at the top: sort (name, date "
                 + "modified, file size, duration, import order), play mode, and play all.\n\n"
                 + "3. The player bar\n\n"
                 + "Prev / Pause / Next move within the list you are looking at.\n\n"
                 + "Play mode: the small button showing the current mode, at the top right of the "
                 + "player bar. Tap it to cycle - the choice is remembered. Repeat one plays the "
                 + "same track again from the start; repeat all moves on and wraps round after the "
                 + "last track; play in order stops after the last track instead of wrapping; "
                 + "shuffle never plays the same track twice in a row.\n\n"
                 + "Timer stops playback after 15 to 90 minutes, so you never have to wake up to "
                 + "switch it off. Over the last twenty seconds the volume comes down gradually, so "
                 + "it ends without a jolt.\n\n"
                 + "There is also \"stop after this track\", which ends at the end of the current "
                 + "one, with the same twenty-second fade. A track is already twenty-odd minutes, "
                 + "so this never cuts it off with three minutes to go.\n\n"
                 + "The bar underneath is a slider - drag it to jump anywhere in the track.\n\n"
                 + "Resume: the app remembers where you were in each recording. Close it, reboot, or "
                 + "let the system clear it from memory - tap the same recording again and it carries "
                 + "on from where it stopped.\n\n"
                 + "Marks: the star at the top right of the player. Tap it where you want to "
                 + "remember something and it records the position, turning solid; tap again to "
                 + "remove it. Long-press it to list every mark on this track - tap one to jump "
                 + "there, long-press to delete. Marks stay on your phone.\n\n"
                 + "Favourites and recently played: the star on the right of a track saves the "
                 + "whole track - a different thing from the ☆ on the player bar, which marks a "
                 + "moment. Tap it and it turns solid, tap again to undo. Anything played shows up "
                 + "under Recently played, up to a hundred entries, with no duplicates; you can "
                 + "clear it at the bottom of that list.\n\n"
                 + "Your own playlists: pick a few tracks out of different folders and gather "
                 + "them into one list - \"the rainy night ones\", \"the audiobook from chapter "
                 + "three\". Tap \"+ New playlist\" at the bottom of My audio, name it, then "
                 + "long-press any track and choose \"Add to playlist\". Samples can go in too.\n\n"
                 + "A playlist keeps the order you added things in, and ignores the sort above - "
                 + "the order you built is the order it plays. A playlist can be favourited as "
                 + "well (the star on its card); favourites float to the top. Long-press a "
                 + "playlist to rename, favourite or delete it - deleting only hides that "
                 + "grouping, the tracks and files stay.\n\n"
                 + "Lock screen and headphones: with headphones on, the lock screen shows a media "
                 + "card you can pause from, and the play/skip buttons on a Bluetooth headset work. "
                 + "Unplug the headphones and playback stops instead of switching to the phone "
                 + "speaker. Calls and navigation prompts take over, and playback picks up "
                 + "afterwards.\n\n"
                 + "4. About the network\n\n"
                 + "Normally it is offline. Playback, importing and reading the docs all work without "
                 + "a connection: airplane mode, no SIM, no Wi-Fi - it all works the same.\n\n"
                 + "The one exception is \"About - Check for updates\". Only when you tap it does the "
                 + "app ask GitHub for a version number, once, with no identifier attached and "
                 + "nothing from your device sent along. Don't tap it and it stays offline.\n\n"
                 + "5. What it does not do\n\n"
                 + "No storage permission. It only reads the folders you pick through the system file "
                 + "picker, so nothing is asked at install time. The first time you play something it "
                 + "asks for notification permission once - that is an Android 13 rule, and declining "
                 + "it still plays; you just won't see the controls on the lock screen. "
                 + "No full-disk scan, no renaming, no moving, no deleting your files, no uploading.\n\n"
                 + "No account, no ads, no in-app purchases.\n\n"
                 + "6. Language, version, updates\n\n"
                 + "The \"中\" button at the top right switches languages - the whole screen changes "
                 + "and the player keeps going. Tap it again to switch back.\n\n"
                 + "The small text beside the title is the current version; you don't need to open "
                 + "About to find it.\n\n"
                 + "\"About - Check for updates\" compares against the latest release on GitHub. If "
                 + "there is a newer one it shows up here; tap \"Download and install\" and Android "
                 + "asks you to confirm once it has downloaded. The first time, Android will ask you "
                 + "to allow installing apps from this source - that is a system rule, and once is "
                 + "enough.\n\n"
                 + "7. Bedtime details\n\n"
                 + "Face down to stop: put the phone face down on the pillow and it stops, no "
                 + "fumbling for a button in the dark. Rolling over will not trigger it - it needs "
                 + "1.5 seconds face down in a row. Can be turned off in the menu.\n\n"
                 + "Bedside clock: the menu entry turns the screen into an almost-black clock with "
                 + "only the time and how long is left, system bars hidden, tap anywhere to leave. "
                 + "No need to unlock the phone to see the time at night.\n\n"
                 + "Background play, in the menu, adds the app to the system battery whitelist. Some "
                 + "phones clear a playing app from the background - that is usually the phone, not "
                 + "the app. Allow it to keep running and it lasts the night.\n\n"
                 + "8. Play as long as you like\n\n"
                 + "Everything loops, so a twenty-minute take can run until morning. Long playback "
                 + "drains the battery - keep it plugged in, and keep the volume low if you fall "
                 + "asleep with headphones on.\n";
        }
        if ("about".equals(w)) {
            return "Night Carriage  v" + ver + "\n"
                 + "Long recordings to lie down with\n\n"
                 + "The reason for this app is simple: at bedtime I wanted something that keeps "
                 + "playing and does not need tending. Most players either stop at the end, skip "
                 + "from track to track, or start recommending things.\n\n"
                 + "So this one does a single thing: one long sound, played to the end. "
                 + "No account, no tracking, no ads, no in-app purchases.\n\n"
                 + "It stays offline. The one exception is \"Check for updates\": only when you "
                 + "tap it does the app ask GitHub for a version number - once, with no identifier "
                 + "attached and nothing from your device sent along. Don't tap it and it never "
                 + "goes online.\n\n"
                 + "Author: Lanlan Eternal\n"
                 + "(c) 2026 Lanlan Eternal\n\n"
                 + "Released under the MIT licence. Per-item licences for the built-in samples are "
                 + "listed under \"Credits & licences\".\n";
        }
        if ("legal".equals(w)) {
            return "1. Provided as is\n\n"
                 + "This is a free sleep aid, provided as is, without warranty of any kind, express "
                 + "or implied. The author is not liable for any direct or indirect loss arising "
                 + "from its use.\n\n"
                 + "2. Not a medical device\n\n"
                 + "Everything here is ambient sound, not treatment, and it does not diagnose "
                 + "anything. For chronic insomnia, sleep apnoea, tinnitus or any other sleep "
                 + "disorder, please see a doctor rather than relying on recordings.\n\n"
                 + "3. Where the samples come from\n\n"
                 + "Two kinds: CC0 public-domain material from Freesound (free to use, remix and "
                 + "redistribute without attribution), and field recordings made by the author. "
                 + "Each item's source, author and licence is listed under \"Credits & licences\" "
                 + "and can be checked one by one.\n\n"
                 + "4. Audio you import\n\n"
                 + "Files you import remain the property of you or their rights holders, and "
                 + "attribution stays with you. The app only reads and plays them: it does not copy, "
                 + "modify, upload or collect file names. Uninstalling the app leaves them exactly "
                 + "where they were.\n\n"
                 + "5. Practical advice\n\n"
                 + "Keep the device plugged in for long playback, and keep the volume low if you wear "
                 + "headphones to sleep.\n";
        }
        return "This app is released under the MIT licence: free to use, modify and redistribute, "
             + "commercial use included, as long as the copyright and permission notice below is "
             + "kept.\n\n"
             + "In plain words: take the code, but do not strip the copyright notice or the author's "
             + "name (Lanlan Eternal / 永远的兰兰), and do not put your own name in its place.\n\n"
             + "The bundled audio samples are not covered by this licence; each one keeps its own, "
             + "listed under \"Credits & licences\".\n\n"
             + "--------\n\n" + MIT;
    }

    /** MIT 正文每段排成一行，交给控件去折行；按 78 列硬断在手机上会二次折断 */
    private static final String MIT =
            "MIT License\n\n"
          + "Copyright (c) 2026 Lanlan Eternal / 永远的兰兰\n\n"
          + "Permission is hereby granted, free of charge, to any person obtaining a copy of this "
          + "software and associated documentation files (the \"Software\"), to deal in the Software "
          + "without restriction, including without limitation the rights to use, copy, modify, "
          + "merge, publish, distribute, sublicense, and/or sell copies of the Software, and to "
          + "permit persons to whom the Software is furnished to do so, subject to the following "
          + "conditions:\n\n"
          + "The above copyright notice and this permission notice shall be included in all copies "
          + "or substantial portions of the Software.\n\n"
          + "THE SOFTWARE IS PROVIDED \"AS IS\", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED, "
          + "INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS FOR A "
          + "PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR COPYRIGHT "
          + "HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION OF "
          + "CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR "
          + "THE USE OR OTHER DEALINGS IN THE SOFTWARE.\n";
}

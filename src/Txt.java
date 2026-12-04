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
                 + "点右上角「导入文件夹」，选一个放着长录音的文件夹，可以选多个。"
                 + "火车、地铁、评书、有声书、雨声录音都行——一条越长越好，半小时以上最舒服。\n\n"
                 + "导入完切到「我的录音」页就能看到。样本和你的录音分开放，不会混在一起。\n\n"
                 + "三、播放条\n\n"
                 + "上一段 / 暂停 / 下一段：在当前清单里换。\n\n"
                 + "定时：十五到九十分钟，到点自动停，睡着不用管，也不用半夜醒来关。"
                 + "最后二十秒声音会慢慢收掉，不会一下子断，不至于被那一下惊醒。\n\n"
                 + "进度条：拖一下就能跳到这条的任何位置。想回到刚才那段听着舒服的地方，直接拖过去。\n\n"
                 + "断点续听：每条听到哪儿都记着。关掉软件、手机重启、系统清掉后台，"
                 + "下次点开同一条，从上次的地方接着放，不用再从头听一遍。\n\n"
                 + "四、联网这件事\n\n"
                 + "平时它是离线的。播放、导入、看文档全都不用网，飞行模式、断网、没插卡照常用。\n\n"
                 + "唯一会联网的地方是「关于 → 检查更新」：你点了，它才去 GitHub 查一次版本号，"
                 + "不带任何标识，也不传你手机上的任何东西。不点，它就一直是离线的。\n\n"
                 + "五、它不做什么\n\n"
                 + "不要存储权限。只用系统自带的文件夹选择器读你指定的目录，装的时候不弹权限框。"
                 + "不扫全盘、不改名、不移动、不删你的文件、不上传。\n\n"
                 + "不注册、无广告、无内购。\n\n"
                 + "六、换语言、看版本、升级\n\n"
                 + "右上角的「EN」是切换语言，点一下整屏变英文，再点一下变回来。"
                 + "切完还是停在原来的页，播放不受影响。\n\n"
                 + "标题右边那行小字就是当前版本号，不用进「关于」去翻。\n\n"
                 + "「关于 → 检查更新」会对比 GitHub 上最新的一版：有新的就列出来，"
                 + "点「下载并安装」，下完系统会问你要不要装。第一次装会要求允许「安装未知应用」，"
                 + "那是安卓的规定，允许一次就行。\n\n"
                 + "七、听多久都行\n\n"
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
                 + "it. You can add more than one folder. Trains, metro rides, audiobooks, rain "
                 + "recordings - anything goes, and longer is better: half an hour or more is the "
                 + "sweet spot.\n\n"
                 + "Your files appear on the \"My audio\" tab. Samples and your own recordings are "
                 + "kept apart on purpose.\n\n"
                 + "3. The player bar\n\n"
                 + "Prev / Pause / Next move within the list you are looking at.\n\n"
                 + "Timer stops playback after 15 to 90 minutes, so you never have to wake up to "
                 + "switch it off. Over the last twenty seconds the volume comes down gradually, so "
                 + "it ends without a jolt.\n\n"
                 + "The bar underneath is a slider - drag it to jump anywhere in the track.\n\n"
                 + "Resume: the app remembers where you were in each recording. Close it, reboot, or "
                 + "let the system clear it from memory - tap the same recording again and it carries "
                 + "on from where it stopped.\n\n"
                 + "4. About the network\n\n"
                 + "Normally it is offline. Playback, importing and reading the docs all work without "
                 + "a connection: airplane mode, no SIM, no Wi-Fi - it all works the same.\n\n"
                 + "The one exception is \"About - Check for updates\". Only when you tap it does the "
                 + "app ask GitHub for a version number, once, with no identifier attached and "
                 + "nothing from your device sent along. Don't tap it and it stays offline.\n\n"
                 + "5. What it does not do\n\n"
                 + "No storage permission. It only reads the folders you pick through the system file "
                 + "picker, so nothing is asked at install time. No full-disk scan, no renaming, no "
                 + "moving, no deleting your files, no uploading.\n\n"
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
                 + "7. Play as long as you like\n\n"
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

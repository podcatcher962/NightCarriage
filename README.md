# Night Carriage

**English** ｜ [简体中文](README.zh-CN.md)

One long sound, played to the end. Twenty minutes to an hour of continuous field recording — a
sleeper car, a rain-soaked platform, a bus at night — mixed so there is no seam to notice, then
looped until morning.

No account, no feed, no recommendations. An Android app, and a web page that needs no install.

![Light theme](docs/shot-light.png)

---

## What it is

Most players either stop at the end of a track, skip from one to the next, or start recommending
things at you. At bedtime none of that is what you want. This one does a single thing: one long
sound, played to the end, then started again without a gap you can hear.

Everything is local. Your recordings stay where they are — the app only reads the folders you
point it at.

## What's inside

- **16 samples, each exactly 20:00.** Mixed from CC0 field recordings (see
  [samples/CREDITS.md](samples/CREDITS.md) for all 48 sources, one line each). Sleeper car, rainy
  platform, summer window, stove and piano, rain on the roof, café, water and wind, metro, thunder,
  bus, station hall, mall, nocturne, strings, music box, piano with rain.
- **Import your own — one folder, one list.** Pick a folder with long recordings in it — trains,
  metro rides, audiobooks, anything — and it becomes a card under My audio showing how many tracks
  and how long. Import a second folder and it gets its own card; the two never mix. Long-press a
  card to rename it, rescan it, or take it out (the files stay where they are). One or two loose
  tracks go in through "Import files", which takes multiple selections and collects them as Singles.
- **Four play modes.** Repeat one / repeat all / play in order / shuffle, switched from the player
  bar and remembered. Play-in-order stops at the last track instead of wrapping round; shuffle never
  plays the same track twice in a row.
- **Favourites and recently played.** The star on the right saves the whole track — a different
  thing from the ☆ on the player bar, which marks a moment. Anything played shows up under Recently
  played, up to a hundred entries, with no duplicates.
- **Playlists of your own.** Gather a few tracks from different folders into one list — "the rainy
  night ones". Tap "+ New playlist" at the bottom of My audio, name it, then either long-press a
  track and choose "Add to playlist", or tap "+ Add tracks" at the bottom of the playlist and pick
  a source to tick through. A playlist keeps the order you added things in and ignores the sort;
  a playlist can be favourited too, and favourites float to the top. Long-press a playlist to
  rename, favourite or delete it — deleting only hides that grouping, the files stay.

    ![Playlists of your own](docs/shot-playlist.png)

- **Sorting.** Name / date modified / file size / duration / import order, switched at the top of a
  list.

    ![One folder, one list](docs/shot-lists.png)

- **Train numbers in the file name are tidied up.** `G0001雾川-银屿2026年1月霜银高铁.mp3`
  shows up as two lines: `G0001 · 雾川—银屿` and `2026年1月 · 霜银高铁`.
  It picks out the train number, the two stations, the month and a plus-separated route list.
  **Anything it does not recognise is left exactly as it was** — no guessing. Display only:
  files are never renamed or written to.

    ![Train numbers tidied into two lines](docs/shot-rail.png)

- **Timer, 15 to 90 minutes — or "stop after this track".** Over the last twenty seconds the volume
  comes down in a straight line instead of cutting off, so the ending does not wake you. The second
  option fits how these recordings are actually used: a track is already twenty-odd minutes, and
  nobody wants it cut off with three minutes to go.
- **Lock screen, Bluetooth headsets and car stereos all work.** There is a media card on the lock
  screen with the title and position; play/pause and skip on a headset do what they say. Incoming
  calls and navigation prompts take over and playback picks up where it left off — but if another
  player takes audio focus for good, it stays out of the way until you press play.
- **Unplug the headphones and it stops.** No sudden switch to the phone speaker.
- **Face down to stop.** Put the phone face down on the pillow and it stops; no fumbling for a
  button in the dark. It only listens while playing, and needs 1.5 s face down in a row, so rolling
  over does not trigger it. Can be turned off in the menu.
- **Bedside clock.** Almost-black full screen, just the time and how long is left, system bars
  hidden, tap anywhere to leave. No fumbling to unlock the phone just to see the time — unlocking
  it once is enough to wake you up.

    ![Bedside clock](docs/shot-dock.png)

- **Marks.** Twenty minutes is a lot; some passages are worth keeping. Tap ☆ at the top right of
  the player to drop a mark, tap again to remove it, long-press to list every mark on that track —
  tap one to jump back, long-press to delete.

    ![Marks and timer on the player bar](docs/shot-player.png)
- **Network locations (WebDAV / SMB).** Long recordings usually live on a PC or a NAS — no need to
  copy them onto the phone first. "＋ Network location" on My Recordings asks for a URL, a user and
  a password; once connected it becomes a card just like a local folder, and it sorts, favourites
  and joins playlists the same way. Sub-folders are walked level by level (two deep).
  Two address forms work: `http://` for WebDAV, `smb://PC-IP/SHARE` for a Windows shared folder.
  Dragging the seek bar asks the server for that very byte range (a tiny loopback proxy inside the
  app adds the credentials the player can't send), so it does not re-download from the start — for
  SMB it is a random read: seeking to one hour resumed at byte 28.5 MB. Resume still works after
  the process is killed. Errors are split three ways: wrong password, wrong share or folder,
  cannot reach it.
- **Export to a PC, hand it to YanZha.** Long-press a track for "Export this track", or the source
  menu for "Export all". Audio is copied to `Download/夜车厢/导出/<source>/` as `01 - title`,
  so same-named tracks never collide, with a `清单.txt` alongside it: source, time, each title,
  its length and the marks you left. Take that folder to your computer — cable or cloud drive —
  and select the audio files in YanZha to queue the whole batch for transcription.
  Writing to public storage goes through MediaStore, so the app still requests **no storage
  permission at all**; Android 9 and older fall back to the app's own external directory,
  which a USB cable can still reach.
- **Hand a track over from another app.** Long-press an mp3 in the file manager, tap
  "Open with Night Carriage", and it starts playing. What arrives is a `content://` URI,
  not a path -- that URI carries a one-off read grant from the sender, so the app still
  needs no storage permission. That one track is played only; it is not added to a list.
- **Resume.** Each recording remembers where you stopped. Close the app, reboot, or let the system
  clear it from memory — tap the same recording and it carries on.
- **Draggable progress bar.** Jump anywhere in a track.
- **Light by default, dark on demand, 中文 / English.** The language toggle sits in the title bar; switching never
  interrupts playback.
- **Web version.** The same 16 samples, six minutes each, AAC over plain HTML audio — no install,
  no login. <https://podcatcher962.github.io/nightcarriage/>

## Measured in this build

Numbers from the 1.10.1 build, tested on a Redmi K80 (Android 15, MIUI/HyperOS):

| | |
|---|---|
| APK | 94,189,879 B (89.8 MiB), versionCode 20001, minSdk 23 |
| Storage permissions | none — `aapt2 dump badging` lists only INTERNET, ACCESS_NETWORK_STATE, WAKE_LOCK, FOREGROUND_SERVICE, FOREGROUND_SERVICE_MEDIA_PLAYBACK, POST_NOTIFICATIONS, REQUEST_INSTALL_PACKAGES and REQUEST_IGNORE_BATTERY_OPTIMIZATIONS |
| Hand-over from another app | long-pressed an mp3 in Sextant, tapped "Open with Night Carriage" → played straight away, progress bar read `0:03 / 0:03` (that sample really is three seconds) |
| Network location | connected to a local WebDAV (3 files + 1 sub-folder) → 4 entries listed, the one inside the sub-folder included |
| Seek on network | jumped to 600 s after start; proxy log shows `Range: bytes=5084228-` straight to the server, playback continued to 611 s |
| Resume on network | played to 606 s, `force-stop`, reopened → resumed at 606 s |
| Network errors | wrong password → "账号或密码不对"; server stopped → "连不上：没有响应" |
| Export one | built-in sample "卧铺车厢" → `Download/夜车厢/导出/卧铺车厢/01 - 卧铺车厢.ogg` plus `清单.txt`, listing 20:00 |
| Export a set | a 4-track folder → 4 mp3 (105 MB) plus a manifest; lengths 41:58 / 36:54 / 37:33 / 29:24 match the files |
| Export a list | a custom list of 3 → 3 ogg plus a manifest (20:00 / 20:00 / 32:06); exporting the same list again added `(1)` copies and left the originals alone |
| Export result | after `adb pull` to a PC the 4 files and the manifest are complete — numbering and lengths line up |
| Samples | 16 × 20:00, ogg 24 kHz mono 30 kbps, 4.9 MB each |
| Web build | 16 × 6:00, AAC-LC 32 kbps mono, 22.8 MB total |
| Playlists | a new list reads "0 tracks"; after adding three it reads "3 tracks · 1 h 12 min", in the order they were added |
| Playlist favourite | the star on the card turns ☆ into ★ and floats that list to the top; two lists with the same name become "睡前清单" and "睡前清单 2" automatically |
| Playing a list | started the first track of a 3-track list, seeked to 19:54, and `dumpsys media_session` moved from "炉火与琴" to "午后咖啡馆" — the queue is that list, it does not spill into other folders |
| List grouping | the three folders already on the device still show 4 / 31 / 3 tracks, 38 in total; playlist references are not counted twice in "mine" |
| Play modes | repeat all: first track jumped to its end, moved on to the second; repeat one: came back to 0:02 of the same track; play in order: the last track ended and stayed stopped; shuffle: jumped to a non-adjacent track |
| Favourites | tapping the star turned ☆ into ★ and a Favourites card appeared reading "1 track · 20 min" |
| Recently played | three tracks in a row showed three entries; replaying one did not add a duplicate |
| Resume | played to 2:20, process killed with `force-stop`, reopened at 3:24 and kept playing |
| Media session | `dumpsys media_session` reports the media button session as `cn.lanlan.yeche/yeche`; the shade shows the system media card with prev / pause / next |
| Stop after track | jumped to 1:58:30, set the option, went to PAUSED at 1:59:59 instead of looping |
| Marks | dropped at 5:23, star turned solid; still matched at 5:28 (±8 s window) |
| About page | three buttons under the version: "Open the GitHub repository", "More apps by Lanlan" (hands https://podcatcher962.github.io/ to the browser) and "Check for updates"; the body also prints both addresses as selectable text, and `openUrl` refuses anything outside those two hosts |
| Newer than the release | with 1.9.1 installed while 1.9.0 is the latest release, "Check for updates" reports that this build is newer than the official one and points back to the repository, instead of claiming it is up to date |
| Version check | `aapt2 dump badging` reads versionName 1.9.1 / versionCode 19100, and `classes.dex` contains the new strings. Note the APK is byte-for-byte the same size as 1.9.0 — the dex grew but zipalign padding absorbed it, so file size is not a usable "did it rebuild" check |

Every dialog in this build is drawn by the app: MIUI ignores the app's own light/dark choice for
system dialogs and pops a `#666666` panel with `#0d0e10` text, which is barely readable. Text input
and confirmations now use the same `Theme.CARD` panels as the lists and menus.

The fade curve is carried over from 1.5.0: recorded with `scrcpy --audio-source=output` and measured
with `volumedetect` in five-second slices — −31.7 → −33.6 → −37.3 → −43.0 → −54.9 dB → silent over
the last twenty seconds, not by ear.

## Install

Grab the APK from [Releases](../../releases/latest). Android 6.0 and up. There is no
`armeabi`/`x86` split — one universal APK.

The first launch unpacks the built-in samples (94 MB) into the app's own directory, which takes a
few seconds on an older phone; it runs in the background and shows a line of text while it does.

## Build from source

The project avoids Gradle on purpose — it is thirteen Java files and a handful of resources, and a
hand-rolled `javac → d8 → aapt2 → apksigner` chain builds it in a few seconds.

Requirements:

- JDK 17
- Android SDK with `build-tools;34.0.0` and `platforms;android-34`
- three jars in `libs/` for SMB (binaries are not shipped here):

| File | Where from |
|---|---|
| `jcifs-ng-2.1.10.jar` | Maven Central `eu.agno3.jcifs:jcifs-ng:2.1.10` |
| `slf4j-api-1.7.36.jar` | Maven Central `org.slf4j:slf4j-api:1.7.36` |
| `bc-min.jar` | `python tools/make_bc_min.py bcprov.jar libs/bc-min.jar` |

`bc-min.jar` keeps only the slice of ASN.1 that jcifs needs for NTLMv2 — Android ships a
BouncyCastle provider but no asn1 package, and the full bcprov is 8 MB, not worth the dex size.
Building works without `libs/` too: `build_apk.py` skips them, only SMB is unavailable at runtime.

```sh
export ANDROID_SDK_ROOT=/path/to/android-sdk
export JAVA_HOME=/path/to/jdk-17
python tools/build_apk.py 1.5.0 10500
```

Signing is read from `NIGHT_KS`, `NIGHT_KS_PASS` and `NIGHT_KS_ALIAS`; without them the script
falls back to the SDK's debug keystore, which is fine for testing but cannot upgrade an
officially-signed install. The release APK is signed with a key that is not in this repository,
and never will be.

The app targets API 34 and asks for `INTERNET` for exactly one reason — see below.

**The 89 MB of bundled audio is in this repository.** It sits in `samples/<id>-<name>/`, one ogg
per sample. That is much more than the code, so a full clone is slow; on a poor connection take
the code first and leave the audio behind:

```sh
git clone --depth 1 --filter=blob:none --sparse https://github.com/podcatcher962/NightCarriage
cd NightCarriage
git sparse-checkout set src tools docs
```

That is a few megabytes. The build still works — it just opens with an empty Samples tab, so
import a folder of your own recordings. `git sparse-checkout disable` fetches the audio later.

On a full clone you do not need any of this: the build script packs `samples/` into
`assets/samples/`, so the APK it produces carries all 16 samples, the same set as the release.
To rebuild those recordings from scratch, `samples/CREDITS.md` lists every source one by one.

## What it does not do

- **No storage permission.** Only the folders you pick through the system picker are ever read.
  No full-disk scan, no renaming, no moving, no deleting.
- **No account, no tracking, no ads, no in-app purchases.**
- **Offline by default.** Playback, importing and the docs all work in airplane mode. The one
  exception is *About → Check for updates*: only when you tap it does the app ask GitHub for a
  version number — once, with no identifier attached and nothing from your device sent along.
  Don't tap it and it never goes online.
- It does not diagnose or treat anything. Ambient sound is not a medical device.

## Licence

Code is MIT — see [LICENSE](LICENSE). Keep the copyright line and the author's name.

The bundled audio is **not** covered by MIT. Each recording keeps its own licence; all of them are
CC0 1.0 or public domain, which permits commercial use, modification and redistribution without
attribution. They are listed anyway, per item, in [samples/CREDITS.md](samples/CREDITS.md) — with a
link to each original page so anyone can check.

No NC or ND material is used anywhere, because the samples are cut and cross-faded into loops and
an ND licence would forbid exactly that.

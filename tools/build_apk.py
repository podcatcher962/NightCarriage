# -*- coding: utf-8 -*-
"""Build the Night Carriage APK without Gradle.

javac -> d8 (dex) -> aapt2 (resources) -> merge dex -> zipalign -> apksigner

    python tools/build_apk.py 1.2.0 10200

Environment:

    ANDROID_SDK_ROOT   (or ANDROID_HOME)   required
    JAVA_HOME                              required, JDK 17
    BUILD_TOOLS                            default 34.0.0
    NIGHT_KS / NIGHT_KS_PASS / NIGHT_KS_ALIAS
                                           optional; without them the SDK's
                                           debug keystore is used

Why not Gradle: this is six Java files and a handful of resources. The whole
chain runs in a few seconds and there is no wrapper to download.
"""
import io
import os
import shutil
import subprocess
import sys
import tempfile
import zipfile

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)
SRC = os.path.join(ROOT, "src")

PKG = "cn.lanlan.yeche"
FILEBASE = "YeCheXiang"

VER = sys.argv[1] if len(sys.argv) > 1 else "1.0.0"
VC = sys.argv[2] if len(sys.argv) > 2 else "10000"

SDK = os.environ.get("ANDROID_SDK_ROOT") or os.environ.get("ANDROID_HOME")
JDK = os.environ.get("JAVA_HOME")
BT_VER = os.environ.get("BUILD_TOOLS", "34.0.0")

if not SDK:
    raise SystemExit("设 ANDROID_SDK_ROOT（或 ANDROID_HOME）")
if not JDK:
    raise SystemExit("设 JAVA_HOME 指向 JDK 17")

BT = os.path.join(SDK, "build-tools", BT_VER)
ANDROID_JAR = os.path.join(SDK, "platforms", "android-34", "android.jar")
KS = os.environ.get("NIGHT_KS") or os.path.join(
    os.path.expanduser("~"), ".android", "debug.keystore")
KS_PASS = os.environ.get("NIGHT_KS_PASS", "android")
KS_ALIAS = os.environ.get("NIGHT_KS_ALIAS", "androiddebugkey")

STAGE = os.path.join(tempfile.gettempdir(), "nightcarriage_build")

# Match on class descriptors, not bare names: a single-letter class like "T"
# matches everything in a dex, which makes the self-check worthless.
CLASSES = ("cn/lanlan/yeche/MainActivity", "cn/lanlan/yeche/PlayerService",
           "cn/lanlan/yeche/Theme", "cn/lanlan/yeche/Txt", "cn/lanlan/yeche/T",
           "cn/lanlan/yeche/Update", "cn/lanlan/yeche/Rail",
           "cn/lanlan/yeche/Library")


def tool(name):
    """Find a build-tools binary on Windows, macOS or Linux."""
    for ext in ("", ".exe", ".bat", ".cmd"):
        p = os.path.join(BT, name + ext)
        if os.path.exists(p):
            return p
    found = shutil.which(name)
    if found:
        return found
    raise SystemExit("找不到 " + name + "（build-tools " + BT_VER + "）")


JAVAC = os.path.join(JDK, "bin", "javac")
if os.name == "nt" and os.path.exists(JAVAC + ".exe"):
    JAVAC += ".exe"
AAPT2 = tool("aapt2")
D8 = tool("d8")
ZIPALIGN = tool("zipalign")
APKSIGNER = tool("apksigner")


def sh(cmd, **kw):
    if cmd[0].lower().endswith((".bat", ".cmd")):
        cmd = ["cmd", "/c"] + cmd
    r = subprocess.run(cmd, capture_output=True, text=True,
                       encoding="utf-8", errors="replace", **kw)
    if r.returncode != 0:
        raise RuntimeError("命令失败：%s\n--- stdout ---\n%s\n--- stderr ---\n%s"
                           % (" ".join(cmd), r.stdout[-2000:], r.stderr[-2000:]))
    return (r.stdout or "") + (r.stderr or "")


def stage_sources():
    if os.path.isdir(STAGE):
        shutil.rmtree(STAGE, ignore_errors=True)
    src = os.path.join(STAGE, "src")
    os.makedirs(src)
    for f in sorted(os.listdir(SRC)):
        if f.endswith(".java") or f == "AndroidManifest.xml":
            shutil.copy2(os.path.join(SRC, f), os.path.join(src, f))
    shutil.copytree(os.path.join(SRC, "res"), os.path.join(src, "res"))

    # Assets live in two possible places. During development they sit under
    # src/assets (that is what the release build packs). A fresh clone has no
    # src/assets — the audio is tracked as samples/<id>/<id>.ogg instead, so
    # point the packer at that. Same layout either way: assets/samples/...
    ad = os.path.join(SRC, "assets")
    if os.path.isdir(ad):
        shutil.copytree(ad, os.path.join(src, "assets"))
    else:
        sm = os.path.join(ROOT, "samples")
        if os.path.isdir(sm):
            shutil.copytree(sm, os.path.join(src, "assets", "samples"))
            print("assets: 取自 samples/（%d 个音频）" % len(
                [f for f in os.listdir(sm) if os.path.isdir(os.path.join(sm, f))]))
        else:
            print("assets: 没有找到样本，打出来的包「样本库」会是空的")
    return src


def ensure_debug_keystore():
    """Make ~/.android/debug.keystore if there is none.

    The SDK stopped shipping one years ago, so a fresh clone on a machine
    without Android Studio fails at the first command with a missing file.
    Generate the standard debug key instead and carry on.
    """
    if os.environ.get("NIGHT_KS") or os.path.exists(KS):
        return
    keytool = os.path.join(JDK, "bin", "keytool")
    if os.name == "nt" and os.path.exists(keytool + ".exe"):
        keytool += ".exe"
    d = os.path.dirname(KS)
    if d and not os.path.isdir(d):
        os.makedirs(d)
    print("没有 debug keystore，生成一个：%s" % KS)
    sh([keytool, "-genkeypair", "-keystore", KS, "-storepass", "android",
        "-alias", "androiddebugkey", "-keypass", "android",
        "-keyalg", "RSA", "-keysize", "2048", "-validity", "10000",
        "-dname", "CN=Android Debug,O=Android,C=US"])


def main():
    os.environ["JAVA_HOME"] = JDK
    os.environ["ANDROID_HOME"] = SDK

    ensure_debug_keystore()

    for p in (JAVAC, AAPT2, D8, ZIPALIGN, APKSIGNER, ANDROID_JAR, KS):
        if not os.path.exists(p):
            raise SystemExit("缺文件：" + p)

    src = stage_sources()
    work = os.path.join(STAGE, "work")
    os.makedirs(work)

    # 1. fill the manifest placeholders
    man = io.open(os.path.join(src, "AndroidManifest.xml"), encoding="utf-8").read()
    for k, v in (("{PKG}", PKG), ("{VER}", VER), ("{VC}", VC)):
        if k not in man:
            raise SystemExit("manifest 里找不到占位符 " + k)
        man = man.replace(k, v)
    man_path = os.path.join(work, "AndroidManifest.xml")
    io.open(man_path, "w", encoding="utf-8", newline="").write(man)

    # 2. javac
    srcs = sorted(os.path.join(src, f) for f in os.listdir(src) if f.endswith(".java"))
    cls_dir = os.path.join(work, "classes")
    os.makedirs(cls_dir, exist_ok=True)
    sh([JAVAC, "-encoding", "UTF-8", "-source", "8", "-target", "8",
        "-Xlint:-options", "-classpath", ANDROID_JAR, "-d", cls_dir] + srcs)
    classes = sorted(os.path.join(dp, f)
                     for dp, dn, fn in os.walk(cls_dir) for f in fn
                     if f.endswith(".class"))
    if not classes:
        raise SystemExit("javac 没产出任何 .class")

    # 3. dex — 先把所有 .class 打成一个 jar 再喂给 d8。
    #    Windows 的命令行上限是 32767 字符，匿名类一多，光是类名列表就超了；
    #    打成一个 jar 只剩一个参数，也顺便让 d8 自己决定要不要合 dex。
    jar_tool = os.path.join(JDK, "bin", "jar")
    if os.name == "nt" and os.path.exists(jar_tool + ".exe"):
        jar_tool += ".exe"
    cjar = os.path.join(work, "classes.jar")
    sh([jar_tool, "cf", cjar, "-C", cls_dir, "."])
    dex_dir = os.path.join(work, "dex")
    os.makedirs(dex_dir, exist_ok=True)
    sh([D8, "--release", "--min-api", "23", "--lib", ANDROID_JAR,
        "--output", dex_dir, cjar])

    # 4. resources
    res_zip = os.path.join(work, "res.zip")
    sh([AAPT2, "compile", "--dir", os.path.join(src, "res"), "-o", res_zip])

    # 5. link — aapt2 does not pull in assets on its own, -A is required
    base = os.path.join(work, "base.apk")
    assets = os.path.join(src, "assets")
    link = [AAPT2, "link", "-o", base, "--manifest", man_path,
            "-I", ANDROID_JAR, "--min-sdk-version", "23",
            "--target-sdk-version", "34"]
    if os.path.isdir(assets):
        link += ["-A", assets]
    link.append(res_zip)
    sh(link)

    # 6. drop the dex in
    dex = os.path.join(dex_dir, "classes.dex")
    if not os.path.exists(dex):
        cand = [f for f in os.listdir(dex_dir) if f.endswith(".dex")]
        if not cand:
            raise SystemExit("d8 没有产出 dex")
        dex = os.path.join(dex_dir, cand[0])
    with zipfile.ZipFile(base, "a", zipfile.ZIP_DEFLATED) as z:
        z.write(dex, "classes.dex")

    # 7. align + sign
    aligned = os.path.join(work, "aligned.apk")
    sh([ZIPALIGN, "-f", "4", base, aligned])
    out_dir = os.path.join(ROOT, "out")
    os.makedirs(out_dir, exist_ok=True)
    signed = os.path.join(out_dir, "%s-v%s.apk" % (FILEBASE, VER))
    sh([APKSIGNER, "sign", "--ks", KS, "--ks-key-alias", KS_ALIAS,
        "--ks-pass", "pass:" + KS_PASS, "--key-pass", "pass:" + KS_PASS,
        "--out", signed, aligned])

    # 8. self-check
    v = sh([APKSIGNER, "verify", "--print-certs", signed])
    badging = sh([AAPT2, "dump", "badging", signed])
    size = os.path.getsize(signed)

    with zipfile.ZipFile(signed) as z:
        blob = z.read("classes.dex")
    got = {n: (n.encode() in blob) for n in CLASSES}

    print("=" * 58)
    print("产物：%s" % signed)
    print("体积：%s B (%.1f MB)" % (size, size / 1048576.0))
    for line in badging.splitlines():
        if line.startswith(("package:", "sdkVersion", "targetSdkVersion",
                            "uses-permission", "application-label")):
            print("  " + line.strip())
    print("签名：OK" if "Signer #1" in v else "签名：可疑")
    for n in CLASSES:
        print("  类 %-16s %s" % (n.rsplit("/", 1)[-1], "在" if got[n] else "缺 !"))
    return signed


if __name__ == "__main__":
    main()

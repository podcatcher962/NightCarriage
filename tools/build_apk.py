# -*- coding: utf-8 -*-
"""夜车厢 APK 构建：免 Gradle 手工链。

javac -> d8(dex) -> aapt2(资源) -> 合并 dex -> zipalign -> apksigner 签名

用法：
    python build_apk.py            # 0.1.0 / versionCode 1
    python build_apk.py 0.1.1 2

★ aapt2 在 Windows 上打不开带中文的目录（报 failed to open directory，
  其实是编码问题）。本工程路径是 D:\\Workuddy\\_发行包\\...，直接编译必失败，
  所以中间产物全部落在 %TEMP% 下纯英文的目录里，最后只把 APK 拷回来。

★ 脚本放这里不进仓库：它写着本机绝对路径（JDK / SDK / keystore）。
"""
import io
import os
import shutil
import subprocess
import sys
import tempfile
import zipfile

HERE = os.path.dirname(os.path.abspath(__file__))
AND = os.path.join(HERE, "src")

AB = r"D:\Workuddy\android-build"
JDK = os.path.join(AB, "dl", "jdk-17.0.13+11")
SDK = os.path.join(AB, "sdk")
BT = os.path.join(SDK, "build-tools", "34.0.0")
ANDROID_JAR = os.path.join(SDK, "platforms", "android-34", "android.jar")
KS = os.path.join(AB, "lanlan.keystore")
KS_PASS = "lanlan2026"
KS_ALIAS = "lanlan"

JAVA_BIN = os.path.join(JDK, "bin")
JAVAC = os.path.join(JAVA_BIN, "javac.exe")
AAPT2 = os.path.join(BT, "aapt2.exe")
D8 = os.path.join(BT, "d8.bat")
ZIPALIGN = os.path.join(BT, "zipalign.exe")
APKSIGNER = os.path.join(BT, "apksigner.bat")

PKG = "cn.lanlan.yeche"
FILEBASE = "YeCheXiang"

# SMB 要 jcifs-ng；它算 NTLMv2 的 MD4 会去 new BouncyCastleProvider()，
# Android 上没有那个类，所以另配一个只带 MD4 的壳（bc-min.jar）。
LIBS_DIR = os.path.join(HERE, "libs")
JARS = sorted(os.path.join(LIBS_DIR, f) for f in os.listdir(LIBS_DIR)
              if f.endswith(".jar")) if os.path.isdir(LIBS_DIR) else []

VER = sys.argv[1] if len(sys.argv) > 1 else "1.0.0"
VC = sys.argv[2] if len(sys.argv) > 2 else "10000"

STAGE = os.path.join(tempfile.gettempdir(), "yeche_build")
OUT = os.path.join(HERE, "out")

# 用类描述符判，别用裸类名：「T」这种单字母裸名在 dex 里必然到处都能匹配上，
# 自检就白做了。
CLASSES = ("cn/lanlan/yeche/MainActivity", "cn/lanlan/yeche/PlayerService",
           "cn/lanlan/yeche/Theme", "cn/lanlan/yeche/Txt", "cn/lanlan/yeche/T",
           "cn/lanlan/yeche/Update", "cn/lanlan/yeche/Rail",
           "cn/lanlan/yeche/Library", "cn/lanlan/yeche/NetDav",
           "cn/lanlan/yeche/SmbNet", "cn/lanlan/yeche/LocalDav",
           "cn/lanlan/yeche/Md4Digest", "cn/lanlan/yeche/MiniCrypto",
           "jcifs/smb/SmbFile")


def sh(cmd, **kw):
    if cmd[0].lower().endswith(".bat"):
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
    for f in sorted(os.listdir(AND)):
        if f.endswith(".java") or f == "AndroidManifest.xml":
            shutil.copy2(os.path.join(AND, f), os.path.join(src, f))
    shutil.copytree(os.path.join(AND, "res"), os.path.join(src, "res"))
    ad = os.path.join(AND, "assets")
    if os.path.isdir(ad):
        shutil.copytree(ad, os.path.join(src, "assets"))
    return src


def main():
    os.environ["JAVA_HOME"] = JDK
    os.environ["ANDROID_HOME"] = SDK

    for p in (JAVAC, AAPT2, D8, ZIPALIGN, APKSIGNER, ANDROID_JAR, KS):
        if not os.path.exists(p):
            raise SystemExit("缺文件：" + p)

    src = stage_sources()
    work = os.path.join(STAGE, "work")
    os.makedirs(work)

    # 1. manifest 占位符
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
    cp = ANDROID_JAR + ((";" + ";".join(JARS)) if JARS else "")
    sh([JAVAC, "-encoding", "UTF-8", "-source", "8", "-target", "8",
        "-Xlint:-options", "-classpath", cp, "-d", cls_dir] + srcs)
    classes = sorted(os.path.join(dp, f)
                     for dp, dn, fn in os.walk(cls_dir) for f in fn
                     if f.endswith(".class"))
    if not classes:
        raise SystemExit("javac 没产出任何 .class")

    # 3. dex：每个 .class 都要喂进去，否则匿名内部类不进 dex，运行到就闪退。
    #    MainActivity 长到 12 万字符以后，匿名类有一百多个，直接拼命令行会
    #    超过 Windows 的 8191 字符上限，d8 报「命令行太长」——改成参数文件。
    dex_dir = os.path.join(work, "dex")
    os.makedirs(dex_dir, exist_ok=True)
    argfile = os.path.join(work, "d8args.txt")
    # d8 的 @文件 不剥引号，加了引号会被当成路径的一部分（Illegal char <">）。
    # 这里的路径全在 %TEMP% 下、不含空格，直接裸写。
    io.open(argfile, "w", encoding="utf-8", newline="").write(
        "".join('%s\n' % c for c in classes + JARS))
    sh([D8, "--release", "--min-api", "23", "--lib", ANDROID_JAR,
        "--output", dex_dir, "@" + argfile])

    # 4. 资源
    res_zip = os.path.join(work, "res.zip")
    sh([AAPT2, "compile", "--dir", os.path.join(src, "res"), "-o", res_zip])

    # 5. link：aapt2 默认不带 assets，必须显式 -A，否则样本音频一个都进不去
    base = os.path.join(work, "base.apk")
    assets = os.path.join(src, "assets")
    link = [AAPT2, "link", "-o", base, "--manifest", man_path,
            "-I", ANDROID_JAR, "--min-sdk-version", "23",
            "--target-sdk-version", "34"]
    if os.path.isdir(assets):
        link += ["-A", assets]
    link.append(res_zip)
    sh(link)

    # 6. 塞 dex：d8 在方法数超限时会吐出 classes2.dex、classes3.dex，
    #    只写 classes.dex 会让第二个 dex 里的类在运行时找不到（NoClassDefFoundError）。
    #    加了 jcifs 之后方法数上来了，这里必须全收。
    dexs = sorted(f for f in os.listdir(dex_dir) if f.endswith(".dex"))
    if not dexs:
        raise SystemExit("d8 没有产出 dex")
    with zipfile.ZipFile(base, "a", zipfile.ZIP_DEFLATED) as z:
        for f in dexs:
            z.write(os.path.join(dex_dir, f), f)

    # 7. 对齐 + 签名
    aligned = os.path.join(work, "aligned.apk")
    sh([ZIPALIGN, "-f", "4", base, aligned])
    signed = os.path.join(work, "%s-v%s.apk" % (FILEBASE, VER))
    sh([APKSIGNER, "sign", "--ks", KS, "--ks-key-alias", KS_ALIAS,
        "--ks-pass", "pass:" + KS_PASS, "--key-pass", "pass:" + KS_PASS,
        "--out", signed, aligned])

    # 8. 自检
    v = sh([APKSIGNER, "verify", "--print-certs", signed])
    badging = sh([AAPT2, "dump", "badging", signed])
    size = os.path.getsize(signed)

    with zipfile.ZipFile(signed) as z:
        names = [n for n in z.namelist() if n.endswith(".dex")]
        blob = b"".join(z.read(n) for n in names)
    got = {n: (n.encode() in blob) for n in CLASSES}
    os.makedirs(OUT, exist_ok=True)
    final = os.path.join(OUT, os.path.basename(signed))
    if os.path.exists(final):
        os.remove(final)
    shutil.copy2(signed, final)

    print("=" * 58)
    print("产物：%s" % final)
    print("体积：{:,} B ({:.1f} KB)".format(size, size / 1024.0))
    for line in badging.splitlines():
        if line.startswith(("package:", "sdkVersion", "targetSdkVersion",
                            "uses-permission", "application-label")):
            print("  " + line.strip())
    print("签名：" + ("OK" if "Signer #1" in v else "FAIL"))
    for line in v.splitlines():
        if "certificate DN" in line:
            print("  " + line.strip())
    for n in CLASSES:
        print("  类 %-14s %s" % (n.split("/")[-1], "在" if got[n] else "【缺失】"))
    if not all(got.values()):
        raise SystemExit("有类没进 dex，包不能用")


if __name__ == "__main__":
    main()

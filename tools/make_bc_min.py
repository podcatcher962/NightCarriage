#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
从完整的 bcprov.jar 里裁出 jcifs-ng 真正用到的那一小块 asn1 包。

背景：Android 自带的 org.bouncycastle 只有 provider，没有 asn1 包，
jcifs-ng 一碰 SPNEGO 或 NtlmContext 就 NoClassDefFoundError。
整包 bcprov 八兆多，dex 化以后 APK 要涨到四兆，不值。
这里按常量池引用做闭包，只留 asn1 与 util 里必要的类（约 160 个类 / 270 KB）。

用法：
  python tools/make_bc_min.py <bcprov.jar> [输出路径]
默认输出到 libs/android/bc-min.jar。
"""
import os
import re
import sys
import zipfile

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))

# jcifs-ng 常量池里出现的 BC 类就是这些（tools/ 里那次统计的结果）。
SEEDS = """ASN1BitString ASN1Encodable ASN1EncodableVector ASN1Encoding ASN1Enumerated
ASN1InputStream ASN1Integer ASN1Object ASN1ObjectIdentifier ASN1OctetString ASN1OutputStream
ASN1Primitive ASN1Sequence ASN1TaggedObject BERTags DERBitString DERGeneralString DEROctetString
DERSequence DERTaggedObject DLSequence ASN1Encodable""".split()

PKG = "org/bouncycastle/"
REF = re.compile(rb"org/bouncycastle/[A-Za-z0-9/$]+")


def main():
    src_path = sys.argv[1] if len(sys.argv) > 1 else os.path.join(ROOT, "_tmp_push", "bcprov.jar")
    out_path = sys.argv[2] if len(sys.argv) > 2 else os.path.join(ROOT, "libs", "android", "bc-min.jar")
    src = zipfile.ZipFile(src_path)
    names = set(n for n in src.namelist() if n.endswith(".class"))

    def refs(n):
        return set(m.decode() for m in REF.findall(src.read(n)))

    stack = ["org/bouncycastle/asn1/%s.class" % s for s in SEEDS]
    stack = [s for s in stack if s in names]
    if not stack:
        raise SystemExit("bcprov.jar 里找不到起步类，路径不对？")

    seen = set()
    while stack:
        c = stack.pop()
        if c in seen:
            continue
        seen.add(c)
        for r in refs(c):
            p = r + ".class"
            if p in names and p not in seen:
                stack.append(p)
            prefix = r + "$"
            for cand in names:
                if cand.startswith(prefix) and cand not in seen:
                    stack.append(cand)

    total = 0
    with zipfile.ZipFile(out_path, "w", zipfile.ZIP_DEFLATED) as out:
        for c in sorted(seen):
            data = src.read(c)
            total += len(data)
            out.writestr(c, data)

    print("取出 %d 个类，解压后 %.1f KB -> %s (%.1f KB)"
          % (len(seen), total / 1024.0, out_path, os.path.getsize(out_path) / 1024.0))


if __name__ == "__main__":
    main()

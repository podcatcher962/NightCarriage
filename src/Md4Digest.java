package cn.lanlan.yeche;

import java.security.MessageDigest;

/**
 * MD4（RFC 1320）。
 *
 * 为什么要自己写：NTLMv2 算 NT 哈希必须用 MD4，而 JDK 和 Android 都不带 MD4。
 * jcifs-ng 原本靠 BouncyCastle 提供，可 Android 自带的 org.bouncycastle 没有 asn1 包、
 * 也没有 org.bouncycastle.jce.provider 这个类，一用就 NoClassDefFoundError。
 * 整包 bcprov 八兆多，dex 化后 APK 要涨到四兆，不值当——MD4 本身只有几十行。
 *
 * 正确性用三组标准向量验过："" / "abc" / "123456789012345678901234567890..."（见 tools/Md4Test.java）。
 */
public final class Md4Digest extends MessageDigest {

    private int a, b, c, d;
    private final byte[] buf = new byte[64];
    private int bufLen;
    private long total;

    public Md4Digest() {
        super("MD4");
        engineReset();
    }

    private static int f(int x, int y, int z) {
        return (x & y) | (~x & z);
    }

    private static int g(int x, int y, int z) {
        return (x & y) | (x & z) | (y & z);
    }

    private static int h(int x, int y, int z) {
        return x ^ y ^ z;
    }

    private static int rl(int x, int n) {
        return (x << n) | (x >>> (32 - n));
    }

    @Override
    protected void engineReset() {
        a = 0x67452301;
        b = 0xefcdab89;
        c = 0x98badcfe;
        d = 0x10325476;
        bufLen = 0;
        total = 0;
    }

    @Override
    protected void engineUpdate(byte input) {
        buf[bufLen++] = input;
        total++;
        if (bufLen == 64) {
            process(buf, 0);
            bufLen = 0;
        }
    }

    @Override
    protected void engineUpdate(byte[] in, int off, int len) {
        total += len;
        while (len > 0) {
            int n = Math.min(len, 64 - bufLen);
            System.arraycopy(in, off, buf, bufLen, n);
            bufLen += n;
            off += n;
            len -= n;
            if (bufLen == 64) {
                process(buf, 0);
                bufLen = 0;
            }
        }
    }

    @Override
    protected byte[] engineDigest() {
        long bits = total << 3;
        int padLen = (bufLen < 56 ? 56 - bufLen : 120 - bufLen) + 8;
        byte[] pad = new byte[padLen];
        pad[0] = (byte) 0x80;
        for (int i = 0; i < 8; i++) pad[padLen - 8 + i] = (byte) (bits >>> (8 * i));
        engineUpdate(pad, 0, padLen);
        byte[] out = new byte[16];
        putLe(out, 0, a);
        putLe(out, 4, b);
        putLe(out, 8, c);
        putLe(out, 12, d);
        engineReset();
        return out;
    }

    private static void putLe(byte[] out, int off, int v) {
        out[off] = (byte) v;
        out[off + 1] = (byte) (v >>> 8);
        out[off + 2] = (byte) (v >>> 16);
        out[off + 3] = (byte) (v >>> 24);
    }

    private void process(byte[] m, int off) {
        int[] x = new int[16];
        for (int i = 0; i < 16; i++) {
            int p = off + i * 4;
            x[i] = (m[p] & 0xff) | ((m[p + 1] & 0xff) << 8)
                    | ((m[p + 2] & 0xff) << 16) | ((m[p + 3] & 0xff) << 24);
        }
        int aa = a, bb = b, cc = c, dd = d;

        a = rl(a + f(b, c, d) + x[0], 3);
        d = rl(d + f(a, b, c) + x[1], 7);
        c = rl(c + f(d, a, b) + x[2], 11);
        b = rl(b + f(c, d, a) + x[3], 19);
        a = rl(a + f(b, c, d) + x[4], 3);
        d = rl(d + f(a, b, c) + x[5], 7);
        c = rl(c + f(d, a, b) + x[6], 11);
        b = rl(b + f(c, d, a) + x[7], 19);
        a = rl(a + f(b, c, d) + x[8], 3);
        d = rl(d + f(a, b, c) + x[9], 7);
        c = rl(c + f(d, a, b) + x[10], 11);
        b = rl(b + f(c, d, a) + x[11], 19);
        a = rl(a + f(b, c, d) + x[12], 3);
        d = rl(d + f(a, b, c) + x[13], 7);
        c = rl(c + f(d, a, b) + x[14], 11);
        b = rl(b + f(c, d, a) + x[15], 19);

        a = rl(a + g(b, c, d) + x[0] + 0x5a827999, 3);
        d = rl(d + g(a, b, c) + x[4] + 0x5a827999, 5);
        c = rl(c + g(d, a, b) + x[8] + 0x5a827999, 9);
        b = rl(b + g(c, d, a) + x[12] + 0x5a827999, 13);
        a = rl(a + g(b, c, d) + x[1] + 0x5a827999, 3);
        d = rl(d + g(a, b, c) + x[5] + 0x5a827999, 5);
        c = rl(c + g(d, a, b) + x[9] + 0x5a827999, 9);
        b = rl(b + g(c, d, a) + x[13] + 0x5a827999, 13);
        a = rl(a + g(b, c, d) + x[2] + 0x5a827999, 3);
        d = rl(d + g(a, b, c) + x[6] + 0x5a827999, 5);
        c = rl(c + g(d, a, b) + x[10] + 0x5a827999, 9);
        b = rl(b + g(c, d, a) + x[14] + 0x5a827999, 13);
        a = rl(a + g(b, c, d) + x[3] + 0x5a827999, 3);
        d = rl(d + g(a, b, c) + x[7] + 0x5a827999, 5);
        c = rl(c + g(d, a, b) + x[11] + 0x5a827999, 9);
        b = rl(b + g(c, d, a) + x[15] + 0x5a827999, 13);

        a = rl(a + h(b, c, d) + x[0] + 0x6ed9eba1, 3);
        d = rl(d + h(a, b, c) + x[8] + 0x6ed9eba1, 9);
        c = rl(c + h(d, a, b) + x[4] + 0x6ed9eba1, 11);
        b = rl(b + h(c, d, a) + x[12] + 0x6ed9eba1, 15);
        a = rl(a + h(b, c, d) + x[2] + 0x6ed9eba1, 3);
        d = rl(d + h(a, b, c) + x[10] + 0x6ed9eba1, 9);
        c = rl(c + h(d, a, b) + x[6] + 0x6ed9eba1, 11);
        b = rl(b + h(c, d, a) + x[14] + 0x6ed9eba1, 15);
        a = rl(a + h(b, c, d) + x[1] + 0x6ed9eba1, 3);
        d = rl(d + h(a, b, c) + x[9] + 0x6ed9eba1, 9);
        c = rl(c + h(d, a, b) + x[5] + 0x6ed9eba1, 11);
        b = rl(b + h(c, d, a) + x[13] + 0x6ed9eba1, 15);
        a = rl(a + h(b, c, d) + x[3] + 0x6ed9eba1, 3);
        d = rl(d + h(a, b, c) + x[11] + 0x6ed9eba1, 9);
        c = rl(c + h(d, a, b) + x[7] + 0x6ed9eba1, 11);
        b = rl(b + h(c, d, a) + x[15] + 0x6ed9eba1, 15);

        a += aa;
        b += bb;
        c += cc;
        d += dd;
    }
}

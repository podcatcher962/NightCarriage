package cn.lanlan.yeche;

import java.security.Provider;

/**
 * 一个只带 MD4 的 JCA provider，喂给 jcifs-ng 用。
 *
 * jcifs 的 NTLMv2 要 MessageDigest.getInstance("MD4", provider)，
 * 它默认去 new org.bouncycastle.jce.provider.BouncyCastleProvider()——Android 上没有这个类。
 * Crypto.initProvider(Provider) 允许换掉，于是这里给一个只认 MD4 的壳，
 * 不必把八兆的 bcprov 拖进来。
 */
public final class MiniCrypto extends Provider {

    private static final long serialVersionUID = 1L;

    public MiniCrypto() {
        super("YecheMD4", 1.0, "MD4 only, for NTLMv2");
        put("MessageDigest.MD4", "cn.lanlan.yeche.Md4Digest");
    }
}

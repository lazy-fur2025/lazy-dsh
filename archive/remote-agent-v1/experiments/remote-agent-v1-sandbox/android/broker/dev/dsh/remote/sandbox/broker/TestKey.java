package dev.dsh.remote.sandbox.broker;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import dev.dsh.remote.sandbox.Wire;
import java.nio.charset.StandardCharsets;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.cert.X509Certificate;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.util.Date;

final class TestKey {
    private static final byte[] MARKER = "remote-sandbox-fixed-platform-control".getBytes(StandardCharsets.UTF_8);

    static KeyStore store() throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        return store;
    }

    static void provision() throws Exception {
        if (store().containsAlias(Wire.KEY_ALIAS)) return;
        KeyPairGenerator generator = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore");
        long now = System.currentTimeMillis();
        generator.initialize(new KeyGenParameterSpec.Builder(Wire.KEY_ALIAS, KeyProperties.PURPOSE_SIGN)
            .setAlgorithmParameterSpec(new ECGenParameterSpec("secp256r1"))
            .setDigests(KeyProperties.DIGEST_SHA256)
            .setCertificateNotBefore(new Date(now - 60_000))
            .setCertificateNotAfter(new Date(now + 86_400_000))
            .setUserAuthenticationRequired(false)
            .build());
        generator.generateKeyPair();
    }

    static KeyStore.PrivateKeyEntry entry() throws Exception {
        return (KeyStore.PrivateKeyEntry) store().getEntry(Wire.KEY_ALIAS, null);
    }

    static boolean fixedProof() throws Exception {
        KeyStore.PrivateKeyEntry entry = entry();
        if (entry == null || !(entry.getCertificate().getPublicKey() instanceof ECPublicKey)
                || ((ECPublicKey)entry.getCertificate().getPublicKey()).getParams().getCurve().getField().getFieldSize() != 256)
            return false;
        PrivateKey key = entry.getPrivateKey();
        if (key.getEncoded() != null) return false;
        Signature sign = Signature.getInstance("SHA256withECDSA");
        sign.initSign(key);
        sign.update(MARKER);
        byte[] signature = sign.sign();
        Signature check = Signature.getInstance("SHA256withECDSA");
        check.initVerify((X509Certificate)entry.getCertificate());
        check.update(MARKER);
        return check.verify(signature);
    }
}

package dev.dsh.remote.sandbox.build;

import com.android.apksig.ApkSigner;
import com.android.apksig.ApkVerifier;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.cert.X509Certificate;
import java.util.List;

public final class SignApk {
    public static void main(String[] arguments) throws Exception {
        if (arguments.length != 4) throw new IllegalArgumentException("signer input output fixture alias");
        var keys = KeyStore.getInstance("PKCS12");
        char[] password = System.getenv("REMOTE_SANDBOX_APK_SECRET").toCharArray();
        try (InputStream input = Files.newInputStream(Path.of(arguments[0]))) {
            keys.load(input, password);
        }
        String alias = arguments[3];
        var config = new ApkSigner.SignerConfig.Builder("remote-sandbox-fixture",
            (PrivateKey)keys.getKey(alias, password), List.of((X509Certificate)keys.getCertificate(alias))).build();
        java.util.Arrays.fill(password, '\0');
        var output = Path.of(arguments[2]).toFile();
        new ApkSigner.Builder(List.of(config))
            .setInputApk(Path.of(arguments[1]).toFile()).setOutputApk(output)
            .setMinSdkVersion(29).setV1SigningEnabled(false).setV2SigningEnabled(true)
            .setV3SigningEnabled(true).build().sign();
        var result = new ApkVerifier.Builder(output).setMinCheckedPlatformVersion(29).build().verify();
        if (!result.isVerified()) throw new IllegalStateException("APK signature verification failed");
        System.out.println("APK verified: " + output.getName());
    }
}

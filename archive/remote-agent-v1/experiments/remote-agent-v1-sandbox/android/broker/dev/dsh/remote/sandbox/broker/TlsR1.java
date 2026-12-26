package dev.dsh.remote.sandbox.broker;

import android.content.Context;
import android.net.ssl.SSLSockets;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import android.util.Log;
import dev.dsh.remote.sandbox.Wire;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.Principal;
import java.security.PublicKey;
import java.security.Signature;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.spec.ECGenParameterSpec;
import java.util.Arrays;
import java.util.Date;
import javax.net.ssl.KeyManager;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509ExtendedKeyManager;
import javax.net.ssl.X509ExtendedTrustManager;

final class TlsR1 {
    private static final String TAG = "RemoteTlsR1";
    private static final String TLS_ALIAS = Wire.KEY_ALIAS + ".tls-raw-r1";
    private static final ECGenParameterSpec CURVE = new ECGenParameterSpec("secp256r1");
    private static final byte[] CHALLENGE = "Remote sandbox R1 signing control".getBytes(StandardCharsets.UTF_8);
    private final Context context;
    // The control key is never encoded, persisted, or transported. The provisioning
    // APK remains running while its public leaf is issued by the fixture CA.
    private KeyPair memoryKey;
    private volatile boolean cancelled;
    private Socket active;

    TlsR1(Context context) {
        this.context = context.getApplicationContext();
    }

    synchronized void resetCancellation() { cancelled = false; }

    synchronized void cancel() {
        cancelled = true;
        if (active != null) {
            try { active.close(); } catch (java.io.IOException ignored) {}
        }
    }

    private synchronized void register(Socket socket) {
        if (cancelled) throw new IllegalStateException("Foreground session ended");
        active = socket;
    }

    void prepareIdentities() throws Exception {
        if (context.getExternalFilesDir(null) == null)
            throw new IllegalStateException("Test certificate staging directory unavailable");
        TestKey.provision();
        KeyStore.PrivateKeyEntry original = TestKey.entry();
        prepareTlsAlias();
        KeyStore.PrivateKeyEntry tls = rawEntry();
        boolean originalNonexportable = original.getPrivateKey().getEncoded() == null;
        boolean tlsNonexportable = tls.getPrivateKey().getEncoded() == null;
        Log.i(TAG, "KEY original_nonexportable=" + originalNonexportable + " tls_profile_nonexportable=" + tlsNonexportable);
        if (!originalNonexportable || !tlsNonexportable) throw new SecurityException("Expected Keystore handles");
        if (memoryKey == null) {
            KeyPairGenerator generate = KeyPairGenerator.getInstance("EC");
            generate.initialize(CURVE);
            memoryKey = generate.generateKeyPair();
        }
        diagnose("original", original.getPrivateKey(), original.getCertificate().getPublicKey());
        diagnose("memory", memoryKey.getPrivate(), memoryKey.getPublic());
        diagnose("tls-profile", tls.getPrivateKey(), tls.getCertificate().getPublicKey());
        exportPublic("keystore", original.getCertificate().getPublicKey());
        exportPublic("memory", memoryKey.getPublic());
        exportPublic("tls-profile", tls.getCertificate().getPublicKey());
        Log.i(TAG, "PROVISIONED");
    }

    private static void prepareTlsAlias() throws Exception {
        if (TestKey.store().containsAlias(TLS_ALIAS)) return;
        KeyPairGenerator generate = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore");
        long now = System.currentTimeMillis();
        // A second, TLS-only alias. Conscrypt asks the key provider to sign a
        // precomputed digest. Key use remains local, SIGN-only, P-256, non-exportable.
        generate.initialize(new KeyGenParameterSpec.Builder(TLS_ALIAS, KeyProperties.PURPOSE_SIGN)
            .setAlgorithmParameterSpec(CURVE)
            .setDigests(KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_NONE)
            .setCertificateNotBefore(new Date(now - 60_000))
            .setCertificateNotAfter(new Date(now + 86_400_000))
            .setUserAuthenticationRequired(false)
            .build());
        generate.generateKeyPair();
    }

    private static KeyStore.PrivateKeyEntry rawEntry() throws Exception {
        return (KeyStore.PrivateKeyEntry)TestKey.store().getEntry(TLS_ALIAS, null);
    }

    private static void diagnose(String name, PrivateKey privateKey, PublicKey publicKey) throws Exception {
        for (String scheme : new String[] {"SHA256withECDSA", "NONEwithECDSA"}) {
            try {
                byte[] input = scheme.startsWith("NONE") ? MessageDigest.getInstance("SHA-256").digest(CHALLENGE) : CHALLENGE;
                Signature signer = Signature.getInstance(scheme);
                signer.initSign(privateKey);
                signer.update(input);
                byte[] signature = signer.sign();
                Signature verifier = Signature.getInstance(scheme);
                verifier.initVerify(publicKey);
                verifier.update(input);
                Log.i(TAG, "SIGN " + name + " " + scheme + " verified=" + verifier.verify(signature));
            } catch (Exception fault) {
                Log.i(TAG, "SIGN " + name + " " + scheme + " failed=" + describe(fault));
            }
        }
    }

    private static void exportPublic(String name, PublicKey key) {
        Log.i(TAG, "SPKI " + name + " " + Base64.encodeToString(key.getEncoded(), Base64.NO_WRAP));
    }

    void runMatrix() throws Exception {
        X509Certificate root = certificate("root");
        X509Certificate server = certificate("server");
        KeyStore.PrivateKeyEntry original = TestKey.entry();
        KeyStore.PrivateKeyEntry tls = rawEntry();
        if (original == null || tls == null || memoryKey == null)
            throw new IllegalStateException("Fresh in-process provisioning required");
        var ksId = identity(original.getPrivateKey(), original.getCertificate().getPublicKey(), "client-keystore", root);
        var memId = identity(memoryKey.getPrivate(), memoryKey.getPublic(), "client-memory", root);
        var tlsId = identity(tls.getPrivateKey(), tls.getCertificate().getPublicKey(), "client-tls-profile", root);
        var unpairedId = identity(tls.getPrivateKey(), tls.getCertificate().getPublicKey(), "client-unpaired", root);

        // Index and fixed order are mirrored by Windows. All arms have the same
        // CA, EKU, version, pin-check callbacks, and transport.
        attempt("B-context-original", ksId, root, server, false, 0);
        attempt("B-direct-original", ksId, root, server, false, 1);
        attempt("A-context-memory", memId, root, server, false, 2);
        attempt("A-direct-memory", memId, root, server, false, 3);
        attempt("D-context-keystore-tls1", tlsId, root, server, false, 4);
        attempt("D-context-keystore-tls2", tlsId, root, server, false, 5);
        attempt("D-context-wrong-client", unpairedId, root, server, false, 6);
        attempt("D-context-wrong-server-pin", tlsId, root, server, true, 7);
        Log.i(TAG, "MATRIX_DONE count=8");
    }

    private Identity identity(PrivateKey key, PublicKey publicKey, String name, X509Certificate root) throws Exception {
        File staging = context.getExternalFilesDir(null);
        if (staging == null) throw new CertificateException("Test certificate staging directory unavailable");
        X509Certificate leaf;
        try (InputStream input = new FileInputStream(new File(staging, name + ".cer"))) {
            leaf = (X509Certificate)CertificateFactory.getInstance("X.509").generateCertificate(input);
        }
        leaf.checkValidity();
        leaf.verify(root.getPublicKey());
        if (!MessageDigest.isEqual(publicKey.getEncoded(), leaf.getPublicKey().getEncoded())
                || !leaf.getExtendedKeyUsage().contains("1.3.6.1.5.5.7.3.2")
                || !leaf.getKeyUsage()[0])
            throw new CertificateException("Client fixture does not match key or purpose");
        return new Identity(key, new X509Certificate[] {leaf, root});
    }

    private void attempt(String test, Identity identity, X509Certificate root, X509Certificate server,
            boolean wrongPin, int index) {
        if (cancelled) return;
        String phase = "configure";
        try {
            KeyStore anchors = KeyStore.getInstance(KeyStore.getDefaultType());
            anchors.load(null);
            anchors.setCertificateEntry("fixture-ca", root);
            TrustManagerFactory factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            factory.init(anchors);
            X509ExtendedTrustManager platform = null;
            for (TrustManager candidate : factory.getTrustManagers())
                if (candidate instanceof X509ExtendedTrustManager) platform = (X509ExtendedTrustManager)candidate;
            if (platform == null) throw new CertificateException("Missing platform extended trust manager");
            byte[] pin = MessageDigest.getInstance("SHA-256").digest(server.getEncoded());
            if (wrongPin) pin[0] ^= 1; // Deliberate negative fixture still uses all verification checks.
            SSLContext tls = SSLContext.getInstance("TLSv1.3");
            String provider = tls.getProvider().getName();
            if (!provider.equals("AndroidOpenSSL") && !provider.equals("Conscrypt"))
                throw new IllegalStateException("Conscrypt platform provider unavailable");
            tls.init(new KeyManager[] {new PinnedIdentity(identity, test)},
                new TrustManager[] {new PinnedTrust(platform, pin, test)}, null);

            phase = "connect";
            try (SSLSocket socket = (SSLSocket)tls.getSocketFactory().createSocket()) {
                register(socket);
                socket.connect(new InetSocketAddress("127.0.0.1", TlsFixture.Port + index), 4_000);
                SSLParameters parameters = socket.getSSLParameters();
                parameters.setProtocols(new String[] {"TLSv1.3"});
                parameters.setEndpointIdentificationAlgorithm("HTTPS");
                socket.setSSLParameters(parameters);
                SSLSockets.setUseSessionTickets(socket, false);
                socket.setSoTimeout(5_000);
                phase = "authenticate";
                socket.startHandshake();
                var session = socket.getSession();
                if (!session.getProtocol().equals("TLSv1.3") || !Arrays.asList(
                        "TLS_AES_128_GCM_SHA256", "TLS_AES_256_GCM_SHA384").contains(session.getCipherSuite()) || cancelled)
                    throw new SecurityException("TLS profile mismatch");
                phase = "marker";
                socket.getOutputStream().write(0x31);
                socket.getOutputStream().flush();
                if (socket.getInputStream().read() != 0x41 || cancelled)
                    throw new SecurityException("No authenticated fixture response");
                Log.i(TAG, "RESULT " + test + " PASS provider=" + provider + " suite=" + session.getCipherSuite());
            }
        } catch (Exception fault) {
            Log.i(TAG, "RESULT " + test + " FAIL phase=" + phase + " " + describe(fault));
        } finally {
            synchronized (this) { active = null; }
        }
    }

    private X509Certificate certificate(String name) throws Exception {
        try (InputStream input = context.getAssets().open("tls/" + name + ".cer")) {
            return (X509Certificate)CertificateFactory.getInstance("X.509").generateCertificate(input);
        }
    }

    static String describe(Throwable fault) {
        StringBuilder chain = new StringBuilder();
        for (int depth = 0; fault != null && depth < 6; depth++, fault = fault.getCause()) {
            String message = fault.getMessage() == null ? "" : fault.getMessage().replaceAll("0x[0-9a-fA-F]{6,}", "[address]")
                .replace('\n', ' ').replace('\r', ' ');
            if (depth != 0) chain.append(" <- ");
            chain.append(fault.getClass().getSimpleName()).append(": ").append(message);
        }
        return chain.toString();
    }

    private static final class Identity {
        final PrivateKey key;
        final X509Certificate[] chain;
        Identity(PrivateKey key, X509Certificate[] chain) { this.key = key; this.chain = chain; }
    }

    private static final class PinnedIdentity extends X509ExtendedKeyManager {
        private final Identity identity;
        private final String test;
        PinnedIdentity(Identity identity, String test) { this.identity = identity; this.test = test; }
        @Override public String[] getClientAliases(String type, Principal[] issuers) {
            return type != null && (type.equals("EC") || type.startsWith("EC_")) ? new String[] {"fixture"} : null;
        }
        @Override public String chooseClientAlias(String[] types, Principal[] issuers, Socket socket) {
            if (types != null) for (String type : types) if (getClientAliases(type, issuers) != null) {
                Log.i(TAG, "STAGE " + test + " client_alias_selected=true");
                return "fixture";
            }
            Log.i(TAG, "STAGE " + test + " client_alias_selected=false");
            return null;
        }
        @Override public String chooseEngineClientAlias(String[] types, Principal[] issuers, SSLEngine engine) {
            return chooseClientAlias(types, issuers, null);
        }
        @Override public X509Certificate[] getCertificateChain(String alias) {
            return "fixture".equals(alias) ? identity.chain.clone() : null;
        }
        @Override public PrivateKey getPrivateKey(String alias) {
            if (!"fixture".equals(alias)) return null;
            Log.i(TAG, "STAGE " + test + " platform_requested_key_handle=true");
            return identity.key;
        }
        @Override public String[] getServerAliases(String type, Principal[] issuers) { return null; }
        @Override public String chooseServerAlias(String type, Principal[] issuers, Socket socket) { return null; }
    }

    private static final class PinnedTrust extends X509ExtendedTrustManager {
        private final X509ExtendedTrustManager platform;
        private final byte[] pin;
        private final String test;
        PinnedTrust(X509ExtendedTrustManager platform, byte[] pin, String test) {
            this.platform = platform; this.pin = pin; this.test = test;
        }
        private void pinned(X509Certificate[] chain) throws CertificateException {
            try {
                X509Certificate leaf = chain[0];
                if (!leaf.getExtendedKeyUsage().contains("1.3.6.1.5.5.7.3.1")
                        || !leaf.getKeyUsage()[0] || !MessageDigest.isEqual(pin,
                            MessageDigest.getInstance("SHA-256").digest(leaf.getEncoded()))) {
                    Log.i(TAG, "STAGE " + test + " server_pin=DENIED");
                    throw new CertificateException("Pinned server identity mismatch");
                }
                Log.i(TAG, "STAGE " + test + " server_pin=VERIFIED");
            } catch (java.security.NoSuchAlgorithmException fault) {
                throw new CertificateException(fault);
            }
        }
        @Override public void checkServerTrusted(X509Certificate[] chain, String auth, Socket socket)
                throws CertificateException {
            platform.checkServerTrusted(chain, auth, socket);
            pinned(chain);
        }
        @Override public void checkServerTrusted(X509Certificate[] chain, String auth, SSLEngine engine)
                throws CertificateException {
            platform.checkServerTrusted(chain, auth, engine);
            pinned(chain);
        }
        @Override public void checkServerTrusted(X509Certificate[] chain, String auth) throws CertificateException {
            // Endpoint identification requires socket or engine context.
            throw new CertificateException("Endpoint validation context missing");
        }
        @Override public X509Certificate[] getAcceptedIssuers() { return platform.getAcceptedIssuers(); }
        @Override public void checkClientTrusted(X509Certificate[] c, String a) throws CertificateException {
            throw new CertificateException("Client-only TLS fixture");
        }
        @Override public void checkClientTrusted(X509Certificate[] c, String a, Socket s) throws CertificateException {
            checkClientTrusted(c, a);
        }
        @Override public void checkClientTrusted(X509Certificate[] c, String a, SSLEngine e) throws CertificateException {
            checkClientTrusted(c, a);
        }
    }
}

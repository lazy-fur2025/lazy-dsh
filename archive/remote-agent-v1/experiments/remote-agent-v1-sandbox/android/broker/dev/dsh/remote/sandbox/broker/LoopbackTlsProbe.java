package dev.dsh.remote.sandbox.broker;

import android.content.Context;
import android.net.ssl.SSLSockets;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.Principal;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.interfaces.ECPublicKey;
import java.util.List;
import javax.net.ssl.KeyManager;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509ExtendedKeyManager;

final class LoopbackTlsProbe {
    private static final List<String> SUITES = java.util.Arrays.asList("TLS_AES_128_GCM_SHA256", "TLS_AES_256_GCM_SHA384");
    private final Context context;
    private volatile boolean cancelled;
    private Socket connectedSocket;

    LoopbackTlsProbe(Context context) {
        this.context = context.getApplicationContext();
    }

    static boolean prepare() {
        return TlsFixture.Enabled;
    }

    String run() throws Exception {
        // A provisioned interoperability APK has a per-fixture verified server pin
        // and an ephemeral port allocated by the Windows TLS harness.
        X509Certificate root = read("tls/root.cer");
        X509Certificate server = read("tls/server.cer");
        TestKey.provision();
        KeyStore.PrivateKeyEntry pair = TestKey.entry();
        KeyStore trustedRoot = KeyStore.getInstance(KeyStore.getDefaultType());
        trustedRoot.load(null);
        trustedRoot.setCertificateEntry("sandbox-root", root);
        var trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        trust.init(trustedRoot);

        // For this experiment the Windows harness pins the Android self-signed
        // Keystore certificate out of band. The key itself never leaves the APK.
        var keys = new KeyManager[] { new FixtureKey(pair) };
        String observed = null;
        for (int i = 0; i < 2; i++) {
            SSLContext sslContext = SSLContext.getInstance("TLSv1.3");
            String provider = sslContext.getProvider().getName();
            if (!provider.equals("AndroidOpenSSL") && !provider.equals("Conscrypt"))
                throw new SecurityException("Expected Android platform Conscrypt");
            sslContext.init(keys, trust.getTrustManagers(), null);
            try (SSLSocket ssl = (SSLSocket)sslContext.getSocketFactory().createSocket()) {
                register(ssl);
                ssl.connect(new InetSocketAddress(InetAddress.getByAddress(new byte[] {127, 0, 0, 1}), TlsFixture.Port), 4_000);
                {
                    SSLParameters settings = ssl.getSSLParameters();
                    settings.setProtocols(new String[] {"TLSv1.3"});
                    settings.setEndpointIdentificationAlgorithm("HTTPS");
                    ssl.setSSLParameters(settings);
                    SSLSockets.setUseSessionTickets(ssl, false);
                    ssl.setSoTimeout(4_000);
                    ssl.startHandshake();
                    var session = ssl.getSession();
                    var peer = (X509Certificate)session.getPeerCertificates()[0];
                    if (!session.getProtocol().equals("TLSv1.3") || !SUITES.contains(session.getCipherSuite())
                            || !(peer.getPublicKey() instanceof ECPublicKey)
                            || ((ECPublicKey)peer.getPublicKey()).getParams().getCurve().getField().getFieldSize() != 256
                            || !MessageDigest.isEqual(peer.getEncoded(), server.getEncoded()) || cancelled)
                        throw new SecurityException("Test peer/profile was not accepted");
                    ssl.getOutputStream().write(0x31);
                    ssl.getOutputStream().flush();
                    if (ssl.getInputStream().read() != 0x41 || cancelled)
                        throw new SecurityException("Expected sandbox marker");
                    observed = provider + " " + session.getCipherSuite();
                }
            } finally {
                synchronized (this) { connectedSocket = null; }
            }
        }
        return "P3-A01 handshake_markers=2 profile=" + observed
            + " pending_independent_Windows_transcript=true";
    }

    synchronized void cancel() {
        cancelled = true;
        if (connectedSocket != null) {
            try { connectedSocket.close(); } catch (java.io.IOException ignored) {}
        }
    }

    private synchronized void register(Socket socket) {
        if (cancelled) throw new SecurityException("Native foreground session ended");
        connectedSocket = socket;
    }

    private X509Certificate read(String asset) throws Exception {
        try (InputStream input = context.getAssets().open(asset)) {
            return (X509Certificate)CertificateFactory.getInstance("X.509").generateCertificate(input);
        }
    }

    private static final class FixtureKey extends X509ExtendedKeyManager {
        private final KeyStore.PrivateKeyEntry entry;

        FixtureKey(KeyStore.PrivateKeyEntry entry) {
            this.entry = entry;
        }

        @Override public String[] getClientAliases(String keyType, Principal[] issuers) {
            return keyType != null && (keyType.equals("EC") || keyType.startsWith("EC_")) ? new String[] { "fixture" } : null;
        }

        @Override public String chooseClientAlias(String[] keyTypes, Principal[] issuers, Socket socket) {
            if (keyTypes != null) for (String keyType : keyTypes) if (getClientAliases(keyType, issuers) != null) {
                android.util.Log.i("RemoteSandbox", "P3-A01 client_alias_selected=true");
                return "fixture";
            }
            android.util.Log.i("RemoteSandbox", "P3-A01 client_alias_selected=false");
            return null;
        }

        @Override public String chooseEngineClientAlias(String[] keyTypes, Principal[] issuers, javax.net.ssl.SSLEngine engine) {
            return chooseClientAlias(keyTypes, issuers, null);
        }

        @Override public X509Certificate[] getCertificateChain(String alias) {
            if (!"fixture".equals(alias)) return null;
            return new X509Certificate[] { (X509Certificate)entry.getCertificate() };
        }

        @Override public PrivateKey getPrivateKey(String alias) {
            return "fixture".equals(alias) ? entry.getPrivateKey() : null;
        }

        @Override public String[] getServerAliases(String keyType, Principal[] issuers) { return null; }
        @Override public String chooseServerAlias(String keyType, Principal[] issuers, Socket socket) { return null; }
    }
}

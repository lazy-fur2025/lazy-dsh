using System.Net;
using System.Net.Security;
using System.Net.Sockets;
using System.Security.Authentication;
using System.Security.Cryptography;
using System.Security.Cryptography.X509Certificates;

namespace RemoteAgent.Sandbox;

internal enum TlsScenario { Valid, BadClient, BadServer, BadSan, NoClient }

internal sealed class TestCertificates : IDisposable
{
    private static readonly DateTimeOffset Created = DateTimeOffset.UtcNow;
    private readonly ECDsa rootKey = ECDsa.Create(ECCurve.NamedCurves.nistP256);
    internal X509Certificate2 Root { get; }
    internal X509Certificate2 Server { get; }
    internal X509Certificate2 Client { get; }
    internal X509Certificate2 OtherServer { get; }
    internal X509Certificate2 OtherClient { get; }
    internal X509Certificate2 WrongSan { get; }

    internal TestCertificates()
    {
        var ca = new CertificateRequest("CN=Remote Agent Sandbox Ephemeral CA", rootKey, HashAlgorithmName.SHA256);
        ca.CertificateExtensions.Add(new X509BasicConstraintsExtension(true, false, 0, true));
        ca.CertificateExtensions.Add(new X509KeyUsageExtension(X509KeyUsageFlags.KeyCertSign, true));
        Root = ca.CreateSelfSigned(Created.AddMinutes(-2), Created.AddHours(2));
        Server = Leaf("CN=Sandbox server", true, IPAddress.Loopback);
        Client = Leaf("CN=Sandbox client", false, null);
        OtherServer = Leaf("CN=Sandbox unpaired server", true, IPAddress.Loopback);
        OtherClient = Leaf("CN=Sandbox unpaired client", false, null);
        WrongSan = Leaf("CN=Sandbox incorrect SAN", true, IPAddress.Parse("127.0.0.2"));
    }

    private X509Certificate2 Leaf(string name, bool server, IPAddress? address)
    {
        using var key = ECDsa.Create(ECCurve.NamedCurves.nistP256);
        var request = new CertificateRequest(name, key, HashAlgorithmName.SHA256);
        request.CertificateExtensions.Add(new X509BasicConstraintsExtension(false, false, 0, true));
        request.CertificateExtensions.Add(new X509KeyUsageExtension(X509KeyUsageFlags.DigitalSignature, true));
        request.CertificateExtensions.Add(new X509EnhancedKeyUsageExtension(new OidCollection {
            new(server ? "1.3.6.1.5.5.7.3.1" : "1.3.6.1.5.5.7.3.2")
        }, true));
        if (address is not null)
        {
            var builder = new SubjectAlternativeNameBuilder();
            builder.AddIpAddress(address);
            request.CertificateExtensions.Add(builder.Build());
        }
        using X509Certificate2 issued = request.Create(Root, Created.AddMinutes(-1),
            Created.AddHours(1), RandomNumberGenerator.GetBytes(16));
        using X509Certificate2 withKey = issued.CopyWithPrivateKey(key);
        // Schannel cannot use the in-memory private key handle returned by
        // CopyWithPrivateKey. Import a temporary user-scope key with disposal
        // cleanup. Never install the certificate into a Windows certificate store.
        string password = Convert.ToHexString(RandomNumberGenerator.GetBytes(32));
        byte[] pfx = withKey.Export(X509ContentType.Pkcs12, password);
        try
        {
            return X509CertificateLoader.LoadPkcs12(pfx, password, X509KeyStorageFlags.UserKeySet);
        }
        finally
        {
            CryptographicOperations.ZeroMemory(pfx);
        }
    }

    internal bool ValidPeer(X509Certificate? presented, X509Certificate2 expected, bool server, SslPolicyErrors errors)
    {
        if (presented is null || (errors & SslPolicyErrors.RemoteCertificateNotAvailable) != 0
            || (server && (errors & SslPolicyErrors.RemoteCertificateNameMismatch) != 0))
            return false;

        using X509Certificate2 leaf = X509CertificateLoader.LoadCertificate(presented.GetRawCertData());
        using var key = leaf.GetECDsaPublicKey();
        if (key?.KeySize != 256 || !CryptographicOperations.FixedTimeEquals(
            leaf.GetCertHash(HashAlgorithmName.SHA256), expected.GetCertHash(HashAlgorithmName.SHA256)))
            return false;

        using var chain = new X509Chain();
        chain.ChainPolicy.TrustMode = X509ChainTrustMode.CustomRootTrust;
        chain.ChainPolicy.CustomTrustStore.Add(Root);
        chain.ChainPolicy.RevocationMode = X509RevocationMode.NoCheck; // Disposable fixture CA has no CRL.
        chain.ChainPolicy.DisableCertificateDownloads = true;
        chain.ChainPolicy.ApplicationPolicy.Add(new Oid(server ? "1.3.6.1.5.5.7.3.1" : "1.3.6.1.5.5.7.3.2"));
        return chain.Build(leaf);
    }

    public void Dispose()
    {
        Server.Dispose();
        Client.Dispose();
        OtherServer.Dispose();
        OtherClient.Dispose();
        WrongSan.Dispose();
        Root.Dispose();
        rootKey.Dispose();
    }
}

internal static class TlsLab
{
    private const byte Probe = 0x31;
    private const byte Reply = 0x41;

    private sealed record PairResult(bool ApplicationRoundTrip, string Server, string Client, bool ServerPeer,
        bool ClientPeer, bool ServerValidationReached, bool ClientValidationReached, bool ClientPresented,
        bool NameMismatch, HelloEvidence ClientHello, HelloEvidence ServerHello, bool OldGrantRejected, GrantReference? Grant);

    internal static string Success()
    {
        using var certs = new TestCertificates();
        var res = Run(certs, TlsScenario.Valid);
        CheckValid(res);
        return $"TLS 1.3 {res.Server}; both P-256 fixture certificates checked; one-byte marker round-trip; " +
            HelloSummary(res) + ".";
    }

    internal static string Rejected(TlsScenario scenario)
    {
        using var certs = new TestCertificates();
        var res = Run(certs, scenario);
        Verify.That(!res.ApplicationRoundTrip, "A certificate negative fixture exchanged application data");
        switch (scenario)
        {
            case TlsScenario.BadServer:
                Verify.That(res.ClientValidationReached && !res.ClientPeer && !res.NameMismatch, "Did not reach server pin validation");
                break;
            case TlsScenario.BadSan:
                Verify.That(res.ClientValidationReached && !res.ClientPeer && res.NameMismatch, "Did not observe explicit name mismatch");
                break;
            case TlsScenario.BadClient:
                Verify.That(res.ServerValidationReached && res.ClientPresented && !res.ServerPeer, "Did not validate unpaired client certificate");
                break;
            case TlsScenario.NoClient:
                Verify.That(res.ServerValidationReached && !res.ClientPresented && !res.ServerPeer, "Did not observe missing certificate at server");
                break;
            default:
                throw new InvalidOperationException("Expected an explicitly negative certificate fixture");
        }
        return $"Round-trip rejected; server checked={res.ServerValidationReached}, client checked={res.ClientValidationReached}, " +
            $"client cert present={res.ClientPresented}, name mismatch={res.NameMismatch}.";
    }

    internal static string Reconnection()
    {
        using var certs = new TestCertificates();
        var state = new AuthorizationHost(() => Environment.TickCount64);
        var first = Run(certs, TlsScenario.Valid, state);
        CheckValid(first);
        var second = Run(certs, TlsScenario.Valid, state, Verify.Present(first.Grant));
        CheckValid(second);
        Verify.That(second.OldGrantRejected && second.Grant?.Authorization != first.Grant?.Authorization,
            "New live connection accepted first reference");
        return $"Two independent TLS 1.3 handshakes, same pair; {HelloSummary(first)} on both; first grant rejected on second.";
    }

    private static string HelloSummary(PairResult result) =>
        $"observed hello count C={result.ClientHello.Count}/S={result.ServerHello.Count}; PSK=0; early-data=0";

    private static void CheckValid(PairResult res)
    {
        Verify.That(res.ApplicationRoundTrip && res.ServerPeer && res.ClientPeer,
            $"TLS mutual validation failed; server={res.Server}; client={res.Client}; server peer={res.ServerPeer}; client peer={res.ClientPeer}");
        Verify.That(res.Server == res.Client && res.Server is "TLS_AES_128_GCM_SHA256" or "TLS_AES_256_GCM_SHA384",
            "Unexpected negotiated cipher suite");
        Verify.That(res.ClientHello.Count > 0 && res.ServerHello.Count > 0, "Observed hello evidence absent");
        Verify.That(!res.ClientHello.Psk && !res.ServerHello.Psk && !res.ClientHello.Early && !res.ServerHello.Early,
            "Unexpected resumption or early data in observed hello");
    }

    private static PairResult Run(TestCertificates certs, TlsScenario scenario,
        AuthorizationHost? host = null, GrantReference? stale = null) =>
        RoundTrip(certs, scenario, host, stale).GetAwaiter().GetResult();

    private static async Task<PairResult> RoundTrip(TestCertificates certs, TlsScenario scenario,
        AuthorizationHost? host, GrantReference? stale)
    {
        using var limit = new CancellationTokenSource(TimeSpan.FromSeconds(8));
        CancellationToken token = limit.Token;
        using var listener = new TcpListener(IPAddress.Loopback, 0);
        listener.Start(1);
        Task<TcpClient> accepting = listener.AcceptTcpClientAsync(token).AsTask();
        using var client = new TcpClient(AddressFamily.InterNetwork);
        await client.ConnectAsync(IPAddress.Loopback, ((IPEndPoint)listener.LocalEndpoint).Port, token);
        using TcpClient server = await accepting;
        listener.Stop();
        using var clientWire = new ObservedStream(client.GetStream());
        using var serverWire = new ObservedStream(server.GetStream());

        bool serverPeer = false, clientPeer = false, serverReceived = false, clientReceived = false, oldRejected = false;
        bool serverValidationReached = false, clientValidationReached = false, clientPresented = false, nameMismatch = false;
        string serverSummary = "not finished", clientSummary = "not finished";
        GrantReference? grant = null;
        X509Certificate2 presentedServer = scenario switch
        {
            TlsScenario.BadServer => certs.OtherServer,
            TlsScenario.BadSan => certs.WrongSan,
            _ => certs.Server
        };

        using var serverTls = new SslStream(serverWire, true, (_, presented, _, errors) =>
        {
            serverValidationReached = true;
            clientPresented = presented is not null;
            serverPeer = certs.ValidPeer(presented, certs.Client, false, errors);
            return serverPeer;
        });
        using var clientTls = new SslStream(clientWire, true, (_, presented, _, errors) =>
        {
            clientValidationReached = true;
            nameMismatch = (errors & SslPolicyErrors.RemoteCertificateNameMismatch) != 0;
            X509Certificate2 expectedServer = scenario == TlsScenario.BadSan ? certs.WrongSan : certs.Server;
            clientPeer = certs.ValidPeer(presented, expectedServer, true, errors);
            return clientPeer;
        });
        var serverOptions = new SslServerAuthenticationOptions
        {
            ServerCertificate = presentedServer,
            ClientCertificateRequired = true,
            EnabledSslProtocols = SslProtocols.Tls13,
            AllowTlsResume = false,
            CertificateRevocationCheckMode = X509RevocationMode.NoCheck,
        };
        var clientOptions = new SslClientAuthenticationOptions
        {
            TargetHost = "127.0.0.1",
            EnabledSslProtocols = SslProtocols.Tls13,
            AllowTlsResume = false,
            CertificateRevocationCheckMode = X509RevocationMode.NoCheck,
            ClientCertificates = scenario switch
            {
                TlsScenario.NoClient => [],
                TlsScenario.BadClient => [certs.OtherClient],
                _ => [certs.Client]
            },
        };

        async Task Serve()
        {
            LabConnection? connection = null;
            try
            {
                await serverTls.AuthenticateAsServerAsync(serverOptions, token);
                if (!serverPeer || serverTls.RemoteCertificate is null || !ValidProfile(serverTls))
                    throw new AuthenticationException("Server peer/profile rejected.");
                serverSummary = serverTls.NegotiatedCipherSuite.ToString();

                var request = new byte[1];
                await serverTls.ReadExactlyAsync(request, token);
                if (request[0] != Probe)
                    throw new InvalidDataException("Unexpected synthetic TLS marker.");
                serverReceived = true;
                if (host is not null)
                {
                    connection = host.Open("paired-TLS-fixture");
                    if (stale is not null)
                        oldRejected = !host.Activate(connection, stale);
                    grant = LabTests.Issue(host, connection);
                    Verify.That(host.Activate(connection, grant), "Current fixture grant could not activate");
                }
                await serverTls.WriteAsync(new byte[] { Reply }, token);
            }
            catch (Exception e) when (e is AuthenticationException or IOException or OperationCanceledException)
            {
                serverSummary = Describe(e);
            }
            finally
            {
                if (connection is not null)
                    host!.Disconnect(connection);
                server.Close();
            }
        }

        async Task ProbeClient()
        {
            try
            {
                await clientTls.AuthenticateAsClientAsync(clientOptions, token);
                if (!clientPeer || clientTls.RemoteCertificate is null || !ValidProfile(clientTls))
                    throw new AuthenticationException("Client peer/profile rejected.");
                clientSummary = clientTls.NegotiatedCipherSuite.ToString();
                await clientTls.WriteAsync(new byte[] { Probe }, token);
                var reply = new byte[1];
                await clientTls.ReadExactlyAsync(reply, token);
                clientReceived = reply[0] == Reply;
            }
            catch (Exception e) when (e is AuthenticationException or IOException or OperationCanceledException)
            {
                clientSummary = Describe(e);
            }
            finally
            {
                client.Close();
            }
        }

        await Task.WhenAll(Serve(), ProbeClient());
        return new PairResult(serverReceived && clientReceived, serverSummary, clientSummary, serverPeer, clientPeer,
            serverValidationReached, clientValidationReached, clientPresented, nameMismatch,
            HelloEvidence.Observe(clientWire.Sent), HelloEvidence.Observe(serverWire.Sent), oldRejected, grant);
    }

    private static bool ValidProfile(SslStream ssl) =>
        ssl.SslProtocol == SslProtocols.Tls13 && ssl.NegotiatedCipherSuite is
            TlsCipherSuite.TLS_AES_128_GCM_SHA256 or TlsCipherSuite.TLS_AES_256_GCM_SHA384;

    private static string Describe(Exception e) =>
        $"{e.GetType().Name} ({e.Message}{(e.InnerException is null ? "" : "; " + e.InnerException.Message)})";
}

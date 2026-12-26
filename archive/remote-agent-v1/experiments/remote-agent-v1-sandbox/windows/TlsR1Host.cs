using System.Net;
using System.Net.Security;
using System.Net.Sockets;
using System.Security.Authentication;
using System.Security.Cryptography;
using System.Security.Cryptography.X509Certificates;
using System.Text.Json;

namespace RemoteAgent.Sandbox;

internal static class TlsR1Host
{
    private sealed record Arm(string Id, string Key, bool Direct, bool WrongClient = false, bool WrongServer = false);
    private static readonly Arm[] Arms = [
        new("B-context-original", "keystore", false),
        new("B-direct-original", "keystore", true),
        new("A-context-memory", "memory", false),
        new("A-direct-memory", "memory", true),
        new("D-context-keystore-tls1", "tls-profile", false),
        new("D-context-keystore-tls2", "tls-profile", false),
        new("D-context-wrong-client", "tls-profile", false, WrongClient: true),
        new("D-context-wrong-server-pin", "tls-profile", false, WrongServer: true)
    ];

    internal static async Task<int> Run(string dir)
    {
        using var certs = new TestCertificates();
        using var block = LoopbackBlock.Create(Arms.Length);
        using var running = new CancellationTokenSource(TimeSpan.FromMinutes(4));
        File.WriteAllBytes(Path.Combine(dir, "root.cer"), certs.Root.RawData);
        File.WriteAllBytes(Path.Combine(dir, "server.cer"), certs.Server.RawData);
        File.WriteAllText(Path.Combine(dir, "port.txt"), block.BasePort.ToString());
        Console.WriteLine("R1 matrix ready on private loopback.");
        while (!File.Exists(Path.Combine(dir, "public-keys-ready")))
            await Task.Delay(100, running.Token);
        var issued = DateTimeOffset.UtcNow;
        using var original = Issue(certs.Root, dir, "keystore", issued);
        using var memory = Issue(certs.Root, dir, "memory", issued);
        using var tlsProfile = Issue(certs.Root, dir, "tls-profile", issued);
        using var unpaired = Issue(certs.Root, dir, "tls-profile", issued);
        var expected = new Dictionary<string, X509Certificate2> {
            ["keystore"] = original, ["memory"] = memory, ["tls-profile"] = tlsProfile
        };
        foreach (var item in expected)
            File.WriteAllBytes(Path.Combine(dir, $"client-{item.Key}.cer"), item.Value.RawData);
        File.WriteAllBytes(Path.Combine(dir, "client-unpaired.cer"), unpaired.RawData);
        File.WriteAllText(Path.Combine(dir, "client-certs-ready"), "");
        var host = new AuthorizationHost(() => Environment.TickCount64);
        var offline = SslStreamCertificateContext.Create(certs.Server, [certs.Root], offline: true);
        GrantReference? prior = null;
        LabConnection? priorConnection = null;
        var results = new List<object>();

        for (int i = 0; i < Arms.Length; i++)
        {
            var arm = Arms[i];
            var stage = "accept";
            var certificateObserved = false;
            bool validationReached = false, pinMatched = false, chainOk = false, suiteAllowed = false;
            bool marker = false, oldRejected = false, priorClosed = false;
            string? suite = null;
            var errors = new List<string>();
            LabConnection? active = null;
            GrantReference? current = null;
            R1Wire? wire = null;
            try
            {
                using TcpClient peer = await block.Listeners[i].AcceptTcpClientAsync(running.Token);
                using var step = CancellationTokenSource.CreateLinkedTokenSource(running.Token);
                step.CancelAfter(TimeSpan.FromSeconds(10));
                using var observe = new R1Wire(peer.GetStream());
                wire = observe;
                using var ssl = new SslStream(observe, true, (_, presented, _, _) =>
                {
                    validationReached = true;
                    certificateObserved = presented is not null;
                    if (presented is null) return false;
                    using var leaf = X509CertificateLoader.LoadCertificate(presented.GetRawCertData());
                    using var clientKey = leaf.GetECDsaPublicKey();
                    pinMatched = CryptographicOperations.FixedTimeEquals(
                        leaf.GetCertHash(HashAlgorithmName.SHA256), expected[arm.Key].GetCertHash(HashAlgorithmName.SHA256));
                    chainOk = ValidateClient(leaf, certs.Root, clientKey);
                    return pinMatched && chainOk;
                });
                var options = new SslServerAuthenticationOptions
                {
                    ClientCertificateRequired = true,
                    EnabledSslProtocols = SslProtocols.Tls13,
                    AllowTlsResume = false,
                    CertificateRevocationCheckMode = X509RevocationMode.NoCheck
                };
                if (arm.Direct)
                    options.ServerCertificate = certs.Server;
                else
                    options.ServerCertificateContext = offline;
                stage = "authenticate";
                await ssl.AuthenticateAsServerAsync(options, step.Token);
                suite = ssl.NegotiatedCipherSuite.ToString();
                suiteAllowed = ssl.SslProtocol == SslProtocols.Tls13 && ssl.NegotiatedCipherSuite is
                    TlsCipherSuite.TLS_AES_128_GCM_SHA256 or TlsCipherSuite.TLS_AES_256_GCM_SHA384;
                if (!validationReached || !certificateObserved || !pinMatched || !chainOk || !suiteAllowed)
                    throw new AuthenticationException("Required TLS identity/profile unavailable");
                stage = "marker";
                var request = new byte[1];
                await ssl.ReadExactlyAsync(request, step.Token);
                if (request[0] != 0x31 || arm.WrongClient || arm.WrongServer)
                    throw new InvalidDataException("Unexpected fixture marker");
                active = host.Open("pinned-r1-client");
                current = LabTests.Issue(host, active);
                if (arm.Id == "D-context-keystore-tls2" && prior is not null && priorConnection is not null)
                {
                    priorClosed = host.Status(priorConnection) == GrantState.Disconnected;
                    oldRejected = !host.Activate(active, prior) && !host.Activate(priorConnection, prior);
                }
                Verify.That(host.Activate(active, current), "Current connection authorization");
                await ssl.WriteAsync(new byte[] { 0x41 }, step.Token);
                marker = true;
                stage = "complete";
            }
            catch (Exception fault) when (fault is IOException or AuthenticationException or OperationCanceledException)
            {
                for (Exception? next = fault; next is not null && errors.Count < 6; next = next.InnerException)
                    errors.Add($"{next.GetType().Name}: {next.Message}");
            }
            finally
            {
                if (active is not null) host.Disconnect(active);
            }
            if (arm.Id == "D-context-keystore-tls1")
            {
                prior = current;
                priorConnection = active;
            }
            var fromClient = R1RecordSummary.Inspect(wire?.Received ?? []);
            var fromServer = R1RecordSummary.Inspect(wire?.Sent ?? []);
            string status = marker && fromClient.CleanHello && fromServer.CleanHello ? "PASS" : "FAIL";
            if (arm.WrongClient && !marker && validationReached && certificateObserved && chainOk && !pinMatched)
                status = "EXPECTED_REJECTION";
            // The Android side attests the deliberately wrong server pin. The runner
            // only considers this stage sufficient if that side actually reached it.
            if (arm.WrongServer && !marker)
                status = "CHECK_ANDROID_REJECTION";
            if (arm.Id == "D-context-keystore-tls2" && (!priorClosed || !oldRejected))
                status = "FAIL";
            results.Add(new { arm.Id, arm.Key, Context = arm.Direct ? "direct" : "offline",
                Stage = stage, CertificateObserved = certificateObserved, ValidationReached = validationReached,
                ChainVerified = chainOk, PinMatched = pinMatched, Suite = suite,
                Protocol = suiteAllowed ? "TLS 1.3" : null, ResumptionAllowed = false, Marker = marker,
                PriorDisconnected = priorClosed, OldGrantRejected = oldRejected,
                Client = fromClient, Server = fromServer, Exceptions = errors, Status = status });
            Console.WriteLine($"{arm.Id}: {status} stage={stage} verified={chainOk && pinMatched}");
        }

        using var output = new FileStream(Path.Combine(dir, "windows-matrix.json"), FileMode.CreateNew);
        JsonSerializer.Serialize(output, new { Environment = ".NET Schannel; 127.0.0.1 only",
            Transport = "adb-reverse-loopback", Results = results },
            new JsonSerializerOptions { WriteIndented = true });
        return 0; // Diagnostic process finished. Individual pass/fail is recorded per arm.
    }

    private static X509Certificate2 Issue(X509Certificate2 ca, string path, string type, DateTimeOffset now)
    {
        byte[] spki = File.ReadAllBytes(Path.Combine(path, $"public-{type}.spki"));
        using var ec = ECDsa.Create();
        ec.ImportSubjectPublicKeyInfo(spki, out int read);
        if (read != spki.Length || ec.ExportParameters(false).Curve.Oid.Value != "1.2.840.10045.3.1.7")
            throw new InvalidDataException("Only a P-256 fixture public key is accepted");
        var key = PublicKey.CreateFromSubjectPublicKeyInfo(spki, out _);
        var request = new CertificateRequest(new X500DistinguishedName("CN=Sandbox R1 client"), key, HashAlgorithmName.SHA256);
        request.CertificateExtensions.Add(new X509BasicConstraintsExtension(false, false, 0, true));
        request.CertificateExtensions.Add(new X509KeyUsageExtension(X509KeyUsageFlags.DigitalSignature, true));
        request.CertificateExtensions.Add(new X509EnhancedKeyUsageExtension(new OidCollection {
            new("1.3.6.1.5.5.7.3.2") }, true));
        return request.Create(ca, now.AddMinutes(-1), now.AddMinutes(20), RandomNumberGenerator.GetBytes(16));
    }

    private static bool ValidateClient(X509Certificate2 leaf, X509Certificate2 root, ECDsa? clientKey)
    {
        if (clientKey?.ExportParameters(false).Curve.Oid.Value != "1.2.840.10045.3.1.7")
            return false;
        var usage = leaf.Extensions.OfType<X509KeyUsageExtension>().SingleOrDefault();
        var enhanced = leaf.Extensions.OfType<X509EnhancedKeyUsageExtension>().SingleOrDefault();
        if (usage is null || !usage.KeyUsages.HasFlag(X509KeyUsageFlags.DigitalSignature) ||
            enhanced is null || !enhanced.EnhancedKeyUsages.Cast<Oid>().Any(x => x.Value == "1.3.6.1.5.5.7.3.2"))
            return false;
        using var chain = new X509Chain();
        chain.ChainPolicy.TrustMode = X509ChainTrustMode.CustomRootTrust;
        chain.ChainPolicy.CustomTrustStore.Add(root);
        chain.ChainPolicy.DisableCertificateDownloads = true;
        chain.ChainPolicy.RevocationMode = X509RevocationMode.NoCheck; // Disposable CA has no publishing endpoints.
        chain.ChainPolicy.ApplicationPolicy.Add(new Oid("1.3.6.1.5.5.7.3.2"));
        return chain.Build(leaf);
    }

    private sealed class LoopbackBlock(List<TcpListener> sockets, int basePort) : IDisposable
    {
        internal List<TcpListener> Listeners { get; } = sockets;
        internal int BasePort { get; } = basePort;
        internal static LoopbackBlock Create(int count)
        {
            for (int attempt = 0; attempt < 32; attempt++)
            {
                var started = new List<TcpListener>();
                int first = RandomNumberGenerator.GetInt32(49152, 65536 - count);
                try
                {
                    for (int i = 0; i < count; i++)
                    {
                        var listener = new TcpListener(IPAddress.Loopback, first + i);
                        started.Add(listener);
                        listener.Start(1);
                    }
                    return new LoopbackBlock(started, first);
                }
                catch (SocketException)
                {
                    foreach (var listener in started) listener.Stop();
                }
            }
            throw new IOException("Cannot allocate private loopback ports.");
        }
        public void Dispose()
        {
            foreach (var socket in Listeners) socket.Stop();
        }
    }
}

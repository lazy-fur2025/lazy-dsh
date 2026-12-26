using System.Net;
using System.Net.Security;
using System.Net.Sockets;
using System.Security.Authentication;
using System.Security.Cryptography;
using System.Security.Cryptography.X509Certificates;
using System.Text.Json;

namespace RemoteAgent.Sandbox;

internal static class AndroidInterop
{
    // Explicit opt-in fixture. Callers must put the certificate exported from the
    // unprivileged Broker UI in a private scratch directory. It is public data.
    internal static async Task<int> Run(string scratch, string clientDer)
    {
        Directory.CreateDirectory(scratch);
        using var clientCert = X509CertificateLoader.LoadCertificateFromFile(clientDer);
        using var clientPublicKey = clientCert.GetECDsaPublicKey();
        if (clientPublicKey?.KeySize != 256 ||
            DateTime.Now < clientCert.NotBefore || DateTime.Now >= clientCert.NotAfter)
            throw new InvalidDataException("Expected a current P-256 Broker fixture certificate.");

        using var certs = new TestCertificates();
        using var listener = new TcpListener(IPAddress.Loopback, 0);
        listener.Start(1);
        int port = ((IPEndPoint)listener.LocalEndpoint).Port;
        if (port < 49152)
            throw new InvalidOperationException("Expected an ephemeral Windows test port.");

        File.WriteAllBytes(Path.Combine(scratch, "root.cer"), certs.Root.RawData);
        File.WriteAllBytes(Path.Combine(scratch, "server.cer"), certs.Server.RawData);
        File.WriteAllText(Path.Combine(scratch, "port.txt"), port.ToString());
        Console.WriteLine($"Android TLS fixture ready on loopback only; port={port}.");
        var rows = new List<object>();
        using var running = new CancellationTokenSource(TimeSpan.FromMinutes(4));
        bool passed = false;
        bool verified = false;
        bool validationReached = false;
        bool peerCertificatePresent = false;
        HelloEvidence? failedPeerHello = null;
        HelloEvidence? failedHostHello = null;
        string stage = "accept";
        try
        {
            for (int i = 0; i < 2; i++)
            {
                stage = "accept";
                using TcpClient client = await listener.AcceptTcpClientAsync(running.Token);
                stage = "TLS handshake";
                byte[] pin = clientCert.GetCertHash(HashAlgorithmName.SHA256);
                verified = false;
                validationReached = false;
                peerCertificatePresent = false;
                using var observed = new CapturingPeer(client.GetStream());
                using var tls = new SslStream(observed, true, (_, presented, _, _) =>
                {
                    validationReached = true;
                    peerCertificatePresent = presented is not null;
                    if (presented is null)
                        return false;
                    using var peer = X509CertificateLoader.LoadCertificate(presented.GetRawCertData());
                    using var key = peer.GetECDsaPublicKey();
                    verified = key?.KeySize == 256 && DateTime.Now >= peer.NotBefore && DateTime.Now < peer.NotAfter
                        && CryptographicOperations.FixedTimeEquals(pin, peer.GetCertHash(HashAlgorithmName.SHA256));
                    return verified;
                });
                var options = new SslServerAuthenticationOptions
                {
                    ClientCertificateRequired = true,
                    EnabledSslProtocols = SslProtocols.Tls13,
                    AllowTlsResume = false,
                    CertificateRevocationCheckMode = X509RevocationMode.NoCheck,
                    ServerCertificateContext = SslStreamCertificateContext.Create(certs.Server, [certs.Root], offline: true),
                };
                using var step = CancellationTokenSource.CreateLinkedTokenSource(running.Token);
                step.CancelAfter(TimeSpan.FromSeconds(10));
                try { await tls.AuthenticateAsServerAsync(options, step.Token); }
                catch
                {
                    failedPeerHello = HelloEvidence.Observe(observed.Received);
                    failedHostHello = HelloEvidence.Observe(observed.Sent);
                    throw;
                }
                if (!verified || tls.RemoteCertificate is null || tls.SslProtocol != SslProtocols.Tls13 ||
                    tls.NegotiatedCipherSuite is not (TlsCipherSuite.TLS_AES_128_GCM_SHA256 or TlsCipherSuite.TLS_AES_256_GCM_SHA384))
                    throw new AuthenticationException("Android fixture did not present the pinned identity/profile.");

                stage = "application marker";
                byte[] marker = new byte[1];
                await tls.ReadExactlyAsync(marker, step.Token);
                if (marker[0] != 0x31)
                    throw new InvalidDataException("Expected only the fixed sandbox marker.");

                var clientHello = HelloEvidence.Observe(observed.Received);
                var serverHello = HelloEvidence.Observe(observed.Sent);
                if (clientHello.Count < 1 || serverHello.Count < 1 || clientHello.Psk || serverHello.Psk ||
                    clientHello.Early || serverHello.Early)
                    throw new InvalidDataException("Fresh TLS hello evidence missing for Android fixture.");

                await tls.WriteAsync(new byte[] { 0x41 }, step.Token);
                rows.Add(new { Attempt = i + 1, PinnedBroker = verified, Suite = tls.NegotiatedCipherSuite.ToString(),
                    ClientHello = clientHello, ServerHello = serverHello });
            }
            passed = true;
        }
        catch (Exception fault) when (fault is AuthenticationException or IOException or OperationCanceledException)
        {
            rows.Add(new { Stage = stage, Error = fault.GetType().Name, Detail = fault.Message,
                ValidationReached = validationReached, ClientCertificatePresent = peerCertificatePresent, PinnedBroker = verified,
                ClientHello = failedPeerHello, ServerHello = failedHostHello });
        }
        File.WriteAllText(Path.Combine(scratch, "android-interop.json"),
            JsonSerializer.Serialize(new { Id = "P3-A01", Passed = passed, Attempts = rows },
                new JsonSerializerOptions { WriteIndented = true }) + "\n");
        return passed ? 0 : 1;
    }

    private sealed class CapturingPeer(Stream peer) : Stream
    {
        private const int MaxBytes = 96 * 1024;
        private readonly MemoryStream received = new();
        private readonly MemoryStream sent = new();
        internal byte[] Received => received.ToArray();
        internal byte[] Sent => sent.ToArray();
        private static void Append(MemoryStream stream, ReadOnlySpan<byte> bytes)
        {
            int length = Math.Min(bytes.Length, MaxBytes - (int)stream.Length);
            if (length > 0) stream.Write(bytes[..length]);
        }

        public override bool CanRead => peer.CanRead;
        public override bool CanWrite => peer.CanWrite;
        public override bool CanSeek => false;
        public override long Length => throw new NotSupportedException();
        public override long Position { get => throw new NotSupportedException(); set => throw new NotSupportedException(); }
        public override void Flush() => peer.Flush();
        public override Task FlushAsync(CancellationToken token) => peer.FlushAsync(token);
        public override long Seek(long offset, SeekOrigin origin) => throw new NotSupportedException();
        public override void SetLength(long value) => throw new NotSupportedException();

        public override int Read(byte[] buffer, int offset, int count)
        {
            int length = peer.Read(buffer, offset, count);
            Append(received, buffer.AsSpan(offset, length));
            return length;
        }

        public override async ValueTask<int> ReadAsync(Memory<byte> buffer, CancellationToken token = default)
        {
            int length = await peer.ReadAsync(buffer, token);
            Append(received, buffer.Span[..length]);
            return length;
        }

        public override void Write(byte[] buffer, int offset, int count)
        {
            peer.Write(buffer, offset, count);
            Append(sent, buffer.AsSpan(offset, count));
        }

        public override async ValueTask WriteAsync(ReadOnlyMemory<byte> buffer, CancellationToken token = default)
        {
            await peer.WriteAsync(buffer, token);
            Append(sent, buffer.Span);
        }

        protected override void Dispose(bool disposing)
        {
            if (disposing) { received.Dispose(); sent.Dispose(); }
            base.Dispose(disposing);
        }
    }
}

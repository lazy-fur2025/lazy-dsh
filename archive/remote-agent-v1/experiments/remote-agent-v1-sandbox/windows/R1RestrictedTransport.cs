using System.Net;
using System.Net.Sockets;

namespace RemoteAgent.Sandbox;

internal static class R1RestrictedTransport
{
    // Used only by the independent no-ADB-reverse control. The emulator's isolated
    // QEMU adapter has a single static guestfwd rule for this loopback listener.
    internal static async Task<int> Run(string directory)
    {
        using var listener = new TcpListener(IPAddress.Loopback, 0);
        listener.Start(1);
        int port = ((IPEndPoint)listener.LocalEndpoint).Port;
        File.WriteAllText(Path.Combine(directory, "port.txt"), port.ToString());
        using var limit = new CancellationTokenSource(TimeSpan.FromMinutes(3));
        int completed = 0;
        string? reason = null;
        try
        {
            using TcpClient peer = await listener.AcceptTcpClientAsync(limit.Token);
            var wire = peer.GetStream();
            var bytes = new byte[32 * 1024];
            for (byte expected = 0x31; expected <= 0x33; expected++)
            {
                await wire.ReadExactlyAsync(bytes, limit.Token);
                if (Array.Exists(bytes, b => b != expected))
                    throw new InvalidDataException("Synthetic block failed verification");
                await wire.WriteAsync(bytes, limit.Token);
                completed++;
            }
        }
        catch (Exception fault) when (fault is IOException or OperationCanceledException)
        {
            reason = fault.GetType().Name;
        }

        using var file = new FileStream(Path.Combine(directory, "restricted-transport.json"), FileMode.CreateNew);
        System.Text.Json.JsonSerializer.Serialize(file, new { Id = "C-restricted-guestfwd", ExpectedBlocks = 3,
            ActualBlocks = completed, BytesPerBlock = 32 * 1024, Result = completed == 3 ? "PASS" : "FAIL", Reason = reason },
            new System.Text.Json.JsonSerializerOptions { WriteIndented = true });
        return completed == 3 ? 0 : 1;
    }
}

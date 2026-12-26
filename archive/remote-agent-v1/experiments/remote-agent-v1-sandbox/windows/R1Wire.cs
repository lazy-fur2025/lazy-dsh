using System.Buffers.Binary;

namespace RemoteAgent.Sandbox;

internal sealed record R1RecordSummary(HelloEvidence Hello, bool CleanHello, string[] RecordTypes,
    string[] VisibleAlerts, bool EncryptedRecords, bool Truncated)
{
    internal static R1RecordSummary Inspect(byte[] wire)
    {
        var types = new List<string>();
        var alerts = new List<string>();
        bool encrypted = false, truncated = false;
        var hello = HelloEvidence.Observe(wire);
        ReadOnlySpan<byte> pending = wire;
        while (pending.Length >= 5)
        {
            byte type = pending[0];
            int length = BinaryPrimitives.ReadUInt16BigEndian(pending.Slice(3, 2));
            if (type is < 20 or > 24 || pending[1] != 3)
            {
                types.Add("unrecognized_trailing_bytes");
                truncated = true;
                break;
            }
            if (pending.Length < length + 5)
            {
                truncated = true;
                break;
            }
            types.Add(type switch
            {
                20 => "change_cipher_spec",
                21 => "alert",
                22 => "handshake",
                23 => "application_data_outer",
                _ => $"type_{type}"
            });
            if (type == 21 && length == 2)
                alerts.Add($"level={pending[5]},description={pending[6]}");
            encrypted |= type == 23;
            pending = pending[(5 + length)..];
        }
        return new R1RecordSummary(hello, hello.Count > 0 && !hello.Psk && !hello.Early,
            types.ToArray(), alerts.ToArray(), encrypted, truncated || !pending.IsEmpty);
    }
}

internal sealed class R1Wire(Stream peer) : Stream
{
    private const int Cap = 96 * 1024;
    private readonly MemoryStream received = new();
    private readonly MemoryStream sent = new();
    internal byte[] Received => received.ToArray();
    internal byte[] Sent => sent.ToArray();

    private static void Observe(MemoryStream buffer, ReadOnlySpan<byte> bytes)
    {
        int usable = Math.Min(bytes.Length, Cap - (int)buffer.Length);
        if (usable > 0) buffer.Write(bytes[..usable]);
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
        Observe(received, buffer.AsSpan(offset, length));
        return length;
    }

    public override async ValueTask<int> ReadAsync(Memory<byte> buffer, CancellationToken token = default)
    {
        int length = await peer.ReadAsync(buffer, token);
        Observe(received, buffer.Span[..length]);
        return length;
    }

    public override void Write(byte[] buffer, int offset, int count)
    {
        peer.Write(buffer, offset, count);
        Observe(sent, buffer.AsSpan(offset, count));
    }

    public override async ValueTask WriteAsync(ReadOnlyMemory<byte> buffer, CancellationToken token = default)
    {
        await peer.WriteAsync(buffer, token);
        Observe(sent, buffer.Span);
    }

    // ToArray remains available for record summarization after the stream closes.
    protected override void Dispose(bool disposing)
    {
        if (disposing)
        {
            received.Dispose();
            sent.Dispose();
        }
        base.Dispose(disposing);
    }
}

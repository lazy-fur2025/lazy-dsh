using System.Buffers.Binary;

namespace RemoteAgent.Sandbox;

internal sealed class ObservedStream(Stream inner) : Stream
{
    private const int CaptureLimit = 96 * 1024;
    private readonly MemoryStream captured = new();
    internal byte[] Sent => captured.ToArray();

    private void Observe(ReadOnlySpan<byte> data)
    {
        int length = Math.Min(data.Length, CaptureLimit - (int)captured.Length);
        if (length > 0)
            captured.Write(data[..length]);
    }

    public override bool CanRead => inner.CanRead;
    public override bool CanSeek => false;
    public override bool CanWrite => inner.CanWrite;
    public override long Length => throw new NotSupportedException();
    public override long Position { get => throw new NotSupportedException(); set => throw new NotSupportedException(); }
    public override void Flush() => inner.Flush();
    public override Task FlushAsync(CancellationToken token) => inner.FlushAsync(token);
    public override int Read(byte[] buffer, int offset, int count) => inner.Read(buffer, offset, count);
    public override ValueTask<int> ReadAsync(Memory<byte> buffer, CancellationToken token = default) =>
        inner.ReadAsync(buffer, token);
    public override long Seek(long offset, SeekOrigin origin) => throw new NotSupportedException();
    public override void SetLength(long value) => throw new NotSupportedException();

    public override void Write(byte[] buffer, int offset, int count)
    {
        inner.Write(buffer, offset, count);
        Observe(buffer.AsSpan(offset, count));
    }

    public override async ValueTask WriteAsync(ReadOnlyMemory<byte> buffer, CancellationToken token = default)
    {
        await inner.WriteAsync(buffer, token);
        Observe(buffer.Span);
    }

    protected override void Dispose(bool disposing)
    {
        if (disposing)
            captured.Dispose();
        base.Dispose(disposing);
    }
}

internal sealed record HelloEvidence(int Count, bool Psk, bool Early)
{
    internal static HelloEvidence Observe(byte[] wire)
    {
        // Read only the public hello message metadata from this fixture's own
        // observed stream. Do not save packet captures or certificate bytes.
        using var handshake = new MemoryStream();
        ReadOnlySpan<byte> records = wire;
        while (records.Length >= 5)
        {
            int length = BinaryPrimitives.ReadUInt16BigEndian(records.Slice(3, 2));
            if (records.Length < 5 + length)
                break;
            if (records[0] == 22)
                handshake.Write(records.Slice(5, length));
            records = records[(5 + length)..];
        }

        var (count, psk, early) = (0, false, false);
        ReadOnlySpan<byte> messages = handshake.ToArray();
        while (messages.Length >= 4)
        {
            int length = messages[1] * 65_536 + messages[2] * 256 + messages[3];
            if (messages.Length < length + 4)
                break;
            if (messages[0] is 1 or 2)
            {
                var extensions = ParseHello(messages[0], messages.Slice(4, length));
                count++;
                psk |= extensions.Contains(41);
                early |= extensions.Contains(42);
            }
            messages = messages[(4 + length)..];
        }
        return new HelloEvidence(count, psk, early);
    }

    private static HashSet<int> ParseHello(byte type, ReadOnlySpan<byte> data)
    {
        int cursor = 34; // legacy version and public random
        cursor = SkipVector(data, cursor, 1); // legacy session ID
        if (type == 1)
        {
            cursor = SkipVector(data, cursor, 2); // cipher suites
            cursor = SkipVector(data, cursor, 1); // compression methods
        }
        else
            cursor += 3; // selected cipher and legacy compression byte

        int end = SkipVector(data, cursor, 2);
        var extensions = new HashSet<int>();
        cursor += 2;
        while (cursor < end)
        {
            int id = ReadUInt16(data, cursor);
            if (!extensions.Add(id))
                throw new InvalidDataException("Duplicate hello extension in controlled fixture.");
            cursor = SkipVector(data[..end], cursor + 2, 2);
        }
        return extensions;
    }

    private static int SkipVector(ReadOnlySpan<byte> data, int start, int width)
    {
        if (start > data.Length - width)
            throw new InvalidDataException("Truncated TLS hello vector.");
        int length = width == 1 ? data[start] : ReadUInt16(data, start);
        if (start + width + length > data.Length)
            throw new InvalidDataException("Truncated TLS hello value.");
        return start + width + length;
    }

    private static ushort ReadUInt16(ReadOnlySpan<byte> data, int index)
    {
        if (index > data.Length - 2)
            throw new InvalidDataException("Truncated TLS hello length.");
        return BinaryPrimitives.ReadUInt16BigEndian(data.Slice(index, 2));
    }
}

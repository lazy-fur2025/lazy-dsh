using System.Collections.Concurrent;
using System.Net;
using System.Net.Sockets;

namespace RemoteAgent.Sandbox;

internal enum PacketKind { Normal, Rtx }
internal enum StopCause { User, Disconnect, Expiration, PathChanged, Fault }
internal sealed class MediaGeneration
{
    internal string Id { get; } = Ids.New();
}

internal sealed record SyntheticPacket(MediaGeneration Generation, PacketKind Kind, byte Marker)
{
    internal byte[] Datagram() => [0x52, 0x43, (byte)Kind, Marker];
}

internal sealed record FenceEvent(string Name, PacketKind? Kind = null, byte? Marker = null);

internal interface IFinalSink
{
    // The sandbox has exactly two implementations. Both submit synchronously without
    // dispatching to a worker. The real implementation uses one nonblocking send.
    bool Submit(SyntheticPacket packet);
}

internal sealed class RecordingSink : IFinalSink
{
    internal ConcurrentQueue<SyntheticPacket> Calls { get; } = new();

    public bool Submit(SyntheticPacket packet)
    {
        Calls.Enqueue(packet);
        return true;
    }
}

internal sealed class LoopbackDatagrams : IFinalSink, IDisposable
{
    private readonly Socket receiver = new(AddressFamily.InterNetwork, SocketType.Dgram, ProtocolType.Udp);
    private readonly Socket sender = new(AddressFamily.InterNetwork, SocketType.Dgram, ProtocolType.Udp);
    private int calls;

    internal LoopbackDatagrams()
    {
        try
        {
            receiver.Bind(new IPEndPoint(IPAddress.Loopback, 0));
            sender.Bind(new IPEndPoint(IPAddress.Loopback, 0));
            sender.Connect(receiver.LocalEndPoint!);
            sender.Blocking = false;
            receiver.Blocking = false;
        }
        catch
        {
            Dispose();
            throw;
        }
    }

    internal int SystemCalls => Volatile.Read(ref calls);

    public bool Submit(SyntheticPacket packet)
    {
        byte[] bytes = packet.Datagram();
        Interlocked.Increment(ref calls);
        try
        {
            return sender.Send(bytes, SocketFlags.None) == bytes.Length;
        }
        catch (SocketException e) when (e.SocketErrorCode == SocketError.WouldBlock)
        {
            return false;
        }
    }

    internal List<string> ReadDatagrams(int waitMicros)
    {
        var received = new List<string>();
        var bytes = new byte[32];
        if (!receiver.Poll(waitMicros, SelectMode.SelectRead))
            return received;

        do
        {
            int length = receiver.Receive(bytes, SocketFlags.None);
            received.Add(Convert.ToHexString(bytes.AsSpan(0, length)));
        } while (receiver.Poll(0, SelectMode.SelectRead));

        return received;
    }

    public void Dispose()
    {
        sender.Dispose();
        receiver.Dispose();
    }
}

internal sealed class MediaFence
{
    private const int Capacity = 16;
    private readonly object gate = new();
    private readonly Queue<SyntheticPacket> normal = new();
    private readonly Queue<SyntheticPacket> rtx = new();
    private readonly HashSet<byte> history = new();
    private readonly List<FenceEvent> trace = new();
    private readonly IFinalSink sink;
    private readonly Func<long> clock;
    private readonly long deadline;
    private int stopRequested;
    private bool fenced;

    internal MediaFence(IFinalSink sink, Func<long>? clock = null, long deadline = long.MaxValue)
    {
        this.sink = sink;
        this.clock = clock ?? (() => 0);
        this.deadline = deadline;
    }

    internal MediaGeneration Generation { get; } = new();
    internal bool StopRequested => Volatile.Read(ref stopRequested) != 0;
    internal bool Destroyed { get; private set; }

    private bool Current(MediaGeneration generation)
    {
        if (!fenced && clock() >= deadline)
            Fence(StopCause.Expiration);
        return !fenced && Volatile.Read(ref stopRequested) == 0 && ReferenceEquals(Generation, generation);
    }

    internal bool CanEncode(MediaGeneration generation)
    {
        lock (gate)
            return Current(generation);
    }

    internal bool Enqueue(MediaGeneration generation, byte marker)
    {
        lock (gate)
        {
            if (!Current(generation) || normal.Count >= Capacity)
                return false;
            normal.Enqueue(new SyntheticPacket(generation, PacketKind.Normal, marker));
            return true;
        }
    }

    internal bool QueueRetry(MediaGeneration generation, byte marker)
    {
        lock (gate)
        {
            if (!Current(generation) || rtx.Count >= Capacity || !history.Contains(marker))
                return false;
            rtx.Enqueue(new SyntheticPacket(generation, PacketKind.Rtx, marker));
            return true;
        }
    }

    internal SyntheticPacket? Take(PacketKind kind)
    {
        lock (gate)
        {
            if (!Current(Generation))
                return null;
            var queue = kind == PacketKind.Normal ? normal : rtx;
            return queue.TryDequeue(out var packet) ? packet : null;
        }
    }

    internal bool Submit(SyntheticPacket? packet)
    {
        if (packet is null)
            return false;

        lock (gate)
        {
            if (!Current(packet.Generation))
                return false;

            // C is at this synchronous sink boundary. In the loopback backend the
            // independently recorded operation is the immediately following Socket.Send.
            trace.Add(new FenceEvent("C", packet.Kind, packet.Marker));
            try
            {
                if (!sink.Submit(packet))
                    return false;
            }
            catch
            {
                Fence(StopCause.Fault);
                throw;
            }

            if (packet.Kind == PacketKind.Normal)
            {
                if (history.Count == Capacity && !history.Contains(packet.Marker))
                    history.Clear();
                history.Add(packet.Marker);
            }
            return true;
        }
    }

    internal void Revoke(StopCause cause)
    {
        Interlocked.Exchange(ref stopRequested, 1);
        lock (gate)
            Fence(cause);
    }

    private void Fence(StopCause cause)
    {
        if (fenced)
            return;

        Interlocked.Exchange(ref stopRequested, 1);
        fenced = true;
        trace.Add(new FenceEvent("R:" + cause));
        normal.Clear();
        rtx.Clear();
        history.Clear();
    }

    internal void Destroy()
    {
        Revoke(StopCause.User);
        lock (gate)
            Destroyed = true;
    }

    internal (int Normal, int Rtx, int History) QueueSizes()
    {
        lock (gate)
            return (normal.Count, rtx.Count, history.Count);
    }

    internal FenceEvent[] Events()
    {
        lock (gate)
            return trace.ToArray();
    }
}

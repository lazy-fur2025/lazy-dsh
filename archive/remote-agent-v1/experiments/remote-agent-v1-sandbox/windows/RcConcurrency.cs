using System.Collections.Concurrent;
using System.Runtime.InteropServices;
using System.Text.Json;

namespace RemoteAgent.Sandbox;

internal static class RcConcurrency
{
    private const int ControlledCount = 20;
    private const int StressCount = 100;
    private static readonly TimeSpan Timeout = TimeSpan.FromSeconds(5);

    private sealed record Scenario(string Name, PacketKind Kind, bool? SendFirst, int Repetitions);
    private sealed record Trial(string Scenario, string PacketKind, int Iteration, string[] Order,
        int NormalCalls, int RtxCalls, int TotalOsCalls, int NormalReceived, int RtxReceived,
        int PostRCalls, string Status, string? Error);

    // Counters at the real, synchronous sender boundary. No waits, test hooks,
    // or changes to synchronization inside MediaFence or LoopbackDatagrams.
    private sealed class MeasuredSender(LoopbackDatagrams inner) : IFinalSink
    {
        internal ConcurrentQueue<PacketKind> Calls { get; } = new();

        public bool Submit(SyntheticPacket packet)
        {
            Calls.Enqueue(packet.Kind);
            return inner.Submit(packet);
        }
    }

    internal static int Run(string output)
    {
        Scenario[] scenarios = [
            new("C-before-R", PacketKind.Normal, true, ControlledCount),
            new("R-before-C-attempt", PacketKind.Normal, false, ControlledCount),
            new("C-before-R", PacketKind.Rtx, true, ControlledCount),
            new("R-before-C-attempt", PacketKind.Rtx, false, ControlledCount),
            new("controlled-normal-overlap", PacketKind.Normal, null, ControlledCount),
            new("controlled-rtx-overlap", PacketKind.Rtx, null, ControlledCount),
            new("uncoordinated-stress", PacketKind.Normal, null, StressCount / 2),
            new("uncoordinated-stress", PacketKind.Rtx, null, StressCount / 2)
        ];
        var trials = new List<Trial>();
        foreach (var scenario in scenarios)
        {
            for (int i = 0; i < scenario.Repetitions; i++)
                trials.Add(Exercise(scenario, i + 1));
        }

        var totals = trials.GroupBy(row => new { row.Scenario, row.PacketKind }).Select(group => new
        {
            group.Key.Scenario, group.Key.PacketKind, Repetitions = group.Count(),
            CBeforeR = group.Count(row => row.Order.SequenceEqual(["C", "R:User"])),
            RBeforeAttemptWithNoC = group.Count(row => row.Order.SequenceEqual(["R:User"])),
            NormalCalls = group.Sum(row => row.NormalCalls), RtxCalls = group.Sum(row => row.RtxCalls),
            OsCalls = group.Sum(row => row.TotalOsCalls),
            NormalReceived = group.Sum(row => row.NormalReceived), RtxReceived = group.Sum(row => row.RtxReceived),
            PostRCalls = group.Sum(row => row.PostRCalls), Failures = group.Count(row => row.Status != "PASS")
        }).ToArray();
        bool success = trials.All(row => row.Status == "PASS");
        var note = new
        {
            Id = "P4-OS03",
            Environment = $"{RuntimeInformation.OSDescription}; {RuntimeInformation.FrameworkDescription}; UDP on 127.0.0.1",
            Input = "Four-byte synthetic datagrams. Controlled order, barrier overlap, and uncoordinated stress.",
            Expected = "Zero calls for R-first and for all post-R attempts; actual received datagrams match pre-R sends.",
            Actual = $"{trials.Count} trials, {trials.Count(row => row.Status != "PASS")} failures, " +
                     $"{trials.Sum(row => row.PostRCalls)} post-R calls.",
            Status = success ? "PASS" : "FAIL",
            Exclusions = "RTX priming send excluded from trial counts and checked independently. No TailRTC or system-wide trace.",
            Totals = totals, Trials = trials
        };
        using var file = new FileStream(output, FileMode.CreateNew);
        JsonSerializer.Serialize(file, note, new JsonSerializerOptions { WriteIndented = true });
        Console.WriteLine($"{note.Status} {note.Id}: {note.Actual}");
        foreach (var total in totals)
            Console.WriteLine($"{total.Scenario}/{total.PacketKind} n={total.Repetitions} C-first={total.CBeforeR} " +
                              $"R-first={total.RBeforeAttemptWithNoC} C-after-R={total.PostRCalls}");
        return success ? 0 : 1;
    }

    private static Trial Exercise(Scenario scenario, int iteration)
    {
        var result = new Trial(scenario.Name, scenario.Kind.ToString(), iteration, [], 0, 0, 0, 0, 0, 0, "FAIL", null);
        try
        {
            using var sockets = new LoopbackDatagrams();
            var measured = new MeasuredSender(sockets);
            var fence = new MediaFence(measured);
            const byte marker = 0x71;
            Verify.That(fence.Enqueue(fence.Generation, marker), "Normal fixture admission");
            var packet = Verify.Present(fence.Take(PacketKind.Normal));

            if (scenario.Kind == PacketKind.Rtx)
            {
                Verify.That(fence.Submit(packet), "RTX priming send");
                Verify.That(sockets.ReadDatagrams(250_000).SequenceEqual([Convert.ToHexString(packet.Datagram())]),
                    "RTX priming datagram receipt");
                Verify.That(fence.QueueRetry(fence.Generation, marker), "RTX fixture admission");
                packet = Verify.Present(fence.Take(PacketKind.Rtx));
            }
            int priming = scenario.Kind == PacketKind.Rtx ? 1 : 0;

            bool sent = scenario.SendFirst is { } first
                ? InOrder(fence, packet, first)
                : Race(fence, packet, scenario.Name != "uncoordinated-stress", iteration);
            int callsAtStop = sockets.SystemCalls - priming;
            int[] lateAccepted = [
                fence.Submit(packet) ? 1 : 0,
                fence.Submit(new SyntheticPacket(fence.Generation, PacketKind.Normal, 0x72)) ? 1 : 0,
                fence.Submit(new SyntheticPacket(fence.Generation, PacketKind.Rtx, 0x73)) ? 1 : 0
            ];
            var order = fence.Events().Skip(priming).Select(e => e.Name).ToArray();
            int stop = Array.IndexOf(order, "R:User");
            int tracedLate = stop < 0 ? 0 : order.Skip(stop + 1).Count(e => e == "C");
            int normal = measured.Calls.Skip(priming).Count(k => k == PacketKind.Normal);
            int rtx = measured.Calls.Skip(priming).Count(k => k == PacketKind.Rtx);
            var packets = sockets.ReadDatagrams(sent ? 250_000 : 2_000);
            packets.AddRange(sockets.ReadDatagrams(2_000));
            int normalReceived = packets.Count(p => p.StartsWith("524300", StringComparison.Ordinal));
            int rtxReceived = packets.Count(p => p.StartsWith("524301", StringComparison.Ordinal));

            int lateCalls = sockets.SystemCalls - priming - callsAtStop;
            // Late explicit calls also appear in the trace. Count each violation once.
            result = result with { Order = order, NormalCalls = normal, RtxCalls = rtx,
                TotalOsCalls = sockets.SystemCalls - priming, NormalReceived = normalReceived, RtxReceived = rtxReceived,
                PostRCalls = Math.Max(lateCalls, tracedLate) };

            Verify.That(lateAccepted.Sum() == 0 && result.PostRCalls == 0, "Post-R submission");
            Verify.That(scenario.SendFirst is null || sent == scenario.SendFirst, "Controlled ordering not reached");
            Verify.That(order.SequenceEqual(sent ? ["C", "R:User"] : ["R:User"]), "Unexpected fence ordering");
            Verify.Equal(sent ? 1 : 0, result.TotalOsCalls, "Socket.Send attempt count");
            Verify.Equal(result.TotalOsCalls, normal + rtx, "Per-kind call counts");
            Verify.That(packets.SequenceEqual(sent ? [Convert.ToHexString(packet.Datagram())] : []), "Receiver count/marker");
            Verify.Equal(normal, normalReceived, "Normal receive count");
            Verify.Equal(rtx, rtxReceived, "RTX receive count");
            Verify.Equal((0, 0, 0), fence.QueueSizes(), "Queues/history at R");
            return result with { Status = "PASS" };
        }
        catch (Exception fault)
        {
            return result with { Error = $"{fault.GetType().Name}: {fault.Message}" };
        }
    }

    private static bool InOrder(MediaFence fence, SyntheticPacket packet, bool sendFirst)
    {
        using var start = new Barrier(2);
        using var completed = new ManualResetEventSlim();
        var send = Task.Run(() =>
        {
            AtBarrier(start);
            if (!sendFirst)
                Verify.That(completed.Wait(Timeout), "R release");
            bool submitted = fence.Submit(packet);
            if (sendFirst)
                completed.Set();
            return submitted;
        });
        AtBarrier(start);
        if (sendFirst)
            Verify.That(completed.Wait(Timeout), "C release");
        fence.Revoke(StopCause.User);
        if (!sendFirst)
            completed.Set();
        return send.WaitAsync(Timeout).GetAwaiter().GetResult();
    }

    private static bool Race(MediaFence fence, SyntheticPacket packet, bool useBarrier, int iteration)
    {
        using var start = useBarrier ? new Barrier(2) : null;
        var send = Task.Run(() =>
        {
            if (start is not null)
                AtBarrier(start);
            else if ((iteration & 1) == 0)
                Thread.Yield();
            return fence.Submit(packet);
        });
        if (start is not null)
            AtBarrier(start);
        else if (iteration % 3 == 0)
            Thread.Sleep(1);
        fence.Revoke(StopCause.User);
        return send.WaitAsync(Timeout).GetAwaiter().GetResult();
    }

    private static void AtBarrier(Barrier barrier) =>
        Verify.That(barrier.SignalAndWait(Timeout), "Trial start barrier timeout");
}

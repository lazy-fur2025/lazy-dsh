using System.Diagnostics;
using System.Reflection;
using System.Text.Json;

namespace RemoteAgent.Sandbox;

internal sealed record Experiment(string Id, string Category, string Input, string Expected, Func<string> Run);
internal sealed record Result(string Id, string Category, string Environment, string Input,
    string Expected, string Actual, string Status);

internal static class Verify
{
    internal static void That(bool passed, string message)
    {
        if (!passed)
            throw new InvalidOperationException(message);
    }

    internal static void Equal<T>(T expected, T actual, string description)
    {
        That(EqualityComparer<T>.Default.Equals(expected, actual), $"{description}: expected {expected}, got {actual}");
    }

    internal static T Present<T>(T? item) where T : class =>
        item ?? throw new InvalidOperationException("Required test fixture value missing.");
}

internal static class LabTests
{
    internal static IList<Experiment> All()
    {
        return [
            new("P4-RC01", "A", "Take one synthetic packet, then revoke.", "R before C: both sinks receive zero new calls.", RBeforeC),
            new("P4-RC02", "A", "Submit one synthetic packet, then revoke.", "Exactly one C precedes R. No subsequent submission.", CBeforeR),
            new("P4-RC03", "A", "Race an already-taken packet and R across two threads, 64 trials.", "Exactly one R; C either precedes R or is absent; no post-R sink calls.", Simultaneous),
            new("P4-RC04", "A", "Hold normal work before encoding, after encoding and in queue.", "R cancels held work and empties normal queue.", NormalQueue),
            new("P4-RC05", "A", "Populate history with one normal packet then hold two RTX jobs.", "No RTX C; retry queue and media history are empty.", RetryQueue),
            new("P4-RC06", "A", "Observe disconnect after stop is requested while C owns the fence.", "One finite prior C, one R, no later C or recovered work.", DuringDisconnect),
            new("P4-RC07", "A", "Terminate owned test child after R and before cleanup; launch a fresh child.", "Genuine old process exit; children never submit old work.", DuringProcessExit),
            new("P4-RC08", "A", "Submit old object to new fence; expire at exact cutoff; inject path invalidation.", "No old-generation C and expired or invalidated work is dropped.", OldGeneration),
            new("P4-OS01", "B", "UDP entirely on 127.0.0.1; queue normal and RTX, queue stale callbacks, then revoke.", "Test sender makes zero Socket.Send calls after R; Windows receives only pre-R datagram.", WindowsDatagrams),
            new("P4-OS02", "B", "Race Windows nonblocking loopback send vs R in 20 trials.", "Per-trial syscall log agrees with R/C order and receiver. No post-R traffic.", WindowsRace),
            new("P2-H01", "A", "In-memory CONNECT, native UI and Windows operator approval fixtures.", "Pending → Issued → Active → Revoking → Revoked with no activation before both approvals.", Lifecycle),
            new("P2-H02", "A", "Cross-use challenge or authorization on same-certificate parallel connection; duplicate and restart.", "References stay bound to precise connection and host epoch; rejects replay.", Replay),
            new("P2-H03", "A", "Simulate exact approval, activation, liveliness and absolute expiration boundaries.", "No old challenge extends lifetime; expiry at boundary; hard limit holds.", Deadlines),
            new("P2-H04", "A", "Reject every historical permission subset except CONNECT, other origins and extra fields.", "VIEW and all capabilities unavailable; no partial privilege or non-native caller admitted.", Frozen),
            new("P2-H05", "A", "Disconnect an active fixture, simulate fatal host fault with pending/active requests.", "Disconnect/failure is terminal; clean restart requires new session and challenge.", HostFailure),
            new("P3-W01", "B", "Schannel loopback with ephemeral P-256 CA, server and client.", "Both certs verified; TLS 1.3 AES-GCM; no PSK/early-data in observed hello sequence.", TlsLab.Success),
            new("P3-W02", "B", "Valid server certificate outside the fixture's pin.", "Reject before any application exchange.", () => TlsLab.Rejected(TlsScenario.BadServer)),
            new("P3-W03", "B", "Unregistered client certificate with fixture CA signature.", "Server refuses application data even if client's local auth call returns.", () => TlsLab.Rejected(TlsScenario.BadClient)),
            new("P3-W04", "B", "A client without a certificate.", "Must reject, including if Schannel merely requests the certificate.", () => TlsLab.Rejected(TlsScenario.NoClient)),
            new("P3-W05", "B", "Matching test cert with wrong Host IP SAN.", "Client rejects despite a good certificate pin and CA.", () => TlsLab.Rejected(TlsScenario.BadSan)),
            new("P3-W06", "B", "Repeat using the same test certificate on two fresh live TLS connections.", "Each hello signals full handshake without tickets/PSK/0-RTT. Authorization from first rejected on second.", TlsLab.Reconnection),
        ];
    }

    private static string RBeforeC()
    {
        var sink = new RecordingSink();
        var media = new MediaFence(sink);
        var pending = Queue(media, 1);
        media.Revoke(StopCause.User);
        Verify.That(!media.Submit(pending) && !media.Enqueue(media.Generation, 2), "Post-R work accepted");
        Verify.Equal(0, sink.Calls.Count, "simulated submit count");
        Verify.Equal("R:User", Names(media), "event order");
        return "R:User; C=0; post-R work denied.";
    }

    private static string CBeforeR()
    {
        var sink = new RecordingSink();
        var media = new MediaFence(sink);
        Verify.That(media.Submit(Queue(media, 2)), "Pre-R submit failed");
        media.Revoke(StopCause.User);
        Verify.That(!media.Submit(new SyntheticPacket(media.Generation, PacketKind.Normal, 3)), "Late submit");
        Verify.Equal(1, sink.Calls.Count, "simulated submit count");
        Verify.Equal("C,R:User", Names(media), "event order");
        return "C:normal=1 before R; post-R C=0.";
    }

    private static string Simultaneous()
    {
        int rFirst = 0;
        for (int i = 0; i < 64; i++)
        {
            var sink = new RecordingSink();
            var media = new MediaFence(sink);
            var packet = Queue(media, 4);
            bool sent = Race(media, packet);
            Verify.Equal(sent ? "C,R:User" : "R:User", Names(media), "event order");
            Verify.Equal(sent ? 1 : 0, sink.Calls.Count, "simulated submit count");
            Verify.That(!media.Submit(packet), "Post-R re-use");
            if (!sent)
                rFirst++;
        }
        return $"64 trials; R before C or C absent={rFirst}; C before R={64 - rFirst}; post-R C=0.";
    }

    private static string NormalQueue()
    {
        var sink = new RecordingSink();
        var media = new MediaFence(sink);
        Verify.That(media.CanEncode(media.Generation), "Pre-R encode admission");
        Verify.That(media.Enqueue(media.Generation, 5), "Queue setup failed");
        var encodedButNotEnqueued = new SyntheticPacket(media.Generation, PacketKind.Normal, 6);
        media.Revoke(StopCause.User);
        Verify.That(!media.CanEncode(media.Generation), "Started encoding after R");
        Verify.That(!media.Enqueue(encodedButNotEnqueued.Generation, encodedButNotEnqueued.Marker), "Queued encoded work after R");
        Verify.That(media.Take(PacketKind.Normal) is null, "Normal queue recovered");
        Verify.Equal((0, 0, 0), media.QueueSizes(), "queues after revoke");
        Verify.Equal(0, sink.Calls.Count, "simulated submit count");
        return "At encoding admission, after encoding and after enqueue: no C, pending=0.";
    }

    private static string RetryQueue()
    {
        var sink = new RecordingSink();
        var media = new MediaFence(sink);
        Verify.That(media.Submit(Queue(media, 7)), "History setup failed");
        Verify.That(media.QueueRetry(media.Generation, 7) && media.QueueRetry(media.Generation, 7), "RTX setup failed");
        var rtx = Verify.Present(media.Take(PacketKind.Rtx));
        media.Revoke(StopCause.User);
        Verify.That(!media.Submit(rtx) && !media.QueueRetry(media.Generation, 7), "RTX survived R");
        Verify.That(media.Take(PacketKind.Rtx) is null && media.QueueSizes() == (0, 0, 0), "RTX history survived R");
        Verify.That(sink.Calls.Select(p => p.Kind).SequenceEqual([PacketKind.Normal]), "RTX reached sink");
        return "Before R one normal C. RTX C=0; queued RTX=0 and history=0 after R.";
    }

    private sealed class PausedSink : IFinalSink, IDisposable
    {
        internal ManualResetEventSlim Entered { get; } = new();
        internal ManualResetEventSlim Resume { get; } = new();
        internal int Count { get; private set; }
        public bool Submit(SyntheticPacket packet)
        {
            Count++;
            Entered.Set();
            Verify.That(Resume.Wait(TimeSpan.FromSeconds(5)), "Paused fixture send timed out");
            return true;
        }
        public void Dispose()
        {
            Entered.Dispose();
            Resume.Dispose();
        }
    }

    private static string DuringDisconnect()
    {
        using var sink = new PausedSink();
        var media = new MediaFence(sink);
        var packet = Queue(media, 8);
        Verify.That(media.Enqueue(media.Generation, 9), "Queue setup failed");
        var inFlight = Task.Run(() => media.Submit(packet));
        try
        {
            Verify.That(sink.Entered.Wait(TimeSpan.FromSeconds(5)), "C fixture not entered");
            var disconnect = Task.Run(() => media.Revoke(StopCause.Disconnect));
            Verify.That(SpinWait.SpinUntil(() => media.StopRequested, TimeSpan.FromSeconds(5)), "Disconnect request missing");
            sink.Resume.Set();
            Verify.That(Task.WaitAll([inFlight, disconnect], TimeSpan.FromSeconds(5)), "Workers did not finish");
            Verify.That(inFlight.Result && !media.Submit(packet), "Unexpected submission after disconnect");
        }
        finally
        {
            sink.Resume.Set();
        }
        Verify.Equal("C,R:Disconnect", Names(media), "event order");
        Verify.Equal((0, 0, 0), media.QueueSizes(), "queues");
        Verify.Equal(1, sink.Count, "controlled in-flight commits");
        return "One fixture C held at final boundary; disconnect fenced next and dropped pending work.";
    }

    private static string DuringProcessExit()
    {
        using var exiting = StartWorker("--worker-crash");
        using var deadline = new CancellationTokenSource(TimeSpan.FromSeconds(10));
        try
        {
            var first = ReadWorker(exiting, deadline.Token);
            Verify.That(first.Fenced && !first.Destroyed && first.Queued == 0 && first.Calls == 0,
                "Child did not stop at the intended mid-revocation boundary");
            exiting.Kill();
            exiting.WaitForExitAsync(deadline.Token).GetAwaiter().GetResult();
            Verify.That(exiting.HasExited && exiting.ExitCode != 0, "Owned child did not terminate abnormally");

            using var fresh = StartWorker("--worker-fresh", first.Epoch);
            try
            {
                var second = ReadWorker(fresh, deadline.Token);
                fresh.WaitForExitAsync(deadline.Token).GetAwaiter().GetResult();
                Verify.That(fresh.ExitCode == 0 && second.Epoch != first.Epoch && !second.OldAccepted
                    && second.Queued == 0 && second.Calls == 0, "New child accepted old context");
            }
            finally
            {
                if (!fresh.HasExited)
                    fresh.Kill();
            }
        }
        finally
        {
            if (!exiting.HasExited)
                exiting.Kill();
        }
        return "Observed old child R and zero queue/sink calls before forced exit; new child has fresh epoch and rejects old context.";
    }

    private static string OldGeneration()
    {
        var one = new MediaFence(new RecordingSink());
        var old = Queue(one, 10);
        one.Destroy();
        var sink = new RecordingSink();
        long time = 0;
        var two = new MediaFence(sink, () => time, 100);
        Verify.That(!two.Submit(old), "Cross-generation submission");
        var current = Queue(two, 11);
        time = 100;
        Verify.That(!two.Submit(current), "Exact expiry accepted");
        Verify.Equal("R:Expiration", Names(two), "expiry fence");
        var changed = new MediaFence(sink);
        var pending = Queue(changed, 12);
        changed.Revoke(StopCause.PathChanged);
        Verify.That(!changed.Submit(pending), "Path invalidation accepted packet");
        Verify.Equal(0, sink.Calls.Count, "simulated sink calls");
        return "Previous object, exact deadline and authenticated path-change fixture each rejected; C=0.";
    }

    private static string WindowsDatagrams()
    {
        using var sink = new LoopbackDatagrams();
        var media = new MediaFence(sink);
        Verify.That(media.Submit(Queue(media, 13)), "Warm-up loopback send failed");
        Verify.That(media.QueueRetry(media.Generation, 13), "RTX setup failed");
        var rtx = Verify.Present(media.Take(PacketKind.Rtx));
        var normal = Queue(media, 14);
        media.Revoke(StopCause.User);
        int syscallCountAtR = sink.SystemCalls;
        Verify.That(!media.Submit(rtx) && !media.Submit(normal), "Send admitted after R");
        var received = sink.ReadDatagrams(250_000);
        Verify.Equal(1, syscallCountAtR, "pre-R Socket.Send count");
        Verify.Equal(syscallCountAtR, sink.SystemCalls, "post-R Socket.Send count");
        Verify.That(received.SequenceEqual(["5243000D"]), "Unexpected received datagrams");
        Verify.Equal(0, sink.ReadDatagrams(100_000).Count, "late received datagrams");
        return "Socket.Send attempts before R=1, after R=0 (normal/RTX); receiver got exactly [5243000D].";
    }

    private static string WindowsRace()
    {
        int accepted = 0;
        for (int i = 0; i < 20; i++)
        {
            using var sink = new LoopbackDatagrams();
            var media = new MediaFence(sink);
            var packet = Queue(media, 15);
            bool sent = Race(media, packet);
            Verify.That(!media.Submit(packet), "Race recovered prior work after R");
            Verify.Equal(sent ? "C,R:User" : "R:User", Names(media), "race ordering");
            Verify.Equal(sent ? 1 : 0, sink.SystemCalls, "actual send calls");
            Verify.That(sink.ReadDatagrams(sent ? 250_000 : 10_000).SequenceEqual(sent ? ["5243000F"] : []),
                "Loopback read disagreed with calls");
            if (sent)
                accepted++;
        }
        return $"20 real loopback races; send before R={accepted}; no send={20 - accepted}; post-R send calls=0.";
    }

    private static bool Race(MediaFence media, SyntheticPacket packet)
    {
        using var start = new Barrier(2);
        var send = Task.Run(() =>
        {
            Verify.That(start.SignalAndWait(TimeSpan.FromSeconds(5)), "Race sender timeout");
            return media.Submit(packet);
        });
        Verify.That(start.SignalAndWait(TimeSpan.FromSeconds(5)), "Race revoker timeout");
        media.Revoke(StopCause.User);
        return send.WaitAsync(TimeSpan.FromSeconds(5)).GetAwaiter().GetResult();
    }

    private static string Lifecycle()
    {
        var host = new AuthorizationHost(() => 0);
        var connection = host.Open("paired-test-certificate");
        var approval = Verify.Present(host.Begin(connection, Intent()));
        Verify.Equal(GrantState.Pending, host.Status(connection), "pending state");
        Verify.That(host.Issue(connection) is null, "Issue before approvals");
        Verify.That(host.ConfirmBroker(connection, approval), "Broker fixture should confirm");
        Verify.That(host.Issue(connection) is null, "Issue without Host confirmation");
        Verify.That(host.ConfirmHost(connection, approval.Request), "Host fixture should confirm");
        var issued = Verify.Present(host.Issue(connection));
        Verify.Equal(1, issued.Revision, "issue revision");
        Verify.That(!host.Activate(connection, issued with { Revision = 99 }), "Invalid state revision accepted");
        Verify.That(host.Activate(connection, issued), "Failed to activate");
        host.Revoke(connection);
        host.Revoke(connection);
        Verify.That(host.Trace(connection).SequenceEqual([GrantState.Pending, GrantState.Issued,
            GrantState.Active, GrantState.Revoking, GrantState.Revoked]), "State ordering is incorrect");
        return "Pending/Issued/Active/Revoking/Revoked; dual approval required; duplicate revoke idempotent.";
    }

    private static string Replay()
    {
        var host = new AuthorizationHost(() => 0);
        var one = host.Open("same-cert");
        var two = host.Open("same-cert");
        var first = Verify.Present(host.Begin(one, Intent()));
        var second = Verify.Present(host.Begin(two, Intent()));
        Verify.That(!host.ConfirmBroker(two, first), "Cross-connection approval accepted");
        Verify.That(host.ConfirmBroker(one, first) && !host.ConfirmBroker(one, first), "Approval replay");
        Verify.That(host.ConfirmHost(one, first.Request), "Failed to obtain Host fixture consent");
        var old = Verify.Present(host.Issue(one));
        Verify.That(host.Issue(one) is null && !host.Activate(two, old), "Reissue or cross-connection reuse accepted");
        Verify.That(host.ConfirmBroker(two, second), "Rejected current request");
        host.Disconnect(one);
        Verify.That(!host.Activate(one, old), "Reactivated disconnected connection");
        var restarted = new AuthorizationHost(() => 0);
        var three = restarted.Open("same-cert");
        Verify.That(!restarted.Activate(three, old) && host.Epoch != restarted.Epoch, "Old authority restored");
        return "Same certificate not sufficient, nonce single-use, stale revision/reference refused across disconnect/restart.";
    }

    private static string Deadlines()
    {
        long time = 0;
        var host = new AuthorizationHost(() => time);
        var pending = host.Open("same-cert");
        var approval = Verify.Present(host.Begin(pending, Intent()));
        time = 60_000;
        Verify.That(!host.ConfirmBroker(pending, approval) && host.Status(pending) == GrantState.Expired, "Approval exact deadline");
        var issued = host.Open("same-cert");
        var reference = Issue(host, issued);
        time += 15_000;
        Verify.That(!host.Activate(issued, reference), "Activation exact deadline");
        var alive = host.Open("same-cert");
        Verify.That(host.Activate(alive, Issue(host, alive)), "Liveness setup");
        var first = Verify.Present(host.ReadChallenge(alive));
        Verify.That(host.AnswerChallenge(alive, first) && !host.AnswerChallenge(alive, first), "Liveness nonce replay");
        time += 6_000;
        Verify.Equal(GrantState.Expired, host.Status(alive), "Liveness exact deadline");
        var hard = host.Open("same-cert");
        Verify.That(host.Activate(hard, Issue(host, hard)), "Hard deadline setup");
        for (int i = 0; i < 150; i++)
        {
            Verify.That(host.AnswerChallenge(hard, Verify.Present(host.ReadChallenge(hard))), "Valid liveness response denied");
            time += 2_000;
        }
        Verify.Equal(GrantState.Expired, host.Status(hard), "Hard expiry despite liveness");
        return "60s approval, 15s activation, 6s liveness and 300s hard expiry; duplicate liveness does not extend.";
    }

    private static string Frozen()
    {
        string[] permissions = ["REMOTE_CONNECT", "REMOTE_VIEW", "REMOTE_MOUSE", "REMOTE_KEYBOARD",
            "REMOTE_CLIPBOARD", "REMOTE_FILE", "REMOTE_DISPLAY"];
        var host = new AuthorizationHost(() => 0);
        var accepted = 0;
        for (int bits = 0; bits < (1 << permissions.Length); bits++)
        {
            var requested = permissions.Where((_, i) => (bits & (1 << i)) != 0).ToArray();
            if (host.Begin(host.Open("paired"), Intent() with { Permissions = requested }) is null)
                Verify.That(bits != 1, "Valid CONNECT rejected");
            else
            {
                Verify.Equal(1, bits, "Unexpected permission subset accepted");
                accepted++;
            }
        }
        foreach (var origin in Enum.GetValues<Origin>().Where(x => x != Origin.NativeUiFixture))
            Verify.That(host.Begin(host.Open("paired"), Intent() with { Origin = origin }) is null, $"Unexpected origin {origin}");
        foreach (var prohibited in new[] { "REMOTE_AGENT_VISION", "REMOTE_CONNECT", "unknown" })
            Verify.That(host.Begin(host.Open("paired"), Intent() with
                { Permissions = ["REMOTE_CONNECT", prohibited] }) is null, "Mixed permission accepted");
        Verify.That(host.Begin(host.Open("paired"), Intent() with { HasAgentClaim = true }) is null, "Agent claim accepted");
        Verify.That(host.Begin(host.Open("paired"), Intent() with { HasNonemptyScope = true }) is null, "Unexpected scope allowed");
        return $"128 permission subsets, six foreign origins, three mixed/duplicate sets and two invalid fields. Allowed={accepted} (CONNECT only).";
    }

    private static string HostFailure()
    {
        var host = new AuthorizationHost(() => 0);
        var one = host.Open("paired");
        var old = Issue(host, one);
        Verify.That(host.Activate(one, old), "Failed to activate fixture");
        host.Disconnect(one);
        Verify.Equal(GrantState.Disconnected, host.Status(one), "disconnect");
        var two = host.Open("paired");
        var active = Issue(host, two);
        Verify.That(host.Activate(two, active), "Failed to activate second fixture");
        var three = host.Open("paired");
        var pending = Verify.Present(host.Begin(three, Intent()));
        host.Fail();
        Verify.That(!host.ConfirmBroker(three, pending) && !host.Activate(two, active), "Failure did not close grant");
        Verify.Equal(GrantState.Failed, host.Status(two), "terminal active failure");
        Verify.Equal(GrantState.Failed, host.Status(three), "terminal pending failure");
        var restarted = new AuthorizationHost(() => 0);
        var newConnection = restarted.Open("paired");
        Verify.That(!restarted.Activate(newConnection, active), "Restart restored old grant");
        return "Disconnect terminal; fatal failure ends pending and active; restart has no old state.";
    }

    internal static ConnectIntent Intent() => new(Ids.New(), Ids.New(), Origin.NativeUiFixture, ["REMOTE_CONNECT"]);

    internal static GrantReference Issue(AuthorizationHost host, LabConnection connection)
    {
        var approval = Verify.Present(host.Begin(connection, Intent()));
        Verify.That(host.ConfirmBroker(connection, approval) && host.ConfirmHost(connection, approval.Request), "Approval fixture failed");
        return Verify.Present(host.Issue(connection));
    }

    private static SyntheticPacket Queue(MediaFence media, byte marker)
    {
        Verify.That(media.Enqueue(media.Generation, marker), "Failed to enqueue fixture");
        return Verify.Present(media.Take(PacketKind.Normal));
    }

    private static string Names(MediaFence media) => string.Join(',', media.Events().Select(e => e.Name));

    internal sealed record Worker(string Epoch, bool Fenced, bool Destroyed, int Queued, int Calls, bool OldAccepted);

    internal static void WorkerProcess(string[] args)
    {
        var host = new AuthorizationHost(() => 0);
        var sink = new RecordingSink();
        var media = new MediaFence(sink);
        if (args[0] == "--worker-crash")
        {
            Verify.That(media.Enqueue(media.Generation, 16), "Child queue setup failed");
            media.Revoke(StopCause.User);
            Console.WriteLine(JsonSerializer.Serialize(new Worker(host.Epoch, true, media.Destroyed,
                media.QueueSizes().Normal, sink.Calls.Count, false)));
            Console.Out.Flush();
            Console.ReadLine();
            return;
        }
        var foreign = new MediaGeneration();
        bool oldAccepted = args[1] == host.Epoch || media.Submit(new SyntheticPacket(foreign, PacketKind.Rtx, 16));
        Console.WriteLine(JsonSerializer.Serialize(new Worker(host.Epoch, false, media.Destroyed,
            media.QueueSizes().Normal, sink.Calls.Count, oldAccepted)));
    }

    private static Worker ReadWorker(Process process, CancellationToken token) =>
        Verify.Present(JsonSerializer.Deserialize<Worker>(Verify.Present(process.StandardOutput.ReadLineAsync(token)
            .AsTask().GetAwaiter().GetResult())));

    private static Process StartWorker(params string[] args)
    {
        string self = Verify.Present(Environment.ProcessPath);
        var config = new ProcessStartInfo(self) { UseShellExecute = false, CreateNoWindow = true,
            RedirectStandardInput = true, RedirectStandardOutput = true, RedirectStandardError = true };
        if (Path.GetFileNameWithoutExtension(self).Equals("dotnet", StringComparison.OrdinalIgnoreCase))
            config.ArgumentList.Add(Assembly.GetExecutingAssembly().Location);
        foreach (string arg in args)
            config.ArgumentList.Add(arg);
        return Verify.Present(Process.Start(config));
    }
}

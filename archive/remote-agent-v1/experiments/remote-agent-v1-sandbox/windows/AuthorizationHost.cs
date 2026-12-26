using System.Security.Cryptography;

namespace RemoteAgent.Sandbox;

internal static class Ids
{
    internal static string New() => Convert.ToHexStringLower(RandomNumberGenerator.GetBytes(16));
}

internal enum GrantState { Pending, Issued, Active, Revoking, Revoked, Expired, Disconnected, Failed }
internal enum Origin { NativeUiFixture, Engine, Subagent, Automation, Mcp, Shell, Plugin }
internal sealed record ConnectIntent(string Request, string Session, Origin Origin, string[] Permissions,
    bool HasAgentClaim = false, bool HasNonemptyScope = false);

internal sealed class LabConnection(string certificateTag)
{
    internal string Id { get; } = Ids.New();
    internal string CertificateTag { get; } = certificateTag;
}

internal sealed record Approval(string Request, string Nonce);
internal sealed record GrantReference(string Authorization, string Session, int Revision);

internal sealed class AuthorizationHost(Func<long> now)
{
    private sealed class Grant(ConnectIntent intent, long approvalDeadline)
    {
        internal string Request { get; } = intent.Request;
        internal string Session { get; } = intent.Session;
        internal string Nonce { get; } = Ids.New();
        internal string Authorization { get; } = Ids.New();
        internal long ApprovalDeadline { get; } = approvalDeadline;
        internal GrantState State { get; private set; } = GrantState.Pending;
        internal int Revision { get; private set; }
        internal long ActivationDeadline { get; set; }
        internal long HardDeadline { get; set; }
        internal long LivenessDeadline { get; set; }
        internal long ChallengeIssued { get; set; }
        internal string? CurrentChallenge { get; set; }
        internal bool BrokerConfirmed { get; set; }
        internal bool HostConfirmed { get; set; }
        internal List<GrantState> States { get; } = [GrantState.Pending];

        internal void To(GrantState state)
        {
            State = state;
            if (state == GrantState.Issued || Revision > 0)
                Revision++;
            States.Add(state);
        }
    }

    private readonly object gate = new();
    private readonly Dictionary<LabConnection, Grant?> connections = new(ReferenceEqualityComparer.Instance);
    private readonly HashSet<LabConnection> closed = new(ReferenceEqualityComparer.Instance);
    private bool failed;
    internal string Epoch { get; } = Ids.New();

    internal LabConnection Open(string certificateTag)
    {
        lock (gate)
        {
            if (failed)
                throw new InvalidOperationException("Host process is stopped.");
            var actualConnection = new LabConnection(certificateTag);
            connections.Add(actualConnection, null);
            return actualConnection;
        }
    }

    internal Approval? Begin(LabConnection connection, ConnectIntent intent)
    {
        lock (gate)
        {
            if (failed || closed.Contains(connection) || !connections.TryGetValue(connection, out var grant)
                || grant is not null || intent.Origin != Origin.NativeUiFixture || intent.HasAgentClaim
                || intent.HasNonemptyScope || intent.Permissions is not ["REMOTE_CONNECT"]
                || !ValidId(intent.Request) || !ValidId(intent.Session))
                return null;

            grant = new Grant(intent, now() + 60_000);
            connections[connection] = grant;
            return new Approval(grant.Request, grant.Nonce);
        }
    }

    internal bool ConfirmBroker(LabConnection connection, Approval approval)
    {
        lock (gate)
        {
            Grant? grant = Find(connection);
            if (grant is not { State: GrantState.Pending } || grant.BrokerConfirmed
                || approval.Request != grant.Request || approval.Nonce != grant.Nonce)
                return false;
            grant.BrokerConfirmed = true;
            return true;
        }
    }

    internal bool ConfirmHost(LabConnection connection, string requestId)
    {
        lock (gate)
        {
            Grant? grant = Find(connection);
            if (grant is not { State: GrantState.Pending } || grant.HostConfirmed || requestId != grant.Request)
                return false;
            grant.HostConfirmed = true;
            return true;
        }
    }

    internal GrantReference? Issue(LabConnection connection)
    {
        lock (gate)
        {
            Grant? grant = Find(connection);
            if (grant is not { State: GrantState.Pending, BrokerConfirmed: true, HostConfirmed: true })
                return null;
            long issued = now();
            grant.ActivationDeadline = issued + 15_000;
            grant.HardDeadline = issued + 300_000;
            grant.To(GrantState.Issued);
            return new GrantReference(grant.Authorization, grant.Session, grant.Revision);
        }
    }

    internal bool Activate(LabConnection connection, GrantReference reference)
    {
        lock (gate)
        {
            Grant? grant = Find(connection);
            if (grant is not { State: GrantState.Issued } || reference.Authorization != grant.Authorization
                || reference.Session != grant.Session || reference.Revision != grant.Revision)
                return false;
            grant.To(GrantState.Active);
            grant.ChallengeIssued = now();
            grant.CurrentChallenge = Ids.New();
            grant.LivenessDeadline = grant.ChallengeIssued + 6_000;
            return true;
        }
    }

    internal string? ReadChallenge(LabConnection connection)
    {
        lock (gate)
        {
            Grant? grant = Find(connection);
            if (grant is not { State: GrantState.Active })
                return null;
            long time = now();
            if (grant.CurrentChallenge is null && time - grant.ChallengeIssued >= 2_000)
            {
                grant.ChallengeIssued = time;
                grant.CurrentChallenge = Ids.New();
            }
            return grant.CurrentChallenge;
        }
    }

    internal bool AnswerChallenge(LabConnection connection, string challenge)
    {
        lock (gate)
        {
            Grant? grant = Find(connection);
            if (grant is not { State: GrantState.Active } || grant.CurrentChallenge != challenge)
                return false;
            grant.LivenessDeadline = grant.ChallengeIssued + 6_000;
            grant.CurrentChallenge = null;
            return true;
        }
    }

    internal void Revoke(LabConnection connection)
    {
        lock (gate)
            End(Find(connection), GrantState.Revoked);
    }

    internal void Disconnect(LabConnection connection)
    {
        lock (gate)
        {
            if (connections.ContainsKey(connection))
            {
                End(Find(connection), GrantState.Disconnected);
                closed.Add(connection);
            }
        }
    }

    internal void Fail()
    {
        lock (gate)
        {
            failed = true;
            foreach (Grant? grant in connections.Values)
                End(grant, GrantState.Failed);
        }
    }

    internal GrantState? Status(LabConnection connection)
    {
        lock (gate)
            return Find(connection)?.State;
    }

    internal GrantState[] Trace(LabConnection connection)
    {
        lock (gate)
            return Find(connection)?.States.ToArray() ?? [];
    }

    private Grant? Find(LabConnection connection)
    {
        if (!connections.TryGetValue(connection, out Grant? grant) || grant is null)
            return null;

        long time = now();
        bool expired = grant.State switch
        {
            GrantState.Pending => time >= grant.ApprovalDeadline,
            GrantState.Issued => time >= grant.ActivationDeadline || time >= grant.HardDeadline,
            GrantState.Active => time >= grant.LivenessDeadline || time >= grant.HardDeadline,
            _ => false
        };
        if (expired)
            End(grant, GrantState.Expired);
        return grant;
    }

    private static void End(Grant? grant, GrantState terminal)
    {
        if (grant is not { State: GrantState.Pending or GrantState.Issued or GrantState.Active })
            return;
        if (grant.State == GrantState.Active)
            grant.To(GrantState.Revoking);
        grant.CurrentChallenge = null;
        grant.To(terminal);
    }

    private static bool ValidId(string value) =>
        value.Length == 32 && value.All(ch => ch is >= '0' and <= '9' or >= 'a' and <= 'f');
}

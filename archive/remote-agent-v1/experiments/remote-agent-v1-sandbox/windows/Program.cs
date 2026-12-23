using System.Runtime.InteropServices;
using System.Text.Encodings.Web;
using System.Text.Json;

namespace RemoteAgent.Sandbox;

internal static class Program
{
    internal static int Main(string[] args)
    {
        if (args is ["--restricted-r1-transport", var restrictedDirectory])
            return OperatingSystem.IsWindows() ? R1RestrictedTransport.Run(restrictedDirectory).GetAwaiter().GetResult() : 2;

        if (args is ["--tls-r1", var matrixDirectory])
            return OperatingSystem.IsWindows() ? TlsR1Host.Run(matrixDirectory).GetAwaiter().GetResult() : 2;

        if (args is ["--rc-os03", var raceEvidence])
            return OperatingSystem.IsWindows() ? RcConcurrency.Run(raceEvidence) : 2;

        if (args is ["--android-interop", var scratch, var pin])
        {
            if (!OperatingSystem.IsWindows()) return 2;
            return AndroidInterop.Run(scratch, pin).GetAwaiter().GetResult();
        }
        if (args is ["--worker-crash"] or ["--worker-fresh", _])
        {
            LabTests.WorkerProcess(args);
            return 0;
        }

        if (args is not ["--evidence", _])
        {
            Console.Error.WriteLine("Run the sandbox with run-tests.ps1.");
            return 2;
        }

        var results = new List<Result>();
        string machine = $"{RuntimeInformation.OSDescription}; {RuntimeInformation.ProcessArchitecture}; {RuntimeInformation.FrameworkDescription}";
        foreach (var test in LabTests.All())
        {
            string environment = $"{machine}; " + (test.Category == "A" ? "simulated state or recording sink" :
                "Windows-only local 127.0.0.1 test; ephemeral port");
            if (test.Category == "B" && !OperatingSystem.IsWindows())
            {
                results.Add(new Result(test.Id, "C", environment, test.Input, test.Expected,
                    "Windows-specific platform not available.", "NOT RUN"));
                continue;
            }

            try
            {
                string actual = test.Run();
                results.Add(new Result(test.Id, test.Category, environment, test.Input, test.Expected, actual, "PASS"));
                Console.WriteLine($"PASS {test.Id} {actual}");
            }
            catch (Exception ex)
            {
                results.Add(new Result(test.Id, test.Category, environment, test.Input, test.Expected,
                    $"{ex.GetType().Name}: {ex.Message}", "FAIL"));
                Console.WriteLine($"FAIL {test.Id} {ex.GetType().Name}: {ex.Message}");
            }
        }

        File.WriteAllText(args[1], JsonSerializer.Serialize(new { Environment = machine, Results = results },
            new JsonSerializerOptions { WriteIndented = true, Encoder = JavaScriptEncoder.UnsafeRelaxedJsonEscaping }) + "\n");

        return results.Any(result => result.Status == "FAIL") ? 1 : 0;
    }
}

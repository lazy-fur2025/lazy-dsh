[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$Connection,
    [Parameter(Mandatory)][string]$SandboxDll,
    [Parameter(Mandatory)][string]$TestSigningSession,
    [Parameter(Mandatory)][string]$JavaHome,
    [Parameter(Mandatory)][string]$AndroidJar,
    [Parameter(Mandatory)][string]$Aapt2,
    [Parameter(Mandatory)][string]$D8Jar,
    [Parameter(Mandatory)][string]$ApkSigJar
)

$ErrorActionPreference = 'Stop'
$fixture = Get-Content -LiteralPath $Connection -Raw | ConvertFrom-Json
$der = (Resolve-Path -LiteralPath (Join-Path $fixture.run 'broker-public.cer')).Path
$local = Join-Path $PSScriptRoot '.local'
if ((Get-Item -LiteralPath $local -Force).Attributes.HasFlag([System.IO.FileAttributes]::ReparsePoint)) {
    throw 'The sandbox .local directory must not point outside the experiment.'
}
$scratch = Join-Path $local ('android-interop-' + [Guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $scratch | Out-Null
$exec = [Diagnostics.ProcessStartInfo]::new()
$exec.FileName = (Get-Command dotnet -ErrorAction Stop).Source
$exec.UseShellExecute = $false
$exec.CreateNoWindow = $true
foreach ($argument in @((Resolve-Path -LiteralPath $SandboxDll).Path,'--android-interop',$scratch,$der)) {
    $exec.ArgumentList.Add($argument)
}
$process = [Diagnostics.Process]::Start($exec)
try {
    $portFile = Join-Path $scratch 'port.txt'
    $clock = [Diagnostics.Stopwatch]::StartNew()
    while (!(Test-Path -LiteralPath $portFile)) {
        if ($process.HasExited -or $clock.Elapsed.TotalSeconds -ge 12) {
            throw "Loopback TLS fixture did not start. Evidence: $scratch"
        }
        Start-Sleep -Milliseconds 100
    }
    $port = [int]::Parse((Get-Content -LiteralPath $portFile -Raw).Trim())
    $build = @{
        JavaHome=$JavaHome; AndroidJar=$AndroidJar; Aapt2=$Aapt2; D8Jar=$D8Jar
        ApkSigJar=$ApkSigJar; TlsPublicFixture=$scratch; TestSigningSession=$TestSigningSession
    }
    $buildOutput = & (Join-Path $PSScriptRoot 'build-android.ps1') @build
    $buildOutput | ForEach-Object { Write-Output $_ }
    $readyLine = $buildOutput | Where-Object { $_ -is [string] -and $_.StartsWith('Android APKs verified in ') } | Select-Object -Last 1
    if (!$readyLine) { throw 'Android TLS fixture APKs were not built.' }
    $apks = $readyLine.Substring('Android APKs verified in '.Length)
    & (Join-Path $PSScriptRoot 'run-android-isolation.ps1') -Connection $Connection -ApkDirectory $apks -TlsPort $port
    if (!$process.WaitForExit(12000) -or $process.ExitCode -ne 0) {
        throw "Windows did not attest both Android TLS attempts. Evidence: $scratch"
    }
    $report = Get-Content -LiteralPath (Join-Path $scratch 'android-interop.json') -Raw | ConvertFrom-Json
    if (!$report.Passed -or $report.Attempts.Count -ne 2) { throw "Missing TLS transcript evidence: $scratch" }
    Write-Output "PASS Conscrypt + Schannel fixture. Evidence: $scratch"
}
finally {
    if (!$process.HasExited) {
        if (!$process.WaitForExit(2000)) { $process.Kill() }
    }
    $process.Dispose()
}

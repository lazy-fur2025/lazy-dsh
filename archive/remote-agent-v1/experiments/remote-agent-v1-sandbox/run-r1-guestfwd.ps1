[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$SandboxDll,
    [Parameter(Mandatory)][string]$SdkRoot,
    [Parameter(Mandatory)][string]$Adb
)

$ErrorActionPreference = 'Stop'
$local = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '.local')).Path
if ((Get-Item -LiteralPath $local -Force).Attributes.HasFlag([IO.FileAttributes]::ReparsePoint)) {
    throw 'The experiment path must not be a link.'
}
$run = Join-Path $local ('r1-guestfwd-' + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $run | Out-Null
$startup = [Diagnostics.ProcessStartInfo]::new()
$startup.FileName = (Get-Command dotnet -ErrorAction Stop).Source
$startup.UseShellExecute = $false
$startup.CreateNoWindow = $true
foreach ($argument in @((Resolve-Path -LiteralPath $SandboxDll).Path,'--restricted-r1-transport',$run)) {
    $startup.ArgumentList.Add($argument)
}
$process = [Diagnostics.Process]::Start($startup)
$config = $null
$checks = [ordered]@{ Id='C-restricted-guestfwd'; Status='FAIL'; NoReverse=$false; NoRoutableDefault=$false;
    GuestBytes=$null; WindowsBlocks=0; ExpectedBytesEachWay=98304; Error=$null }
try {
    $timer = [Diagnostics.Stopwatch]::StartNew()
    $portFile = Join-Path $run 'port.txt'
    while (!(Test-Path -LiteralPath $portFile)) {
        if ($process.HasExited -or $timer.Elapsed.TotalSeconds -ge 12) { throw 'Loopback fixture did not start.' }
        Start-Sleep -Milliseconds 100
    }
    $port = [int](Get-Content -LiteralPath $portFile -Raw)
    if ($port -lt 49152 -or $port -gt 65535) { throw 'Expected ephemeral fixture port.' }
    $target = & (Join-Path $PSScriptRoot 'start-test-avd.ps1') -SdkRoot $SdkRoot -Adb $Adb -ConsolePort 5568 -AdbPort 15389 -RestrictedFixturePort $port
    $line = $target | Where-Object { $_ -is [string] -and $_.StartsWith('Ready: ') } | Select-Object -Last 1
    if (!$line) { throw 'Disposable test emulator did not report ready.' }
    $config = Join-Path $line.Substring('Ready: '.Length) 'connection.json'
    $state = Get-Content -LiteralPath $config -Raw | ConvertFrom-Json
    if ($state.serial -ne 'emulator-5568' -or $state.adbPort -ne 15389) { throw 'Unexpected AVD identity.' }
    function Guest {
        param([string[]]$Arguments)
        $value = & $Adb -P 15389 -s emulator-5568 @Arguments
        if ($LASTEXITCODE) { throw "Stage failed: $($Arguments[0])" }
        $value
    }
    if (("$(Guest @('shell','getprop','ro.kernel.qemu'))").Trim() -ne '1') { throw 'Emulator identity not verified.' }
    Guest @('root') | Out-Null
    Guest @('wait-for-device') | Out-Null
    if (("$(Guest @('shell','id','-u'))").Trim() -ne '0') { throw 'The disposable AOSP guest lacks test administration.' }
    Guest @('shell','svc','wifi','disable') | Out-Null
    Guest @('shell','ip','link','set','wlan0','down') | Out-Null
    Guest @('shell','ip','addr','add','172.31.250.10/24','dev','eth1') | Out-Null
    Guest @('shell','ip','link','set','eth1','up') | Out-Null
    Guest @('shell','ip','route','replace','172.31.250.0/24','dev','eth1','src','172.31.250.10','table','171') | Out-Null
    Guest @('shell','ip','rule','add','pref','100','to','172.31.250.100/32','lookup','171') | Out-Null
    $routed = Guest @('shell','ip','route','get','172.31.250.100') | Out-String
    $ipv4 = Guest @('shell','ip','route','show','table','all') | Out-String
    $ipv6 = Guest @('shell','ip','-6','route','show','table','all') | Out-String
    $defaults = @(($ipv4 + $ipv6) -split '\r?\n' |
        Where-Object { $_ -match '^default (?!dev dummy0\b)' -and $_ -notmatch '\blinkdown\b' })
    $checks.NoRoutableDefault = $routed -match 'dev eth1' -and $defaults.Count -eq 0
    $checks.NoReverse = !(Guest @('reverse','--list') | Out-String).Trim()
    if (!$checks.NoRoutableDefault -or !$checks.NoReverse) { throw 'Restricted transport could not be proven.' }

    $command = "( head -c 32768 /dev/zero | tr '\000' 1; head -c 32768 /dev/zero | tr '\000' 2; head -c 32768 /dev/zero | tr '\000' 3 ) | timeout 9 toybox nc -w 4 172.31.250.100 19443 | wc -c"
    $checks.GuestBytes = [int](Guest @('shell',$command) | Out-String).Trim()
    if (!$process.WaitForExit(7000) -or $process.ExitCode) { throw 'The loopback receiver did not finish.' }
    $count = Get-Content -LiteralPath (Join-Path $run 'restricted-transport.json') -Raw | ConvertFrom-Json
    $checks.WindowsBlocks = [int]$count.ActualBlocks
    if ($checks.GuestBytes -ne $checks.ExpectedBytesEachWay -or $checks.WindowsBlocks -ne 3) {
        throw 'Synthetic stream counts did not match.'
    }
    $checks.Status = 'PASS'
}
catch {
    $checks.Error = $_.Exception.Message
    throw
}
finally {
    if (!$process.HasExited) { $process.Kill() }
    $process.Dispose()
    $checks | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $run 'guestfwd-result.json') -Encoding utf8
    if ($config) { & (Join-Path $PSScriptRoot 'run-android-isolation.ps1') -Connection $config -Stop }
    Write-Output "R1 restricted transport evidence: $run"
}

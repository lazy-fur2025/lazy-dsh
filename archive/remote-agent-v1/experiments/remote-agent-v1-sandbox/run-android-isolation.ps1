[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$Connection,
    [string]$ApkDirectory,
    [ValidateRange(49152,65535)][int]$TlsPort,
    [switch]$Stop
)

$ErrorActionPreference = 'Stop'
$record = Get-Content -LiteralPath $Connection -Raw | ConvertFrom-Json
$serial = [string]$record.serial
$adb = [string]$record.adb
$port = [int]$record.adbPort
if ($serial -notmatch '^emulator-(55[5-9][0-9]|56[0-8][0-9])$' -or $port -lt 15037 -or $port -gt 15999) {
    throw 'Expected the dedicated sandbox emulator and adb server.'
}

function Guest {
    param([string[]]$Arguments)
    $response = & $adb -P $port -s $serial @Arguments
    if ($LASTEXITCODE -ne 0) { throw "Fixture adb command failed: $($Arguments[0])" }
    return $response
}

if ((Guest @('shell','getprop','ro.kernel.qemu') | Out-String).Trim() -ne '1') {
    throw 'Refusing to target an unverified emulator.'
}
if ($Stop) {
    Guest @('emu','kill') | Out-Null
    & $adb -P $port kill-server | Out-Null
    return
}
if (!$ApkDirectory) { throw 'Provide the current experiment APK directory.' }

$installPackages = if ($TlsPort) { @('broker') } else { @('broker','engine','outsider') }
foreach ($name in $installPackages) {
    $apk = (Resolve-Path -LiteralPath (Join-Path $ApkDirectory "$name.apk")).Path
    Guest @('install','-r',$apk) | Out-Null
}
Guest @('shell','input','keyevent','82') | Out-Null
Guest @('logcat','-c') | Out-Null

function Tap-Label {
    param([string]$Label)
    for ($attempt = 0; $attempt -lt 8; $attempt++) {
        Guest @('shell','uiautomator','dump','/sdcard/remote-sandbox-hierarchy.xml') | Out-Null
        $ui = Guest @('shell','cat','/sdcard/remote-sandbox-hierarchy.xml') | Out-String
        if ($ui) {
            [xml]$parsed = $ui
            $item = $parsed.SelectNodes('//node') | Where-Object { $_.GetAttribute('text') -eq $Label } | Select-Object -First 1
            if ($item -and $item.GetAttribute('bounds') -match '^\[(\d+),(\d+)\]\[(\d+),(\d+)\]$') {
                $x = [int](([int]$Matches[1] + [int]$Matches[3]) / 2)
                $y = [int](([int]$Matches[2] + [int]$Matches[4]) / 2)
                Guest @('shell','input','tap',"$x","$y") | Out-Null
                return
            }
        }
        Start-Sleep -Milliseconds 500
    }
    throw "Unable to locate a sandbox-only native control: $Label"
}

function Wait-Evidence {
    param([string]$Pattern)
    $deadline = [DateTimeOffset]::UtcNow.AddSeconds(22)
    do {
        $observed = Guest @('logcat','-d','-s','RemoteSandbox:I','*:S') | Out-String
        if ($observed -match $Pattern) { return $observed }
        Start-Sleep -Milliseconds 300
    } while ([DateTimeOffset]::UtcNow -lt $deadline)
    throw "Expected test evidence was absent: $Pattern"
}

if ($TlsPort) {
    try {
        Guest @('reverse',"tcp:$TlsPort","tcp:$TlsPort") | Out-Null
        Guest @('shell','am','start','-W','-n','dev.dsh.remote.sandbox.broker/.BrokerActivity') | Out-Null
        Tap-Label 'Verify TLS on the emulator loopback'
        $log = Wait-Evidence 'P3-A01 (handshake_markers=2|FAIL|NOT RUN)'
        $log = $log -replace '(TLS_TEST_PUBLIC_DER )[a-zA-Z0-9+/=]+','$1[public fixture omitted]'
        [IO.File]::WriteAllText((Join-Path $record.run 'android-tls-probe.log'), $log)
        if ($log -notmatch 'P3-A01 handshake_markers=2 profile=(AndroidOpenSSL|Conscrypt) TLS_AES_') {
            throw 'The Android TLS marker test did not pass.'
        }
        Write-Output "Android TLS marker evidence: $($record.run)"
    }
    finally {
        Guest @('reverse','--remove',"tcp:$TlsPort") | Out-Null
    }
    return
}

Guest @('shell','am','start','-W','-n','dev.dsh.remote.sandbox.broker/.BrokerActivity') | Out-Null
Tap-Label 'Run disposable Keystore and same-UID checks'
$null = Wait-Evidence 'I06-A same_uid=true distinct_pid=true fixed_proof=true'
Tap-Label 'Show test TLS public certificate'
$null = Wait-Evidence 'TLS_TEST_PUBLIC_DER [a-zA-Z0-9+/=]+'
foreach ($name in @('engine','outsider')) {
    Guest @('shell','am','start','-W','-n',"dev.dsh.remote.sandbox.$name/dev.dsh.remote.sandbox.probe.EngineProbeActivity") | Out-Null
    Tap-Label 'Run isolated UID and Binder probes'
    $null = if ($name -eq 'engine') {
        Wait-Evidence 'package=dev\.dsh\.remote\.sandbox\.engine allowed=true rejected=false'
    } else {
        Wait-Evidence 'package=dev\.dsh\.remote\.sandbox\.outsider allowed=false rejected=true'
    }
}
$evidence = Guest @('logcat','-d','-s','RemoteSandbox:I','*:S') | Out-String
$checks = @(
    'I06-A broker_fixed_proof=true uid=(\d+)',
    'I06-A same_uid=true distinct_pid=true fixed_proof=true',
    'I06-B alias_absent=true caller_uid=(\d+)',
    'I06-B private_service_denied=true',
    'I06-C package=dev\.dsh\.remote\.sandbox\.engine allowed=true rejected=false',
    'I06-C package=dev\.dsh\.remote\.sandbox\.outsider allowed=false rejected=true',
    'B1-03 unregistered_operation_rejected=true'
)
$encoded = [regex]::Match($evidence,'TLS_TEST_PUBLIC_DER ([a-zA-Z0-9+/=]+)').Groups[1].Value
[IO.File]::WriteAllBytes((Join-Path $record.run 'broker-public.cer'), [Convert]::FromBase64String($encoded))
$sanitized = $evidence -replace '(TLS_TEST_PUBLIC_DER )[a-zA-Z0-9+/=]+','$1[public fixture omitted]'
[IO.File]::WriteAllText((Join-Path $record.run 'android-isolation.log'), $sanitized)
foreach ($pattern in $checks) {
    if ($evidence -notmatch $pattern) { throw "Required platform observation absent: $pattern" }
}
if ($evidence -match 'PROBE_ERROR|I06-A ERROR|unregistered_operation_rejected=false|private_service_denied=false|alias_absent=false') {
    throw 'The logs show a platform or boundary failure.'
}
$brokerUid = [regex]::Match($evidence,'broker_fixed_proof=true uid=(\d+)').Groups[1].Value
$uids = [regex]::Matches($evidence, 'alias_absent=true caller_uid=(\d+)') | ForEach-Object { $_.Groups[1].Value } | Sort-Object -Unique
if ($uids.Count -ne 2 -or $brokerUid -in $uids) { throw 'Expected two independent non-Broker test UIDs.' }
Write-Output "PASS I06-A/I06-B/I06-C platform checks; evidence: $($record.run)"

[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$Connection,
    [Parameter(Mandatory)][string]$SandboxDll,
    [Parameter(Mandatory)][string]$JavaHome,
    [Parameter(Mandatory)][string]$AndroidJar,
    [Parameter(Mandatory)][string]$Aapt2,
    [Parameter(Mandatory)][string]$D8Jar,
    [Parameter(Mandatory)][string]$ApkSigJar
)

$ErrorActionPreference = 'Stop'
$local = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '.local')).Path
if ((Get-Item -LiteralPath $local -Force).Attributes.HasFlag([IO.FileAttributes]::ReparsePoint)) {
    throw 'The experiment directory cannot be a link.'
}
$configPath = (Resolve-Path -LiteralPath $Connection).Path
if (!$configPath.StartsWith($local + [IO.Path]::DirectorySeparatorChar, [StringComparison]::OrdinalIgnoreCase)) {
    throw 'Use the connection record of the disposable local test AVD.'
}
$config = Get-Content -LiteralPath $configPath -Raw | ConvertFrom-Json
$serial = [string]$config.serial
$adb = [string]$config.adb
$adbPort = [int]$config.adbPort
if ($serial -notmatch '^emulator-(55[5-9][0-9]|56[0-8][0-9])$' -or $adbPort -lt 15037 -or $adbPort -gt 15999) {
    throw 'Expected the explicitly targeted sandbox emulator.'
}
function Guest {
    param([string[]]$ArgumentList)
    $output = & $adb -P $adbPort -s $serial @ArgumentList
    if ($LASTEXITCODE) { throw "Sandbox emulator operation failed: $($ArgumentList[0])" }
    $output
}
$routes = @(Guest @('shell','ip','route','show','table','all')) + @(Guest @('shell','ip','-6','route','show','table','all'))
if (("$(Guest @('shell','getprop','ro.kernel.qemu'))").Trim() -ne '1' -or
        ($routes | Where-Object { $_ -match '^\s*default\s+(?!dev dummy0\b)' -and $_ -notmatch '\blinkdown\b' })) {
    throw 'The sandbox emulator must have no routable default network.'
}
if ($config.restrictedFixturePort) {
    throw 'Use the disposable AVD without the optional guestfwd adapter for the TLS matrix.'
}
$run = Join-Path $local ('tls-r1-' + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $run | Out-Null
$process = $null
$mapped = [Collections.Generic.List[int]]::new()
$package = 'dev.dsh.remote.sandbox.broker'
$publicFileNames = @('client-keystore.cer','client-memory.cer','client-tls-profile.cer','client-unpaired.cer')
$publicStorage = "/sdcard/Android/data/$package/files"
$installed = $false

function Wait-File {
    param([string]$Path)
    $clock = [Diagnostics.Stopwatch]::StartNew()
    while (!(Test-Path -LiteralPath $Path)) {
        if ($process.HasExited -or $clock.Elapsed.TotalSeconds -ge 15) { throw "Host fixture did not write $Path" }
        Start-Sleep -Milliseconds 120
    }
}
function Tap-Fixture {
    param([string]$Label)
    for ($i=0; $i -lt 8; $i++) {
        Guest @('shell','uiautomator','dump','/sdcard/r1-tls-test-hierarchy.xml') | Out-Null
        [xml]$doc = Guest @('shell','cat','/sdcard/r1-tls-test-hierarchy.xml') | Out-String
        $node = $doc.SelectNodes('//node') | Where-Object {
            $_.GetAttribute('package') -eq $package -and $_.GetAttribute('text') -eq $Label
        } | Select-Object -First 1
        if ($node -and $node.GetAttribute('bounds') -match '^\[(\d+),(\d+)\]\[(\d+),(\d+)\]$') {
            $x = [int](([int]$Matches[1] + [int]$Matches[3]) / 2)
            $y = [int](([int]$Matches[2] + [int]$Matches[4]) / 2)
            Guest @('shell','input','tap',"$x","$y") | Out-Null
            return
        }
        Start-Sleep -Milliseconds 400
    }
    throw "R1 native button not found: $Label"
}
function Read-LabLog {
    Guest @('logcat','-d','-s','RemoteTlsR1:I','KeyStore:I','NativeCrypto:E','*:S') | Out-String
}
function Wait-LabLog {
    param([string]$Pattern)
    $clock = [Diagnostics.Stopwatch]::StartNew()
    do {
        $lines = Read-LabLog
        if ($lines -match $Pattern -or $lines -match 'RemoteTlsR1: FATAL') { return $lines }
        Start-Sleep -Milliseconds 200
    } while ($clock.Elapsed.TotalSeconds -lt 65)
    throw "R1 Android fixture did not reach the expected log marker."
}
function Save-Log {
    param([string]$Data)
    $safe = $Data -replace '(SPKI (?:keystore|memory|tls-profile) )[a-zA-Z0-9+/=]+','$1[public key omitted]'
    $safe = $safe -replace '0x[0-9a-fA-F]{6,}','[address]'
    [IO.File]::WriteAllText((Join-Path $run 'android-matrix.log'), $safe)
}

try {
    $info = [Diagnostics.ProcessStartInfo]::new()
    $info.FileName = (Get-Command dotnet -ErrorAction Stop).Source
    $info.UseShellExecute = $false
    $info.CreateNoWindow = $true
    foreach ($word in @((Resolve-Path -LiteralPath $SandboxDll).Path,'--tls-r1',$run)) { $info.ArgumentList.Add($word) }
    $process = [Diagnostics.Process]::Start($info)
    $portFile = Join-Path $run 'port.txt'
    Wait-File $portFile
    $port = [int]::Parse((Get-Content -LiteralPath $portFile -Raw).Trim())
    if ($port -lt 49152 -or $port -gt 65528) { throw 'Expected private dynamic ports.' }
    $build = @{
        JavaHome=$JavaHome; AndroidJar=$AndroidJar; Aapt2=$Aapt2; D8Jar=$D8Jar; ApkSigJar=$ApkSigJar
        R1PublicFixture=$run; BrokerOnly=$true
    }
    $output = & (Join-Path $PSScriptRoot 'build-android.ps1') @build
    $output | Write-Output
    $directory = $output | Where-Object {
        $_ -is [string] -and $_.StartsWith('Android APKs verified in ')
    } | Select-Object -Last 1
    if (!$directory) { throw 'Could not build the R1 diagnostic APK.' }
    $apk = Join-Path $directory.Substring('Android APKs verified in '.Length) 'broker.apk'
    Guest @('install',$apk) | Out-Null
    $installed = $true
    Guest @('shell','input','keyevent','82') | Out-Null
    Guest @('logcat','-c') | Out-Null
    Guest @('shell','am','start','-W','-n',"$package/.BrokerActivity") | Out-Null
    Tap-Fixture 'R1 prepare TLS experiment keys'
    $initial = Wait-LabLog 'RemoteTlsR1: PROVISIONED'
    Save-Log $initial
    foreach ($key in @('keystore','memory','tls-profile')) {
        $match = [regex]::Match($initial, "SPKI $key ([a-zA-Z0-9+/=]+)")
        if (!$match.Success) { throw "Missing diagnostic public key $key" }
        [IO.File]::WriteAllBytes((Join-Path $run "public-$key.spki"), [Convert]::FromBase64String($match.Groups[1].Value))
    }
    [IO.File]::WriteAllText((Join-Path $run 'public-keys-ready'), '')
    Wait-File (Join-Path $run 'client-certs-ready')
    foreach ($name in $publicFileNames) {
        Guest @('push',(Join-Path $run $name),"$publicStorage/$name") | Out-Null
    }

    $before = Guest @('reverse','--list') | Out-String
    if ($before.Trim()) { throw 'The disposable test AVD already has a reverse mapping.' }
    for ($i=0; $i -lt 8; $i++) {
        $thisPort = $port + $i
        Guest @('reverse','--no-rebind',"tcp:$thisPort","tcp:$thisPort") | Out-Null
        $mapped.Add($thisPort)
    }
    $active = Guest @('reverse','--list') | Out-String
    foreach ($thisPort in $mapped) {
        if ($active -notmatch "tcp:$thisPort tcp:$thisPort(?:\s|$)") { throw "Missing experiment mapping tcp:$thisPort" }
    }
    Tap-Fixture 'R1 run TLS diagnostic matrix'
    $end = Wait-LabLog 'RemoteTlsR1: MATRIX_DONE count=8'
    Save-Log $end
    if ($end -notmatch 'RemoteTlsR1: MATRIX_DONE count=8') { throw 'The Android matrix did not complete.' }
    if (!$process.WaitForExit(15000) -or $process.ExitCode) { throw 'The Windows matrix did not finish.' }
    $windows = Get-Content -LiteralPath (Join-Path $run 'windows-matrix.json') -Raw | ConvertFrom-Json
    $dPositive = @($windows.Results | Where-Object Id -in @('D-context-keystore-tls1','D-context-keystore-tls2'))
    $wrongClient = $windows.Results | Where-Object Id -eq 'D-context-wrong-client'
    if ($dPositive.Count -ne 2 -or ($dPositive | Where-Object Status -ne 'PASS') -or
        ($end -notmatch 'RESULT D-context-keystore-tls1 PASS') -or ($end -notmatch 'RESULT D-context-keystore-tls2 PASS') -or
        $wrongClient.Status -ne 'EXPECTED_REJECTION' -or ($end -notmatch 'RESULT D-context-wrong-client FAIL') -or
        ($end -notmatch 'STAGE D-context-wrong-server-pin server_pin=DENIED') -or
        ($end -notmatch 'RESULT D-context-wrong-server-pin FAIL')) {
        throw "The restored-profile acceptance did not pass. Results: $run"
    }
    Write-Output "R1 matrix completed. Full restored-profile acceptance passed. Results: $run"
}
finally {
    try {
        foreach ($thisPort in $mapped) { Guest @('reverse','--remove',"tcp:$thisPort") | Out-Null }
        $after = Guest @('reverse','--list') | Out-String
        $remaining = @($after -split '\r?\n' | Where-Object { $_.Trim() }).Count
        [IO.File]::WriteAllText((Join-Path $run 'reverse-lifecycle.log'), "owned created=$($mapped.Count); remaining mappings=$remaining")
        if ($installed) {
            if (!(Test-Path -LiteralPath (Join-Path $run 'android-matrix.log'))) { Save-Log (Read-LabLog) }
            Guest @('uninstall',$package) | Out-Null
        }
    }
    finally {
        if ($process) {
            if (!$process.HasExited -and !$process.WaitForExit(2000)) { $process.Kill() }
            $process.Dispose()
        }
        Write-Output "Evidence directory: $run"
    }
}

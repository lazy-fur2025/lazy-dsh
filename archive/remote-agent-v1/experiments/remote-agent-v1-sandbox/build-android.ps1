[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$JavaHome,
    [Parameter(Mandatory)][string]$AndroidJar,
    [Parameter(Mandatory)][string]$Aapt2,
    [Parameter(Mandatory)][string]$D8Jar,
    [Parameter(Mandatory)][string]$ApkSigJar,
    [string]$TlsPublicFixture,
    [string]$TestSigningSession,
    [string]$R1PublicFixture,
    [switch]$BrokerOnly
)

$ErrorActionPreference = 'Stop'
$root = $PSScriptRoot
$local = Join-Path $root '.local'
if ((Test-Path -LiteralPath $local) -and (Get-Item -LiteralPath $local -Force).Attributes.HasFlag([System.IO.FileAttributes]::ReparsePoint)) {
    throw 'The sandbox .local directory must not point outside the experiment.'
}
$run = Join-Path $local ('android-' + [Guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $run -Force | Out-Null
$java = Join-Path $JavaHome 'bin/java.exe'
$javac = Join-Path $JavaHome 'bin/javac.exe'
$jar = Join-Path $JavaHome 'bin/jar.exe'
$keytool = Join-Path $JavaHome 'bin/keytool.exe'
$python = (Get-Command python -ErrorAction Stop).Source
$javaTemp = Join-Path $run 'tmp'
New-Item -ItemType Directory -Path $javaTemp | Out-Null
$jarTempOption = "-J-Djava.io.tmpdir=$javaTemp"

function Invoke-Checked {
    param([string]$Executable, [string[]]$Arguments)
    & $Executable @Arguments
    if ($LASTEXITCODE -ne 0) { throw "$([IO.Path]::GetFileName($Executable)) exited $LASTEXITCODE" }
}

$javaFolder = Join-Path $run 'config'
$signerFolder = Join-Path $run 'signer'
New-Item -ItemType Directory -Path $javaFolder,$signerFolder | Out-Null
$enableTls = $false
$port = 0
$assetArg = @()
if ($TlsPublicFixture -and $R1PublicFixture) { throw 'Choose a single TLS fixture.' }
if ($TlsPublicFixture) {
    $publicFixture = (Resolve-Path -LiteralPath $TlsPublicFixture).Path
    $parsed = [int]::Parse((Get-Content -LiteralPath (Join-Path $publicFixture 'port.txt') -Raw).Trim())
    if ($parsed -lt 49152 -or $parsed -gt 65535) { throw 'Expected a dynamically allocated test port.' }
    $port = $parsed
    $assets = Join-Path $run 'assets'
    $tlsAssets = Join-Path $assets 'tls'
    New-Item -ItemType Directory -Path $tlsAssets -Force | Out-Null
    foreach ($cert in @('root.cer', 'server.cer')) {
        Copy-Item -LiteralPath (Join-Path $publicFixture $cert) -Destination (Join-Path $tlsAssets $cert)
    }
    $enableTls = $true
    $assetArg = @((Join-Path $tlsAssets 'root.cer'), (Join-Path $tlsAssets 'server.cer'))
}
if ($R1PublicFixture) {
    $r1 = (Resolve-Path -LiteralPath $R1PublicFixture).Path
    $port = [int]::Parse((Get-Content -LiteralPath (Join-Path $r1 'port.txt') -Raw).Trim())
    if ($port -lt 49152 -or $port -gt 65535) { throw 'Expected a dynamically allocated test port.' }
    $assetArg = @('root.cer','server.cer') |
        ForEach-Object { (Resolve-Path -LiteralPath (Join-Path $r1 $_)).Path }
}
$r1Enabled = ([bool]$R1PublicFixture).ToString().ToLowerInvariant()
$javaConfig = "package dev.dsh.remote.sandbox.broker; final class TlsFixture { static final boolean Enabled = $($enableTls.ToString().ToLowerInvariant()); static final boolean R1 = $r1Enabled; static final int Port = $port; }"
$javaFile = Join-Path $javaFolder 'TlsFixture.java'
[IO.File]::WriteAllText($javaFile, $javaConfig)
$signerSource = Join-Path $root 'android/build/dev/dsh/remote/sandbox/build/SignApk.java'
Invoke-Checked $javac @('--release', '17', '-cp', $ApkSigJar, '-d', $signerFolder, $signerSource)
$fixtureKey = Join-Path $run 'fixture-signer.p12'
$keepSigner = $false
if ($TestSigningSession) {
    if ($TestSigningSession -notmatch '^android-signer-[a-f0-9]{32}$') {
        throw 'Expected a fresh experiment-only Android signing session name.'
    }
    $sessionRoot = Join-Path $local $TestSigningSession
    New-Item -ItemType Directory -Path $sessionRoot -Force | Out-Null
    if ((Get-Item -LiteralPath $sessionRoot -Force).Attributes.HasFlag([System.IO.FileAttributes]::ReparsePoint)) {
        throw 'The signing session must be local to this experiment.'
    }
    $fixtureKey = Join-Path $sessionRoot 'fixture-signer.p12'
    $keepSigner = $true
}
$priorSecret = [Environment]::GetEnvironmentVariable('REMOTE_SANDBOX_APK_SECRET', 'Process')
$secret = if ($keepSigner) { $priorSecret } else { [Convert]::ToHexString([Security.Cryptography.RandomNumberGenerator]::GetBytes(24)) }
if ($keepSigner -and $secret -notmatch '^[a-fA-F0-9]{48}$') {
    throw 'The signing session requires a fresh 24-byte hexadecimal process environment password.'
}
[Environment]::SetEnvironmentVariable('REMOTE_SANDBOX_APK_SECRET', $secret, 'Process')
try {
    if (!$keepSigner -or !(Test-Path -LiteralPath $fixtureKey)) {
        Invoke-Checked $keytool @('-genkeypair', '-storetype', 'PKCS12', '-keystore', $fixtureKey,
            '-storepass:env', 'REMOTE_SANDBOX_APK_SECRET', '-alias', 'fixture', '-dname',
            'CN=Disposable Remote Sandbox APK', '-keyalg', 'EC', '-groupname', 'secp256r1', '-validity', '1')
    }
    $modules = if ($BrokerOnly) { @('broker') } else { @('broker','engine','outsider') }
    foreach ($module in $modules) {
        $packageFolder = Join-Path $root "android/$module"
        $src = if ($module -eq 'broker') { $packageFolder } else { Join-Path $root 'android/probe' }
        $work = Join-Path $run $module
        $classes = Join-Path $work 'classes'
        $dex = Join-Path $work 'dex'
        New-Item -ItemType Directory -Path $classes,$dex -Force | Out-Null
        $javaSources = @(
            Get-ChildItem -LiteralPath $src,(Join-Path $root 'android/shared') -Recurse -Filter '*.java' -File |
                Select-Object -ExpandProperty FullName
        )
        if ($module -eq 'broker') { $javaSources += $javaFile }

        Invoke-Checked $javac (@('--release', '17', '-cp', $AndroidJar, '-d', $classes) + $javaSources)
        $classesJar = Join-Path $work 'classes.jar'
        Invoke-Checked $jar @($jarTempOption, '--create', '--file', $classesJar, '-C', $classes, '.')
        Invoke-Checked $java @('-cp', $D8Jar, 'com.android.tools.r8.D8', '--min-api', '29',
            '--lib', $AndroidJar, '--output', $dex, $classesJar)

        $unsigned = Join-Path $work 'unsigned.apk'
        Invoke-Checked $Aapt2 @('link', '-I', $AndroidJar, '--manifest', (Join-Path $packageFolder 'AndroidManifest.xml'), '-o', $unsigned)
        $extras = if ($module -eq 'broker') { $assetArg } else { @() }
        $zipEntries = "import sys, pathlib, zipfile; z=zipfile.ZipFile(sys.argv[1],'a'); z.write(sys.argv[2],'classes.dex'); [z.write(p,'assets/tls/'+pathlib.Path(p).name) for p in sys.argv[3:]]; z.close()"
        Invoke-Checked $python (@('-c', $zipEntries, $unsigned, (Join-Path $dex 'classes.dex')) + $extras)
        Invoke-Checked $java @('-cp', "$ApkSigJar$([IO.Path]::PathSeparator)$signerFolder",
            'dev.dsh.remote.sandbox.build.SignApk', $fixtureKey, $unsigned, (Join-Path $run "$module.apk"), 'fixture')
    }
    Write-Output "Android APKs verified in $run"
}
finally {
    [Environment]::SetEnvironmentVariable('REMOTE_SANDBOX_APK_SECRET', $priorSecret, 'Process')
    if (!$keepSigner -and (Test-Path -LiteralPath $fixtureKey)) { Remove-Item -LiteralPath $fixtureKey -Force }
}

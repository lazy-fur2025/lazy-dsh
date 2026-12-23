[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$SdkRoot,
    [Parameter(Mandatory)][string]$Adb,
    [ValidateRange(5554, 5680)][int]$ConsolePort = 5584,
    [ValidateRange(15037, 15999)][int]$AdbPort = 15381,
    [ValidateRange(49152, 65535)][int]$RestrictedFixturePort
)

$ErrorActionPreference = 'Stop'
if ($ConsolePort % 2 -ne 0) { throw 'The emulator console port must be an even number.' }
$emulator = Join-Path $SdkRoot 'emulator/emulator.exe'
$image = Join-Path $SdkRoot 'system-images/android-35/default/x86_64'
if (!(Test-Path -LiteralPath $emulator) -or !(Test-Path -LiteralPath (Join-Path $image 'system.img'))) {
    throw 'The local Android 35 emulator and test image are required.'
}
$local = Join-Path $PSScriptRoot '.local'
New-Item -ItemType Directory -Path $local -Force | Out-Null
if ((Get-Item -LiteralPath $local -Force).Attributes.HasFlag([System.IO.FileAttributes]::ReparsePoint)) {
    throw 'The sandbox .local directory must not point outside the experiment.'
}
$run = Join-Path $local ('avd-' + [Guid]::NewGuid().ToString('N'))
$avdUserDir = Join-Path $run 'home'
$avds = Join-Path $run 'avds'
$avd = Join-Path $avds 'remote_sandbox.avd'
New-Item -ItemType Directory -Path $avdUserDir,$avd -Force | Out-Null
$ini = @'
avd.ini.encoding=UTF-8
hw.device.name=remote_sandbox
abi.type=x86_64
image.sysdir.1=system-images/android-35/default/x86_64/
tag.id=default
hw.cpu.arch=x86_64
hw.cpu.ncore=2
hw.ramSize=1536
hw.lcd.width=480
hw.lcd.height=800
hw.lcd.density=160
hw.keyboard=yes
hw.gpu.enabled=yes
hw.gpu.mode=swiftshader_indirect
hw.audioInput=no
hw.camera.back=none
hw.camera.front=none
hw.sensors.orientation=no
disk.dataPartition.size=2G
PlayStore.enabled=false
fastboot.forceColdBoot=yes
'@
[IO.File]::WriteAllText((Join-Path $avd 'config.ini'), $ini)
[IO.File]::WriteAllText((Join-Path $avds 'remote_sandbox.ini'),
    "avd.ini.encoding=UTF-8$([Environment]::NewLine)path=$avd$([Environment]::NewLine)target=android-35")
$env:ANDROID_HOME = (Resolve-Path -LiteralPath $SdkRoot).Path
$env:ANDROID_SDK_ROOT = $env:ANDROID_HOME
$env:ANDROID_AVD_HOME = $avds
$env:ANDROID_USER_HOME = $avdUserDir
$env:ANDROID_EMULATOR_HOME = $avdUserDir
$env:ANDROID_SDK_HOME = $avdUserDir
$env:ANDROID_ADB_SERVER_PORT = "$AdbPort"
$env:ADB_VENDOR_KEYS = Join-Path $avdUserDir 'adbkey'
$env:ADB_LIBUSB = '1'
$env:ADB_LIBUSB_START_DETACHED = '1'
$env:ADB_MDNS_AUTO_CONNECT = '0'

$ports = @($ConsolePort, ($ConsolePort + 1), $AdbPort)
foreach ($port in $ports) {
    $guard = [Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback, $port)
    try { $guard.Start(1) } finally { $guard.Stop() }
}

# The default boot has no NIC. R1's optional diagnostics attach exactly one
# restricted userspace network with one guest-to-host loopback mapping.
$emulatorArgs = @('-avd','remote_sandbox','-port',"$ConsolePort",'-no-window','-no-audio','-no-boot-anim',
    '-no-snapshot','-no-metrics','-gpu','swiftshader_indirect','-qemu','-nic','none')
if ($RestrictedFixturePort) {
    $emulatorArgs += @('-netdev',
        "user,id=r1diag,net=172.31.250.0/24,restrict=on,ipv6=off,guestfwd=tcp:172.31.250.100:19443-tcp:127.0.0.1:$RestrictedFixturePort",
        '-device','virtio-net-pci,netdev=r1diag')
}
$startup = @{
    FilePath = $emulator
    ArgumentList = $emulatorArgs
    WindowStyle = 'Hidden'
    PassThru = $true
    RedirectStandardOutput = (Join-Path $run 'emulator.stdout.log')
    RedirectStandardError = (Join-Path $run 'emulator.stderr.log')
}
$process = Start-Process @startup
$serial = "emulator-$ConsolePort"
try {
    & $Adb -P $AdbPort --one-device $serial start-server | Out-Null
    if ($LASTEXITCODE -ne 0) { throw 'The isolated adb instance could not start.' }
    $deadline = [DateTimeOffset]::UtcNow.AddMinutes(3)
    $ready = $false
    do {
        if ($process.HasExited) { throw "The emulator exited. Logs: $run" }
        $boot = & $Adb -P $AdbPort -s $serial shell getprop sys.boot_completed 2>$null
        $ready = $LASTEXITCODE -eq 0 -and ("$boot".Trim() -eq '1')
        if (!$ready) { Start-Sleep -Seconds 2 }
    } while (!$ready -and [DateTimeOffset]::UtcNow -lt $deadline)
    if (!$ready) { throw "The test emulator did not boot before the deadline. Logs: $run" }

    & $Adb -P $AdbPort -s $serial shell cmd connectivity airplane-mode enable | Out-Null
    & $Adb -P $AdbPort -s $serial shell svc wifi disable | Out-Null
    $guest = & $Adb -P $AdbPort -s $serial shell getprop ro.kernel.qemu
    $links = (& $Adb -P $AdbPort -s $serial shell ip route show default | Out-String).Trim()
    if ("$guest".Trim() -ne '1' -or $links) { throw 'Cannot prove an emulator with no default guest route.' }
    @{ pid=$process.Id; serial=$serial; adbPort=$AdbPort; adb=$Adb; sdkRoot=$env:ANDROID_HOME; run=$run
       restrictedFixturePort=$RestrictedFixturePort } |
        ConvertTo-Json | Set-Content -LiteralPath (Join-Path $run 'connection.json') -Encoding utf8
    Write-Output "Ready: $run"
}
catch {
    if (!$process.HasExited) { Stop-Process -Id $process.Id }
    & $Adb -P $AdbPort kill-server | Out-Null
    throw
}

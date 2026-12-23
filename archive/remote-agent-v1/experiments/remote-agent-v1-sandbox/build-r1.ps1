[CmdletBinding()]
param()

$ErrorActionPreference = 'Stop'
$stage = Join-Path $PSScriptRoot '.local'
if ((Test-Path -LiteralPath $stage) -and (Get-Item -LiteralPath $stage -Force).Attributes.HasFlag([IO.FileAttributes]::ReparsePoint)) {
    throw 'The experiment build directory cannot be a link.'
}
$run = Join-Path $stage ('r1-windows-' + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $run -Force | Out-Null
$project = Join-Path $PSScriptRoot 'windows/RemoteAgent.Sandbox.csproj'
$intermediate = (Join-Path $run 'obj') + [IO.Path]::DirectorySeparatorChar
$properties = @("-p:BaseIntermediateOutputPath=$intermediate", "-p:MSBuildProjectExtensionsPath=$intermediate", '-p:UseSharedCompilation=false')
$settings = @{
    DOTNET_CLI_HOME=(Join-Path $run 'dotnet'); DOTNET_CLI_TELEMETRY_OPTOUT='1'
    DOTNET_NOLOGO='1'; DOTNET_GENERATE_ASPNET_CERTIFICATE='false'; DOTNET_CLI_WORKLOAD_UPDATE_NOTIFY_DISABLE='true'
    NUGET_PACKAGES=(Join-Path $run 'packages'); MSBUILD_USE_MSBUILD_SERVER='0'
}
$saved = @{}
$log = Join-Path $run 'build.log'
foreach ($key in $settings.Keys) {
    $saved[$key] = [Environment]::GetEnvironmentVariable($key, 'Process')
    [Environment]::SetEnvironmentVariable($key, $settings[$key], 'Process')
}
try {
    & dotnet restore $project --configfile (Join-Path $PSScriptRoot 'NuGet.Config') @properties 2>&1 |
        Tee-Object -FilePath $log | Write-Host
    if ($LASTEXITCODE) { throw "Restore failed: $log" }
    & dotnet build $project --no-restore --disable-build-servers -c Release -o (Join-Path $run 'bin') @properties 2>&1 |
        Tee-Object -FilePath $log -Append | Write-Host
    if ($LASTEXITCODE) { throw "Build failed: $log" }
    Join-Path $run 'bin/RemoteAgent.Sandbox.dll'
}
finally {
    foreach ($key in $saved.Keys) { [Environment]::SetEnvironmentVariable($key, $saved[$key], 'Process') }
}

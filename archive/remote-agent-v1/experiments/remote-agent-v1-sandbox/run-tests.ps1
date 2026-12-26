[CmdletBinding()]
param()

$ErrorActionPreference = 'Stop'
$root = $PSScriptRoot
$local = Join-Path $root '.local'
if ((Test-Path -LiteralPath $local) -and (Get-Item -LiteralPath $local -Force).Attributes.HasFlag([System.IO.FileAttributes]::ReparsePoint)) {
    throw 'The sandbox .local directory must not point outside the experiment.'
}
$run = Join-Path $local ('windows-' + [Guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $run -Force | Out-Null

$project = Join-Path $root 'windows/RemoteAgent.Sandbox.csproj'
$config = Join-Path $root 'NuGet.Config'
$out = Join-Path $run 'bin'
$intermediate = (Join-Path $run 'obj') + [System.IO.Path]::DirectorySeparatorChar
$restoreArgs = @("-p:BaseIntermediateOutputPath=$intermediate", "-p:MSBuildProjectExtensionsPath=$intermediate")
$buildLog = Join-Path $run 'build.log'
$cliHome = Join-Path $run 'dotnet'
$prior = @{}
$environment = @{
    DOTNET_CLI_HOME = $cliHome
    DOTNET_CLI_TELEMETRY_OPTOUT = '1'
    DOTNET_SKIP_FIRST_TIME_EXPERIENCE = '1'
    DOTNET_NOLOGO = '1'
    DOTNET_GENERATE_ASPNET_CERTIFICATE = 'false'
    DOTNET_CLI_WORKLOAD_UPDATE_NOTIFY_DISABLE = 'true'
    NUGET_PACKAGES = (Join-Path $run 'packages')
}
foreach ($name in $environment.Keys) {
    $prior[$name] = [Environment]::GetEnvironmentVariable($name, 'Process')
    [Environment]::SetEnvironmentVariable($name, $environment[$name], 'Process')
}
try {
    & dotnet restore $project --configfile $config @restoreArgs 2>&1 | Tee-Object -FilePath $buildLog
    if ($LASTEXITCODE -ne 0) { throw "Restore failed. Evidence: $buildLog" }
    & dotnet build $project --no-restore -c Release -o $out @restoreArgs 2>&1 | Tee-Object -FilePath $buildLog -Append
    if ($LASTEXITCODE -ne 0) { throw "Build failed. Evidence: $buildLog" }
    $json = Join-Path $run 'windows-tests.json'
    & dotnet (Join-Path $out 'RemoteAgent.Sandbox.dll') --evidence $json 2>&1 |
        Tee-Object -FilePath (Join-Path $run 'run.log')
    if ($LASTEXITCODE -ne 0) { throw "A test did not pass. Evidence: $run" }
    Write-Output "Evidence: $run"
}
finally {
    foreach ($name in $prior.Keys) {
        [Environment]::SetEnvironmentVariable($name, $prior[$name], 'Process')
    }
}

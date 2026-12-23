[CmdletBinding()]
param([string]$SandboxDll, [string]$Output)

$ErrorActionPreference = 'Stop'
if (!$SandboxDll) { $SandboxDll = & (Join-Path $PSScriptRoot 'build-r1.ps1') }
if (!$Output) {
    $Output = Join-Path $PSScriptRoot ('.local/p4-os03-' + [guid]::NewGuid().ToString('N') + '.json')
}
& dotnet (Resolve-Path -LiteralPath $SandboxDll).Path --rc-os03 $Output
if ($LASTEXITCODE) { throw "P4-OS03 did not pass. Evidence: $Output" }
Write-Output "Evidence: $Output"

param([Parameter(Mandatory)][int]$ServerPid)
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path "$PSScriptRoot/../../../../..").Path
$runtime = "$root/server/survival"
$process = Get-CimInstance Win32_Process -Filter "ProcessId = $ServerPid"
if (!$process -or $process.CommandLine -notmatch 'core[\\/]spigot-(26[.][23])[.]jar(?=["\s]|$)') {
    throw 'Supply the PID of the existing survival development server'
}
$version = $Matches[1]
$listener = Get-NetTCPConnection -State Listen -LocalPort 25501 -LocalAddress 127.0.0.1 -ErrorAction Stop
if ($listener.OwningProcess -ne $ServerPid) { throw 'The process does not own the local survival port' }
. "$PSScriptRoot/../../SpigotRuntime.ps1"
$spigot = Get-SpigotRuntime -Version $version
$classes = (New-Item -ItemType Directory -Force "$PSScriptRoot/../build/stack-probe").FullName
$cp = $spigot.Libraries -join [IO.Path]::PathSeparator
& javac --release 25 -encoding UTF-8 -cp $cp -d $classes "$PSScriptRoot/StackProbe.java" "$PSScriptRoot/StackProbeAttach.java"
if ($LASTEXITCODE) { throw 'Stack probe compilation failed' }
$agent = "$PSScriptRoot/../build/stack-probe-$([Guid]::NewGuid().ToString('N')).jar"
& jar --create --file $agent --manifest "$PSScriptRoot/stack-probe.mf" -C $classes .
if ($LASTEXITCODE) { throw 'Stack probe packaging failed' }
$report = "$classes/report-$([Guid]::NewGuid().ToString('N')).txt"
& java25 -cp $classes StackProbeAttach $ServerPid ([IO.Path]::GetFullPath($agent)) $report
if ($LASTEXITCODE) { throw 'Stack probe attach failed' }
for ($attempt = 0; $attempt -lt 30 -and !(Test-Path -LiteralPath $report); $attempt++) {
    Start-Sleep -Milliseconds 500
}
if (!(Test-Path -LiteralPath $report)) { throw 'Stack probe timed out; server may be paused' }
$result = Get-Content -Raw -LiteralPath $report
Write-Output $result
if (!$result.StartsWith('PASS:')) { throw 'Stack probe failed' }

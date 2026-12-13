$ErrorActionPreference = 'Stop'
$root = Resolve-Path "$PSScriptRoot/../../../.."
$bw = (Get-ChildItem "$root/server/bw/plugins/bedwars-plugin*.jar").FullName
New-Item -ItemType Directory -Force "$PSScriptRoot/build" | Out-Null
javac --release 8 -encoding UTF-8 -cp "$root/core/spigot-1.12.2.jar;$bw" -d "$PSScriptRoot/build" "$PSScriptRoot/src/top/luotiany1/bw/BwTeamChat.java"
if ($LASTEXITCODE) { throw 'Compilation failed' }
jar cf "$PSScriptRoot/BwTeamChat-1.0.1.jar" -C "$PSScriptRoot/build" top -C "$PSScriptRoot" plugin.yml
if ($LASTEXITCODE) { throw 'Packaging failed' }


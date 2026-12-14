$ErrorActionPreference='Stop'
Set-Location $PSScriptRoot
$server='../../../../server/survival'
$master=(Get-ChildItem "$server/plugins/SpigotMasterGAL-*.jar" | Select-Object -First 1).FullName
$cp="$server/bundler/libraries/*;$master"
New-Item -ItemType Directory -Force build/classes | Out-Null
javac -encoding UTF-8 -proc:none -cp $cp -d build/classes src/top/luotiany1/killfeed/KillFeed.java
if ($LASTEXITCODE) {throw 'compile failed'}
$version=((Select-String '^version: ' plugin.yml).Line -split ' ')[1]
jar cf "build/GALKillFeed-$version.jar" -C build/classes . plugin.yml names.properties
if ($LASTEXITCODE) {throw 'jar failed'}

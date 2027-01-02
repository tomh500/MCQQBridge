param([switch]$WorldProbe)
$ErrorActionPreference='Stop'
Set-Location $PSScriptRoot
$root=if($env:MCSERVER_ROOT){$env:MCSERVER_ROOT}else{'../../../../..'}
New-Item build/classes -ItemType Directory -Force|Out-Null
javac --release 17 -proc:none -encoding UTF-8 -cp "$root/core/spigot-1.12.2.jar" -d build/classes Practice.java
if($LASTEXITCODE){throw 'practice compile'}
jar --create --file build/DdzPractice-0.1.0.jar -C build/classes top plugin.yml
if($LASTEXITCODE){throw 'practice jar'}
if($WorldProbe){
  New-Item build/probe -ItemType Directory -Force|Out-Null
  javac --release 17 -proc:none -encoding UTF-8 -cp "$root/core/spigot-1.12.2.jar" -d build/probe test/WorldProbe.java
  if($LASTEXITCODE){throw 'world probe compile'}
  jar --create --file build/DdzWorldProbe-0.0.1.jar -C build/probe top -C test plugin.yml
  if($LASTEXITCODE){throw 'world probe jar'}
}

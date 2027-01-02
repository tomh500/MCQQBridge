$ErrorActionPreference='Stop'
Set-Location $PSScriptRoot
$root=if($env:MCSERVER_ROOT){$env:MCSERVER_ROOT}else{'../../../..'}
$cp="$root/core/spigot-1.12.2.jar;../../crossplay/build/SpigotMaster-0.4.9.jar"
New-Item build/classes,build/test -ItemType Directory -Force|Out-Null
$java=Get-ChildItem src -Recurse -Filter *.java
javac --release 17 -encoding UTF-8 -proc:none -cp $cp -d build/classes $java.FullName
if($LASTEXITCODE){throw 'compile'}
if(Test-Path Test.java){
 javac --release 17 -encoding UTF-8 -cp build/classes -d build/test Test.java
 if($LASTEXITCODE){throw 'tests'}
 java -ea -cp 'build/classes;build/test' top.luotiany1.ddz.Test
 if($LASTEXITCODE){throw 'rules'}
}
python generate-models.py
if($LASTEXITCODE){throw 'models'}
jar --create --file build/ddz.zip --no-manifest -C pack .
if($LASTEXITCODE){throw 'pack'}
jar --create --file build/GALDoudizhu-0.1.10.jar -C build/classes top plugin.yml config.yml
if($LASTEXITCODE){throw 'jar'}

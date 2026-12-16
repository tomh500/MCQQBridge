$ErrorActionPreference="Stop"
Set-Location $PSScriptRoot
$repo="$HOME/.m2/repository"
$deps=@("org/mockito/mockito-core/5.19.0/mockito-core-5.19.0.jar","net/bytebuddy/byte-buddy/1.17.7/byte-buddy-1.17.7.jar","net/bytebuddy/byte-buddy-agent/1.17.7/byte-buddy-agent-1.17.7.jar","org/objenesis/objenesis/3.3/objenesis-3.3.jar")|ForEach-Object {(Resolve-Path "$repo/$_").Path}
$root=if($env:MCSERVER_ROOT){$env:MCSERVER_ROOT}else{'../../../..'}
$cp="build/classes;build/test;$root/core/spigot-1.12.2.jar;$root/server/lobby/plugins/SpigotMasterGAL-0.4.8.jar;"+($deps -join ';')
javac --release 17 -proc:none -encoding UTF-8 -cp $cp -d build/test InteractionTest.java
if($LASTEXITCODE){throw 'test compile'}
java "-javaagent:$($deps[0])" -ea -cp $cp top.luotiany1.ddz.InteractionTest
if($LASTEXITCODE){throw 'interaction test'}

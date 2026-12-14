$ErrorActionPreference='Stop'
Set-Location $PSScriptRoot
$root=if($env:MCSERVER_ROOT){$env:MCSERVER_ROOT}else{'../../../..'}
$cp="$root/core/spigot-1.12.2.jar;$root/server/lobby/plugins/SpigotMasterGAL-0.4.7.jar"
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
jar --create --file build/classes/ddz.zip --no-manifest -C pack .
if($LASTEXITCODE){throw 'pack'}
# Pre-stack clients replace the previous server pack when entering a table.
$art=Join-Path $PSScriptRoot '../GALHub/build/art'
if (Test-Path "$art/layout.json") {
    $dir=New-Item -ItemType Directory -Force "build/overlay/assets/minecraft/textures/ui/galhub"
    foreach($key in (Get-Content "$art/layout.json" -Raw | ConvertFrom-Json).PSObject.Properties.Name) {
        if ($key -notmatch '^[a-z]+$') { throw 'Unexpected control name' }
        Copy-Item -LiteralPath "$art/$key.png" -Destination $dir.FullName
    }
    jar --update --file build/classes/ddz.zip -C build/overlay assets/minecraft/textures/ui/galhub
    if($LASTEXITCODE){throw 'menu pack merge'}
}
jar --create --file build/GALDoudizhu-0.1.1.jar -C build/classes . plugin.yml config.yml
if($LASTEXITCODE){throw 'jar'}

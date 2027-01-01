param(
    [Parameter(Mandatory=$true)][string]$PackRoot,
    [Parameter(Mandatory=$true)][string]$Certificate,
    [string]$BaseVersion='0.3.22',
    [string]$JavaHome='C:/Program Files/Java/jdk1.8.0_202'
)
$ErrorActionPreference='Stop'
$forge=(Resolve-Path "$PSScriptRoot/..").Path
$tools=(Resolve-Path "$PackRoot/_work/以太合并版/tools").Path
. "$tools/Environment.ps1"
$jdk=Get-EtherJdk $JavaHome
$libs=@(Get-EtherLibraries (Get-EtherMinecraft "$PackRoot/.minecraft") -Compile)
$build="$PSScriptRoot/build"
$dev="$forge/build/libs/ForgeMaster-$BaseVersion-dev.jar"
$base="$forge/build/libs/ForgeMaster-$BaseVersion-universal.jar"
$null=New-Item -ItemType Directory -Force "$build/classes","$build/tools","$build/libs"
& "$jdk/javac.exe" -encoding UTF-8 -proc:none -source 8 -target 8 -cp "$tools/forge-1.7.10-mcp.jar;$dev;$($libs -join ';')" -d "$build/classes" (Get-ChildItem "$PSScriptRoot/src" -Recurse -Filter '*.java').FullName
if($LASTEXITCODE){throw 'Forge 1.7.10 compilation failed'}
& "$jdk/jar.exe" cf "$build/adapter-dev.jar" -C "$build/classes" .
if($LASTEXITCODE){throw 'Adapter archive failed'}
$asm=$libs | Where-Object {$_ -match 'asm-all'} | Select-Object -First 1
& "$jdk/javac.exe" -encoding UTF-8 -cp $asm -d "$build/tools" "$tools/Remap.java"
if($LASTEXITCODE){throw 'Remapper compilation failed'}
& "$jdk/java.exe" -cp "$build/tools;$asm" top.luotiany1.ether.tools.Remap srg "$tools/mcp-stable-12" "$build/adapter-dev.jar" "$build/adapter.jar" "$tools/forge-1.7.10-srg.jar"
if($LASTEXITCODE){throw 'Adapter remap failed'}
python "$PSScriptRoot/package.py" "$base" "$build/adapter.jar" "$Certificate" "$build/libs" $BaseVersion
if($LASTEXITCODE){throw 'Package failed'}

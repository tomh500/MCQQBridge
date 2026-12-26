param(
    [string]$SpigotJar,
    [string]$MasterJar,
    [string]$DimensionsJar,
    [string]$FabricJar,
    [string]$ForgeJar,
    [string]$NeoForgeJar,
    [string]$SpigotVersion = '26.3'
)
# JDK 25. Exercise packaged clients with fake Bukkit players, no network or live server.
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem
# Match the declared versions, even when the build directory contains stale JARs.
function Get-ProgramVersion([string]$Descriptor) {
    $source = Get-Content -LiteralPath "$PSScriptRoot/$Descriptor" -Raw
    if ($source -notmatch '(?m)^version\s*[:=]\s*["'']?(\d+\.\d+\.\d+)(?=[+"''\s]|$)') {
        throw "Missing version in $Descriptor"
    }
    return $Matches[1]
}
if (!$MasterJar) {
    $version = Get-ProgramVersion 'spigot/src/main/resources/plugin.yml'
    $MasterJar = "$PSScriptRoot/build/SpigotMaster-$version-java25.jar"
}
if (!$DimensionsJar) {
    $version = Get-ProgramVersion '../spigotmod/dimensions/src/main/resources/plugin.yml'
    $DimensionsJar = "$PSScriptRoot/../spigotmod/build/ShengGalaDimensions-$version.jar"
}
if (!$FabricJar) {
    $version = Get-ProgramVersion 'fabric/build.gradle'
    $FabricJar = "$PSScriptRoot/fabric/build/libs/FabricMaster-$version-universal.jar"
}
if (!$ForgeJar) {
    $version = Get-ProgramVersion 'forge/build.gradle'
    $ForgeJar = "$PSScriptRoot/forge/build/libs/ForgeMaster-$version-universal.jar"
}
if (!$NeoForgeJar) {
    $version = Get-ProgramVersion 'neoforge/build.gradle'
    $NeoForgeJar = "$PSScriptRoot/neoforge/build/universal/NeoForgeMaster-$version-universal.jar"
}
$libraries = @()
if (!$SpigotJar) {
    . "$PSScriptRoot/../spigotmod/SpigotRuntime.ps1"
    $runtime = Get-SpigotRuntime -Version $SpigotVersion
    $SpigotJar = $runtime.Server
    $libraries = $runtime.Libraries
}
foreach ($file in $SpigotJar, $MasterJar, $DimensionsJar, $FabricJar, $ForgeJar, $NeoForgeJar) {
    if (!(Test-Path -LiteralPath $file -PathType Leaf)) { throw "Missing test input $file" }
}
$output = (New-Item -ItemType Directory -Force -Path "$PSScriptRoot/build/program-tests").FullName
$test = "$PSScriptRoot/../spigotmod/dimensions/src/test/java/top/luotiany1"
$separator = [IO.Path]::PathSeparator
$base = (@($MasterJar, $DimensionsJar, $SpigotJar) + $libraries) -join $separator
$archive = [IO.Compression.ZipFile]::OpenRead((Resolve-Path -LiteralPath $FabricJar).Path)
$clients = [ordered]@{}
try {
    $targets = @($archive.Entries | ForEach-Object {
        if ($_.FullName -match '^META-INF/jars/mastergal-client-sdk-fabric-([\d.]+)\.jar$') { $Matches[1] }
    })
    foreach ($target in (@('26.2','26.3','26.4') + $targets | Sort-Object -Unique)) {
        $name = "mastergal-client-sdk-fabric-$target.jar"
        $entry = $archive.GetEntry("META-INF/jars/$name")
        if (!$entry) { throw "Missing embedded SDK for $target" }
        $path = Join-Path $output $name
        [IO.Compression.ZipFileExtensions]::ExtractToFile($entry, $path, $true)
        $clients["Fabric $target"] = @($path, $FabricJar) -join $separator
    }
} finally { $archive.Dispose() }
$clients['Forge'] = $ForgeJar
$clients['NeoForge'] = $NeoForgeJar
foreach ($pair in $clients.GetEnumerator()) {
    Write-Output $pair.Key
    $classpath = @($pair.Value, $base) -join $separator
    & javac -proc:none -encoding UTF-8 -cp $classpath -d $output "$test/dimensions/OxygenTest.java" "$test/mcqq/crossplay/LunarProgramTest.java"
    if ($LASTEXITCODE) { throw "Compilation failed for $($pair.Key)" }
    & java -cp "$classpath$separator$output" top.luotiany1.mcqq.crossplay.LunarProgramTest $output
    if ($LASTEXITCODE) { throw "Program probe failed for $($pair.Key)" }
}

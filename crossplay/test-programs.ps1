param(
    [Parameter(Mandatory)][string]$SpigotJar,
    [string]$MasterJar = "$PSScriptRoot/build/SpigotMasterGAL-0.4.6-java25.jar",
    [string]$DimensionsJar = "$PSScriptRoot/../spigotmod/build/ShengGalaDimensions-0.2.9.jar",
    [string]$FabricJar = "$PSScriptRoot/fabric/build/libs/FabricMasterGAL-0.4.10-universal.jar",
    [string]$ForgeJar = "$PSScriptRoot/forge/build/libs/ForgeMaster-0.3.9-universal.jar",
    [string]$NeoForgeJar = "$PSScriptRoot/neoforge/build/universal/NeoForgeMaster-0.1.5-universal.jar"
)
# JDK 25. Exercise packaged clients with fake Bukkit players, no network or live server.
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem
foreach ($file in $SpigotJar, $MasterJar, $DimensionsJar, $FabricJar, $ForgeJar, $NeoForgeJar) {
    if (!(Test-Path -LiteralPath $file -PathType Leaf)) { throw "Missing test input $file" }
}
$output = (New-Item -ItemType Directory -Force -Path "$PSScriptRoot/build/program-tests").FullName
$test = "$PSScriptRoot/../spigotmod/dimensions/src/test/java/top/luotiany1"
$separator = [IO.Path]::PathSeparator
$base = @($MasterJar, $DimensionsJar, $SpigotJar) -join $separator
$archive = [IO.Compression.ZipFile]::OpenRead((Resolve-Path -LiteralPath $FabricJar).Path)
$clients = [ordered]@{}
try {
    foreach ($target in '26.2', '26.3', '26.4') {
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

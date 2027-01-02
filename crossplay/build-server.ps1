param(
    [string]$ServerRoot = "$PSScriptRoot/../../..",
    [string]$SpigotJar = "$ServerRoot/core/spigot-1.12.2.jar",
    [string]$BungeeJar = "$ServerRoot/core/BungeeCord.jar",
    [string]$FloodgateJar = "$ServerRoot/proxy/plugins/floodgate-bungee.jar",
    [string]$BedWarsJar = "$ServerRoot/server/bw/plugins/bedwars-plugin-21.11.2-spigot112.jar",
    [ValidateSet('All', 'SpigotMaster', 'BungeeMaster', 'SpigotMaster-GAL', 'BungeeMaster-GAL', 'MasterGALMenus')]
    [string]$Component = 'All',
    [ValidateSet('8', '25')]
    [string]$JavaRelease = '8',
    [string]$OutputDirectory = "$PSScriptRoot/build",
    [switch]$LegacySpigotName,
    [switch]$WithApiIndex
)

$ErrorActionPreference = 'Stop'
$classpaths = [ordered]@{}
if ($Component -in 'All', 'SpigotMaster', 'SpigotMaster-GAL', 'MasterGALMenus') {
    $classpaths.spigot = (Resolve-Path -LiteralPath $SpigotJar).Path
}
if ($Component -in 'All', 'BungeeMaster', 'BungeeMaster-GAL') {
    $classpaths.bungee = @(
        (Resolve-Path -LiteralPath $BungeeJar).Path
        (Join-Path $ServerRoot 'proxy/bundler/libraries/*')
        (Resolve-Path -LiteralPath $FloodgateJar).Path
    ) -join [IO.Path]::PathSeparator
}
$hasBedWars = $BedWarsJar -and (Test-Path -LiteralPath $BedWarsJar -PathType Leaf)
if ($Component -eq 'MasterGALMenus' -and !$hasBedWars) {
    throw "MasterGALMenus requires a BedWars compile API at $BedWarsJar"
}
$pathSeparator = [IO.Path]::PathSeparator
$build = (New-Item -ItemType Directory -Force -Path $OutputDirectory).FullName
$staging = (New-Item -ItemType Directory -Path (Join-Path $build ([Guid]::NewGuid().ToString()))).FullName
$common = @(Get-ChildItem -LiteralPath "$PSScriptRoot/common/src/main/java" -Recurse -Filter '*.java' |
    Where-Object { $_.Name -ne 'SwordGuardSession.java' } |
    ForEach-Object { $_.FullName })
$suffix = if ($JavaRelease -eq '25') { '-java25' } else { '' }
$spigotName = "SpigotMaster-0.4.19$suffix"
$menuSuffix = ''
if ($LegacySpigotName) {
    $spigotName = $spigotName.Replace('SpigotMaster-', 'SpigotMasterGAL-')
    $menuSuffix = '-legacy'
}
$artifactNames = @{ spigot = $spigotName; bungee = "BungeeMaster-0.3.13$suffix" }

try {
    foreach ($module in $classpaths.Keys) {
        $source = "$PSScriptRoot/$module/src/main"
        $classes = (New-Item -ItemType Directory -Path "$staging/$module").FullName
        $sources = @(Get-ChildItem -LiteralPath "$source/java" -Recurse -Filter '*.java' |
            ForEach-Object { $_.FullName })
        & javac --release $JavaRelease -Xlint:-options -encoding UTF-8 -classpath $classpaths[$module] -d $classes @common @sources
        if ($LASTEXITCODE) { throw "javac failed for $module" }
        Copy-Item -Path "$source/resources/*" -Destination $classes
        if ($module -eq 'spigot' -and $LegacySpigotName) {
            # Bukkit 1.12 does not resolve provides aliases.
            $descriptor = "$classes/plugin.yml"
            $metadata = [IO.File]::ReadAllText($descriptor)
            $metadata = $metadata.Replace('name: SpigotMaster', 'name: SpigotMasterGAL').Replace('provides: [SpigotMasterGAL]', '')
            [IO.File]::WriteAllText($descriptor, $metadata)
        }
        if ($module -eq 'spigot' -and $WithApiIndex) {
            if (!(Test-Path "$PSScriptRoot/build/sdk/api-index/versions.tsv")) {
                & python "$PSScriptRoot/sdk/generate.py"
                if ($LASTEXITCODE) { throw 'API inventory generation failed' }
            }
            Copy-Item -LiteralPath "$PSScriptRoot/build/sdk/api-index" -Destination $classes -Recurse
        }
        $artifact = "$build/$($artifactNames[$module]).jar"
        & jar --create --file $artifact -C $classes .
        if ($LASTEXITCODE) { throw "jar failed for $module" }
        Write-Output $artifact
    }

    if ($Component -in 'All', 'MasterGALMenus' -and $hasBedWars) {
        $menuSource = "$PSScriptRoot/menus/src/main"
        $menuClasses = (New-Item -ItemType Directory -Path "$staging/menus").FullName
        $menuSources = @(Get-ChildItem -LiteralPath "$menuSource/java" -Recurse -Filter '*.java' |
            ForEach-Object { $_.FullName })
        $bedWars = (Resolve-Path -LiteralPath $BedWarsJar).Path
        $menuClasspath = $classpaths.spigot, $bedWars, "$build/$spigotName.jar" -join $pathSeparator
        & javac --release $JavaRelease -Xlint:-options -encoding UTF-8 -classpath $menuClasspath -d $menuClasses @menuSources
        if ($LASTEXITCODE) { throw 'javac failed for MasterGALMenus' }
        Copy-Item -Path "$menuSource/resources/*" -Destination $menuClasses
        if ($LegacySpigotName) {
            $descriptor = "$menuClasses/plugin.yml"
            $metadata = [IO.File]::ReadAllText($descriptor).Replace('depend: [SpigotMaster]', 'depend: [SpigotMasterGAL]')
            [IO.File]::WriteAllText($descriptor, $metadata)
        }
        $menuArtifact = "$build/MasterGALMenus-0.4.4$suffix$menuSuffix.jar"
        & jar --create --file $menuArtifact -C $menuClasses .
        if ($LASTEXITCODE) { throw 'jar failed for MasterGALMenus' }
        Write-Output $menuArtifact
    } elseif ($Component -eq 'All') {
        Write-Output "Skipping MasterGALMenus: BedWars compile API not found at $bedWarsJar"
    }
} finally {
    $resolvedStaging = (Resolve-Path -LiteralPath $staging).Path
    if ([IO.Path]::GetDirectoryName($resolvedStaging) -ne $build) { throw 'Unexpected staging directory' }
    Remove-Item -LiteralPath $resolvedStaging -Recurse -Force
}

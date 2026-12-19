param(
    [string]$SpigotApi,
    [string]$MasterJar,
    [string]$MultiverseJar,
    [string]$GsonJar
)

$ErrorActionPreference = 'Stop'
$workspace = (Resolve-Path -LiteralPath "$PSScriptRoot/../../../..").Path
$output = (New-Item -ItemType Directory -Path "$PSScriptRoot/../build" -Force).FullName
if (!$SpigotApi) { $SpigotApi = Join-Path $workspace 'server/survival/bundler/libraries/spigot-api-26.2-R0.1-SNAPSHOT.jar' }
if (!$MasterJar) { $MasterJar = Join-Path $workspace '_work/MCQQBridge/crossplay/build/SpigotMaster-0.4.17.jar' }
if (!$MultiverseJar) { $MultiverseJar = Join-Path $output 'multiverse-core-5.8.2.jar' }

if (!$GsonJar) { $GsonJar = (Get-ChildItem "$workspace/server/survival/bundler/libraries/gson-*.jar" | Sort-Object Name | Select-Object -Last 1).FullName }
$joml = (Get-ChildItem "$workspace/server/survival/bundler/libraries/joml-*.jar" | Sort-Object Name | Select-Object -Last 1).FullName
$chat = (Get-ChildItem "$workspace/server/survival/bundler/libraries/bungeecord-chat-*.jar" | Sort-Object Name | Select-Object -Last 1).FullName
$classpath = @($SpigotApi, $MasterJar, $MultiverseJar, $GsonJar, $joml, $chat) | ForEach-Object { (Resolve-Path -LiteralPath $_).Path }
foreach ($module in 'transport', 'common') {
    $classpath += (Get-ChildItem "$workspace/server/survival/bundler/libraries/netty-$module-[0-9]*.jar" | Sort-Object Name | Select-Object -Last 1).FullName
}
$classes = (New-Item -ItemType Directory -Path (Join-Path $output ([Guid]::NewGuid().ToString()))).FullName
try {
    $sources = @(Get-ChildItem -LiteralPath "$PSScriptRoot/src/main/java" -Recurse -Filter '*.java' |
        Sort-Object FullName | ForEach-Object { $_.FullName })
    & javac --release 25 -encoding UTF-8 -classpath ($classpath -join [IO.Path]::PathSeparator) -d $classes @sources
    if ($LASTEXITCODE -ne 0) { throw 'javac failed' }
    $descriptor = "$PSScriptRoot/src/main/resources/plugin.yml"
    Copy-Item -LiteralPath $descriptor -Destination $classes
    Copy-Item -LiteralPath "$PSScriptRoot/src/main/resources/config.yml" -Destination $classes
    Copy-Item -LiteralPath "$PSScriptRoot/src/main/resources/compatibility-items.csv" -Destination $classes
    $version = [regex]::Match((Get-Content -Raw -LiteralPath $descriptor), "(?m)^version: '([^']+)'").Groups[1].Value
    if (!$version) { throw 'Plugin descriptor does not specify an artifact version' }
    $artifact = Join-Path $output "ShengGalaDimensions-$version.jar"
    & jar --create --date=2000-01-01T00:00:00Z --file $artifact -C $classes .
    if ($LASTEXITCODE -ne 0) { throw 'jar failed' }
    Get-FileHash -LiteralPath $artifact -Algorithm SHA256
} finally {
    $target = (Resolve-Path -LiteralPath $classes).Path
    if ([IO.Path]::GetDirectoryName($target) -ne $output) { throw 'Unexpected staging directory' }
    Remove-Item -LiteralPath $target -Recurse -Force
}

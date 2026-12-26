param(
    [string]$SpigotApi,
    [string]$MasterJar,
    [string]$MultiverseJar,
    [string]$GsonJar,
    [string]$SpigotVersion = '26.3'
)

$ErrorActionPreference = 'Stop'
$workspace = (Resolve-Path -LiteralPath "$PSScriptRoot/../../../..").Path
$output = (New-Item -ItemType Directory -Path "$PSScriptRoot/../build" -Force).FullName
if (!$SpigotApi) {
    . "$PSScriptRoot/../SpigotRuntime.ps1"
    $runtime = Get-SpigotRuntime -Version $SpigotVersion
    $SpigotApi = $runtime.Api
    $libraries = $runtime.Libraries | ForEach-Object { Get-Item -LiteralPath $_ }
} else {
    $libraries = Get-ChildItem "$workspace/server/survival/bundler/libraries/*.jar"
}
if (!$MasterJar) { $MasterJar = Join-Path $workspace '_work/MCQQBridge/crossplay/build/SpigotMaster-0.4.17.jar' }
if (!$MultiverseJar) { $MultiverseJar = Join-Path $output 'multiverse-core-5.8.2.jar' }

function Resolve-CompileLibrary([string]$Pattern) {
    ($libraries | Where-Object Name -like $Pattern | Sort-Object Name | Select-Object -Last 1).FullName
}
if (!$GsonJar) { $GsonJar = Resolve-CompileLibrary 'gson-*.jar' }
$joml = Resolve-CompileLibrary 'joml-*.jar'
$chat = Resolve-CompileLibrary 'bungeecord-chat-*.jar'
$classpath = @($SpigotApi, $MasterJar, $MultiverseJar, $GsonJar, $joml, $chat) | ForEach-Object { (Resolve-Path -LiteralPath $_).Path }
foreach ($module in 'transport', 'common') {
    $classpath += Resolve-CompileLibrary "netty-$module-[0-9]*.jar"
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

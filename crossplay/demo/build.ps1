param(
    [Parameter(Mandatory)][string]$SpigotJar,
    [string]$MasterJar = "$PSScriptRoot/../build/SpigotMaster-0.4.18.jar",
    [string]$Jdk = $env:JAVA_HOME
)

$ErrorActionPreference = 'Stop'
$javac = if ($Jdk) { "$Jdk/bin/javac" } else { 'javac' }
$jar = if ($Jdk) { "$Jdk/bin/jar" } else { 'jar' }
$classpath = @(
    (Resolve-Path -LiteralPath $SpigotJar).Path
    (Resolve-Path -LiteralPath $MasterJar).Path
) -join [IO.Path]::PathSeparator
$build = (New-Item -ItemType Directory -Path "$PSScriptRoot/build" -Force).FullName
$classes = (New-Item -ItemType Directory -Path (Join-Path $build ([Guid]::NewGuid().ToString()))).FullName
try {
    $sources = @(Get-ChildItem -LiteralPath "$PSScriptRoot/src/main/java" -Recurse -Filter '*.java' |
        ForEach-Object { $_.FullName })
    & $javac --release 8 -Xlint:-options -encoding UTF-8 -classpath $classpath -d $classes @sources
    if ($LASTEXITCODE -ne 0) { throw 'javac failed' }
    Copy-Item -LiteralPath "$PSScriptRoot/src/main/resources/plugin.yml" -Destination $classes
    Copy-Item -LiteralPath "$PSScriptRoot/../../LICENSE" -Destination $classes
    $artifact = Join-Path $build 'GALExpeditionDemo-1.1.2.jar'
    & $jar --create --date=2000-01-01T00:00:00Z --file $artifact -C $classes .
    if ($LASTEXITCODE -ne 0) { throw 'jar failed' }
    Get-FileHash -LiteralPath $artifact -Algorithm SHA256
} finally {
    $target = (Resolve-Path -LiteralPath $classes).Path
    if ([IO.Path]::GetDirectoryName($target) -ne $build) { throw 'Unexpected staging directory' }
    Remove-Item -LiteralPath $target -Recurse -Force
}

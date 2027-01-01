param(
    [string]$DimensionsJar,
    [string]$MasterJar,
    [string]$SpigotVersion = '26.3'
)

$ErrorActionPreference = 'Stop'
$workspace = (Resolve-Path "$PSScriptRoot/../../../..").Path
. "$PSScriptRoot/../SpigotRuntime.ps1"
$runtime = Get-SpigotRuntime -Version $SpigotVersion
if (!$DimensionsJar) {
    $version = [regex]::Match((Get-Content -Raw "$PSScriptRoot/src/main/resources/plugin.yml"),
        "(?m)^version: '([^']+)'").Groups[1].Value
    $DimensionsJar = "$PSScriptRoot/../build/ShengGalaDimensions-$version.jar"
}
if (!$MasterJar) { $MasterJar = "$workspace/_work/MCQQBridge/crossplay/build/SpigotMaster-0.4.17.jar" }
$classpath = @(
    $DimensionsJar,
    $MasterJar,
    $runtime.Server
) | ForEach-Object { (Resolve-Path -LiteralPath $_).Path }
$classpath += $runtime.Libraries
$output = (New-Item -ItemType Directory -Force "$PSScriptRoot/build/journey-tests").FullName
$tests = @(Get-ChildItem "$PSScriptRoot/src/test/java/top/luotiany1/dimensions/*Test.java")
$separator = [IO.Path]::PathSeparator
& javac -proc:none -encoding UTF-8 -cp ($classpath -join $separator) -d $output @($tests.FullName)
if ($LASTEXITCODE) { throw 'Test compilation failed' }
$failed = @()
Push-Location $PSScriptRoot
try {
    foreach ($test in $tests) {
        & java -ea -cp (($classpath + $output) -join $separator) "top.luotiany1.dimensions.$($test.BaseName)"
        if ($LASTEXITCODE) { $failed += $test.BaseName }
    }
} finally { Pop-Location }
if ($failed.Count) { throw "Failed tests: $($failed -join ', ')" }
Write-Output "PASS $($tests.Count) test programs (no server started)"

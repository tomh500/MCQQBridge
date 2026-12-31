param(
    [string]$JdkHome = 'C:/Program Files/Java/jdk-25',
    [string]$MinecraftCache = "$env:USERPROFILE/.gradle/caches/fabric-loom",
    [string]$Libraries = ''
)
$ErrorActionPreference = 'Stop'
$root = $PSScriptRoot
$delivery = Join-Path $root 'build/VanillaMaster-0.1.0'
$tests = Join-Path $root 'build/tests'
New-Item -ItemType Directory -Force $tests | Out-Null
$sources = @(Get-ChildItem "$root/tests" -Recurse -Filter '*.java' | ForEach-Object FullName)
. "$root/dependencies.ps1"
foreach ($version in @('26.2','26.3','26.4','26.4.1')) {
    $minecraft = Join-Path $MinecraftCache "$version/minecraft-client.jar"
    if (!(Test-Path -LiteralPath $minecraft)) { throw "Missing test client $minecraft" }
    $dependencies = @(Get-VanillaDependencies $minecraft $Libraries)
    $classpath = (@("$delivery/VanillaMaster-0.1.0.jar",$minecraft) + $dependencies) -join ';'
    $argfile = Join-Path $root 'build/test.args'
    @('--release','25','-encoding','UTF-8','-cp',$classpath,'-d',$tests) + $sources |
        ForEach-Object { '"' + $_.Replace('\','\\').Replace('"','\"') + '"' } |
        Set-Content -LiteralPath $argfile -Encoding utf8NoBOM
    & "$JdkHome/bin/javac.exe" "@$argfile"
    if ($LASTEXITCODE) { throw "Test compilation failed: $version" }
    @('-Xverify:all',"-agentpath:$delivery/VanillaMaster-0.1.0.dll",'-cp',"$tests;$classpath",
        'top.luotiany1.mcqq.crossplay.VanillaProbe',$minecraft) |
        ForEach-Object { '"' + $_.Replace('\','\\').Replace('"','\"') + '"' } |
        Set-Content -LiteralPath $argfile -Encoding utf8NoBOM
    Write-Host "Testing Minecraft $version"
    & "$JdkHome/bin/java.exe" "@$argfile"
    if ($LASTEXITCODE) { throw "Native integration test failed: $version" }
}

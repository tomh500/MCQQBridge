param(
    [string]$JdkHome = 'C:/Program Files/Java/jdk-25',
    [string]$MinecraftCache = "$env:USERPROFILE/.gradle/caches/fabric-loom",
    [string]$VoiceRoot = "$PSScriptRoot/../../../topology-galvoice-switch/GalVoice",
    [string]$Libraries = '',
    [switch]$JavaOnly
)
$ErrorActionPreference = 'Stop'
$root = $PSScriptRoot
$delivery = Join-Path $root 'build/VanillaMaster-0.4.3'
$tests = Join-Path $root 'build/tests'
New-Item -ItemType Directory -Force $tests | Out-Null
$sources = @(Get-ChildItem "$root/tests/top/luotiany1/mcqq" -Recurse -Filter '*.java' | ForEach-Object FullName)
$sources += @('ImaAdpcm','VoicePacket') | ForEach-Object { Join-Path $VoiceRoot "common/src/main/java/top/luotiany1/galvoice/$_.java" }
. "$root/dependencies.ps1"
foreach ($version in @('26.2','26.3','26.4','26.4.1')) {
    $minecraft = Join-Path $MinecraftCache "$version/minecraft-client.jar"
    if (!(Test-Path -LiteralPath $minecraft)) { throw "Missing test client $minecraft" }
    $dependencies = @(Get-VanillaDependencies $minecraft $Libraries)
    $classpath = (@("$delivery/VanillaMaster-0.4.3.jar",$minecraft) + $dependencies) -join ';'
    $argfile = Join-Path $root 'build/test.args'
    @('--release','25','-encoding','UTF-8','-cp',$classpath,'-d',$tests) + $sources |
        ForEach-Object { '"' + $_.Replace('\','\\').Replace('"','\"') + '"' } |
        Set-Content -LiteralPath $argfile -Encoding utf8NoBOM
    & "$JdkHome/bin/javac.exe" "@$argfile"
    if ($LASTEXITCODE) { throw "Test compilation failed: $version" }
    & "$JdkHome/bin/java.exe" -Xcheck:jni "-Dvanillamaster.cache.root=$root/build/module-test-cache" -cp "$tests;$classpath" top.luotiany1.mcqq.crossplay.NativeModuleTest
    if ($LASTEXITCODE) { throw "Native module codec test failed: $version" }
    $legacyClient = "$env:USERPROFILE/.gradle/caches/forge_gradle/minecraft_repo/versions/1.12.2/client.jar"
    & "$JdkHome/bin/java.exe" "-Dvanillamaster.cache.root=$root/build/payload-cache" -cp "$tests;$delivery/VanillaMaster-0.4.3.jar" top.luotiany1.mcqq.crossplay.VanillaLauncherStandaloneTest $legacyClient "$delivery/VanillaMaster-0.4.3.jar"
    if ($LASTEXITCODE) { throw "Standalone launcher linkage failed: $version" }
    & "$JdkHome/bin/java.exe" -cp "$tests;$classpath" top.luotiany1.mcqq.crossplay.VanillaDisplayTest
    if ($LASTEXITCODE) { throw "Display/overlay protocol failed: $version" }
    & "$JdkHome/bin/java.exe" -cp "$tests;$classpath" top.luotiany1.mcqq.crossplay.JavaOverlayTest "$delivery/VanillaMaster-0.4.3.jar"
    if ($LASTEXITCODE) { throw "Java UI/launcher regression failed: $version" }
    & "$JdkHome/bin/java.exe" -Xverify:all "-javaagent:$delivery/VanillaMaster-0.4.3.jar=java" -cp "$tests;$classpath" top.luotiany1.mcqq.crossplay.VanillaProbe $minecraft
    if ($LASTEXITCODE) { throw "Java agent integration failed: $version" }
    & "$JdkHome/bin/java.exe" --add-modules jdk.attach -cp "$tests;$classpath" top.luotiany1.mcqq.crossplay.AttachProbe $minecraft "$delivery/VanillaMaster-0.4.3.jar" java
    if ($LASTEXITCODE) { throw "Java agent controlled Attach failed: $version" }
    if ($JavaOnly) { continue }
    @('-Xverify:all','-Xcheck:jni',"-agentpath:$delivery/VanillaMaster-0.4.3.dll",'-cp',"$tests;$classpath",
        'top.luotiany1.mcqq.crossplay.VanillaProbe',$minecraft) |
        ForEach-Object { '"' + $_.Replace('\','\\').Replace('"','\"') + '"' } |
        Set-Content -LiteralPath $argfile -Encoding utf8NoBOM
    Write-Host "Testing Minecraft $version"
    & "$JdkHome/bin/java.exe" "@$argfile"
    if ($LASTEXITCODE) { throw "Native integration test failed: $version" }
    @('--add-modules','jdk.attach','-cp',"$tests;$classpath",'top.luotiany1.mcqq.crossplay.AttachProbe',
        $minecraft,"$delivery/VanillaMaster-0.4.3.dll") |
        ForEach-Object { '"' + $_.Replace('\','\\').Replace('"','\"') + '"' } |
        Set-Content -LiteralPath $argfile -Encoding utf8NoBOM
    & "$JdkHome/bin/java.exe" "@$argfile"
    if ($LASTEXITCODE) { throw "Runtime attach test failed: $version" }
}

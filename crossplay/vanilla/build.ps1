param(
    [string]$JdkHome = 'C:/Program Files/Java/jdk-25',
    [string]$MinecraftJar = "$env:USERPROFILE/.gradle/caches/fabric-loom/26.2/minecraft-client.jar",
    [string]$Libraries = '',
    [string]$VoiceRoot = "$PSScriptRoot/../../../topology-galvoice-switch/GalVoice",
    [string]$NinaSource = "$env:USERPROFILE/source/repos/NinaUI",
    [switch]$Injector,
    [switch]$SkipNative
)
$ErrorActionPreference = 'Stop'
$root = $PSScriptRoot
$build = Join-Path $root 'build'
$classes = Join-Path $build 'classes-0.4.2'
$delivery = Join-Path $build 'VanillaMaster-0.4.2'
New-Item -ItemType Directory -Force $classes,$delivery | Out-Null
if (!(Test-Path -LiteralPath $MinecraftJar)) { throw "Missing Minecraft client: $MinecraftJar" }
. "$root/dependencies.ps1"
$dependencies = @(Get-VanillaDependencies $MinecraftJar $Libraries)
$classpath = (@($MinecraftJar) + $dependencies) -join ';'
$common = Join-Path $root '../common/src/main/java/top/luotiany1/mcqq/crossplay'
$sources = @('GalApi','GalPacket','GalEndpoint','GalEventApi','GalEventData','GalRegistry','GalRegistrySync',
    'GalProgram','GalDisplayClass','GalDisplayBatch') |
    ForEach-Object { Join-Path $common "$_.java" }
$sources += Join-Path $root '../client-sdk/modern/src/main/java/top/luotiany1/mcqq/crossplay/GalTrust.java'
$sources += @('VanillaHooks','VanillaMaster','VanillaPayload','VanillaTransformer','NativeOverlay','VanillaDisplay') |
    ForEach-Object { Join-Path $root "src/top/luotiany1/mcqq/crossplay/$_.java" }
# javac argument files avoid Windows command-line limits and preserve paths with spaces.
$arguments = @('--release','25','-encoding','UTF-8','-cp',$classpath,'-d',$classes) + $sources
$argfile = Join-Path $build 'compile.args'
$arguments | ForEach-Object { '"' + $_.Replace('\','\\').Replace('"','\"') + '"' } |
    Set-Content -LiteralPath $argfile -Encoding utf8NoBOM
& "$JdkHome/bin/javac.exe" "@$argfile"
if ($LASTEXITCODE) { throw 'Java compilation failed' }
& "$JdkHome/bin/jar.exe" --create --file "$delivery/VanillaMaster-0.4.2.jar" -C $classes .
if ($LASTEXITCODE) { throw 'Java packaging failed' }
if (!$SkipNative) {
    $previousJavaHome = $env:JAVA_HOME
    try {
        $env:JAVA_HOME = $JdkHome
        & cmake -S $root -B "$build/native" -A x64
        if ($LASTEXITCODE) { throw 'CMake configuration failed' }
        & cmake --build "$build/native" --config Release --target VanillaMaster
        if ($LASTEXITCODE) { throw 'DLL build failed' }
        Copy-Item -LiteralPath "$build/native/Release/VanillaMaster-0.4.2.dll" -Destination $delivery
    } finally { $env:JAVA_HOME = $previousJavaHome }
}
if ($Injector) {
    & "$root/bundle-build.ps1" -JdkHome $JdkHome -BuildDirectory $build -Delivery $delivery -NinaSource $NinaSource -VoiceRoot $VoiceRoot
}
Copy-Item -LiteralPath "$root/README.md" -Destination $delivery
Get-ChildItem -LiteralPath $delivery -File | Get-FileHash -Algorithm SHA256 | Format-Table -AutoSize

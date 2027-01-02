param(
    [string]$JdkHome = 'C:/Program Files/Java/jdk-25',
    [string]$Jdk8Home = 'C:/Program Files/Java/jdk1.8.0_202',
    [string]$MinecraftJar = "$env:USERPROFILE/.gradle/caches/fabric-loom/26.2/minecraft-client.jar",
    [string]$Libraries = '',
    [string]$VoiceRoot = "$PSScriptRoot/../../../topology-galvoice-switch/GalVoice",
    [string]$RawInputRoot = "$env:USERPROFILE/source/repos/MCRawInput",
    [string]$NinaSource = "$env:USERPROFILE/source/repos/NinaUI",
    [switch]$Injector,
    [switch]$SkipNative
)
$ErrorActionPreference = 'Stop'
$root = $PSScriptRoot
$build = Join-Path $root 'build'
$classes = Join-Path $build 'classes-0.4.3'
$delivery = Join-Path $build 'VanillaMaster-0.4.3'
New-Item -ItemType Directory -Force $classes,$delivery | Out-Null
if (!$SkipNative) {
    $previousJavaHome = $env:JAVA_HOME
    try {
        $env:JAVA_HOME = $JdkHome
        & cmake -S $root -B "$build/native" -A x64
        if ($LASTEXITCODE) { throw 'CMake configuration failed' }
        & cmake --build "$build/native" --config Release --target VanillaMaster VanillaVoice VanillaImages
        if ($LASTEXITCODE) { throw 'DLL build failed' }
        Copy-Item -LiteralPath "$build/native/Release/VanillaMaster-0.4.3.dll" -Destination $delivery
    } finally { $env:JAVA_HOME = $previousJavaHome }
}
foreach ($module in @('GalVoice-0.3.4.dll','MCQQImages-1.2.5.dll')) {
    if (!(Test-Path -LiteralPath "$build/native/Release/$module")) { throw "Build native module before packaging: $module" }
}
& "$root/java8/build.ps1" -JdkHome $Jdk8Home -VoiceRoot $VoiceRoot -RawInputRoot $RawInputRoot
$resources = Join-Path $build 'resources'
$legacyResources = Join-Path $resources 'META-INF/vanillamaster'
New-Item -ItemType Directory -Force $legacyResources | Out-Null
Copy-Item -LiteralPath "$delivery/VanillaMaster-0.4.3-java8.jar" -Destination "$legacyResources/java8.jar"
if (!(Test-Path -LiteralPath $MinecraftJar)) { throw "Missing Minecraft client: $MinecraftJar" }
. "$root/dependencies.ps1"
$dependencies = @(Get-VanillaDependencies $MinecraftJar $Libraries)
$classpath = (@($MinecraftJar) + $dependencies) -join ';'
$common = Join-Path $root '../common/src/main/java/top/luotiany1/mcqq/crossplay'
$sources = @('GalApi','GalPacket','GalEndpoint','GalEventApi','GalEventData','GalRegistry','GalRegistrySync',
    'GalProgram','GalDisplayClass','GalDisplayBatch') |
    ForEach-Object { Join-Path $common "$_.java" }
$sources += Join-Path $root '../client-sdk/modern/src/main/java/top/luotiany1/mcqq/crossplay/GalTrust.java'
$sources += @('VanillaHooks','VanillaMaster','VanillaPayload','VanillaTransformer','NativeOverlay','VanillaDisplay',
    'JavaOverlay','VanillaAgent','VanillaLauncher','VanillaAttach','VanillaLauncherWindow','VanillaModules','VanillaPayloads',
    'VanillaNativeModules','VanillaVoiceAdapter','NativeVoiceClient','NativeVoiceBindings','NativeVoiceCore',
    'VanillaVoiceSupport','NativeScreenAccess','VanillaImageCodec','VanillaImages','VanillaModuleScreen') |
    ForEach-Object { Join-Path $root "src/top/luotiany1/mcqq/crossplay/$_.java" }
$imageSources = Join-Path $root '../../multiloader/src/main/java/top/luotiany1/mcqq/images'
$generatedImages = Join-Path $build 'generated/images'
New-Item -ItemType Directory -Force $generatedImages | Out-Null
foreach ($name in @('ChatImageCore','ImageFrames','ImageDownload','ImageViewer')) {
    $source = [IO.File]::ReadAllText((Join-Path $imageSources "$name.java"))
    if ($name -eq 'ImageFrames') {
        $source = $source.Replace('public static List<Frame> decode(byte[] data) throws IOException {', @'
public static List<Frame> decode(byte[] data) throws IOException {
        int[] decoded = top.luotiany1.mcqq.crossplay.VanillaImageCodec.png(data);
        if (decoded != null) {
            int width=decoded[0], height=decoded[1];
            BufferedImage image=new BufferedImage(width,height,BufferedImage.TYPE_INT_ARGB);
            image.setRGB(0,0,width,height,decoded,2,width);
            double scale=Math.min(1,2048.0/Math.max(width,height));
            return List.of(new Frame(copy(image,Math.max(1,(int)(width*scale)),Math.max(1,(int)(height*scale))),100,width,height));
        }
'@)
    }
    $path = Join-Path $generatedImages "$name.java"
    [IO.File]::WriteAllText($path,$source,[Text.UTF8Encoding]::new($false))
    $sources += $path
}
# javac argument files avoid Windows command-line limits and preserve paths with spaces.
$arguments = @('--release','25','-encoding','UTF-8','-cp',$classpath,'-d',$classes) + $sources
$argfile = Join-Path $build 'compile.args'
$arguments | ForEach-Object { '"' + $_.Replace('\','\\').Replace('"','\"') + '"' } |
    Set-Content -LiteralPath $argfile -Encoding utf8NoBOM
& "$JdkHome/bin/javac.exe" "@$argfile"
if ($LASTEXITCODE) { throw 'Java compilation failed' }
& "$root/voice-build.ps1" -JdkHome $JdkHome -BuildDirectory $build -Classes $classes -VoiceRoot $VoiceRoot -MinecraftCache (Split-Path -Parent (Split-Path -Parent $MinecraftJar)) -Libraries $Libraries
$manifest = Join-Path $build 'agent-manifest.mf'
@'
Manifest-Version: 1.0
Main-Class: top.luotiany1.mcqq.crossplay.VanillaLauncher
Premain-Class: top.luotiany1.mcqq.crossplay.VanillaAgent
Agent-Class: top.luotiany1.mcqq.crossplay.VanillaAgent
Can-Retransform-Classes: true

'@ | Set-Content -LiteralPath $manifest -Encoding ascii
& "$JdkHome/bin/jar.exe" --create --file "$delivery/VanillaMaster-0.4.3.jar" --manifest $manifest -C $classes . -C $resources .
if ($LASTEXITCODE) { throw 'Java packaging failed' }
if (!$SkipNative) {
    & "$root/helper-build.ps1" -JdkHome $JdkHome -BuildDirectory $build -Delivery $delivery
}
$nativeResources = Join-Path $resources 'META-INF/vanillamaster/windows-x64'
New-Item -ItemType Directory -Force $nativeResources | Out-Null
$voiceDll = "$build/native/Release/GalVoice-0.3.4.dll"
if (Test-Path -LiteralPath $voiceDll) { Copy-Item -LiteralPath $voiceDll -Destination $nativeResources }
$imageDll = "$build/native/Release/MCQQImages-1.2.5.dll"
if (Test-Path -LiteralPath $imageDll) { Copy-Item -LiteralPath $imageDll -Destination $nativeResources }
& "$JdkHome/bin/jar.exe" --create --file "$delivery/VanillaMaster-0.4.3.jar" --manifest $manifest -C $classes . -C $resources .
if ($LASTEXITCODE) { throw 'Module packaging failed' }
if ($Injector) {
    & "$root/bundle-build.ps1" -JdkHome $JdkHome -BuildDirectory $build -Delivery $delivery -NinaSource $NinaSource -VoiceRoot $VoiceRoot
}
Copy-Item -LiteralPath "$root/README.md" -Destination $delivery
Get-ChildItem -LiteralPath $delivery -File | Get-FileHash -Algorithm SHA256 | Format-Table -AutoSize

param(
    [string]$JdkHome = 'C:/Program Files/Java/jdk1.8.0_202',
    [string]$Libraries = "$env:APPDATA/.minecraft/libraries",
    [string]$VanillaJar = "$env:USERPROFILE/.gradle/caches/forge_gradle/minecraft_repo/versions/1.12.2/client.jar",
    [string]$MappedJar = "$env:USERPROFILE/.gradle/caches/forge_gradle/minecraft_user_repo/net/minecraftforge/forge/1.12.2-14.23.5.2860_mapped_snapshot_20171003-1.12/forge-1.12.2-14.23.5.2860_mapped_snapshot_20171003-1.12.jar",
    [string]$ObfMappings = "$env:USERPROFILE/.gradle/caches/forge_gradle/mcp_repo/de/oceanlabs/mcp/mcp_config/1.12.2/joined/rename/config/joined.tsrg",
    [string]$McpMappings = "$PSScriptRoot/../../forge/build/createMcpToSrg/output.tsrg",
    [string]$VoiceRoot = "$PSScriptRoot/../../../../topology-galvoice-switch/GalVoice",
    [string]$RawInputRoot = "$env:USERPROFILE/source/repos/MCRawInput"
)
$ErrorActionPreference = 'Stop'
$root = $PSScriptRoot
$build = Join-Path $root '../build/java8'
$classes = Join-Path $build 'classes'
$tools = Join-Path $build 'tools'
$generated = Join-Path $build 'generated'
$delivery = Join-Path $root '../build/VanillaMaster-0.4.3'
New-Item -ItemType Directory -Force $build,$classes,$tools,$generated,$delivery | Out-Null
foreach ($path in @($VanillaJar,$MappedJar,$ObfMappings,$McpMappings,"$JdkHome/bin/javac.exe")) {
    if (!(Test-Path -LiteralPath $path)) { throw "Missing legacy build input: $path" }
}
if ((Get-FileHash -Algorithm SHA1 -LiteralPath $VanillaJar).Hash -ne '0f275bc1547d01fa5f56ba34bdc87d981ee12daf') {
    throw 'The 1.12.2 client does not match the official cached manifest'
}
$metadata = "$env:USERPROFILE/.gradle/caches/forge_gradle/mcp_repo/versions/1.12.2/version.json"
$manifest = Get-Content -LiteralPath $metadata -Raw | ConvertFrom-Json
$dependencies = @()
foreach ($library in $manifest.libraries) {
    if ($library.rules) {
        $allowed = $false
        foreach ($rule in $library.rules) {
            if (!$rule.os -or !$rule.os.name -or $rule.os.name -eq 'windows') { $allowed = $rule.action -eq 'allow' }
        }
        if (!$allowed) { continue }
    }
    if (!$library.downloads.artifact) { continue }
    $path = Join-Path $Libraries $library.downloads.artifact.path
    if (!(Test-Path -LiteralPath $path)) {
        $parts = $library.name.Split(':')
        $cache = Join-Path "$env:USERPROFILE/.gradle/caches/modules-2/files-2.1" ($parts -join '/')
        $file = Get-ChildItem -LiteralPath $cache -Recurse -File -Filter (Split-Path -Leaf $path) -ErrorAction SilentlyContinue | Select-Object -First 1
        if (!$file) { throw "Missing cached Minecraft 1.12.2 library: $($library.name)" }
        $path = $file.FullName
    }
    if ((Get-FileHash -Algorithm SHA1 -LiteralPath $path).Hash -ne $library.downloads.artifact.sha1) {
        throw "Minecraft library hash mismatch: $($library.name)"
    }
    $dependencies += $path
}
$dependencies = @($dependencies | Select-Object -Unique)
$asm = @{}
foreach ($name in @('asm','asm-commons')) {
    $cache = Join-Path "$env:USERPROFILE/.gradle/caches/modules-2/files-2.1/org.ow2.asm" "$name/9.7.1"
    $file = Get-ChildItem -LiteralPath $cache -Recurse -File -Filter "$name-9.7.1.jar" | Select-Object -First 1
    if (!$file) { throw "Missing official cached $name 9.7.1" }
    $asm[$name] = $file.FullName
}
$toolClasspath = @($asm['asm'],$asm['asm-commons']) -join ';'
& "$JdkHome/bin/javac.exe" -source 8 -target 8 -encoding UTF-8 -cp $toolClasspath -d $tools "$root/tools/LegacyRemap.java"
if ($LASTEXITCODE) { throw 'Legacy remapper compilation failed' }
$display = [IO.File]::ReadAllText((Join-Path $root '../src/top/luotiany1/mcqq/crossplay/VanillaDisplay.java'))
$display = $display.Replace('JsonParser.parseString(', 'new JsonParser().parse(').Replace('List.of(', 'java.util.Arrays.asList(')
[IO.File]::WriteAllText((Join-Path $generated 'VanillaDisplay.java'),$display,[Text.UTF8Encoding]::new($false))
$common = Join-Path $root '../../common/src/main/java/top/luotiany1/mcqq/crossplay'
$sources = @('GalApi','GalPacket','GalEndpoint','GalEventApi','GalEventData','GalRegistry','GalRegistrySync','GalProgram','GalDisplayClass','GalDisplayBatch') |
    ForEach-Object { Join-Path $common "$_.java" }
$sources += Join-Path $root '../../client-sdk/modern/src/main/java/top/luotiany1/mcqq/crossplay/GalTrust.java'
$sources += Join-Path $root '../src/top/luotiany1/mcqq/crossplay/VanillaModules.java'
$sources += @('NativeVoiceCore','NativeScreenAccess') | ForEach-Object { Join-Path $root "../src/top/luotiany1/mcqq/crossplay/$_.java" }
$sources += Join-Path $RawInputRoot 'java/control/top/luotiany1/rawinput/NativeControl.java'
$sources += Join-Path $generated 'VanillaDisplay.java'
$imageSources=Join-Path $generated 'images'
& python "$root/generate_images.py" $imageSources
if($LASTEXITCODE) { throw 'Legacy image adapter generation failed' }
$sources += @(Get-ChildItem -LiteralPath $imageSources -Filter '*.java' | ForEach-Object FullName)
$sources += @(Get-ChildItem -LiteralPath "$root/src" -Recurse -Filter '*.java' | ForEach-Object FullName)
$classpath = (@($MappedJar,$asm['asm']) + $dependencies) -join ';'
$argfile = Join-Path $build 'compile.args'
@('-source','8','-target','8','-encoding','UTF-8','-cp',$classpath,'-d',$classes) + $sources |
    ForEach-Object { '"' + $_.Replace('\','\\').Replace('"','\"') + '"' } | Set-Content -LiteralPath $argfile -Encoding ascii
& "$JdkHome/bin/javac.exe" "@$argfile"
if ($LASTEXITCODE) { throw 'Legacy Java compilation failed' }
$jar = Join-Path $delivery 'VanillaMaster-0.4.3-java8.jar'
& "$JdkHome/bin/java.exe" -cp "$tools;$toolClasspath" LegacyRemap $MappedJar $ObfMappings $McpMappings $classes $jar $asm['asm'] "$root/ASM-LICENSE.txt"
if ($LASTEXITCODE) { throw 'Legacy reobfuscation failed' }
$resources=Join-Path $build 'resources'
$nativeResources=Join-Path $resources 'META-INF/vanillamaster/windows-x64'
New-Item -ItemType Directory -Force $nativeResources | Out-Null
$voiceDll=Join-Path $root '../build/native/Release/GalVoice-0.3.4.dll'
if(Test-Path -LiteralPath $voiceDll) { Copy-Item -LiteralPath $voiceDll -Destination $nativeResources }
$imageDll=Join-Path $root '../build/native/Release/MCQQImages-1.2.5.dll'
if(Test-Path -LiteralPath $imageDll) { Copy-Item -LiteralPath $imageDll -Destination $nativeResources }
$rawInputDll=Join-Path $RawInputRoot 'build-032-x64/Release/MCRawInput.dll'
if(!(Test-Path -LiteralPath $rawInputDll)) { throw 'Build MCRawInput 0.3.2 x64 before packaging' }
Copy-Item -LiteralPath $rawInputDll -Destination "$nativeResources/MCRawInput-0.3.2.dll"
New-Item -ItemType Directory -Force "$resources/assets/galvoice" | Out-Null
Copy-Item -LiteralPath "$VoiceRoot/fabric/src/main/resources/assets/galvoice/lang" -Destination "$resources/assets/galvoice" -Recurse -Force
& "$JdkHome/bin/jar.exe" uf $jar -C $resources .
if ($LASTEXITCODE) { throw 'Legacy module packaging failed' }
@($VanillaJar) + $dependencies | Set-Content -LiteralPath (Join-Path $build 'runtime-classpath.txt') -Encoding utf8NoBOM
@($asm['asm'],$asm['asm-commons']) | Set-Content -LiteralPath (Join-Path $build 'asm-classpath.txt') -Encoding utf8NoBOM
Get-FileHash -Algorithm SHA256 -LiteralPath $jar

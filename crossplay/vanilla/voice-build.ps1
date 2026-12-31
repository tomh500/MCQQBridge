param([string]$JdkHome, [string]$BuildDirectory, [string]$Classes,
      [string]$VoiceRoot, [string]$MinecraftCache, [string]$Libraries)
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/dependencies.ps1"
$template = Get-Content -LiteralPath "$PSScriptRoot/templates/VoiceScreen.java.in" -Raw
foreach ($version in @('26.2','26.3','26.4','26.4.1')) {
    $adapter = 'VanillaVoice' + $version.Replace('.','_')
    $directory = Join-Path $BuildDirectory "generated/native-voice/$version"
    New-Item -ItemType Directory -Force $directory | Out-Null
    $ui = $template.Replace('ADAPTER',$adapter)
    if ($version.StartsWith('26.4')) {
        $ui = $ui.Replace('GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick', 'GuiGraphicsExtractor graphics')
        $ui = $ui.Replace('super.extractRenderState(graphics, mouseX, mouseY, partialTick)', 'super.extractRenderState(graphics)')
    }
    Set-Content "$directory/${adapter}Screen.java" -Value $ui -Encoding utf8NoBOM
    "package top.luotiany1.galvoice; public final class $adapter extends top.luotiany1.mcqq.crossplay.NativeVoiceClient {}" |
        Set-Content "$directory/$adapter.java" -Encoding utf8NoBOM
    $minecraft = Join-Path $MinecraftCache "$version/minecraft-client.jar"
    $classpath = (@($Classes,$minecraft) + @(Get-VanillaDependencies $minecraft $Libraries)) -join ';'
    @('--release','25','-encoding','UTF-8','-cp',$classpath,'-d',$Classes,"$directory/$adapter.java","$directory/${adapter}Screen.java") |
        ForEach-Object { '"' + $_.Replace('\','\\').Replace('"','\"') + '"' } |
        Set-Content "$BuildDirectory/voice.args" -Encoding utf8NoBOM
    & "$JdkHome/bin/javac.exe" "@$BuildDirectory/voice.args"
    if ($LASTEXITCODE) { throw "Native voice adapter compilation failed: $version" }
}
$assets = Join-Path $Classes 'assets/galvoice'
New-Item -ItemType Directory -Force $assets | Out-Null
Copy-Item -LiteralPath "$VoiceRoot/fabric/src/main/resources/assets/galvoice/lang" -Destination $assets -Recurse -Force
New-Item -ItemType Directory -Force "$Classes/META-INF/licenses" | Out-Null
Copy-Item -LiteralPath "$VoiceRoot/../LICENSE" -Destination "$Classes/META-INF/licenses/GalVoice.txt"

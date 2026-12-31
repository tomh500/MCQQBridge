param([string]$JdkHome, [string]$BuildDirectory, [string]$Classes,
      [string]$VoiceRoot, [string]$MinecraftCache, [string]$Libraries)
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/dependencies.ps1"
$adapterSource = Get-Content -LiteralPath "$VoiceRoot/fabric/src/main/java/top/luotiany1/galvoice/GalVoiceClient.java" -Raw
$screenSource = Get-Content -LiteralPath "$VoiceRoot/fabric/src/main/java/top/luotiany1/galvoice/VoiceSettingsScreen.java" -Raw
$begin = $adapterSource.IndexOf('    @Override')
$end = $adapterSource.IndexOf('    private void tick(')
if ($begin -lt 0 -or $end -le $begin) { throw 'GalVoice Fabric entrypoint changed; reconcile source before building' }
$initialize = @'
    @Override public void initialize(GalApi<Minecraft> endpoint) {
        var category = KeyMapping.Category.register(id("voice"));
        pushToTalk = top.luotiany1.mcqq.crossplay.VanillaVoiceSupport.register(new KeyMapping("key.galvoice.push_to_talk",
                InputConstants.Type.MOUSE, InputConstants.MOUSE_BUTTON_4, category));
        settingsKey = top.luotiany1.mcqq.crossplay.VanillaVoiceSupport.register(new KeyMapping("key.galvoice.settings",
                InputConstants.KEY_V, category));
        settings = new VoiceSettings(Minecraft.getInstance().gameDirectory.toPath().resolve("config/galvoice.properties"));
        audio = new VoiceAudio(settings);
        gal = endpoint;
        gal.onEvent(VoicePacket.AUDIO, this::incoming);
        gal.onReady(client -> reset());
    }
    @Override public void close() { if (audio != null) audio.close(); }
    @Override public void requestSettings() { openRequested = true; }

'@
$adapted = $adapterSource.Substring(0,$begin) + $initialize + $adapterSource.Substring($end)
$adapted = [regex]::Replace($adapted, '(?m)^import (net\.fabricmc\.|top\.luotiany1\.mcqq\.crossplay\.FabricMasterGAL)[^\r\n]*\r?\n', '')
$adapted = $adapted.Replace('implements ClientModInitializer', 'implements top.luotiany1.mcqq.crossplay.VanillaVoiceAdapter')
$adapted = $adapted.Replace('private void tick(', 'public void tick(').Replace('private void draw(', 'public void draw(').Replace('private void reset(', 'public void reset(')
$shared = @(Get-ChildItem "$VoiceRoot/common/src/main/java" -Recurse -Filter '*.java' | ForEach-Object FullName)
$shared += @(Get-ChildItem "$VoiceRoot/client-common/src/main/java" -Recurse -Filter '*.java' | ForEach-Object FullName)
foreach ($version in @('26.2','26.3','26.4','26.4.1')) {
    $adapter = 'VanillaVoice' + $version.Replace('.','_')
    $screen = $adapter + 'Screen'
    $directory = Join-Path $BuildDirectory "generated/voice/$version"
    New-Item -ItemType Directory -Force $directory | Out-Null
    $java = $adapted.Replace('GalVoiceClient',$adapter).Replace('VoiceSettingsScreen',$screen)
    $ui = $screenSource.Replace('VoiceSettingsScreen',$screen)
    if ($version.StartsWith('26.4')) {
        $ui = $ui.Replace('GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick', 'GuiGraphicsExtractor graphics')
        $ui = $ui.Replace('super.extractRenderState(graphics, mouseX, mouseY, partialTick)', 'super.extractRenderState(graphics)')
    }
    Set-Content "$directory/$adapter.java" -Value $java -Encoding utf8NoBOM
    Set-Content "$directory/$screen.java" -Value $ui -Encoding utf8NoBOM
    $minecraft = Join-Path $MinecraftCache "$version/minecraft-client.jar"
    $classpath = (@($Classes,$minecraft) + @(Get-VanillaDependencies $minecraft $Libraries)) -join ';'
    $sources = @("$directory/$adapter.java", "$directory/$screen.java")
    if ($version -eq '26.2') { $sources += $shared }
    @('--release','25','-encoding','UTF-8','-cp',$classpath,'-d',$Classes) + $sources |
        ForEach-Object { '"' + $_.Replace('\','\\').Replace('"','\"') + '"' } |
        Set-Content "$BuildDirectory/voice.args" -Encoding utf8NoBOM
    & "$JdkHome/bin/javac.exe" "@$BuildDirectory/voice.args"
    if ($LASTEXITCODE) { throw "Vanilla voice compilation failed: $version" }
}
$assets = Join-Path $Classes 'assets/galvoice'
New-Item -ItemType Directory -Force $assets | Out-Null
Copy-Item -LiteralPath "$VoiceRoot/fabric/src/main/resources/assets/galvoice/lang" -Destination $assets -Recurse -Force
New-Item -ItemType Directory -Force "$Classes/META-INF/licenses" | Out-Null
Copy-Item -LiteralPath "$VoiceRoot/../LICENSE" -Destination "$Classes/META-INF/licenses/GalVoice.txt"

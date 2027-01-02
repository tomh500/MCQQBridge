param([string]$JdkHome = 'C:/Program Files/Java/jdk1.8.0_202')
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$classes = Join-Path $root 'build/plugin-java8'
New-Item -ItemType Directory -Force $classes | Out-Null
$classpath = @()
foreach ($coordinate in @('org.spongepowered/mixin/0.8.5','org.ow2.asm/asm/9.7.1','org.ow2.asm/asm-tree/9.7.1')) {
    $folder = Join-Path "$env:USERPROFILE/.gradle/caches/modules-2/files-2.1" $coordinate
    $jar = Get-ChildItem -LiteralPath $folder -Recurse -File -Filter '*.jar' | Select-Object -First 1
    if (!$jar) { throw "Missing cached probe dependency: $coordinate" }
    $classpath += $jar.FullName
}
$cp = $classpath -join ';'
$plugin = Join-Path $root '../forge/src/main/java/top/luotiany1/mcqq/images/VersionMixinPlugin.java'
& "$JdkHome/bin/javac.exe" -encoding UTF-8 -proc:none -source 8 -target 8 -cp $cp -d $classes $plugin "$PSScriptRoot/VersionRoutingProbe.java"
if ($LASTEXITCODE) { throw 'VersionMixinPlugin Java8 compilation failed' }
& "$JdkHome/bin/java.exe" -Xverify:all -cp "$classes;$cp" top.luotiany1.mcqq.images.VersionRoutingProbe
if ($LASTEXITCODE) { throw 'VersionMixinPlugin routing probe failed' }

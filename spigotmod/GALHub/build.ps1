$ErrorActionPreference='Stop'
Push-Location $PSScriptRoot
try {
    $root=(Resolve-Path '../../../..').Path
    $cp="$root/core/spigot-1.12.2.jar;$root/_work/MCQQBridge/crossplay/build/SpigotMasterGAL-0.4.8.jar;$root/server/lobby/plugins/EssentialsX-2.22.0.jar"
    $classes=New-Item -ItemType Directory -Force -Path "build/classes"
    $sources=(Get-ChildItem src -Recurse -Filter *.java).FullName
    javac --release 8 -Xlint:-options -encoding UTF-8 -proc:none -cp $cp -d $classes @sources
    if ($LASTEXITCODE) {throw 'Compilation failed'}
    javac --release 8 -Xlint:-options -encoding UTF-8 -proc:none -cp "$classes;$cp" -d build HubTest.java
    if ($LASTEXITCODE) {throw 'Test compilation failed'}
    java -ea -cp "build;$classes;$cp" top.luotiany1.galhub.HubTest
    if ($LASTEXITCODE) {throw 'Tests failed'}
    $version=((Select-String '^version: ' plugin.yml).Line -split ' ')[1]
    jar cf "build/GALHub-$version.jar" -C $classes . plugin.yml config.yml
    if ($LASTEXITCODE) {throw 'Packaging failed'}
} finally {Pop-Location}

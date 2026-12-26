$ErrorActionPreference='Stop'
Push-Location $PSScriptRoot
try {
    $root=(Resolve-Path '../../../..').Path
    $essentials=@(Get-ChildItem -LiteralPath "$root/server/lobby/plugins" -File -Filter 'EssentialsX-*.jar')
    if ($essentials.Count -ne 1) {throw 'Expected one EssentialsX core in the lobby plugins directory'}
    $cp="$root/core/spigot-1.12.2.jar;../../crossplay/build/SpigotMaster-0.4.9.jar;$($essentials[0].FullName);$root/server/bw/plugins/bedwars-plugin-21.11.2-spigot112.jar"
    $build=New-Item -ItemType Directory -Force -Path "build"
    $classes=New-Item -ItemType Directory -Path (Join-Path $build ([Guid]::NewGuid().ToString('N')))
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
} finally {
    if($classes -and (Test-Path -LiteralPath $classes.FullName)) {
        if([IO.Path]::GetDirectoryName($classes.FullName) -ne $build.FullName){throw 'Unexpected build staging directory'}
        Remove-Item -LiteralPath $classes.FullName -Recurse -Force
    }
    Pop-Location
}

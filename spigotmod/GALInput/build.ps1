$ErrorActionPreference='Stop'
Push-Location $PSScriptRoot
try {
    $cp='../../../../core/spigot-1.12.2.jar;../../crossplay/build/SpigotMaster-0.4.9.jar'
    New-Item -Type Directory -Force build/classes | Out-Null
    javac --release 8 -Xlint:-options -encoding UTF-8 -proc:none -cp $cp -d build/classes src/top/luotiany1/galinput/GalInput.java
    if ($LASTEXITCODE) {throw 'javac failed'}
    javac --release 8 -Xlint:-options -encoding UTF-8 -proc:none -cp "build/classes;$cp" -d build InputTest.java
    if ($LASTEXITCODE) {throw 'Test compilation failed'}
    java -ea -cp "build;build/classes;$cp" top.luotiany1.galinput.InputTest
    if ($LASTEXITCODE) {throw 'Input test failed'}
    $version=((Select-String '^version: ' plugin.yml).Line -split ' ')[1]
    jar cf "build/GALInput-$version.jar" -C build/classes . plugin.yml
    if ($LASTEXITCODE) {throw 'jar failed'}
} finally { Pop-Location }

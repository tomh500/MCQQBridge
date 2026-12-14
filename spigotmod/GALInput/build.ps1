$ErrorActionPreference='Stop'
Push-Location $PSScriptRoot
try {
    $cp='../../../../core/spigot-1.12.2.jar;../../crossplay/build/SpigotMasterGAL-0.4.7.jar'
    New-Item -Type Directory -Force build/classes | Out-Null
    javac --release 8 -encoding UTF-8 -cp $cp -d build/classes src/top/luotiany1/galinput/GalInput.java
    if ($LASTEXITCODE) {throw 'javac failed'}
    jar cf build/GALInput-0.1.0.jar -C build/classes . plugin.yml
    if ($LASTEXITCODE) {throw 'jar failed'}
} finally { Pop-Location }

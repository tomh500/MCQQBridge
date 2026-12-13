$ErrorActionPreference='Stop'
Set-Location $PSScriptRoot
$root=(Resolve-Path ../../../..).Path
New-Item -ItemType Directory -Force build/spigot,build/bungee | Out-Null
$common='src/top/luotiany1/device/Wire.java'
javac --release 8 -encoding UTF-8 -cp "$root/core/spigot-1.12.2.jar" -d build/spigot $common src/top/luotiany1/device/DevicePlugin.java
if($LASTEXITCODE){throw 'Spigot compilation failed'}
jar cf build/GALDevice-0.1.0.jar -C build/spigot . plugin.yml config.yml
javac --release 8 -encoding UTF-8 -cp "$root/proxy/bundler/libraries/*;$root/proxy/plugins/floodgate-bungee.jar;$root/proxy/plugins/Geyser-BungeeCord.jar" -d build/bungee $common src/top/luotiany1/device/DeviceProxy.java
if($LASTEXITCODE){throw 'Proxy compilation failed'}
jar cf build/GALDeviceProxy-0.1.0.jar -C build/bungee . bungee.yml config.yml

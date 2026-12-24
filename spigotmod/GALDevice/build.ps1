$ErrorActionPreference='Stop'
Set-Location $PSScriptRoot
$root=(Resolve-Path ../../../..).Path
New-Item -ItemType Directory -Force build/spigot,build/bungee | Out-Null
$common='src/top/luotiany1/device/Wire.java'
javac --release 8 -encoding UTF-8 -cp "$root/core/spigot-1.12.2.jar" -d build/spigot $common src/top/luotiany1/device/DevicePlugin.java
if($LASTEXITCODE){throw 'Spigot compilation failed'}
jar cf build/GALDevice-0.1.1.jar -C build/spigot . plugin.yml config.yml
javac --release 8 -encoding UTF-8 -cp "$root/proxy/bundler/libraries/*;$root/proxy/plugins/floodgate-bungee.jar;$root/proxy/plugins/Geyser-BungeeCord.jar" -d build/bungee $common src/top/luotiany1/device/DeviceApis.java src/top/luotiany1/device/DeviceProxy.java
if($LASTEXITCODE){throw 'Proxy compilation failed'}
javac --release 8 -Xlint:-options -encoding UTF-8 -cp build/bungee -d build/test DeviceApisTest.java
if($LASTEXITCODE){throw 'Device API test compilation failed'}
java -ea -cp "build/test;build/bungee;$root/proxy/bundler/libraries/*;$root/core/BungeeCord.jar" top.luotiany1.device.DeviceApisTest "$root/proxy/plugins/floodgate-bungee.jar" "$root/proxy/plugins/Geyser-BungeeCord.jar"
if($LASTEXITCODE){throw 'Device API classloader regression failed'}
jar cf build/GALDeviceProxy-0.1.2.jar -C build/bungee . bungee.yml config.yml

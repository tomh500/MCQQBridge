$ErrorActionPreference = 'Stop'
Push-Location $PSScriptRoot
try {
    $spigot = '../../../server/survival/bundler/libraries/spigot-api-26.3-R0.1-SNAPSHOT.jar;../../../server/survival/bundler/libraries/*'
    $proxy = '../../../proxy/bundler/libraries/*'
    $legacy = '../../../core/spigot-1.12.2.jar'
    foreach ($target in 'Spigot','Proxy') {
        $cp = if ($target -eq 'Spigot') { $spigot } else { $proxy }
        $descriptor = if ($target -eq 'Spigot') { 'plugin.yml' } else { 'bungee.yml' }
        $output = "build/$target"
        $jar = "build/PluginControl-$target-1.0.0.jar"
        javac -proc:none --release 17 -cp $cp -d $output Control.java "$($target)Control.java"
        if ($LASTEXITCODE) { throw 'Compile failed' }
        jar --create --file $jar -C $output top $descriptor
        if ($LASTEXITCODE) { throw 'Package failed' }
        javac -proc:none --release 17 -cp $jar -d build/tests Probe.java
        if ($LASTEXITCODE) { throw 'Probe compile failed' }
        $probe = 'top.luotiany1.plugincontrol.Probe'
        if ($target -eq 'Spigot') {
            foreach ($api in $legacy,$spigot) {
                java -cp "build/tests;$jar;$api" $probe $jar SpigotControl org.bukkit.plugin.SimplePluginManager plugins lookupNames commandMap
                if ($LASTEXITCODE) { throw 'Spigot probe failed' }
            }
        } else {
            java -cp "build/tests;$jar;$cp" $probe $jar ProxyControl net.md_5.bungee.api.plugin.PluginManager plugins yaml
            if ($LASTEXITCODE) { throw 'Proxy probe failed' }
        }
        Get-FileHash $jar | Format-List
    }
} finally {
    Pop-Location
}


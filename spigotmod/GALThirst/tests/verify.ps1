$ErrorActionPreference = 'Stop'
Push-Location $PSScriptRoot
try {
    $runtime = '../../../../../server/survival/bundler'
    $version = ((Select-String '^version: ' ../src/main/resources/plugin.yml).Line -split ' ')[1]
    $plugin = "../build/GALThirst-$version.jar"
    if (!(Test-Path $plugin)) { throw "Build $plugin first" }
    $core = [IO.Compression.ZipFile]::OpenRead((Resolve-Path '../../../../../core/spigot-26.2.jar').Path)
    try {
        $reader = [IO.StreamReader]::new($core.GetEntry('META-INF/libraries.list').Open())
        $libraries = while ($null -ne ($line = $reader.ReadLine())) {
            if ($line -notlike '*minecraft-server-*.jar' -and $line -match '\*(.+[.]jar)$') { (Resolve-Path "$runtime/libraries/$($Matches[1])").Path }
        }
        $reader.Dispose()
    } finally { $core.Dispose() }
    $cp = (@((Resolve-Path $plugin).Path,(Resolve-Path "$runtime/versions/spigot-26.2-R0.1-SNAPSHOT.jar").Path) + $libraries) -join ';'

    $out = New-Item -Type Directory -Force ../build/probes
    javac -proc:none --release 25 -encoding UTF-8 -cp $cp -d $out HydrationProbe.java WaterProbe.java
    if ($LASTEXITCODE) { throw 'Probe compilation failed' }
    Push-Location $out
    try {
        foreach ($probe in 'top.luotiany1.galthirst.HydrationProbe','WaterProbe') {
            java25 -cp ".;$cp" $probe
            if ($LASTEXITCODE) { throw "Failed $probe" }
        }
    } finally { Pop-Location }
} finally { Pop-Location }

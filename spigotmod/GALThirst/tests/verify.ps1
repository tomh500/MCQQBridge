param([string]$SpigotVersion = '26.3')
$ErrorActionPreference = 'Stop'
Push-Location $PSScriptRoot
try {
    . "$PSScriptRoot/../../SpigotRuntime.ps1"
    $runtime = Get-SpigotRuntime -Version $SpigotVersion
    $version = ((Select-String '^version: ' ../src/main/resources/plugin.yml).Line -split ' ')[1]
    $plugin = "../build/GALThirst-$version.jar"
    if (!(Test-Path $plugin)) { throw "Build $plugin first" }
    $cp = (@((Resolve-Path $plugin).Path, $runtime.Server) + $runtime.Libraries) -join [IO.Path]::PathSeparator

    $brewing = switch ($SpigotVersion) {
        '26.2' { 'Brewing262' }
        '26.3' { 'Brewing263' }
        default { throw "Missing brewing probe for $SpigotVersion" }
    }
    $out = New-Item -Type Directory -Force "../build/probes/$SpigotVersion"
    javac -proc:none --release 25 -encoding UTF-8 -cp $cp -d $out HydrationProbe.java WaterProbe.java "$brewing.java"
    if ($LASTEXITCODE) { throw 'Probe compilation failed' }
    Push-Location $out
    try {
        foreach ($probe in 'top.luotiany1.galthirst.HydrationProbe',$brewing) {
            java25 -cp ".;$cp" $probe
            if ($LASTEXITCODE) { throw "Failed $probe" }
        }
    } finally { Pop-Location }
} finally { Pop-Location }

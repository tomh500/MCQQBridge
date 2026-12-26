# Match the bundler manifest. The development server can retain several
# generations of libraries after a core update.
function Get-SpigotRuntime {
    param([string]$Version = '26.3')
    $workspace = (Resolve-Path "$PSScriptRoot/../../..").Path
    $runtime = Join-Path $workspace 'server/survival/bundler'
    $jar = (Resolve-Path -LiteralPath "$workspace/core/spigot-$Version.jar").Path
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $archive = [IO.Compression.ZipFile]::OpenRead($jar)
    try {
        $paths = @{}
        foreach ($group in 'libraries','versions') {
            $reader = [IO.StreamReader]::new($archive.GetEntry("META-INF/$group.list").Open())
            try {
                $paths[$group] = @(while ($null -ne ($line = $reader.ReadLine())) {
                    if (!$line.Trim()) { continue }
                    if ($line -notmatch '^([0-9a-fA-F]{64})\s+\*([^/\\]+\.jar)$') { throw "Invalid $group entry in $jar" }
                    $hash, $file = $Matches[1], $Matches[2]
                    if ($file -like 'minecraft-server-*') { continue }
                    $path = (Resolve-Path -LiteralPath "$runtime/$group/$file").Path
                    if ((Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash -ne $hash) {
                        throw "Mismatched $file for Spigot $Version"
                    }
                    $path
                })
            } finally { $reader.Dispose() }
        }
    } finally { $archive.Dispose() }
    $api = @($paths.libraries | Where-Object { [IO.Path]::GetFileName($_) -like 'spigot-api-*' })
    if ($api.Count -ne 1 -or $paths.versions.Count -ne 1) { throw "Ambiguous Spigot runtime for $Version" }
    [pscustomobject]@{ Api = $api[0]; Server = $paths.versions[0]; Libraries = $paths.libraries }
}

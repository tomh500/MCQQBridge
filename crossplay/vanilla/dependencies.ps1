function Get-VanillaDependencies([string]$MinecraftJar, [string]$Libraries) {
    $metadata = Join-Path (Split-Path -Parent $MinecraftJar) 'mojang_minecraft_info.json'
    if (!(Test-Path -LiteralPath $metadata)) { $metadata = [IO.Path]::ChangeExtension($MinecraftJar, '.json') }
    $manifest = Get-Content -LiteralPath $metadata -Raw | ConvertFrom-Json
    foreach ($library in $manifest.libraries) {
        $parts = $library.name.Split(':')
        if ($parts.Length -ne 3) { continue }
        $filename = "$($parts[1])-$($parts[2]).jar"
        if ($Libraries) {
            $relative = "$($parts[0].Replace('.','/'))/$($parts[1])/$($parts[2])/$filename"
            $path = Join-Path $Libraries $relative
            if (!(Test-Path -LiteralPath $path)) { throw "Missing client dependency: $path" }
            $path
            continue
        }
        $directory = Join-Path "$env:USERPROFILE/.gradle/caches/modules-2/files-2.1" ($parts -join '/')
        $jar = Get-ChildItem -LiteralPath $directory -Recurse -Filter $filename | Select-Object -First 1
        if (!$jar) { throw "Missing cached dependency: $($library.name); supply -Libraries" }
        $jar.FullName
    }
}

$ErrorActionPreference='Stop'
Push-Location $PSScriptRoot
try {
    $server='../../../../server/survival'
    $cp="$server/bundler/libraries/spigot-api-26.2-R0.1-SNAPSHOT.jar;$server/bundler/libraries/*;../../crossplay/build/SpigotMaster-0.4.9.jar"
    foreach ($name in 'LuoTP','LuoProtect','ShowGPlugin') {
        $out=New-Item -Type Directory -Force "build/$name"
        $files=@((Get-ChildItem "$name/src" -Recurse -Filter '*.java').FullName)
        javac --release 25 -encoding UTF-8 -proc:none -cp $cp -d $out.FullName @files
        if ($LASTEXITCODE) { throw "$name compile failed" }
        Copy-Item "$name/*.yml" $out.FullName
        $version=((Select-String '^version: ' "$name/plugin.yml").Line -split ' ')[1]
        jar cf "build/$name-$version.jar" -C $out.FullName .
        if ($LASTEXITCODE) { throw "$name packaging failed" }
    }
} finally { Pop-Location }

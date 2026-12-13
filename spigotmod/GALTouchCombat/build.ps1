$ErrorActionPreference = 'Stop'
Push-Location $PSScriptRoot
try {
    $runtime = '../../../../server/survival/bundler'
    $cp = "$runtime/versions/spigot-26.2-R0.1-SNAPSHOT.jar;$runtime/libraries/spigot-api-26.2-R0.1-SNAPSHOT.jar;$runtime/libraries/*"
    $out = "build/classes-$([Guid]::NewGuid().ToString('N'))"
    New-Item -Type Directory -Force "$out/main", "$out/test" | Out-Null
    $sources = (Get-ChildItem src -Recurse -Filter '*.java').FullName
    javac -encoding UTF-8 -proc:none --release 25 -cp $cp -d "$out/main" @sources
    if ($LASTEXITCODE) { throw 'compile failed' }
    javac -encoding UTF-8 -proc:none --release 25 -cp "$cp;$out/main" -d "$out/test" CombatTest.java
    if ($LASTEXITCODE) { throw 'test compile failed' }
    java25 -ea -cp "$cp;$out/main;$out/test" top.luotiany1.touchcombat.CombatTest
    if ($LASTEXITCODE) { throw 'tests failed' }
    $version=((Select-String '^version: ' plugin.yml).Line -split ' ')[1]
    jar cf "build/GALTouchCombat-$version.jar" -C "$out/main" . plugin.yml
    if ($LASTEXITCODE) { throw 'jar failed' }
} finally {
    Pop-Location
}


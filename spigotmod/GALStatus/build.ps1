$ErrorActionPreference='Stop'
Push-Location $PSScriptRoot
try {
 New-Item -ItemType Directory -Force build/classes | Out-Null
 javac --release 8 -encoding UTF-8 -proc:none -cp ../../../../core/spigot-1.12.2.jar -d build/classes (Get-ChildItem src -Recurse -Filter *.java).FullName
 if($LASTEXITCODE){throw 'Compile failed'}
 jar cf build/GALStatus-0.1.2.jar -C build/classes . plugin.yml config.yml
 if($LASTEXITCODE){throw 'Package failed'}
} finally {Pop-Location}

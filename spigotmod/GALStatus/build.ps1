$ErrorActionPreference='Stop'
Push-Location $PSScriptRoot
try {
 New-Item -ItemType Directory -Force build/classes | Out-Null
 javac --release 8 -encoding UTF-8 -proc:none -cp ../../../../core/spigot-1.12.2.jar -d build/classes (Get-ChildItem src -Recurse -Filter *.java).FullName
 if($LASTEXITCODE){throw 'Compile failed'}
 New-Item -ItemType Directory -Force build/test-classes | Out-Null
 javac --release 8 -encoding UTF-8 -cp "build/classes;../../../../core/spigot-1.12.2.jar" -d build/test-classes BorderBoundsTest.java FarmProtectionTest.java GuestProtectionTest.java
 if($LASTEXITCODE){throw 'Test compile failed'}
 java -ea -cp "build/classes;build/test-classes" top.luotiany1.status.BorderBoundsTest
 if($LASTEXITCODE){throw 'Coordinate checks failed'}
 java -ea -cp "build/classes;build/test-classes;../../../../core/spigot-1.12.2.jar" top.luotiany1.status.FarmProtectionTest
 if($LASTEXITCODE){throw 'Farmland protection checks failed'}
 java -ea -cp "build/classes;build/test-classes;../../../../core/spigot-1.12.2.jar" top.luotiany1.status.GuestProtectionTest
 if($LASTEXITCODE){throw 'Guest protection checks failed'}
 jar cf build/GALStatus-0.2.1.jar -C build/classes . plugin.yml config.yml
 if($LASTEXITCODE){throw 'Package failed'}
} finally {Pop-Location}

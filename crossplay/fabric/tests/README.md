# Fabric native registry checks

FabricMaster installs an explicitly supplied `config/mastergal/registry.tsv` during startup on 26.2, 26.3, 26.4 and 26.4.1. Older adapters and 26.4 RC use compatibility mode. Later releases attempt the latest adapter and need independent verification.

The handshake reports the manifest SHA-256 only while every registry key resolves to its original object. Blocks must map to their original block item in both directions. Standalone items must be plain items. Each entity must be the non-saving miscellaneous type built with the item-display factory and supplied to the renderer callback. A missing or replaced binding makes the whole response `compatibility`. This check covers registry identity only. It cannot verify that resources loaded or that a later mod kept the renderer binding.

## Offline verification

Run from `crossplay/fabric` in PowerShell with JDK 25 after building the universal JAR. Generate each classpath with `gradle "-PminecraftTarget=26.2" sdkClasspath --offline`, substituting the target version if the file is missing. The test initializes registry contents in a new JVM for each version. It uses a temporary config directory. It never launches the game or a server.

```powershell
$jar = 'build/libs/FabricMaster-0.4.25-universal.jar'
foreach ($target in '26.2', '26.3', '26.4', '26.4.1') {
    $deps = (Get-Content "build/$target/sdk-classpath.args")[1] | ConvertFrom-Json
    javac --release 25 -encoding UTF-8 -proc:none -cp "$jar;$deps" -d build/native-check tests/NativeRegistryTest.java
    if ($LASTEXITCODE) { throw "Compile failed for $target" }
    java -ea -cp "build/native-check;$jar;$deps" top.luotiany1.mcqq.crossplay.NativeRegistryTest
    if ($LASTEXITCODE) { throw "Probe failed for $target" }
}
```

Invalid manifests, digest mismatches, unsupported entity carriers and duplicate keys deliberately produce warnings. Each run should finish with `PASS`. The probe checks missing keys, swapped objects of identical and different types, renderer registration, vanilla numeric IDs and the pick-packet round trip.

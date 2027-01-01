param([string]$EssentialsJar)
$ErrorActionPreference = 'Stop'
if (-not $EssentialsJar) {
    $installed = @(Get-ChildItem "$PSScriptRoot/../../../server/lobby/plugins/EssentialsX-*.jar")
    if ($installed.Count -ne 1) { throw 'Provide -EssentialsJar or install exactly one EssentialsX core in the lobby.' }
    $EssentialsJar = $installed[0].FullName
}
$mavenCommand = Get-Command mvn -ErrorAction SilentlyContinue
if (-not $mavenCommand) { throw 'Install Maven 3.9+ and put mvn on PATH.' }
& $mavenCommand.Source -B -f "$PSScriptRoot/pom.xml" "-Dessentials.jar=$EssentialsJar" package
if ($LASTEXITCODE) { throw 'Maven build failed' }
& javac --release 8 -encoding UTF-8 -cp "$PSScriptRoot/target/classes" -d "$PSScriptRoot/target/test-classes" "$PSScriptRoot/MuteWireTest.java"
if ($LASTEXITCODE) { throw 'Mute protocol test compilation failed' }
& java -ea -cp "$PSScriptRoot/target/classes;$PSScriptRoot/target/test-classes" MuteWireTest
if ($LASTEXITCODE) { throw 'Mute protocol tests failed' }

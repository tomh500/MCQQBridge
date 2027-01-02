param([string]$JdkHome, [string]$BuildDirectory, [string]$Delivery)
$ErrorActionPreference = 'Stop'
$helperClasses = Join-Path $BuildDirectory 'helper-classes'
$generated = Join-Path $BuildDirectory 'generated/helper'
New-Item -ItemType Directory -Force $helperClasses,$generated | Out-Null
$dllHash = (Get-FileHash -LiteralPath "$Delivery/VanillaMaster-0.4.3.dll" -Algorithm SHA256).Hash.ToLower()
$jarHash = (Get-FileHash -LiteralPath "$Delivery/VanillaMaster-0.4.3.jar" -Algorithm SHA256).Hash.ToLower()
@"
package top.luotiany1.mcqq.vanilla;
final class PayloadPins {
    static final String DLL = "$dllHash";
    static final String JAR = "$jarHash";
}
"@ | Set-Content "$generated/PayloadPins.java" -Encoding utf8NoBOM
$sources = @(Get-ChildItem "$PSScriptRoot/helper" -Recurse -Filter '*.java' | ForEach-Object FullName)
& "$JdkHome/bin/javac.exe" --release 25 --add-modules jdk.attach -encoding UTF-8 -d $helperClasses "$generated/PayloadPins.java" @sources
if ($LASTEXITCODE) { throw 'Attach helper compilation failed' }
& "$JdkHome/bin/jar.exe" --create --file "$Delivery/VanillaAttach.jar" -C $helperClasses .
if ($LASTEXITCODE) { throw 'Attach helper packaging failed' }

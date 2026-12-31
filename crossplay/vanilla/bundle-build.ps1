param([string]$JdkHome, [string]$BuildDirectory, [string]$Delivery, [string]$NinaSource,
      [string]$VoiceRoot = "$PSScriptRoot/../../../topology-galvoice-switch/GalVoice")
$ErrorActionPreference='Stop'
$root=$PSScriptRoot
$helperClasses=Join-Path $BuildDirectory 'helper-classes'
$generated=Join-Path $BuildDirectory 'generated/helper'
New-Item -ItemType Directory -Force $helperClasses,$generated | Out-Null
$dllHash=(Get-FileHash -LiteralPath "$Delivery/VanillaMaster-0.3.0.dll" -Algorithm SHA256).Hash.ToLower()
$jarHash=(Get-FileHash -LiteralPath "$Delivery/VanillaMaster-0.3.0.jar" -Algorithm SHA256).Hash.ToLower()
@"
package top.luotiany1.mcqq.vanilla;
final class PayloadPins {
    static final String DLL = "$dllHash";
    static final String JAR = "$jarHash";
}
"@ | Set-Content "$generated/PayloadPins.java" -Encoding utf8NoBOM
$sources=@(Get-ChildItem "$root/helper" -Recurse -Filter '*.java' | ForEach-Object FullName)
& "$JdkHome/bin/javac.exe" --release 25 --add-modules jdk.attach -encoding UTF-8 -d $helperClasses "$generated/PayloadPins.java" @sources
if($LASTEXITCODE){throw 'Attach helper compilation failed'}
& "$JdkHome/bin/jar.exe" --create --file "$Delivery/VanillaAttach.jar" -C $helperClasses .
if($LASTEXITCODE){throw 'Attach helper packaging failed'}
$runtime=Join-Path $BuildDirectory 'attach-runtime'
if(!(Test-Path -LiteralPath "$runtime/bin/java.exe")){
    & "$JdkHome/bin/jlink.exe" --module-path "$JdkHome/jmods" --add-modules java.base,jdk.attach --strip-debug --no-header-files --no-man-pages --output $runtime
    if($LASTEXITCODE){throw 'Embedded attach runtime creation failed'}
}
$licenses=Join-Path $Delivery 'licenses'
New-Item -ItemType Directory -Force $licenses | Out-Null
Copy-Item -LiteralPath "$NinaSource/LICENSE" -Destination "$licenses/NinaUI.txt"
Copy-Item -LiteralPath "$VoiceRoot/../LICENSE" -Destination "$licenses/GalVoice.txt"
$bundle=Join-Path $BuildDirectory 'payload.bundle'
$entries=@()
foreach($file in Get-ChildItem -LiteralPath $runtime -Recurse -File){
    $entries+=@{name='runtime/'+[IO.Path]::GetRelativePath($runtime,$file.FullName).Replace('\','/');path=$file.FullName}
}
foreach($name in @('VanillaMaster-0.3.0.dll','VanillaMaster-0.3.0.jar','VanillaAttach.jar','licenses/NinaUI.txt','licenses/GalVoice.txt')){
    $entries+=@{name=$name;path=(Join-Path $Delivery $name)}
}
$output=[IO.BinaryWriter]::new([IO.File]::Create($bundle))
try{
    $output.Write([uint32]0x564d4232)
    $output.Write([uint32]$entries.Count)
    foreach($entry in $entries){
        $name=[Text.Encoding]::UTF8.GetBytes($entry.name)
        $output.Write([uint32]$name.Length)
        $output.Write($name)
        $output.Write([uint64](Get-Item -LiteralPath $entry.path).Length)
        $payloadStream=[IO.File]::OpenRead($entry.path)
        try{$payloadStream.CopyTo($output.BaseStream)}finally{$payloadStream.Dispose()}
    }
}finally{$output.Dispose()}
[IO.File]::WriteAllText("$bundle.sha256", (Get-FileHash -LiteralPath $bundle -Algorithm SHA256).Hash.ToLower(), [Text.Encoding]::ASCII)
& cmake -S $root -B "$BuildDirectory/native" -A x64 "-DVANILLA_BUNDLE=$bundle" "-DNINA_SOURCE=$NinaSource"
if($LASTEXITCODE){throw 'Injector configuration failed'}
& cmake --build "$BuildDirectory/native" --config Release --target VanillaInjector
if($LASTEXITCODE){throw 'Injector compilation failed'}
Copy-Item -LiteralPath "$BuildDirectory/native/Release/VanillaMaster-0.3.0.exe" -Destination $Delivery

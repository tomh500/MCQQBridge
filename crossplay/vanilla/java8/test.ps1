param([string]$JdkHome = 'C:/Program Files/Java/jdk1.8.0_202')
$ErrorActionPreference = 'Stop'
$build = Join-Path $PSScriptRoot '../build/java8'
$jar = Join-Path $PSScriptRoot '../build/VanillaMaster-0.4.3/VanillaMaster-0.4.3-java8.jar'
$tests = Join-Path $build 'tests'
New-Item -ItemType Directory -Force $tests | Out-Null
$runtime = @(Get-Content -LiteralPath "$build/runtime-classpath.txt")
$classpath = (@($jar,"$JdkHome/lib/tools.jar") + $runtime) -join ';'
$sources = @(Get-ChildItem -LiteralPath "$PSScriptRoot/tests" -Recurse -Filter '*.java' | ForEach-Object FullName)
$argfile = Join-Path $build 'test.args'
@('-source','8','-target','8','-encoding','UTF-8','-cp',$classpath,'-d',$tests) + $sources |
    ForEach-Object { '"' + $_.Replace('\','\\').Replace('"','\"') + '"' } | Set-Content -LiteralPath $argfile -Encoding ascii
& "$JdkHome/bin/javac.exe" "@$argfile"
if ($LASTEXITCODE) { throw 'Java8 probe compilation failed' }
& "$JdkHome/bin/java.exe" -Xverify:all -cp "$tests;$classpath" top.luotiany1.mcqq.crossplay.LegacyKeyOptionsProbe
if ($LASTEXITCODE) { throw 'Java8 saved key bindings regression failed' }
& "$JdkHome/bin/java.exe" -Xverify:all "-javaagent:$jar=java" -cp "$tests;$classpath" top.luotiany1.mcqq.crossplay.LegacyProbe $runtime[0] $jar
if ($LASTEXITCODE) { throw 'Java8 vanilla integration failed' }
& "$JdkHome/bin/java.exe" -Xverify:all -cp "$tests;$classpath" top.luotiany1.mcqq.crossplay.LegacyAttachProbe $runtime[0] $jar
if ($LASTEXITCODE) { throw 'Java8 controlled Attach integration failed' }

param([switch]$Lobby)
$ErrorActionPreference='Stop'
Push-Location $PSScriptRoot
try {
    if ($Lobby) {
        $cp='../../../../core/spigot-1.12.2.jar;../../../../server/lobby/plugins/EssentialsX-2.22.1+local.1.jar'
    } else {
        . ../SpigotRuntime.ps1
        $cp=((Get-SpigotRuntime).Libraries -join ';')+';../../../../server/survival/plugins/EssentialsX-2.22.1+local.2.jar'
    }
    New-Item -Force -ItemType Directory build/classes |Out-Null
    javac -proc:none -encoding UTF-8 -cp $cp -d build/classes Feedback.java
    if ($LASTEXITCODE) {throw 'compile'}
    jar cf build/GALFeedback-0.1.1.jar -C build/classes . plugin.yml
} finally { Pop-Location }

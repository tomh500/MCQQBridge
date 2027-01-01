param(
    [Parameter(Mandatory=$true)][string]$Target,
    [Parameter(Mandatory=$true)][string]$IdentityFile,
    [string]$HostKeyAlias,
    [switch]$UnlockKeyring
)
$ErrorActionPreference = 'Stop'
$sshArgs = @('-i', $IdentityFile, '-o', 'BatchMode=yes', '-o', 'StrictHostKeyChecking=yes')
if ($HostKeyAlias) { $sshArgs += @('-o', "HostKeyAlias=$HostKeyAlias") }
$admin = 'cd /home/ubuntu/qqbot-mc && .venv/bin/python -m mcqq.llm_admin --config group-ai.yml '
if ($UnlockKeyring) {
    $password = Read-Host 'Ubuntu login keyring password' -AsSecureString
    $pointer = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($password)
    $unlock = [Diagnostics.ProcessStartInfo]::new('ssh')
    $unlock.UseShellExecute = $false
    $unlock.CreateNoWindow = $true
    $unlock.RedirectStandardInput = $true
    $unlock.RedirectStandardOutput = $true
    $unlock.RedirectStandardError = $true
    foreach ($item in ($sshArgs + @($Target, 'DBUS_SESSION_BUS_ADDRESS=unix:path=/run/user/$(id -u)/bus gnome-keyring-daemon --unlock >/dev/null'))) {
        $unlock.ArgumentList.Add($item)
    }
    try {
        $process = [Diagnostics.Process]::Start($unlock)
        $process.StandardInput.WriteLine([Runtime.InteropServices.Marshal]::PtrToStringBSTR($pointer))
        $process.StandardInput.Close()
        $process.WaitForExit()
        if ($process.ExitCode -ne 0) { throw 'Could not unlock the Ubuntu keyring' }
    } finally {
        [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($pointer)
        $password.Dispose()
    }
}
$tunnelInfo = [Diagnostics.ProcessStartInfo]::new('ssh')
$tunnelInfo.UseShellExecute = $false
$tunnelInfo.CreateNoWindow = $true
foreach ($item in ($sshArgs + @('-N', '-o', 'ExitOnForwardFailure=yes', '-L', '127.0.0.1:18784:127.0.0.1:18784', $Target))) {
    $tunnelInfo.ArgumentList.Add($item)
}
$tunnel = [Diagnostics.Process]::Start($tunnelInfo)
try {
    Start-Sleep -Seconds 1
    if ($tunnel.HasExited) { throw 'Could not open the authorization callback tunnel' }
    $raw = & ssh @sshArgs $Target ($admin + 'login')
    if ($LASTEXITCODE -ne 0) { throw 'ChatGPT login could not start; unlock the server keyring first' }
    $login = $raw | ConvertFrom-Json
    if (-not $login.authorization_url -or ([uri]$login.authorization_url).Host -ne 'auth.openai.com') {
        throw 'The worker did not return an official authorization URL'
    }
    Start-Process $login.authorization_url
    $deadline = (Get-Date).AddMinutes(9)
    while ((Get-Date) -lt $deadline) {
        Start-Sleep -Seconds 3
        $state = (& ssh @sshArgs $Target ($admin + 'status')) | ConvertFrom-Json
        if ($LASTEXITCODE -ne 0) { throw 'Could not read authorization status' }
        if ($state.status -eq 'connected' -and $state.sharing) {
            Write-Host 'ChatGPT connected. You can now close this computer.'
            return
        }
        if ($state.error) { throw ('Authorization stopped: ' + $state.error.code) }
    }
    throw 'Authorization did not finish within nine minutes; rerun the command when ready'
} finally {
    if (-not $tunnel.HasExited) { $tunnel.Kill(); $tunnel.WaitForExit() }
    $tunnel.Dispose()
}

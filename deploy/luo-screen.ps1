[CmdletBinding()]
param(
    [Parameter(Mandatory)][ValidatePattern('^[a-zA-Z0-9_][a-zA-Z0-9_.-]*@[a-zA-Z0-9][a-zA-Z0-9.-]*$')][string]$Server,
    [Parameter(Mandatory)][string]$IdentityFile
)
$key = (Resolve-Path -LiteralPath $IdentityFile -ErrorAction Stop).ProviderPath
ssh.exe -t -o IdentitiesOnly=yes -i $key $Server 'if screen -ls | grep -Eq "[0-9]+\.luo-owner[[:space:]]"; then exec screen -r luo-owner; else exec screen -S luo-owner; fi'
exit $LASTEXITCODE

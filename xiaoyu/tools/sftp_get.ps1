# Read-only file fetch through WinSCP scripting (downloads a remote file to a local path).
#
#   .\sftp_get.ps1 -RemoteFile /logs/latest.log -LocalFile C:\temp\latest.log
#
# Nothing is written on the server. ASCII only (PowerShell 5.1 parser).

param(
    [string]$HostName = 'sfe4-connect.simpfun.cn',
    [int]$Port = 2009,
    [string]$User = 'sfe3392995.[instance-id]',
    [string]$Password = '',
    [string]$HostKey = 'ssh-ed25519 255 [redacted-hostkey]',
    [Parameter(Mandatory = $true)][string]$RemoteFile,
    [Parameter(Mandatory = $true)][string]$LocalFile
)

$winscp = 'C:\Program Files (x86)\WinSCP\WinSCP.com'
if (-not (Test-Path -LiteralPath $winscp)) { Write-Host 'WinSCP.com not found'; exit 2 }

$url = 'sftp://{0}:{1}@{2}:{3}/' -f $User, [uri]::EscapeDataString($Password), $HostName, $Port
$lines = @(
    'option batch abort',
    'option confirm off',
    ('open "{0}" -hostkey="{1}"' -f $url, $HostKey),
    ('get "{0}" "{1}"' -f $RemoteFile, $LocalFile),
    'exit'
)
$scriptFile = Join-Path $env:TEMP ('winscp_get_{0}.txt' -f [guid]::NewGuid().ToString('N'))
Set-Content -LiteralPath $scriptFile -Value ($lines -join "`r`n") -Encoding ASCII
& $winscp /console "/script=$scriptFile"
$code = $LASTEXITCODE
Remove-Item -LiteralPath $scriptFile -Force -ErrorAction SilentlyContinue
exit $code

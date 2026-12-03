# Read-only SFTP probe through WinSCP scripting.
#
#   .\sftp_probe.ps1 -HostName sfe4-connect.simpfun.cn -Port 2009 -User sfe... -Password ***
#   .\sftp_probe.ps1 -Session simpfun          (saved WinSCP site, only works interactively)
#
# Prints the remote working directory and a directory listing. Nothing is written remotely.
# ASCII only (PowerShell 5.1 parser).

param(
    [string]$Session = '',
    [string]$HostName = '',
    [int]$Port = 0,
    [string]$User = '',
    [string]$Password = '',
    [string]$HostKey = '',
    [string]$RemotePath = '/',
    [string]$LocalLog = ''
)

$winscp = 'C:\Program Files (x86)\WinSCP\WinSCP.com'
if (-not (Test-Path -LiteralPath $winscp)) {
    Write-Host 'WinSCP.com not found'
    exit 2
}

if ($HostName) {
    $url = 'sftp://{0}:{1}@{2}' -f $User, [uri]::EscapeDataString($Password), $HostName
    if ($Port -gt 0) { $url += (':{0}' -f $Port) }
    $url += '/'
    $open = 'open "{0}"' -f $url
    if ($HostKey) { $open += (' -hostkey="{0}"' -f $HostKey) }
} else {
    if (-not $Session) { Write-Host 'need -Session or -HostName'; exit 2 }
    $open = 'open "{0}"' -f $Session
}

$lines = @(
    'option batch abort',
    'option confirm off',
    $open,
    'pwd',
    ('ls "{0}"' -f $RemotePath),
    'exit'
)
$scriptFile = Join-Path $env:TEMP ('winscp_probe_{0}.txt' -f [guid]::NewGuid().ToString('N'))
Set-Content -LiteralPath $scriptFile -Value ($lines -join "`r`n") -Encoding ASCII

if ($LocalLog) {
    & $winscp /console "/script=$scriptFile" "/log=$LocalLog"
} else {
    & $winscp /console "/script=$scriptFile"
}
$code = $LASTEXITCODE
Remove-Item -LiteralPath $scriptFile -Force -ErrorAction SilentlyContinue
exit $code

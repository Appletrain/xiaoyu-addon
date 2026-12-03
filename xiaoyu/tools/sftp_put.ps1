# Write path to the simpfun server through WinSCP scripting (uploads ONE file).
#
#   .\sftp_put.ps1 -LocalFile build\libs\xiaoyu-1.0.0.jar -RemoteFile /mods/xiaoyu-1.0.0.jar -Backup -VerifyHash
#
# -Backup     : rename the existing remote file to "<name>.bak-<yyyyMMdd-HHmmss>" before uploading
# -VerifyHash : download the uploaded file again and compare SHA256 with the local file
#
# NEVER upload a jar while the server is running: a live class-load of a half-written jar
# gives "ZipException: invalid LOC header". Restarting is done from the simpfun web panel
# (SFTP cannot restart the server), so upload + ask the user to restart.
#
# ASCII only (PowerShell 5.1 parser).

param(
    [string]$HostName = 'sfe4-connect.simpfun.cn',
    [int]$Port = 2009,
    [string]$User = 'sfe3392995.[instance-id]',
    [string]$Password = '',
    [string]$HostKey = 'ssh-ed25519 255 [redacted-hostkey]',
    [Parameter(Mandatory = $true)][string]$LocalFile,
    [Parameter(Mandatory = $true)][string]$RemoteFile,
    [switch]$Backup,
    [switch]$VerifyHash
)

$winscp = 'C:\Program Files (x86)\WinSCP\WinSCP.com'
if (-not (Test-Path -LiteralPath $winscp)) { Write-Host 'WinSCP.com not found'; exit 2 }
if (-not (Test-Path -LiteralPath $LocalFile)) { Write-Host ('local file missing: ' + $LocalFile); exit 2 }

$url = 'sftp://{0}:{1}@{2}:{3}/' -f $User, [uri]::EscapeDataString($Password), $HostName, $Port

function Invoke-WinScp([string[]]$Body) {
    $lines = @(
        'option batch abort',
        'option confirm off',
        ('open "{0}" -hostkey="{1}"' -f $url, $HostKey)
    ) + $Body + @('exit')
    $scriptFile = Join-Path $env:TEMP ('winscp_put_{0}.txt' -f [guid]::NewGuid().ToString('N'))
    Set-Content -LiteralPath $scriptFile -Value ($lines -join "`r`n") -Encoding ASCII
    # Out-Host keeps WinSCP's own console text out of the function's return value.
    & $winscp /console "/script=$scriptFile" | Out-Host
    $code = $LASTEXITCODE
    Remove-Item -LiteralPath $scriptFile -Force -ErrorAction SilentlyContinue
    return $code
}

$body = @()
if ($Backup) {
    $stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
    $body += ('mv "{0}" "{0}.bak-{1}"' -f $RemoteFile, $stamp)
}
$body += ('put "{0}" "{1}"' -f (Resolve-Path -LiteralPath $LocalFile).Path, $RemoteFile)
$code = Invoke-WinScp $body
if ($code -ne 0) { Write-Host ('upload failed, exit ' + $code); exit $code }

if ($VerifyHash) {
    $tmp = Join-Path $env:TEMP ('winscp_verify_{0}.jar' -f [guid]::NewGuid().ToString('N'))
    $code = Invoke-WinScp @(('get "{0}" "{1}"' -f $RemoteFile, $tmp))
    if ($code -ne 0) { Write-Host ('verify download failed, exit ' + $code); exit $code }
    $a = (Get-FileHash -LiteralPath (Resolve-Path -LiteralPath $LocalFile).Path -Algorithm SHA256).Hash
    $b = (Get-FileHash -LiteralPath $tmp -Algorithm SHA256).Hash
    Remove-Item -LiteralPath $tmp -Force -ErrorAction SilentlyContinue
    Write-Host ('local  ' + $a)
    Write-Host ('remote ' + $b)
    if ($a -ne $b) { Write-Host 'HASH MISMATCH'; exit 3 }
    Write-Host 'HASH OK'
}
exit 0

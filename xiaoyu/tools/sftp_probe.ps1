# Read-only SFTP probe through WinSCP scripting.
#
#   .\sftp_probe.ps1 -Session simpfun
#   .\sftp_probe.ps1 -HostName sfe4-connect.simpfun.cn -Port 2009 -User sfe... -PrivateKey $HOME\.ssh\simpfun.ppk
#
# Prefer -Session (WinSCP credential store) or -PrivateKey (SSH key) over passing -Password
# (or set $env:WINSCP_SFTP_PASSWORD). Any temporary WinSCP script is created with restrictive
# permissions before writing content and shredded/removed inside try/finally on exit or error.
#
# Prints the remote working directory and a directory listing. Nothing is written remotely.
# ASCII only (PowerShell 5.1 parser).

param(
    [string]$Session = '',
    [string]$HostName = '',
    [int]$Port = 0,
    [string]$User = '',
    [string]$Password = $env:WINSCP_SFTP_PASSWORD,
    [string]$PrivateKey = $env:WINSCP_SFTP_KEY,
    [string]$Passphrase = $env:WINSCP_SFTP_PASSPHRASE,
    [string]$HostKey = '',
    [string]$RemotePath = '/',
    [string]$LocalLog = ''
)

$ErrorActionPreference = 'Stop'

$winscp = 'C:\Program Files (x86)\WinSCP\WinSCP.com'
if (-not (Test-Path -LiteralPath $winscp)) {
    Write-Host 'WinSCP.com not found'
    exit 2
}
if ($PrivateKey -and -not (Test-Path -LiteralPath $PrivateKey)) {
    Write-Host ('private key missing: ' + $PrivateKey)
    exit 2
}

function Protect-PrivateTempFile([string]$Path) {
    [System.IO.File]::Create($Path).Dispose()
    if ($IsLinux -or $IsMacOS) {
        & chmod 600 $Path
        return
    }
    try {
        $acl = Get-Acl -LiteralPath $Path
        $acl.SetAccessRuleProtection($true, $false)
        $sid = [System.Security.Principal.WindowsIdentity]::GetCurrent().User
        $rule = New-Object System.Security.AccessControl.FileSystemAccessRule(
            $sid,
            [System.Security.AccessControl.FileSystemRights]::FullControl,
            [System.Security.AccessControl.AccessControlType]::Allow)
        $acl.SetAccessRule($rule)
        Set-Acl -LiteralPath $Path -AclObject $acl
    } catch {
        & icacls $Path /inheritance:r /grant:r ("{0}:(F)" -f $env:USERNAME) | Out-Null
    }
}

function Remove-SecureTempFile([string]$Path) {
    if (-not $Path -or -not (Test-Path -LiteralPath $Path)) { return }
    try {
        $len = (Get-Item -LiteralPath $Path).Length
        if ($len -gt 0) {
            [System.IO.File]::WriteAllBytes($Path, (New-Object byte[] $len))
        }
    } catch {
    } finally {
        Remove-Item -LiteralPath $Path -Force -ErrorAction SilentlyContinue
    }
}

if ($HostName) {
    $authUser = [uri]::EscapeDataString($User)
    if (-not $PrivateKey -and $Password) {
        $url = 'sftp://{0}:{1}@{2}' -f $authUser, [uri]::EscapeDataString($Password), $HostName
    } else {
        $url = 'sftp://{0}@{1}' -f $authUser, $HostName
    }
    if ($Port -gt 0) { $url += (':{0}' -f $Port) }
    $url += '/'
    $open = 'open "{0}"' -f $url
    if ($HostKey) { $open += (' -hostkey="{0}"' -f $HostKey) }
    if ($PrivateKey) {
        $open += (' -privatekey="{0}"' -f $PrivateKey)
        if ($Passphrase) {
            $open += (' -passphrase="{0}"' -f ($Passphrase -replace '"', '""'))
        }
    }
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
$scriptFile = Join-Path ([System.IO.Path]::GetTempPath()) ('winscp_probe_{0}.txt' -f [guid]::NewGuid().ToString('N'))
try {
    Protect-PrivateTempFile $scriptFile
    Set-Content -LiteralPath $scriptFile -Value ($lines -join "`r`n") -Encoding ASCII

    if ($LocalLog) {
        & $winscp /console "/script=$scriptFile" "/log=$LocalLog"
    } else {
        & $winscp /console "/script=$scriptFile"
    }
    $code = $LASTEXITCODE
} finally {
    Remove-SecureTempFile $scriptFile
}
exit $code

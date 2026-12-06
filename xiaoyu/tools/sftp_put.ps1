# Write path to the simpfun server through WinSCP scripting (uploads ONE file).
#
#   .\sftp_put.ps1 -Session simpfun -LocalFile build\libs\xiaoyu-1.0.0.jar -RemoteFile /mods/xiaoyu-1.0.0.jar -Backup -VerifyHash
#   .\sftp_put.ps1 -PrivateKey $HOME\.ssh\simpfun.ppk -LocalFile ... -RemoteFile ...
#
# Prefer -Session (WinSCP credential store) or -PrivateKey (SSH key) over passing -Password
# (or set $env:WINSCP_SFTP_PASSWORD). Any temporary WinSCP script is created with restrictive
# permissions before writing content and shredded/removed inside try/finally on exit or error.
#
# NEVER upload a jar while the server is running: a live class-load of a half-written jar
# gives "ZipException: invalid LOC header". Restarting is done from the simpfun web panel.
#
# ASCII only (PowerShell 5.1 parser).

param(
    [string]$Session = '',
    [string]$HostName = 'sfe4-connect.simpfun.cn',
    [int]$Port = 2009,
    [string]$User = 'sfe3392995.[instance-id]',
    [string]$Password = $env:WINSCP_SFTP_PASSWORD,
    [string]$PrivateKey = $env:WINSCP_SFTP_KEY,
    [string]$Passphrase = $env:WINSCP_SFTP_PASSPHRASE,
    [string]$HostKey = 'ssh-ed25519 255 [redacted-hostkey]',
    [Parameter(Mandatory = $true)][string]$LocalFile,
    [Parameter(Mandatory = $true)][string]$RemoteFile,
    [switch]$Backup,
    [switch]$VerifyHash
)

$ErrorActionPreference = 'Stop'

$winscp = 'C:\Program Files (x86)\WinSCP\WinSCP.com'
if (-not (Test-Path -LiteralPath $winscp)) { Write-Host 'WinSCP.com not found'; exit 2 }
if (-not (Test-Path -LiteralPath $LocalFile)) { Write-Host ('local file missing: ' + $LocalFile); exit 2 }
if ($PrivateKey -and -not (Test-Path -LiteralPath $PrivateKey)) { Write-Host ('private key missing: ' + $PrivateKey); exit 2 }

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
        # Fallback best-effort ACL tightening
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

function Build-OpenCommand {
    if ($Session) {
        return ('open "{0}"' -f $Session)
    }
    $authUser = [uri]::EscapeDataString($User)
    if ($PrivateKey) {
        $url = 'sftp://{0}@{1}:{2}/' -f $authUser, $HostName, $Port
        $cmd = 'open "{0}" -hostkey="{1}" -privatekey="{2}"' -f $url, $HostKey, $PrivateKey
        if ($Passphrase) {
            $cmd += (' -passphrase="{0}"' -f ($Passphrase -replace '"', '""'))
        }
        return $cmd
    }
    if ($Password) {
        $url = 'sftp://{0}:{1}@{2}:{3}/' -f $authUser, [uri]::EscapeDataString($Password), $HostName, $Port
    } else {
        $url = 'sftp://{0}@{1}:{2}/' -f $authUser, $HostName, $Port
    }
    return ('open "{0}" -hostkey="{1}"' -f $url, $HostKey)
}

function Invoke-WinScp([string[]]$Body) {
    $lines = @(
        'option batch abort',
        'option confirm off',
        (Build-OpenCommand)
    ) + $Body + @('exit')
    $tempDir = [System.IO.Path]::GetTempPath()
    $scriptFile = Join-Path $tempDir ('winscp_put_{0}.txt' -f [guid]::NewGuid().ToString('N'))
    try {
        Protect-PrivateTempFile $scriptFile
        Set-Content -LiteralPath $scriptFile -Value ($lines -join "`r`n") -Encoding ASCII
        # Out-Host keeps WinSCP's own console text out of the function's return value.
        & $winscp /console "/script=$scriptFile" | Out-Host
        return $LASTEXITCODE
    } finally {
        Remove-SecureTempFile $scriptFile
    }
}

$resolvedLocal = (Resolve-Path -LiteralPath $LocalFile).Path
$body = @()
if ($Backup) {
    $stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
    $body += ('mv "{0}" "{0}.bak-{1}"' -f $RemoteFile, $stamp)
}
$body += ('put "{0}" "{1}"' -f $resolvedLocal, $RemoteFile)
$code = Invoke-WinScp $body
if ($code -ne 0) { Write-Host ('upload failed, exit ' + $code); exit $code }

if ($VerifyHash) {
    $tmp = Join-Path ([System.IO.Path]::GetTempPath()) ('winscp_verify_{0}.jar' -f [guid]::NewGuid().ToString('N'))
    try {
        $code = Invoke-WinScp @(('get "{0}" "{1}"' -f $RemoteFile, $tmp))
        if ($code -ne 0) { Write-Host ('verify download failed, exit ' + $code); exit $code }
        $a = (Get-FileHash -LiteralPath $resolvedLocal -Algorithm SHA256).Hash
        $b = (Get-FileHash -LiteralPath $tmp -Algorithm SHA256).Hash
        Write-Host ('local  ' + $a)
        Write-Host ('remote ' + $b)
        if ($a -ne $b) { Write-Host 'HASH MISMATCH'; exit 3 }
        Write-Host 'HASH OK'
    } finally {
        Remove-Item -LiteralPath $tmp -Force -ErrorAction SilentlyContinue
    }
}
exit 0

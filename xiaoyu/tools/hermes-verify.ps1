# Canonical verification entry point for the xiaoyu addon.
#   .\tools\hermes-verify.ps1              -> build + verify + write docs/verification-status.md
#   .\tools\hermes-verify.ps1 -NoBuild     -> verify only (reuse the last build)
# Prints ONE summary block and exits 0 only when the verifier reports zero failures.
# ASCII only (PowerShell 5.1 reads BOM-less scripts as ANSI, so CJK here would corrupt parsing).
[CmdletBinding()]
param(
    [switch]$NoBuild,
    # NOTE: no CJK default here on purpose. PowerShell 5.1 reads BOM-less scripts as ANSI, so a
    # hardcoded CJK path would arrive corrupted and Gradle would fall back to a wrong JVM
    # ("Gradle requires JVM 17 ... currently configured to use JVM 9"). Pass the JDK via -JdkHome
    # or export JAVA_HOME first.
    [string]$JdkHome = ''
)

$ErrorActionPreference = 'Stop'
$addon = Split-Path -Parent (Split-Path -Parent $MyInvocation.MyCommand.Path)
if (-not (Test-Path -LiteralPath (Join-Path $addon 'gradlew.bat'))) { $addon = 'E:\yuanma\xiaoyu' }

if (-not $env:JAVA_HOME -and $JdkHome) { $env:JAVA_HOME = $JdkHome }
if (-not $env:JAVA_HOME -or -not (Test-Path -LiteralPath (Join-Path $env:JAVA_HOME 'bin\java.exe'))) {
    Write-Host 'ERROR: JAVA_HOME is not set (or has no bin\java.exe).'
    Write-Host '       Set it first, e.g.:  $env:JAVA_HOME = ''<path to jdk21>''   then re-run.'
    exit 2
}
$env:SRE_SRC_DIR = if ($env:SRE_SRC_DIR) { $env:SRE_SRC_DIR } else { 'E:\yuanma\StarRailExpress-master' }

# Pre-flight: every tools/*.ps1 must be pure ASCII. PowerShell 5.1 decodes BOM-less scripts with the ANSI
# code page, so ONE non-ASCII byte (even in a comment, even a quoted user report) can corrupt the parse -
# and a verifier that fails to parse cannot report that about itself. Hence the guard lives out here and
# fails FAST (exit 3), before Gradle is even invoked.
$badScripts = @()
foreach ($f in (Get-ChildItem -LiteralPath (Join-Path $addon 'tools') -Filter '*.ps1' -File)) {
    $bytes = [IO.File]::ReadAllBytes($f.FullName)
    if (@($bytes | Where-Object { $_ -gt 0x7F }).Count -gt 0) { $badScripts += $f.Name }
}
if ($badScripts.Count -gt 0) {
    Write-Host ('ERROR: non-ASCII bytes in: ' + ($badScripts -join ', '))
    Write-Host '       PS 5.1 will mis-decode these (comments included). Rewrite them in ASCII.'
    exit 3
}

# Pre-flight 2: every tools/*.ps1 must PARSE as PowerShell. A one-character parenthesis slip turns the
# verifier into a no-op that reports no RESULT line at all (the build then "fails" with no assertion
# detail). The parser reports the exact file/line, so catch it here instead of in a Gradle log.
$parseProblems = @()
foreach ($f in (Get-ChildItem -LiteralPath (Join-Path $addon 'tools') -Filter '*.ps1' -File)) {
    $errs = $null
    $null = [System.Management.Automation.Language.Parser]::ParseFile($f.FullName, [ref]$null, [ref]$errs)
    if (@($errs).Count -gt 0) {
        $parseProblems += ($f.Name + ' line ' + $errs[0].Extent.StartLineNumber + ': ' + $errs[0].Message)
    }
}
if ($parseProblems.Count -gt 0) {
    Write-Host 'ERROR: tools script(s) fail to parse:'
    $parseProblems | ForEach-Object { Write-Host ('       ' + $_) }
    exit 4
}

$env:V_ADDON = $addon
$env:V_SRE_JAR = Join-Path $env:SRE_SRC_DIR 'build\libs\star_rail_express-4.3.0.jar'

$log = Join-Path $env:TEMP 'hermes-verify-xiaoyu.log'
$sw = [Diagnostics.Stopwatch]::StartNew()

if (-not $NoBuild) {
    $p = Start-Process -FilePath (Join-Path $addon 'gradlew.bat') -ArgumentList 'build', '--console=plain' `
        -WorkingDirectory $addon -Wait -NoNewWindow -PassThru `
        -RedirectStandardOutput $log -RedirectStandardError (Join-Path $env:TEMP 'hermes-verify-xiaoyu.err')
    $code = $p.ExitCode
    $out = Get-Content -LiteralPath $log
} else {
    $out = & powershell -ExecutionPolicy Bypass -File (Join-Path $addon 'tools\verify_xiaoyu_jar.ps1') 2>&1
    $code = $LASTEXITCODE
}

$suite = ($out | Select-String -Pattern 'RESULT: (\d+)/(\d+) checks passed, (\d+) failed' | Select-Object -Last 1).Line
$pass = 0; $fail = 0
if ($suite -match 'RESULT: (\d+)/(\d+) checks passed, (\d+) failed') { $pass = [int]$Matches[1]; $fail = [int]$Matches[3] }
if ($fail -gt 0) { $out | Select-String -Pattern '^FAIL' | ForEach-Object { Write-Host $_.Line } }

# jar identity straight off disk (not from the build log)
Add-Type -AssemblyName System.IO.Compression.FileSystem   # PS 5.1 needs this before [IO.Compression.ZipFile]
$jar = Join-Path $addon 'build\libs\xiaoyu-1.0.0.jar'
$sha = '(missing)'; $size = 0; $entries = 0
if (Test-Path -LiteralPath $jar) {
    $size = (Get-Item -LiteralPath $jar).Length
    $sha = (Get-FileHash -LiteralPath $jar -Algorithm SHA256).Hash
    $entries = ([IO.Compression.ZipFile]::OpenRead($jar)).Entries.Count
}
$sw.Stop()

# Staleness check: does the verified jar actually COVER the workspace? Any file under src/ (java or
# resources) that is newer than the jar means there are changes the verification never saw. This is the
# question "are there unverified changes?" answered with evidence instead of prose.
$jarTime = if (Test-Path -LiteralPath $jar) { (Get-Item -LiteralPath $jar).LastWriteTime } else { [datetime]::MinValue }
$stale = @(Get-ChildItem -LiteralPath (Join-Path $addon 'src') -Recurse -File |
    Where-Object { $_.LastWriteTime -gt $jarTime } | ForEach-Object { $_.FullName.Replace($addon + '\', '') })

$record = @(
    '# Verification status (generated - do not edit by hand)'
    ''
    ('* generated : ' + (Get-Date -Format 'yyyy-MM-dd HH:mm:ss'))
    '* command   : gradlew build   (build -> check -> test -> verify -> assemble)'
    '* verifier  : tools/verify_xiaoyu_jar.ps1'
    ('* result    : ' + $(if ($code -eq 0 -and $fail -eq 0) { 'PASS' } else { 'FAIL' }) + '   (exit code ' + $code + ')')
    ('* assertions: ' + $pass + ' passed / ' + $fail + ' failed')
    ('* jar       : build/libs/xiaoyu-1.0.0.jar  ' + $size + ' bytes, ' + $entries + ' entries')
    ('* sha256    : ' + $sha)
    ('* coverage  : ' + $(if ($stale.Count -eq 0) { 'complete - no src/ file is newer than the verified jar' } else { $stale.Count.ToString() + ' file(s) NEWER than the jar (NOT covered)' }))
    $(if ($stale.Count -gt 0) { '* stale     : ' + ($stale -join ', ') } else { '* stale     : (none)' })
    ('* evidence  : ' + $log)
) -join "`r`n"
[IO.File]::WriteAllText((Join-Path $addon 'docs\verification-status.md'), $record, (New-Object System.Text.UTF8Encoding($false)))

Write-Host ''
Write-Host '================ hermes-verify (ad-hoc, canonical wrapper) ================'
Write-Host ("  assertions : {0} passed / {1} failed" -f $pass, $fail)
Write-Host ("  jar        : {0} bytes, {1} entries" -f $size, $entries)
Write-Host ("  sha256     : {0}" -f $sha)
Write-Host ("  elapsed    : {0:N1}s      exit={1}" -f $sw.Elapsed.TotalSeconds, $code)
Write-Host ("  record     : " + (Join-Path $addon 'docs\verification-status.md'))
Write-Host ("  coverage   : " + $(if ($stale.Count -eq 0) { 'complete (nothing in src/ is newer than the jar)' } else { $stale.Count.ToString() + ' file(s) NOT covered by this jar' }))
$stale | Select-Object -First 10 | ForEach-Object { Write-Host ('               ' + $_) }
Write-Host '=========================================================================='
if ($fail -gt 0 -or $code -ne 0) { exit 1 } elseif ($stale.Count -gt 0) { exit 5 } else { exit 0 }

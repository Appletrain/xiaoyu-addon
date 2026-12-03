# build_and_verify.ps1 - canonical build+verify chain for the xiaoyu addon (ASCII-only).
# Usage (no env vars needed; JAVA_HOME is resolved automatically):
#   powershell -ExecutionPolicy Bypass -File tools\build_and_verify.ps1
# Optional overrides: V_JAVA21_HOME, V_SRC_DIR
$ErrorActionPreference = 'Continue'

$addon = Split-Path -Parent (Split-Path -Parent $MyInvocation.MyCommand.Path)
if (-not $env:V_JAVA21_HOME) { $env:V_JAVA21_HOME = 'E:\' + [char]0x684C + [char]0x9762 + '\' + [char]0x6574 + [char]0x5408 + [char]0x5305 + '\java21' }
if (-not $env:V_SRC_DIR)    { $env:V_SRC_DIR    = 'E:\yuanma\StarRailExpress-master' }

$env:JAVA_HOME = $env:V_JAVA21_HOME
$glog = Join-Path $env:TEMP 'xiaoyu_gradle.log'

Set-Location -LiteralPath $addon
$p = Start-Process -FilePath (Join-Path $addon 'gradlew.bat') `
     -ArgumentList 'build', '--console=plain', '-x', 'test' `
     -Wait -NoNewWindow -PassThru `
     -RedirectStandardOutput $glog -RedirectStandardError ($glog + '.err')
$gradleExit = $p.ExitCode
Get-Content $glog | Select-String -Pattern 'BUILD SUCCESSFUL|BUILD FAILED' | Out-String -Width 200
if ($gradleExit -ne 0) {
  Get-Content $glog, ($glog + '.err') | Select-String -Pattern 'error:|\.java:\d+:|symbol' | Select-Object -First 30 | Out-String -Width 240
}

$env:V_JAR    = Join-Path $addon 'build\libs\xiaoyu-1.0.0.jar'
$env:V_DEVJAR = Join-Path $addon 'build\devlibs\xiaoyu-1.0.0-dev.jar'
$env:V_JAVA21 = Join-Path $env:V_JAVA21_HOME 'bin'
$env:V_ADDON  = $addon
$env:V_SRC    = $env:V_SRC_DIR
$env:V_TMP    = $env:TEMP

Write-Host "GRADLE_EXIT = $gradleExit"

# Encoding guard: the verifier MUST stay pure ASCII. PowerShell 5.1 decodes BOM-less files as ANSI,
# so one CJK comment can swallow adjacent structural bytes and produce a bogus parser error
# (real symptom: "} else {  UnexpectedToken" with garbled stderr, while the code itself is fine).
$verifier = Join-Path $addon 'tools\verify_xiaoyu_jar.ps1'
$vbytes = [IO.File]::ReadAllBytes($verifier)
$nonAscii = 0
foreach ($b in $vbytes) { if ($b -gt 0x7F) { $nonAscii++ } }
if ($nonAscii -gt 0) {
  Write-Host "FATAL: tools\verify_xiaoyu_jar.ps1 has $nonAscii non-ASCII bytes. Keep the verifier pure ASCII."
  Write-Host "OVERALL: FAIL (verifier encoding)"; exit 3
}
Write-Host "OK    verifier is pure ASCII ($($vbytes.Length) bytes)"

& (Join-Path $addon 'tools\verify_xiaoyu_jar.ps1')
$verifyExit = $LASTEXITCODE

Write-Host ""
if (Test-Path -LiteralPath $env:V_JAR) {
  Write-Host ("JAR SHA256 = " + (Get-FileHash -LiteralPath $env:V_JAR -Algorithm SHA256).Hash)
}
if ($gradleExit -eq 0 -and $verifyExit -eq 0) { Write-Host "OVERALL: PASS"; exit 0 }
Write-Host "OVERALL: FAIL (gradle=$gradleExit verify=$verifyExit)"; exit 1

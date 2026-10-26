<#
.SYNOPSIS
  F104 production CD operations (S15P31F104-228). Run by a person with the EC2 key; it sends
  lib.sh + one step script + flyway_history_gate.py to the host over ssh and records the output.

.DESCRIPTION
  Steps (each prints F104_OPS_RESULT=PASS|FAIL and, on FAIL, F104_OPS_FAIL_REASON):
    snapshot   read-only state, CD controller sources, Jenkins job, Flyway history (no changes)
    rehearsal  prod pg_dump -Fc backup + isolated restore + Flyway migrate + row-count check
    deploy     run the existing f104-auto-deploy.service once, verify images/health/Flyway, rollback on failure
    timer      enable the existing f104-auto-deploy.timer (needs -ReviewedControllerSha256; prod must run the latest CI success)
    watch      observe a later develop commit being deployed automatically (changes nothing)
    release    snapshot -> rehearsal -> deploy, stopping at the first FAIL (timer is separate: it needs the reviewed controller hash)

.EXAMPLE
  powershell -ExecutionPolicy Bypass -File .\Invoke-F104Ops.ps1 -Step release
  powershell -ExecutionPolicy Bypass -File .\Invoke-F104Ops.ps1 -Step watch -WatchMinutes 90
#>
param(
  [Parameter(Mandatory = $true)]
  [ValidateSet('snapshot', 'rehearsal', 'deploy', 'timer', 'watch', 'release')]
  [string]$Step,
  [ValidateScript({ $_ -cmatch '^([0-9a-f]{40})?\z' })]
  [string]$TargetSha = '',
  [ValidateScript({ $_ -cmatch '^([0-9a-f]{64})?\z' })]
  [string]$ReviewedControllerSha256 = '',
  [int]$WatchMinutes = 60,
  [switch]$TimerForce,
  [string]$KeyPath = (Join-Path $HOME '.ssh\ssafy-f104\K15F104T.pem'),
  [string]$Target = 'ubuntu@k15f104.p.ssafy.io',
  [string]$OutDir = '',
  # Builds the remote script and prints it instead of connecting (used by the local tests).
  [switch]$PrintOnly
)
$ErrorActionPreference = 'Stop'
$OutputEncoding = New-Object System.Text.UTF8Encoding($false)
# Windows PowerShell 5.1 leaves $PSScriptRoot empty inside param defaults.
$Here = if ($PSScriptRoot) { $PSScriptRoot } else { Split-Path -Parent $MyInvocation.MyCommand.Path }
if (-not $OutDir) { $OutDir = Join-Path $Here 'out' }

function Get-RemoteScript([string]$Name) {
  $gatePath = Join-Path $Here '..\flyway_history_gate.py'
  $gate = [Convert]::ToBase64String([IO.File]::ReadAllBytes((Resolve-Path $gatePath)))
  $lib = [IO.File]::ReadAllText((Join-Path $Here 'lib.sh'))
  $body = [IO.File]::ReadAllText((Join-Path $Here "$Name.sh"))
  $force = if ($TimerForce) { 'yes' } else { '' }
  $script = @"
set -uo pipefail
export F104_TARGET_SHA='$TargetSha' F104_WATCH_MINUTES='$WatchMinutes' F104_TIMER_FORCE='$force' F104_REVIEWED_CONTROLLER_SHA256='$ReviewedControllerSha256'
export F104_OPS_TMP=`$(mktemp -d /tmp/f104-ops.XXXXXX)
printf '%s' '$gate' | base64 -d > "`$F104_OPS_TMP/flyway_history_gate.py"
echo "F104_OPS_STEP=$Name"
(
$lib
$body
)
rc=`$?
rm -rf "`$F104_OPS_TMP"
exit `$rc
"@
  # PowerShell appends CRLF when piping to a native command; the extra LF keeps that CR off 'exit'.
  return (($script -replace "`r", '') + "`n")
}

function Invoke-Step([string]$Name) {
  New-Item -ItemType Directory -Force -Path $OutDir | Out-Null
  $log = Join-Path $OutDir ("{0}-{1}.log" -f (Get-Date -Format 'yyyyMMdd-HHmmss'), $Name)
  $remote = Get-RemoteScript $Name
  if ($PrintOnly) { return $remote }
  if (-not (Test-Path $KeyPath)) { throw "SSH key not found: $KeyPath" }
  Write-Host "=== F104 ops step '$Name' -> $log"
  $previous = $ErrorActionPreference
  $ErrorActionPreference = 'Continue'   # native stderr must not abort PowerShell 5.1
  $remote | & ssh -i $KeyPath -o StrictHostKeyChecking=accept-new -o ConnectTimeout=20 -o ServerAliveInterval=30 $Target 'bash -s' 2>&1 |
    ForEach-Object { "$_" } | Tee-Object -FilePath $log | Out-Host   # Out-Host: the function returns only $passed
  $sshExit = $LASTEXITCODE
  $ErrorActionPreference = $previous
  $text = Get-Content -Raw -Encoding UTF8 $log
  if ($Name -eq 'snapshot' -and $text -match '(?s)----- BEGIN FLYWAY_TSV\r?\n(.*?)----- END FLYWAY_TSV') {
    [IO.File]::WriteAllText((Join-Path $OutDir 'flyway-history.tsv'), $Matches[1])
  }
  $passed = $text -match '(?m)^F104_OPS_RESULT=PASS\s*$'
  $reason = if ($text -match '(?m)^F104_OPS_FAIL_REASON=(.*)$') { $Matches[1].Trim() } elseif ($sshExit -ne 0) { "SSH_EXIT_$sshExit" } else { 'NO_RESULT_LINE' }
  Write-Host ("=== STEP {0}: {1}{2}  (log: {3})" -f $Name, $(if ($passed) { 'PASS' } else { 'FAIL' }), $(if ($passed) { '' } else { " reason=$reason" }), $log)
  return $passed
}

$steps = if ($Step -eq 'release') { @('snapshot', 'rehearsal', 'deploy') } else { @($Step) }
foreach ($name in $steps) {
  $ok = Invoke-Step $name
  if ($PrintOnly) { $ok; continue }
  if (-not $ok) {
    Write-Host "Stopped at step '$name'. Send the log above to Claude; nothing after this step ran."
    exit 1
  }
}
if (-not $PrintOnly -and $Step -eq 'release') {
  Write-Host 'Release steps passed. Next: -Step timer -ReviewedControllerSha256 <hash from the controller review>, then after a develop merge -Step watch.'
}
exit 0

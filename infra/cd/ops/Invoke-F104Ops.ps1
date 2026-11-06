<#
.SYNOPSIS
  F104 production CD operations (S15P31F104-228). Run by a person with the EC2 key; it sends
  lib.sh + one step script + flyway_history_gate.py to the host over ssh and records the output.

.DESCRIPTION
  Steps (each prints F104_OPS_RESULT=PASS|FAIL and, on FAIL, F104_OPS_FAIL_REASON):
    snapshot   read-only state: controller hashes and --check, CI queue, containers, Flyway, Jenkins (no changes)
    diagnose   read-only: proves why failed app releases failed (build ids, deploy-app verdict, STOP codes)
               and checks production-only release conditions (Compose image resolution, image pins, OOM, health)
    envcheck   read-only: where SSABANGPALBANG_ACCOUNT_DELETION_CONTACT_EMAIL / _MEMBER_PURGE_ENABLED come from,
               what the app container has, member purge preview (counts only), CD state
    domaincheck read-only review of the INF-003 admin script (owner, sha256, full text, risky commands),
               nginx global-name conflicts, certificates, DNS, what the new domain answers
    review     envcheck -> domaincheck
    retentioncheck read-only (S15P31F104-55): member purge flag (true/false only), withdrawal ledger by status,
               withdrawn members without a ledger, BE-016 purge targets and expired STT audio (counts only),
               DB dumps and their age, Docker LogConfig, nginx logrotate, PostgreSQL log settings, Kafka STT
               retention.ms, Redis appendonly. Run before turning the purge flag on and after a DB restore
    chatbotcheck read-only (S15P31F104-23): why chatbot answers end FAILED - AI RAG flag/settings source,
               credentials as presence + sha12 only, runtime RAG check (synthetic request only while RAG is
               disabled), stdout/stderr log counts, chatbot answer status/latency counts, RAG DB readiness
    ragenable  S15P31F104-23 chatbot RAG with a dedicated read-only DB role. -RagMode plan (default, read-only)
               , probe (plan + one real chatbot LLM call, synthetic question, no DB)
               or apply -TargetSha <sha production runs>: role (SELECT on 5 tables, SCRAM verifier), model
               warm-up, .env.prod RAG keys (+ CHATBOT_AI_API_BASE_URL/MODEL when the chatbot LLM client is
               not configured), recreate ai only, verify incl. one real answer, rollback on failure
    reportenable S15P31F104-279 AI report pipeline with a report-only read DB role. -ReportMode plan (default,
               read-only), apply -TargetSha <sha production runs> (role f104_report_reader with SELECT on the 10 report
               input tables, RAG account moved to RAG_DB_* unchanged, report flags + internal token in .env.prod,
               recreate ai then app, verify without LLM calls, rollback on failure) or replay [-ReportIds 1,2]
               (publish the PENDING reports' requests once; the database is not changed)
    ragindexenable S15P31F104-279 report RAG indexing with its own writer DB role (the RAG_DB_* account is read-only).
               -RagIndexMode plan (default, read-only), apply -TargetSha <sha the AI runs> (role f104_rag_indexer:
               SELECT on report/study/apartment, write on apartment_rag_document only; RAG_INDEX_DB_* in .env.prod;
               recreate ai only; verify incl. one real index call, embedding only; rollback on failure) or backfill
               (index the DONE reports without REPORT chunks, one call each)
    migreview  record a person's review of one migration file (-MigrationName, -MigrationSha256) in the root-owned
               /etc/f104-reviewed-migrations.sha256 (patch release 4 honors it for trigger functions)
    domainapply INF-003 ssabangpalbang.kr with the reviewed admin script pinned (sha256) under root;
               -DomainMode plan (default, no lasting change) or apply (nginx + certificate, rollback on failure)
    prepare    controller -> migreview -> envapply (contact e-mail) -> domainapply plan
    resume     diagnose (read-only: failure markers, CD state) -> envapply -> domainapply plan
    envapply   set SSABANGPALBANG_ACCOUNT_DELETION_CONTACT_EMAIL (and with -PublicBaseUrl the official
               base URL) under the CD release lock, recreate only the app with the same image, verify,
               restore on failure. Never touches SSABANGPALBANG_MEMBER_PURGE_ENABLED
    controller apply infra/cd/patch_controller.py to the reviewed controller files (backup, check, atomic)
    rehearsal  prod pg_dump -Fc backup + isolated restore + Flyway migrate + row-count check
               (-RehearsalFresh: always a new dump, even when a passed rehearsal of the same sha is reusable)
    deploy     run the existing f104-auto-deploy.service once, verify images/health/Flyway, rollback on failure
    timer      enable the existing f104-auto-deploy.timer (controller must be the reviewed/patched one; prod on latest CI success)
    watch      observe a later develop commit being deployed automatically (changes nothing)
    release    snapshot -> controller -> rehearsal -> deploy -> timer, stopping at the first FAIL
    golive     diagnose -> controller (apply/upgrade the reviewed patch) -> deploy -> timer

.EXAMPLE
  powershell -ExecutionPolicy Bypass -File .\Invoke-F104Ops.ps1 -Step release
  powershell -ExecutionPolicy Bypass -File .\Invoke-F104Ops.ps1 -Step watch -WatchMinutes 90
#>
param(
  [Parameter(Mandatory = $true)]
  [ValidateSet('snapshot', 'diagnose', 'envcheck', 'retentioncheck', 'chatbotcheck', 'ragenable', 'reportenable', 'ragindexenable', 'domaincheck', 'review', 'envapply', 'migreview', 'domainapply', 'prepare', 'resume', 'controller', 'rehearsal', 'deploy', 'timer', 'watch', 'release', 'golive')]
  [string]$Step,
  [ValidateScript({ $_ -cmatch '^([0-9a-f]{40})?\z' })]
  [string]$TargetSha = '',
  [ValidateScript({ $_ -cmatch '^([0-9a-f]{64})?\z' })]
  [string]$ReviewedControllerSha256 = '',
  [int]$WatchMinutes = 60,
  [switch]$TimerForce,
  # rehearsal: skip the reuse of a passed rehearsal and take a new dump (S15P31F104-98 backup evidence).
  [switch]$RehearsalFresh,
  [ValidateSet('', 'https://ssabangpalbang.kr')]
  [string]$PublicBaseUrl = '',
  # Kakao/Naver consoles list <PublicBaseUrl>/account/delete/oauth/{kakao,naver}/callback (INF-003 confirmed).
  [switch]$OAuthCallbacksConfirmed,
  [ValidateScript({ $_ -cmatch '^(V[0-9]+__[A-Za-z0-9_]+\.sql)?\z' })]
  [string]$MigrationName = '',
  [ValidateScript({ $_ -cmatch '^([0-9a-f]{64})?\z' })]
  [string]$MigrationSha256 = '',
  [ValidateSet('plan', 'apply')]
  [string]$DomainMode = 'plan',
  [ValidateSet('plan', 'probe', 'apply')]
  [string]$RagMode = 'plan',
  [ValidateSet('plan', 'apply', 'replay')]
  [string]$ReportMode = 'plan',
  [ValidateScript({ $_ -cmatch '^([0-9]+(,[0-9]+)*)?\z' })]
  [string]$ReportIds = '',
  [ValidateSet('plan', 'apply', 'backfill')]
  [string]$RagIndexMode = 'plan',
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
  $patcher = [Convert]::ToBase64String([IO.File]::ReadAllBytes((Resolve-Path (Join-Path $Here '..\patch_controller.py'))))
  $triggerPolicy = [Convert]::ToBase64String([IO.File]::ReadAllBytes((Resolve-Path (Join-Path $Here '..\trigger_sql_policy.py'))))
  $lib = [IO.File]::ReadAllText((Join-Path $Here 'lib.sh'))
  $body = [IO.File]::ReadAllText((Join-Path $Here "$Name.sh"))
  $force = if ($TimerForce) { 'yes' } else { '' }
  $oauth = if ($OAuthCallbacksConfirmed) { 'yes' } else { '' }
  $fresh = if ($RehearsalFresh) { 'yes' } else { '' }
  $script = @"
set -uo pipefail
export F104_TARGET_SHA='$TargetSha' F104_WATCH_MINUTES='$WatchMinutes' F104_TIMER_FORCE='$force' F104_REVIEWED_CONTROLLER_SHA256='$ReviewedControllerSha256'
export F104_PUBLIC_BASE_URL='$PublicBaseUrl' F104_OAUTH_CALLBACKS_CONFIRMED='$oauth' F104_REHEARSAL_FRESH='$fresh'
export F104_MIGRATION_NAME='$MigrationName' F104_MIGRATION_SHA256='$MigrationSha256' F104_DOMAIN_MODE='$DomainMode' F104_RAG_MODE='$RagMode'
export F104_REPORT_MODE='$ReportMode' F104_REPORT_IDS='$ReportIds' F104_RAG_INDEX_MODE='$RagIndexMode'
export F104_OPS_TMP=`$(mktemp -d /tmp/f104-ops.XXXXXX)
printf '%s' '$gate' | base64 -d > "`$F104_OPS_TMP/flyway_history_gate.py"
printf '%s' '$patcher' | base64 -d > "`$F104_OPS_TMP/patch_controller.py"
printf '%s' '$triggerPolicy' | base64 -d > "`$F104_OPS_TMP/trigger_sql_policy.py"
chmod 755 "`$F104_OPS_TMP" && chmod 644 "`$F104_OPS_TMP"/*.py
echo "F104_OPS_STEP=$Name"
(
$lib
access_preflight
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
  $remote | & ssh -i $KeyPath -o BatchMode=yes -o StrictHostKeyChecking=accept-new -o ConnectTimeout=20 -o ServerAliveInterval=30 -o ServerAliveCountMax=6 $Target 'bash -s' 2>&1 |
    ForEach-Object { "$_" } | Tee-Object -FilePath $log | Out-Host   # Out-Host: the function returns only $passed
  $sshExit = $LASTEXITCODE
  $ErrorActionPreference = $previous
  $text = Get-Content -Raw -Encoding UTF8 $log
  if ($Name -eq 'snapshot' -and $text -match '(?s)----- BEGIN FLYWAY_TSV\r?\n(.*?)----- END FLYWAY_TSV') {
    [IO.File]::WriteAllText((Join-Path $OutDir 'flyway-history.tsv'), $Matches[1])
  }
  # PASS needs the result line AND a zero exit from ssh/bash (a cut connection is never a PASS).
  $passed = ($text -match '(?m)^F104_OPS_RESULT=PASS\s*$') -and ($sshExit -eq 0)
  $reason = if ($text -match '(?m)^F104_OPS_FAIL_REASON=(.*)$') { $Matches[1].Trim() } elseif ($sshExit -eq 255) { 'SSH_CONNECTION_FAILED (check key path, network, host key)' } elseif ($sshExit -ne 0) { "REMOTE_EXIT_$sshExit" } else { 'NO_RESULT_LINE' }
  Write-Host ("=== STEP {0}: {1}{2}  (log: {3})" -f $Name, $(if ($passed) { 'PASS' } else { 'FAIL' }), $(if ($passed) { '' } else { " reason=$reason" }), $log)
  return $passed
}

$steps = if ($Step -eq 'release') { @('snapshot', 'controller', 'rehearsal', 'deploy', 'timer') }
         elseif ($Step -eq 'golive') { @('diagnose', 'controller', 'deploy', 'timer') }
         elseif ($Step -eq 'review') { @('envcheck', 'domaincheck') }
         elseif ($Step -eq 'prepare') { @('controller', 'migreview', 'envapply', 'domainapply') }
         elseif ($Step -eq 'resume') { @('diagnose', 'envapply', 'domainapply') } else { @($Step) }
foreach ($name in $steps) {
  $ok = Invoke-Step $name
  if ($PrintOnly) { $ok; continue }
  if (-not $ok) {
    Write-Host "Stopped at step '$name'. Send the log above to Claude; nothing after this step ran."
    exit 1
  }
}
if (-not $PrintOnly -and $Step -in @('release', 'golive')) {
  Write-Host 'Release passed: production runs the latest CI success and the CD timer is active. After the next develop merge run  -Step watch  for the automatic-deploy evidence.'
}
exit 0

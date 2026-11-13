param(
    [Parameter(Mandatory = $true)][string]$PythonPath,
    [Parameter(Mandatory = $true)][string]$EnvFile,
    [string]$OutputRoot = (Join-Path $PSScriptRoot '../output/qa002/live-prompt-eval')
)
$ErrorActionPreference = 'Stop'
$qa002Python = (Resolve-Path -LiteralPath $PythonPath).Path
$qa002Env = (Resolve-Path -LiteralPath $EnvFile).Path
$qa002Output = [System.IO.Path]::GetFullPath($OutputRoot)
$qa002Repo = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '..')).Path
Push-Location (Join-Path $qa002Repo 'ai')
try {
    & $qa002Python -m app.evaluation.qa002_acceptance --check-config $qa002Env
    if ($LASTEXITCODE -ne 0) {
        throw 'GMS configuration check failed before any calls. Use the existing ai/.env.local evaluation settings.'
    }
    Write-Host 'QA-002: Gemini P3, 15 cases x 3 + 1 warmup = 46 GMS calls.'
    Write-Host 'Share the additional 46-call usage with Dani before running this command.'
    Write-Host 'The pinned runner requires you to type its confirmation in this terminal.'
    $qa002Previous = @()
    if (Test-Path -LiteralPath $qa002Output) {
        $qa002Previous = @(Get-ChildItem -LiteralPath $qa002Output -Directory | ForEach-Object FullName)
    }
    & $qa002Python -m app.evaluation.chatbot_prompt_benchmark_v4 `
        --live --confirm-calls 46 `
        --policy app/evaluation/evaluation_policy_prompt_v4_privacy.json `
        --env-file $qa002Env --output-dir $qa002Output
    if ($LASTEXITCODE -ne 0) { throw 'Pinned measurement did not finish; no PASS recorded.' }
    $qa002New = @(Get-ChildItem -LiteralPath $qa002Output -Directory | Where-Object {
        $_.FullName -notin $qa002Previous -and -not $_.Name.StartsWith('.') -and
        (Test-Path -LiteralPath (Join-Path $_.FullName 'checksums.sha256'))
    })
    if ($qa002New.Count -ne 1) { throw 'Could not identify exactly one completed measurement.' }
    & $qa002Python -m app.evaluation.qa002_acceptance ($qa002New[0].FullName) `
        --output (Join-Path $qa002New[0].FullName 'qa002-gate.json')
    if ($LASTEXITCODE -ne 0) { throw 'QA-002 gate did not pass. Keep the run and review the failed checks.' }
    Write-Host ('Model gate PASS. Review automatic QA evidence before Jira closure: ' + $qa002New[0].FullName)
}
finally { Pop-Location }

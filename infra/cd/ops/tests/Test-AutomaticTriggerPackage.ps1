param([string]$Python = 'python')
$ErrorActionPreference = 'Stop'
$testRoot = Join-Path ([IO.Path]::GetTempPath()) ('f104-trigger-package-' + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $testRoot | Out-Null
$wrapper = Join-Path $PSScriptRoot '..\Invoke-F104Ops.ps1'
# PrintOnly composes the real package; it must not connect to SSH or run the shell.
$script = & $wrapper -Step controller -PrintOnly -OutDir $testRoot
if ($LASTEXITCODE -ne 0) { throw 'PrintOnly package composition failed' }
$text = $script -join "`n"
foreach ($name in @('flyway_history_gate.py', 'patch_controller.py', 'trigger_sql_policy.py')) {
  $pattern = "printf '%s' '([A-Za-z0-9+/=]+)' \| base64 -d > .*?/" + [regex]::Escape($name) + '"'
  $match = [regex]::Match($text, $pattern)
  if (-not $match.Success) { throw "Required staged source missing: $name" }
  [IO.File]::WriteAllBytes((Join-Path $testRoot $name), [Convert]::FromBase64String($match.Groups[1].Value))
}
& $Python -I (Join-Path $testRoot 'patch_controller.py') --help | Out-Null
if ($LASTEXITCODE -ne 0) { throw 'Staged patcher cannot start' }
Write-Output 'AUTOMATIC_TRIGGER_PACKAGE=PASS'
# Test artifacts contain public source only and stay in the unique temp directory.

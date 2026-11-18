# Synthetic PostgreSQL integration test. No network/host ports/existing DB/volume.
param([string]$Python = 'python', [string]$PostgresImage = 'postgres:17.11')
$ErrorActionPreference = 'Stop'
$containerId = ''
$containerName = 'f104-auto-trigger-catalog-' + [guid]::NewGuid().ToString('N')
$policyDir = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$pureSql = @'
CREATE FUNCTION evidence_guard() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 IF to_jsonb(NEW) IS NOT NULL THEN RETURN NEW; END IF;
 RETURN OLD;
END; $$;
CREATE TRIGGER evidence_immutable BEFORE UPDATE OR DELETE ON evidence
FOR EACH ROW EXECUTE FUNCTION evidence_guard();
'@
function Invoke-SyntheticSql([string]$Sql) {
  $reply = $Sql | & docker exec -i $containerName psql -X -v ON_ERROR_STOP=1 -U postgres -d postgres -At
  if ($LASTEXITCODE -ne 0) { throw 'Synthetic SQL failed' }
  return (($reply -join "`n").Trim())
}
function Assert-Catalog([string]$Query, [string]$Expected) {
  $reply = Invoke-SyntheticSql $Query
  if ($reply -ne "BEGIN`nSET`nAUTO_TRIGGER_CATALOG_$Expected`nROLLBACK") { throw "Unexpected catalog verdict: $reply" }
}
try {
  $containerId = & docker run --detach --pull=never --name $containerName --network none --tmpfs /var/lib/postgresql/data:rw,mode=700 --env POSTGRES_HOST_AUTH_METHOD=trust $PostgresImage
  if ($LASTEXITCODE -ne 0 -or $containerId -notmatch '^[a-f0-9]{64}$') { $containerId=''; throw 'Cached PostgreSQL test image/container unavailable' }
  $ready = $false
  for ($attempt=0; $attempt -lt 40; $attempt++) {
    & docker exec $containerName pg_isready -U postgres -d postgres 2>$null | Out-Null
    if ($LASTEXITCODE -eq 0) { $ready=$true; break }
    Start-Sleep -Milliseconds 250
  }
  if (-not $ready) { throw 'Synthetic PostgreSQL not ready' }
  $builder = 'import sys; sys.path.insert(0,sys.argv[1]); from trigger_sql_policy import automatic_trigger_catalog_sql; print(automatic_trigger_catalog_sql([sys.argv[2]],after=sys.argv[3]=="yes"))'
  $before = (& $Python -I -c $builder $policyDir $pureSql no) -join "`n"
  if ($LASTEXITCODE -ne 0) { throw 'Catalog SQL builder failed' }
  $after = (& $Python -I -c $builder $policyDir $pureSql yes) -join "`n"
  if ($LASTEXITCODE -ne 0) { throw 'Catalog SQL builder failed' }
  Invoke-SyntheticSql 'CREATE TABLE evidence(id integer); CREATE TABLE proof_log(marker text);' | Out-Null
  Assert-Catalog $before PASS
  Assert-Catalog $after BLOCKED  # Actual function/trigger must exist and bind correctly.
  Invoke-SyntheticSql @'
CREATE FUNCTION public.to_jsonb(evidence) RETURNS jsonb LANGUAGE plpgsql AS $$
BEGIN INSERT INTO proof_log VALUES ('must not run'); RETURN '{}'; END; $$;
'@ | Out-Null
  Assert-Catalog $before BLOCKED
  if ((Invoke-SyntheticSql 'SELECT count(*) FROM proof_log;') -ne '0') { throw 'Catalog inspection executed an untrusted function' }
  Invoke-SyntheticSql 'DROP FUNCTION public.to_jsonb(evidence);' | Out-Null
  Assert-Catalog $before PASS
  Invoke-SyntheticSql @'
CREATE FUNCTION user_equal(integer,integer) RETURNS boolean LANGUAGE sql AS $$ SELECT true $$;
CREATE OPERATOR public.= (LEFTARG=integer, RIGHTARG=integer, FUNCTION=user_equal);
'@ | Out-Null
  Assert-Catalog $before BLOCKED
  Invoke-SyntheticSql 'DROP OPERATOR public.= (integer,integer); DROP FUNCTION user_equal(integer,integer);' | Out-Null
  Invoke-SyntheticSql @'
CREATE FUNCTION evidence_json(evidence) RETURNS json LANGUAGE sql AS $$ SELECT '{}'::json $$;
CREATE CAST (evidence AS json) WITH FUNCTION evidence_json(evidence);
'@ | Out-Null
  Assert-Catalog $before BLOCKED
  Invoke-SyntheticSql 'DROP CAST (evidence AS json); DROP FUNCTION evidence_json(evidence);' | Out-Null
  Invoke-SyntheticSql "CREATE TYPE custom_value AS ENUM('x'); ALTER TABLE evidence ADD COLUMN unsupported custom_value;" | Out-Null
  Assert-Catalog $before BLOCKED
  Invoke-SyntheticSql 'ALTER TABLE evidence DROP COLUMN unsupported; DROP TYPE custom_value;' | Out-Null
  Invoke-SyntheticSql $pureSql | Out-Null
  Assert-Catalog $after PASS
  Invoke-SyntheticSql 'ALTER FUNCTION evidence_guard() SECURITY DEFINER;' | Out-Null
  Assert-Catalog $after BLOCKED
  Invoke-SyntheticSql 'ALTER FUNCTION evidence_guard() SECURITY INVOKER;' | Out-Null
  Invoke-SyntheticSql @'
CREATE TABLE business_account(id bigint primary key);
CREATE TABLE admin_account(id bigint primary key);
CREATE TABLE presale_campaign(id bigint primary key);
CREATE TABLE partner_profile(id bigint primary key);
CREATE TABLE property_listing(id bigint primary key);
'@ | Out-Null
  foreach ($file in @('V76__add_bm_ad_photos.sql','V97__add_test_business_billing_ledger.sql')) {
    $sqlPath = Join-Path $policyDir ('..\..\backend\src\main\resources\db\migration\' + $file)
    $sql = [IO.File]::ReadAllText((Resolve-Path $sqlPath))
    $migrationBefore = (& $Python -I -c $builder $policyDir $sql no) -join "`n"
    if ($LASTEXITCODE -ne 0) { throw 'Original migration catalog builder failed' }
    $migrationAfter = (& $Python -I -c $builder $policyDir $sql yes) -join "`n"
    if ($LASTEXITCODE -ne 0) { throw 'Original migration catalog builder failed' }
    Assert-Catalog $migrationBefore PASS
    Invoke-SyntheticSql $sql | Out-Null
    Assert-Catalog $migrationAfter PASS
    Write-Output ("ORIGINAL_MIGRATION_AUTOMATIC=PASS FILE=" + $file)
  }
  Write-Output 'AUTOMATIC_TRIGGER_CATALOG_POSTGRES=PASS'
} finally {
  if ($containerId -match '^[a-f0-9]{64}$') { & docker rm -f $containerId | Out-Null }
}

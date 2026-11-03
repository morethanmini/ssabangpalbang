# INF-007 Operations Guide (Phase 1 + Phase 2)

## Purpose

INF-007 builds the shared operations base for REPORT Kafka, logs, and
PostgreSQL backup/restore tooling.

This document covers:

- Phase 1: REPORT Kafka producer wiring, broker health, backup/restore tooling
- Phase 2: AI Report Worker consumer, rejection/DLT policy, offset rules, health

Retention periods for logs, dumps and data are owned by
[DATA_RETENTION_INVENTORY.md](privacy/DATA_RETENTION_INVENTORY.md) (BE-016); this guide only
describes the tooling.

## Current AI / Backend report status

| Jira | Status |
|---|---|
| AI-004 | complete (merged to `develop`) |
| AI-005 | complete (merged to `develop`) |
| AI-006 | complete (merged to `develop`) |
| AI-007 | complete — Worker · HTTP Adapter · Kafka Runtime (merged to `develop`) |
| BE-019 acquire / input / progress / complete | complete (merged to `develop`) |
| BE-019 fail | **merge 완료** (`develop`, Flyway `V21__add_report_failure_metadata.sql`) |
| INF-007 Phase 2 Backend E2E | **격리 환경 검증 완료** (실제 Spring Backend + 격리 PostgreSQL + 격리 Kafka + Fake Generation/Evidence). Worker/Producer 기본 비활성 유지. 운영 enable 미수행. |

## End-to-end report architecture

```text
Backend field-visit close/finish
→ ReportRequestedEvent
→ AFTER_COMMIT listener
→ INF-007 async Kafka Producer (optional, default off)
→ field-visit.report.request.v1
→ AI-007 FastAPI Report Worker Consumer (optional, default off)
→ AI-005 generation + AI-006 evidence linking
→ Backend acquire / input / progress / complete / fail
→ (BE-019 fail·V21 merge 완료; 격리 Backend E2E 검증 완료; 운영 enable은 별도 승인)
```

Contracts:

- [docs/contracts/report-requested-v1.md](contracts/report-requested-v1.md)
- [docs/contracts/report-worker-backend-v1.md](contracts/report-worker-backend-v1.md)

## REPORT Kafka contract summary (Producer)

- Topic: `field-visit.report.request.v1`
- Key: `studyId` string
- Payload fields: `studyId`, `sessionId`, `apartmentId`, `occurredAt`
- Retention: 7 days (`604800000` ms), cleanup policy `delete`
- Producer default: `REPORT_KAFKA_ENABLED=false`
- Kafka delivery may duplicate; AI-007 Consumer must handle duplicates safely
- Do not enable production producer before consumer E2E + separate approval

## INF-007 Phase 2 — Report Worker Consumer

### Defaults (safe)

| Variable | Default | Notes |
|---|---|---|
| `REPORT_WORKER_ENABLED` | `false` | AI consumer off |
| `REPORT_KAFKA_ENABLED` | `false` | Backend producer off |
| `REPORT_KAFKA_REJECTION_POLICY` | `block` | DLT off unless explicitly `dlt` |
| `REPORT_KAFKA_TOPIC` | `field-visit.report.request.v1` | request topic |
| `REPORT_KAFKA_DLT_TOPIC` | `field-visit.report.request.dlq.v1` | DLT topic |
| `REPORT_KAFKA_GROUP_ID` | `ai.report-worker.v1` | ops consumer group |
| `REPORT_KAFKA_DLT_RETENTION_MS` | `604800000` | 7 days |
| `REPORT_KAFKA_MAX_POLL_INTERVAL_MS` | `1800000` | 30 minutes |
| `REPORT_RETRY_BACKOFF_SECONDS` | `2` | retry pause |
| `REPORT_BACKEND_BASE_URL` | prod Compose: `http://app:8080` | Docker-internal Backend |
| `REPORT_INTERNAL_TOKEN` | empty placeholder | same value for `app` and `ai` |

### Manual offset meaning

- Consumer uses `enable_auto_commit=false`
- Commit value is always **current record offset + 1**
- Incomplete in-flight work must **not** commit on graceful shutdown

### Commit mapping

| Outcome | Offset |
|---|---|
| `COMPLETED` | commit `offset+1` |
| `ALREADY_COMPLETED` | commit `offset+1` |
| `TERMINAL_FAILED` (fail 저장 성공 포함) | commit `offset+1` |
| `POLICY_PENDING` + DLT-eligible + DLT ACK (`policy=dlt`) | commit `offset+1` |
| `RETRY_LATER` / `ALREADY_PROCESSING` | no commit; seek current; pause; backoff; resume |
| `POLICY_PENDING` + not DLT-eligible (auth/generic contract/stale/unknown) | no commit; permanent partition block; health degraded |
| `POLICY_PENDING` + `policy=block` | no commit; permanent partition block; health degraded |
| DLT publish failure | no commit; block; `DLT_PUBLISH_FAILED`; health degraded |
| `COMMIT_FAILED` / `RUNTIME_UNEXPECTED` | no commit; block; no DLT; health degraded |

### Rejection policy / DLT allowlist

- `block` (default): permanent reject → partition block, no DLT, no original commit
- `dlt`: publish only for **allowlisted** permanent cases; ACK then original commit
- DLT allowlist:
  - `INVALID_EVENT`
  - acquire `CONTRACT_CONFLICT`
  - `COMPLETE_PAYLOAD_CONFLICT`
  - `FAIL_PAYLOAD_CONFLICT`
- DLT forbidden (fail-closed block, no original commit):
  - `BACKEND_AUTH_ERROR` (wrong token must not drain the topic)
  - generic `BACKEND_CONTRACT_ERROR`
  - `STALE_PROCESSING_TOKEN`
  - schema/envelope mismatch / unknown codes
  - `COMMIT_FAILED` / `RUNTIME_UNEXPECTED`
- `BACKEND_REJECTED` alone never enables DLT; outcome + safe conflict code required
- DLT payload contains only safe metadata + `payloadHash` (SHA-256)
- Temporary outcomes (`RETRY_LATER`, `ALREADY_PROCESSING`) never publish DLT

### Topic provisioning

Compose one-shot service `kafka-report-topic-init`:

- runs after Kafka health
- create-if-not-exists for request topic and DLT topic
- partition count follows `REPORT_KAFKA_PARTITIONS`
- DLT retention follows `REPORT_KAFKA_DLT_RETENTION_MS`
- cleanup policy `delete`
- does not modify STT topics
- does not modify Backend `NewTopic` beans
- does not touch PostgreSQL

### Health

`/health` exposes report worker fields including:

- `reportWorkerEnabled`, `reportWorkerHealthy`, `reportWorkerRunning`
- `reportConsumerStarted`, `reportAssignedPartitions`, `reportBlockedPartitions`
- `reportLastPollAt`, `reportLastSuccessAt`, `reportLastErrorCode`
- `reportAttemptedStage`, `reportLastCompletedStage`
- `reportLastDltAt`, `reportDltPublishCount`, `reportDltFailureCount`
- `reportRejectionPolicy`, `reportDltTopic`

Unhealthy (`503`) when:

- consumer task stopped / required component not started
- blocked partition exists
- `COMMIT_FAILED` / `RUNTIME_UNEXPECTED` / `DLT_PUBLISH_FAILED`
- `policy=dlt` but DLT producer not started

Successful DLT publish alone is **not** unhealthy.

Lag snapshot is **not** implemented in `/health` (avoid blocking broker calls on the health path). Operators can inspect consumer group lag with Kafka CLI against the internal bootstrap when needed.

### Graceful shutdown

- AI Compose `stop_grace_period: 40s` (>= worker grace default 30s)
- stop order: stop accepting new work → wait in-flight grace → no commit of incomplete offsets → DLT producer flush/stop → consumer stop → HTTP client close
- duplicate start/stop must be safe

### Producer / Consumer enable order

1. Confirm BE-019 fail·V21이 develop에 병합됨 (완료). 운영 enable 전 실제 Backend E2E 통과 필요
2. Confirm topics exist (`kafka-report-topic-init` or verified manually)
3. Deploy AI with `REPORT_WORKER_ENABLED=false`, verify `/health`
4. Enable AI worker in a non-prod / approved window with matching token/base URL
5. Only then consider `REPORT_KAFKA_ENABLED=true` for Backend producer
6. Production enable requires **separate explicit approval**

### Incident check order (REPORT consumer)

1. `/health` report fields (`reportWorkerHealthy`, blocked partitions, last error)
2. AI logs for outcome / commitDecision / errorCode (no secrets/payloads)
3. Kafka topic existence and consumer group status (internal bootstrap only)
4. DLT topic messages (safe fields only) when `policy=dlt`
5. Backend internal API reachability from AI network
6. Decide retry vs block vs operator intervention

Do **not** auto-restart FAILED reports from the original Kafka event.
FAILED retry/admin API is out of INF-007 / AI-007 scope.

## Kafka KRaft structure

Existing Compose Kafka service:

- Image: `apache/kafka:4.3.1`
- Roles: `broker,controller`
- Internal listener: `kafka:19092`
- Production Compose exposes no external Kafka port
- Local Compose binds Kafka to `127.0.0.1` only

Do not add external listeners/ports for Sprint 2 operations.

## Broker healthcheck

Compose healthcheck uses internal bootstrap:

- command checks topic list through `kafka:19092`
- interval / timeout / retries / start_period are defined in Compose
- on failure, inspect Kafka container logs with Compose log commands

## REPORT Topic check procedure

1. Confirm `REPORT_KAFKA_ENABLED` / `REPORT_WORKER_ENABLED` values
2. Confirm topic envs: `REPORT_KAFKA_TOPIC`, `REPORT_KAFKA_DLT_TOPIC`
3. Confirm retention envs
4. Before enabling Report Worker/Producer, run/confirm `kafka-report-topic-init`
   separately (AI container does not require init success at startup)
5. Keep STT topics unchanged

## BE-019 병합 후 실제 E2E 절차 (검증 완료)

BE-019 fail API와 `V21__add_report_failure_metadata.sql`은 `develop`에 merge 완료다.
INF-007 Phase 2 최종화에서 아래를 **격리 환경에서 실제 실행·통과**했다.

Opt-in:

```bash
RUN_REPORT_BACKEND_E2E=1
```

Harness:

- `ai/tests/test_report_backend_e2e.py`
- `ai/tests/support/report_backend_e2e_harness.py`
- `infra/docker-compose.report-backend-e2e.yml`

검증한 시나리오:

1. 정상 완료 → DONE / evidence 저장 / lease 종료 / offset commit
2. 데이터 부족 → DONE + `claims=[]` / offset commit
3. 영구 실패 → FAILED + fail metadata(V21) / offset commit
4. FAILED 중복 이벤트 → ALREADY_FAILED / generation·fail 재호출 없음
5. 잘못된 Internal Token → BACKEND_AUTH_ERROR / DLT 없음 / offset 미commit / block
6. Worker 재시작 후 동일 group 재처리 → DONE / offset commit
7. malformed → safe DLT / raw·token 미포함 / offset commit
8. DLT ACK 실패 → DLT_PUBLISH_FAILED / offset 미commit / block

테스트 결과 요약 (최종화 실행):

- Backend `postgresTest` (Fail/Complete/AcquireConcurrency): 8 passed
- AI 경량 pytest: 504 passed / 6 skipped
- Kafka-only E2E: 3 passed
- Backend+PG+Kafka E2E: 7 passed (E2E-5/6 통합 1건 포함)
- Compose config: local / prod / report-kafka-e2e / report-backend-e2e → exit 0

운영 범위 (미수행):

- `REPORT_WORKER_ENABLED` / `REPORT_KAFKA_ENABLED` 운영 enable 없음
- EC2 / 운영 PostgreSQL / 운영 Kafka / `postgres-prod-data` 미접근
- 운영 활성화에는 별도 승인 필요

참고: Backend 단위 기본 `test` task는 `@Tag("postgres")`를 제외한다.
PostgreSQL 격리 테스트는 별도 Gradle task `postgresTest`로 실행한다.

Contract Stub Kafka-only E2E도 계속 사용 가능하다.

### Flyway / DB schema ownership (INF-007 must not touch)

- `origin/develop` has **V20** (`V20__enforce_auto_report_post_uniqueness.sql`, BE-023)
  and **V21** (`V21__add_report_failure_metadata.sql`, BE-019 fail metadata).
- INF-007 branch must **not**:
  - add / copy / modify any Flyway migration
  - change Backend Entity or DB schema
- If INF-007 implementation appears to need a DB schema change, **stop and report**
- Isolated Backend E2E only **applies** the merged full Flyway chain to a new
  PostgreSQL instance for verification

### Topic init vs AI startup

- Compose keeps one-shot `kafka-report-topic-init` (create-if-not-exists)
- `ai` does **not** hard-depend on topic-init success
- Reason: `REPORT_WORKER_ENABLED=false` by default; Report topic init failure must
  not block STT/other AI startup
- Before enabling Report Worker/Producer, operators must run/confirm topic-init
  (or equivalent topic existence) separately

## Log locations

Retention target (BE-016 Q2): 30 days, **provisional target only, not a guarantee.** Dani still has
to confirm which law applies to general server logs. Current rotation is size-based
(`max-size=10m`, `max-file=5` for app, ai, redis, kafka), so how many days a log survives depends on
log volume; PostgreSQL and host nginx rotation are not confirmed yet. BE-016 did not change rotation;
`Invoke-F104Ops -Step retentioncheck` prints the live Docker LogConfig per container, the nginx
logrotate settings and the PostgreSQL log settings.

### Spring Boot (`app`)

- stdout/stderr via Docker json-file logging
- levels from `application*.yaml`
- useful signals: Kafka publish failure/timeout, AI timeout, HTTP 5xx
- Compose log rotation in prod: `max-size=10m`, `max-file=5`

### FastAPI (`ai`)

- stdout/stderr via Docker json-file logging
- `LOG_LEVEL` env
- useful signals: provider timeout, schema validation failure, STT/report worker errors
- Compose log rotation in prod: `max-size=10m`, `max-file=5`

### Kafka / Redis

- container logs via Docker logging driver
- prod Compose rotation: `max-size=10m`, `max-file=5`

### PostgreSQL

- **Production Compose (`infra/docker-compose.prod.yml`) does not change the
  postgres service in INF-007**, including logging options
- Reason: any Compose service config change can mark the production PostgreSQL
  container for recreate on later deploy
- Production PostgreSQL log rotation must be reviewed separately with an approach
  that does not recreate the container or touch `postgres-prod-data`
- Local Compose PostgreSQL may use json-file rotation for local development only

### Host Nginx

The production site file is `/etc/nginx/sites-available/ssabangpalbang-f104` on the host
(`infra/cd/ops/domainapply.sh:30`); it is not generated from the repository. The repository has:

- `infra/nginx/ssabangpalbang.conf`: reference config, **not installed** in production. It defines
  global names (`map`, `log_format ssabang_safe`, `upstream`, `ssl_session_cache`) that must not be
  copied into the live file ([F104_CD_RECOVERY_STATUS.md](ops/F104_CD_RECOVERY_STATUS.md) 8-3).
- `infra/nginx/snippets/ssabangpalbang-admin-web.conf`: admin web locations only, included with one
  line in the 443 block of the live file (next section).
- `infra/cd/ops/tests/domain_site.conf`, `infra/nginx/tests/fixtures/live-site.conf`: test fixtures of
  the live file structure (before / after INF-003).

On the host, verify:

- access log path and format used by the installed Nginx (whether query strings are logged; the
  reference `ssabang_safe` format logs `$uri` only)
- error log path
- HTTP 5xx responses
- upstream failures
- WebSocket upgrade errors
- logrotate configuration (`Invoke-F104Ops -Step retentioncheck` prints it)

### Admin web (관리자 웹 정적 배포, S15P31F104-221)

`https://ssabangpalbang.kr/admin/` is served by nginx from static releases; the admin API stays on
Spring. Procedure, Jenkins delivery contract (Dani, #228), apply/rollback commands, comparison table,
record template and the 212 regression checklist: [ADMIN_WEB_RELEASE.md](ops/ADMIN_WEB_RELEASE.md).

| Item | Value |
| --- | --- |
| Snippet | `/etc/nginx/snippets/ssabangpalbang-admin-web.conf` (root 0644), `include` line before the first `location /` of the 443 block |
| Releases | `/var/www/ssabangpalbang/admin-web/{releases/<id>,current,previous}` |
| Build check (CI) | `sh infra/nginx/install-admin-web.sh check --dist admin/dist` |
| Install / rollback / status | `sudo sh infra/nginx/install-admin-web.sh install --dist <dir> --revision <sha40>` / `... rollback` / `... status` |
| Smoke (read-only) | `sh infra/scripts/admin-web-smoke.sh https://ssabangpalbang.kr` |
| Rehearsal (containers) | `infra/nginx/tests/install-admin-web.test.sh`, `infra/nginx/tests/admin-web-nginx.test.sh` |

The snippet overwrites `X-Real-IP` and `X-Forwarded-For` with `$remote_addr` for `/api/v1/admin/` only
(admin audit IP, login lockout). The live `location /` still passes only `Host`; changing it for all of
`/api/` is deferred. Production apply is done by a person (Dani) after approval; as of 2026-10-30 it has
not been applied (container rehearsal only).

### Residence evidence (거주 증빙 저장·파기 기반, S15P31F104-221) — off in production

Storage contract and gateway requests: [residence-evidence-storage-v1.md](../contracts/residence-evidence-storage-v1.md).
Retention: [DATA_RETENTION_INVENTORY.md](privacy/DATA_RETENTION_INVENTORY.md) 5-4. Tables: V88
(`residence_evidence_file`, `residence_evidence_access_log`).

| Setting (env) | Default | Note |
| --- | --- | --- |
| `SSABANGPALBANG_RESIDENCE_EVIDENCE_ENABLED` | false (code) | Not in `docker-compose.prod.yml`; adding a Compose key makes CD `deploy` stop on config drift |
| `SSABANGPALBANG_RESIDENCE_EVIDENCE_DESTRUCTION_ENABLED` | false (code) | Must be true whenever the feature is true (start-up check) |
| `RESIDENCE_EVIDENCE_GATEWAY_BASE_URL`, `RESIDENCE_EVIDENCE_GATEWAY_TOKEN`, `RESIDENCE_EVIDENCE_STORAGE_HOSTS` | empty | Dedicated token, never the media token; never given to the AI container. Masked by `infra/scripts/sanitize-deploy-logs.sh` |
| `SSABANGPALBANG_RESIDENCE_EVIDENCE_REVIEWER_ADMIN_IDS` | empty | Designated reviewers (`admin_account.id`, comma-separated). Empty = nobody can view |

Checks: `Invoke-F104Ops -Step retentioncheck` section 2-1 (`RESIDENCE_EVIDENCE_ENABLED`,
`RESIDENCE_EVIDENCE_DESTRUCTION_ENABLED`, `RESIDENCE_EVIDENCE_STORED`, `RESIDENCE_EVIDENCE_NOT_DESTROYED`,
`RESIDENCE_EVIDENCE_DESTROY_OVERDUE`, `EVIDENCE_VIEWS_LAST_31D`, `EVIDENCE_VIEW_DENIALS_LAST_31D`;
`TABLE_ABSENT` before V88).

Admin access records (PM-010 #6, 1 year, checked monthly) are in **two** tables: `admin_audit_log`
(logins, report target views) and `residence_evidence_access_log` (evidence views and denials; Q6 chose a
separate table). The monthly check covers both. Per-admin counts for the evidence table (read-only
session, record counts only, never IPs in Jira):

```sql
SELECT admin_account_id, action, count(*)
  FROM residence_evidence_access_log
 WHERE created_at >= now() - interval '31 days'
 GROUP BY admin_account_id, action
 ORDER BY admin_account_id, action;
```

**Turning the feature off after it was on.** The destruction scheduler exists only when *both*
`ENABLED` and `DESTRUCTION_ENABLED` are true, and the gateway adapter refuses every call (503) while
`ENABLED` is false. Setting `ENABLED=false` therefore also stops destruction, even with
`DESTRUCTION_ENABLED=true`; originals whose deadline passes meanwhile stay in storage.

1. If the goal is only to stop viewing, do not turn the feature off: empty
   `SSABANGPALBANG_RESIDENCE_EVIDENCE_REVIEWER_ADMIN_IDS` (nobody can view; destruction keeps running).
   Stopping new submissions is 218's switch.
2. If it must be turned off: run `retentioncheck` first and record `RESIDENCE_EVIDENCE_NOT_DESTROYED`
   and `RESIDENCE_EVIDENCE_DESTROY_OVERDUE`; the latter must be 0 (wait one destruction run, 10 minutes,
   if not). Read the earliest pending deadline (read-only):
   `SELECT count(*), min(destroy_after) FROM residence_evidence_file WHERE destroyed_at IS NULL;`
3. Change only `SSABANGPALBANG_RESIDENCE_EVIDENCE_ENABLED` to false. Leave
   `SSABANGPALBANG_RESIDENCE_EVIDENCE_DESTRUCTION_ENABLED=true` so that turning the feature back on is a
   one-value change that passes the start-up check.
4. Record in #221: the time, the counts of step 2 and the earliest deadline. If `NOT_DESTROYED` > 0, turn
   the feature back on before that deadline, or record that those originals stay past their retention
   period until it is back on. After turning it on, the first destruction run (10 minutes after start)
   destroys everything overdue; check `RESIDENCE_EVIDENCE_DESTROY_OVERDUE=0`.
5. Turning it off for good with originals left needs a one-off destruction (backend change: a
   destruction-only mode, or a reviewed manual run). Ask before doing that.

**Known limits.**

- Orphan after a crash: if `confirmUpload` gets a successful gateway verify (final object created) and the
  app dies before the final key is written, the row stays `PENDING`, is destroyed as an abandoned upload,
  and only the upload key is deleted. The final object stays in storage as an orphan. Same clean-up as
  after a dump restore (restore step 8-4): compare the `residence-evidence/` listing with the database
  keys (gateway owner, deferred, condition for enabling in production).
- Orphan after a confirm/destruction race: if the destruction job marks the row `DESTROYED` while
  `confirmUpload` is verifying, the backend deletes the just-created final object at once
  (`ResidenceEvidenceFileService.deleteQuietly`). If that delete fails, the final key is in no database
  row and is never retried; it is an orphan (log: fileId and exception class only). Same prefix
  comparison clean-up.
- The 1-year clean-up of `residence_evidence_access_log` (and `admin_audit_log`) is deferred (before
  2027-10; no row is older than a year until then).
- Real-storage E2E (expired view URL 403, SSE-KMS, version expiry) has not been run.

## EC2 resource checks

Document and periodically check:

- CPU usage
- memory usage
- disk usage for Docker and backup directories
- HTTP 5xx rate at Nginx/app
- AI provider failure/timeout counts in app/ai logs

## Secret protection

- Never commit real `.env` values
- Use `infra/.env.example` and `infra/.env.prod.example` placeholders only
- Do not log passwords, JWT secrets, API keys, FCM tokens, full payloads,
  Authorization headers, `REPORT_INTERNAL_TOKEN`, or `processingToken`
- Jenkins credentials remain outside the Git repository

## PostgreSQL backup tooling

> S15P31F104-98: the reference tools for production backup and restore are the ops `rehearsal` step
> and the CD controller's automatic pre-migration backup; this standalone script has no production run
> on record. Backup/restore decisions and routines: [F104_BACKUP_RESTORE_RUNBOOK.md](ops/F104_BACKUP_RESTORE_RUNBOOK.md).

Script: `infra/scripts/backup-postgres.sh`

- custom-format dump
- timestamped filename
- refuses overwrite of dump/temp/checksum artifacts
- writes SHA-256 checksum
- succeeds only when dump + checksum pair both exist
- owner-only file permissions (`umask 077` / `chmod 600`)
- validates `POSTGRES_DB` identifier format
- rejects empty/forbidden backup directories and PostgreSQL data paths
- recommended policy: daily; keep dumps 30 days like the CD dumps (BE-016 Q1 = S15P31F104-230, see the next section)
- scheduler and auto-deletion are out of this phase

**Gate 3 did not execute this script against any real database.**
Any real run requires separate explicit approval.

## Backup retention·복원 후 재파기

BE-016 (S15P31F104-55) decision Q1, changed 2026-10-30 to match develop S15P31F104-230:
**database dumps are kept 30 days.** The newest restore-verified dump is kept regardless of age until
a newer backup exists, and nothing is deleted if no verified dump is found. The rule, the operational
install and its first run are recorded in [BE-031.md](requirements/BE-031.md) "백업". 30 days is an
operational choice (time to notice and roll back a migration problem), not a legal period.

Dumps contain member data, so a member purged by the withdrawal scheduler stays in older dumps until
those dumps are deleted. Never describe purged data as already gone from backups; the user-facing
wording is the one in BE-031 ("최대 30일, 복구용 최신 백업 1개는 다음 백업이 생길 때까지"). Storage originals
(photos, audio, evidence) are not in database dumps; dumps hold `file_meta` and
`residence_evidence_file` metadata only (PM-010 #10).

### Deleting expired dumps

Tool: `infra/backup/f104-backup-retention` (S15P31F104-230), installed on the host as
`/etc/cron.daily/f104-backup-retention` and run daily. It deletes dump folders
(`db-auto-bootstrap-*`, `db-rehearsal-*`, `ops-228/rehearsal-*`, and since S15P31F104-98 also
`daily-backup-*`) older than 30 days, protects the newest restore-verified one, supports `DRY_RUN=1`,
and logs to `/var/log/f104-backup-retention.log` and syslog. Its behaviour test is
`infra/backup/f104-backup-retention.test.sh`. `daily-backup-*` folders are never the protected
("restore-verified") dump: they are only checked with `pg_restore --list`, not restored. The copy
installed on 2026-10-29 does not know `daily-backup-*`; the S15P31F104-98 version must be reinstalled
together with the daily dump (user step U5).

The daily dump `infra/backup/f104-daily-backup` (S15P31F104-98, installed as
`/etc/cron.daily/f104-daily-backup` in U5) writes `daily-backup-<UTC>/prod.dump` once a day (RPO 24
hours). Install, check and rollback steps for both tools: [infra/backup/README.md](../infra/backup/README.md).
The host alert `infra/monitoring/f104-health-alert` (5-minute cron, user step U4) also raises an alert
when the newest dump is older than 26 hours: [infra/monitoring/README.md](../infra/monitoring/README.md).
Operational procedure: [F104_BACKUP_RESTORE_RUNBOOK.md](ops/F104_BACKUP_RESTORE_RUNBOOK.md).

`Invoke-F104Ops -Step retentioncheck` (read-only) reports the dumps and their age,
`DUMPS_OLDER_THAN_30D`, whether the cron file is installed (`RETENTION_CRON`) and the summary line of
the last run (`RETENTION_LAST_RUN`). Dumps written by `backup-postgres.sh` into `BACKUP_DIR` are not
covered by the cron job; keep them 30 days as well and delete them by hand.

### After restoring a database dump

A restore brings back the database as it was at dump time. The withdrawal ledger
(`member_withdrawal`) lives only in that database. The main procedure is
[BE-031.md](requirements/BE-031.md) "복원 뒤 다시 파기" (export the ledger before restoring, then set
the exported members back to `WITHDRAWN`/`PENDING`). The steps below add the checks BE-016 needs;
do them before reopening the app to users. Any restore into production needs separate approval (see "Absolute production PostgreSQL
protection").

1. Record the dump time (UTC) of the restored file.
2. Run `Invoke-F104Ops -Step retentioncheck` and keep the counts.
3. Withdrawals that were `PENDING` in the dump and are now past `purge_scheduled_at` are purged
   again by the scheduler at its next hourly run (purge flag on). Members purged after the dump time
   are `PENDING` in the restored database, so they are purged again the same way.
4. Withdrawals requested **after** the dump time are missing from the restored database (those
   members look active again). Re-apply them with their original request time so that
   `purge_scheduled_at` stays request + 14 days: `member.status = 'WITHDRAWN'`, a `PENDING` ledger
   row, refresh tokens and FCM tokens revoked. Source of the member IDs: the pre-restore database if
   it can still be read (`member_withdrawal.created_at` after the dump time, IDs and times only).
   If the old database cannot be read, use the app log: every accepted withdrawal (app and web)
   writes one INFO line after commit, `[member-withdrawal] ... memberId=… withdrawalId=… channel=…`
   (`MemberWithdrawalService.logAcceptedAfterCommit`, BE-016). Caveat: app logs rotate by size
   (10MB×5), so for an older dump the lines from the dump time on may already be gone; check that
   the oldest app log line is older than the dump time before relying on it. Run any SQL for this
   only as a reviewed script with separate approval.
5. Content a user deleted after the dump time (posts, comments, files) also comes back. Storage
   originals deleted after the dump time are already gone; mark those `file_meta` rows deleted
   again in the same reviewed script.
6. V87 only adds an index; it does not create ledgers. If the restored database has `WITHDRAWN`
   members without a ledger (`retentioncheck` `WITHDRAWN_MEMBERS_WITHOUT_LEDGER` > 0, e.g. a dump
   taken before the one-time backfill), run the same one-time backfill SQL again as in
   [F104_CD_RECOVERY_STATUS.md](ops/F104_CD_RECOVERY_STATUS.md) 8-1-1 step 5 (person, approval,
   count check before `COMMIT`).
7. After the first hourly run, run `retentioncheck` again: `WITHDRAWAL_PENDING_DUE_NOW=0`, and the
   BE-016 target counts for `COMPLETED` ledgers are 0.
8. Residence evidence (S15P31F104-221; skip while `RESIDENCE_EVIDENCE_ENABLED` is not `true` and
   `RESIDENCE_EVIDENCE_STORED` is `0` or `TABLE_ABSENT`). The dump holds only `residence_evidence_file`
   metadata; the originals live in storage (`residence-evidence/`) and follow their own deletion
   (PM-010 #10).
   1. Record `RESIDENCE_EVIDENCE_DESTROY_OVERDUE` and `RESIDENCE_EVIDENCE_DESTRUCTION_ENABLED` from the
      `retentioncheck` of step 2.
   2. Evidence destroyed after the dump time comes back with `destroyed_at` NULL (and `destroy_after`
      in the past). The destruction job (`ResidenceEvidenceDestructionScheduler`, every 10 minutes)
      deletes the upload key and the final key again; the gateway answers 404 for objects that are
      already gone, which the job treats as absent, and the row becomes `DESTROYED` again. Nothing to
      run by hand.
   3. Evidence whose destruction was scheduled after the dump time (review decided, request canceled,
      member purged) has the old `destroy_after` in the restored database. Withdrawals are re-applied
      in step 4 and purged again, which schedules their evidence again; review decisions and
      cancellations come from 218's own records and are re-applied with 218's procedure.
   4. Evidence uploaded after the dump time has no row in the restored database, so its storage
      object is an orphan. Compare the gateway's `residence-evidence/` listing with the keys in the
      database and delete orphans through the gateway (gateway owner, deferred: a condition for
      enabling evidence in production, [contract](../contracts/residence-evidence-storage-v1.md)).
      The same comparison also finds the two orphan kinds that happen without a restore: a final
      object whose confirm crashed before the database write, and a final object whose immediate
      delete failed after a confirm/destruction race ("Residence evidence" known limits above).
   5. One destruction run later (10 minutes, `SSABANGPALBANG_RESIDENCE_EVIDENCE_DESTRUCTION_ENABLED`
      true), run `retentioncheck` again: `RESIDENCE_EVIDENCE_DESTROY_OVERDUE=0`. If it stays above 0,
      check the app log for `[residence-evidence]` lines (fileId and exception class only).

## Isolated restore tooling

> S15P31F104-98: the reference isolated restore for production dumps is the ops `rehearsal` step
> (`--network none`, all-table row counts); this standalone script has no production run on record.
> DB recovery decision procedure: [F104_BACKUP_RESTORE_RUNBOOK.md](ops/F104_BACKUP_RESTORE_RUNBOOK.md) ④.

Script: `infra/scripts/restore-postgres-isolated.sh`

Required operator confirmation flags (all must be exactly `true`):

- `CONFIRM_ISOLATED_RESTORE`
- `CONFIRM_APPLICATION_DISCONNECTED`
- `CONFIRM_SEPARATE_VOLUME`

These flags are operator acknowledgements only. They do **not** prove technical
isolation. Operators must separately confirm that the PostgreSQL instance and
volume are isolated from production.

Fail-closed conditions include:

- restore DB name equals production DB name
- restore volume is `postgres-prod-data`, equals production volume, or contains
  that name
- host is not `localhost` / `127.0.0.1`
- port equals production-default `5432`
- missing backup/checksum or checksum mismatch (checked before any DB call)
- target database already exists
- incomplete isolation variables

Restore rules:

- only a newly created empty database is allowed
- existing databases are refused; no object cleanup / overwrite restore
- non-local restore is forbidden
- script never creates/deletes/changes Docker containers or volumes
- `ISOLATED_RESTORE_VOLUME` is an operator-declared name; the script cannot prove
  which volume a live PostgreSQL process mounts

Allowed restore target must use:

- local isolated PostgreSQL instance (`127.0.0.1` / `localhost`)
- non-production port (example: `5433`)
- different DB name
- different declared volume
- no production app connection
- separated env vars

Post-restore checks (isolated only):

- `apartment` count
- `member`, `study`, `field_session`, `field_record`, `report` counts
- `flyway_schema_history` presence

If restore fails after `CREATE DATABASE`, a partial isolated DB may remain.
Automatic deletion is intentionally not performed.

**Gate 3 did not execute this script against any real database.**

## Absolute production PostgreSQL protection

Production volume name: `postgres-prod-data`

Production already holds **10,000+ apartment rows**.

Never:

- connect to production DB from this tooling without separate approval
- restore into production
- recreate/replace/remove `postgres-prod-data`
- change production postgres Compose service in INF-007
- change production DB name/user/password/image/port/network in INF-007
- run Flyway against production as part of INF-007 tooling

## CloudWatch

Not introduced in INF-007 Phase 1.
Optional follow-up after permission/cost review.

## Incident check order

> S15P31F104-98: for the current CD path start with `Invoke-F104Ops -Step snapshot` and the
> [F104_CD_RECOVERY_STATUS.md](ops/F104_CD_RECOVERY_STATUS.md) §4 cause table. Incident criteria,
> response order and the DB recovery decision are in
> [F104_BACKUP_RESTORE_RUNBOOK.md](ops/F104_BACKUP_RESTORE_RUNBOOK.md) ②~④.

1. Jenkins failed stage / console
2. recent successful build and commit
3. Compose config and env file readability
4. container status / network / volumes
5. Spring and FastAPI logs
6. Kafka topic and consumer status (REPORT consumer Phase 2)
7. PostgreSQL / Redis status
8. Nginx / HTTPS / Actuator
9. latest approved backup availability
10. decide whether manual recovery is required

Dangerous data-deletion commands and full-service outage commands are intentionally
not written in this document.

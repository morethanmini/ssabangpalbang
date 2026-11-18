-- S15P31F104-164: 배치 적재 정합성 점검(docs/BATCH_INGEST.md 14절).
-- 서비스 데이터(apartment, apartment_transaction), 작업 원장(apartment_ingest_task, transaction_ingest_task),
-- 결손 원장(ingest_gap), Spring Batch 메타(batch_*) 네 곳이 서로 맞는지 확인한다.
-- 쿼리 1개 = 불변식 1개이며 위반 행을 돌려준다. 모든 쿼리가 0행이면 정상이다.
--
-- SELECT만 한다(쓰기 없음). Flyway 경로 밖이라 마이그레이션으로 실행되지 않는다.
--   psql -v ON_ERROR_STOP=1 -f backend/src/main/resources/db/ops/batch_ingest_consistency_check.sql
-- 결과 열: invariant(I1~I8, I10~I12, INFO1), subject(위반 대상), detail(비교한 값).
-- I10·I11은 S15P31F104-207 결손 제외 규칙 불변식이다. I12는 S15P31F104-226 부분일치 보류 정책(match-v2)의 불변식으로,
-- 배포 시 NAME_PARTIAL 전환(16.6절) 전에는 위반으로 나온다. INFO1은 위반이 아닌 정보(원문 보관 전 저장 거래 수)라
-- 0행이 아닐 수 있다(테스트의 IngestConsistencyChecker는 INFO 쿼리를 위반으로 세지 않는다).
--
-- 적재 Job이 실행 중이 아닐 때 돌린다. 실행 중에는 원장 DONE 기록과 Step 실행 COMPLETED 기록 사이의 짧은 틈에
-- I3이 위반으로 보일 수 있다. I4(RUNNING 원장)는 실행 중에도 정상이면 0행이다.
-- I7은 7절 재적재 이후 기준이라 정리 SQL·재적재 전의 기존 행에는 위반으로 나온다.
-- 불변식 9(재적재 전후 apartment.id 집합이 줄지 않음)는 실행 전 스냅샷이 필요해 이 파일에 없다(14절 절차).
--
-- 형식 규칙(테스트의 IngestConsistencyChecker가 이 파일을 그대로 읽는다):
--   각 쿼리 바로 앞 주석 줄에 [I1]·[INFO1] 같은 표시를 두고, 쿼리는 줄 끝 세미콜론으로 끝낸다.
--   문자열 안에 세미콜론과 주석 기호를 쓰지 않고, 줄 중간 주석을 두지 않는다.

-- [I1] 실거래 원장 DONE: fetched = matched + gap + excluded, matched >= inserted + updated
-- excluded(V71, S15P31F104-207)는 제외 규칙으로 저장·결손 없이 센 거래 수다. V71 전 행은 0이다.
SELECT 'I1' AS invariant,
       'transaction_ingest_task id=' || t.id || ' run_key=' || t.run_key
           || ' lawd_code=' || t.lawd_code || ' deal_ym=' || t.deal_ym AS subject,
       'fetched=' || t.fetched_count || ' matched=' || t.matched_count || ' gap=' || t.gap_count
           || ' excluded=' || t.excluded_count
           || ' inserted=' || t.inserted_count || ' updated=' || t.updated_count AS detail
FROM transaction_ingest_task t
WHERE t.status = 'DONE'
  AND (t.fetched_count <> t.matched_count + t.gap_count + t.excluded_count
       OR t.matched_count < t.inserted_count + t.updated_count)
ORDER BY t.id;

-- [I2] 아파트 원장 DONE: fetched >= inserted + updated + gap
SELECT 'I2' AS invariant,
       'apartment_ingest_task id=' || a.id || ' run_key=' || a.run_key || ' lawd_code=' || a.lawd_code AS subject,
       'fetched=' || a.fetched_count || ' inserted=' || a.inserted_count
           || ' updated=' || a.updated_count || ' gap=' || a.gap_count AS detail
FROM apartment_ingest_task a
WHERE a.status = 'DONE'
  AND a.fetched_count < a.inserted_count + a.updated_count + a.gap_count
ORDER BY a.id;

-- [I3] 원장 DONE이면 같은 runKey·Partition의 마지막 Worker Step 실행이 COMPLETED, 원장 FAILED면 FAILED.
-- 원장의 job_execution_id가 Batch 메타에 없으면(보존 기간 후 메타 정리) 비교할 수 없어 건너뛴다.
WITH worker_step AS (
    SELECT i.job_name,
           p.parameter_value AS run_key,
           s.step_name,
           s.status,
           s.step_execution_id,
           row_number() OVER (
               PARTITION BY i.job_name, p.parameter_value, s.step_name
               ORDER BY s.step_execution_id DESC
           ) AS recency
    FROM batch_step_execution s
    JOIN batch_job_execution e ON e.job_execution_id = s.job_execution_id
    JOIN batch_job_instance i ON i.job_instance_id = e.job_instance_id
    JOIN batch_job_execution_params p
        ON p.job_execution_id = e.job_execution_id AND p.parameter_name = 'runKey'
    WHERE i.job_name IN ('apartmentSyncJob', 'transactionSyncJob')
),
finished_task AS (
    SELECT 'apartment_ingest_task' AS table_name,
           a.id,
           a.run_key,
           a.status,
           a.job_execution_id,
           'apartmentSyncJob' AS job_name,
           'apartmentSyncWorkerStep:lawd-' || a.lawd_code AS step_name
    FROM apartment_ingest_task a
    WHERE a.status IN ('DONE', 'FAILED')
    UNION ALL
    SELECT 'transaction_ingest_task',
           t.id,
           t.run_key,
           t.status,
           t.job_execution_id,
           'transactionSyncJob',
           'transactionSyncWorkerStep:' || t.lawd_code || '_' || t.deal_ym
    FROM transaction_ingest_task t
    WHERE t.status IN ('DONE', 'FAILED')
)
SELECT 'I3' AS invariant,
       f.table_name || ' id=' || f.id || ' run_key=' || f.run_key || ' step=' || f.step_name AS subject,
       'ledger=' || f.status || ' last_step=' || coalesce(w.status, 'NONE')
           || coalesce(' step_execution_id=' || w.step_execution_id, '') AS detail
FROM finished_task f
LEFT JOIN worker_step w
    ON w.job_name = f.job_name
   AND w.run_key = f.run_key
   AND w.step_name = f.step_name
   AND w.recency = 1
WHERE EXISTS (SELECT 1 FROM batch_job_execution e WHERE e.job_execution_id = f.job_execution_id)
  AND (w.status IS NULL
       OR w.status <> CASE f.status WHEN 'DONE' THEN 'COMPLETED' ELSE 'FAILED' END)
ORDER BY f.table_name, f.id;

-- [I4] RUNNING 원장은 그 원장의 job_execution_id가 실행 중(STARTING, STARTED, STOPPING)일 때만 있다
WITH running_task AS (
    SELECT 'apartment_ingest_task' AS table_name, a.id, a.run_key, a.job_execution_id
    FROM apartment_ingest_task a
    WHERE a.status = 'RUNNING'
    UNION ALL
    SELECT 'transaction_ingest_task', t.id, t.run_key, t.job_execution_id
    FROM transaction_ingest_task t
    WHERE t.status = 'RUNNING'
)
SELECT 'I4' AS invariant,
       r.table_name || ' id=' || r.id || ' run_key=' || r.run_key AS subject,
       'job_execution_id=' || coalesce(r.job_execution_id::text, 'NULL')
           || ' job_status=' || coalesce(e.status, 'NONE') AS detail
FROM running_task r
LEFT JOIN batch_job_execution e ON e.job_execution_id = r.job_execution_id
WHERE e.status IS NULL
   OR e.status NOT IN ('STARTING', 'STARTED', 'STOPPING')
ORDER BY r.table_name, r.id;

-- [I5] PENDING 실거래 결손의 gap_key가 apartment_transaction.dedup_key에 있으면 안 된다(저장됐으면 RESOLVED여야 함)
-- 예외(2026-10-22 사용자 결정 U1): reason_code = PARSE_ERROR인 PENDING은 같은 키 저장 행이 있어도 위반이 아니다.
-- 저장된 거래가 재수집에서 같은 키로 PARSE_ERROR만 오면 행은 유지하고 결손은 응답 깨짐 신호로 남긴다(BATCH_INGEST 10.7).
SELECT 'I5' AS invariant,
       'ingest_gap id=' || g.id || ' gap_key=' || g.gap_key AS subject,
       'reason_code=' || g.reason_code || ' apartment_transaction id=' || t.id
           || ' match_method=' || coalesce(t.match_method, 'NULL') AS detail
FROM ingest_gap g
JOIN apartment_transaction t ON t.dedup_key = g.gap_key
WHERE g.data_type = 'TRANSACTION'
  AND g.status = 'PENDING'
  AND g.reason_code <> 'PARSE_ERROR'
ORDER BY g.id;

-- [I6] 같은 (data_type, gap_key)의 PENDING은 최대 1행(부분 UNIQUE uq_ingest_gap_pending이 보장)
SELECT 'I6' AS invariant,
       'ingest_gap data_type=' || g.data_type || ' gap_key=' || g.gap_key AS subject,
       'pending_rows=' || count(*) || ' ids=' || string_agg(g.id::text, ',' ORDER BY g.id) AS detail
FROM ingest_gap g
WHERE g.status = 'PENDING'
GROUP BY g.data_type, g.gap_key
HAVING count(*) > 1
ORDER BY g.data_type, g.gap_key;

-- [I7] apartment_transaction의 모든 행은 match_method, apt_seq가 NOT NULL(재적재 이후 기준). 행이 많을 수 있어 요약 1행
SELECT 'I7' AS invariant,
       'apartment_transaction' AS subject,
       'match_method 또는 apt_seq가 NULL인 행 ' || count(*) || '건, id 범위 ' || min(t.id) || '~' || max(t.id) AS detail
FROM apartment_transaction t
WHERE t.match_method IS NULL
   OR t.apt_seq IS NULL
HAVING count(*) > 0;

-- [I8] apartment_transaction.apartment_id는 모두 존재하는 apartment.id(FK가 보장). 요약 1행
SELECT 'I8' AS invariant,
       'apartment_transaction' AS subject,
       'apartment에 없는 apartment_id를 가리키는 행 ' || count(*) || '건, id 범위 ' || min(t.id) || '~' || max(t.id) AS detail
FROM apartment_transaction t
WHERE NOT EXISTS (SELECT 1 FROM apartment a WHERE a.id = t.apartment_id)
HAVING count(*) > 0;

-- [I10] 살아 있는 제외 규칙 범위에 PENDING 실거래 결손이 없다(규칙 생성 때 IGNORED, 이후 수집·재처리는 결손을 만들지 않음)
SELECT 'I10' AS invariant,
       'ingest_gap id=' || g.id || ' gap_key=' || g.gap_key AS subject,
       'exclusion_rule id=' || r.id || ' scope=' || r.scope AS detail
FROM ingest_gap g
JOIN ingest_exclusion_rule r
    ON r.deleted_at IS NULL
   AND (
        (r.scope = 'TRANSACTION' AND r.gap_key = g.gap_key)
        OR (r.scope = 'COMPLEX'
            AND g.payload ->> 'aptSeq' = r.apt_seq
            AND (r.apt_dong = '' OR coalesce(g.payload ->> 'aptDong', '') = r.apt_dong))
   )
WHERE g.data_type = 'TRANSACTION'
  AND g.status = 'PENDING'
ORDER BY g.id, r.id;

-- [I11] 살아 있는 제외 규칙 범위에 저장된 실거래가 없다(저장 거래가 있으면 규칙을 만들지 않고, 이후 수집·재처리는 저장하지 않음)
SELECT 'I11' AS invariant,
       'apartment_transaction id=' || t.id || ' dedup_key=' || t.dedup_key AS subject,
       'exclusion_rule id=' || r.id || ' scope=' || r.scope AS detail
FROM apartment_transaction t
JOIN ingest_exclusion_rule r
    ON r.deleted_at IS NULL
   AND (
        (r.scope = 'TRANSACTION' AND r.gap_key = t.dedup_key)
        OR (r.scope = 'COMPLEX'
            AND t.apt_seq = r.apt_seq
            AND (r.apt_dong = '' OR t.apt_dong = r.apt_dong))
   )
ORDER BY t.id, r.id;

-- [I12] 부분일치(match_method = NAME_PARTIAL) 저장 거래가 없다(226 match-v2는 부분일치를 저장하지 않고 REVIEW_REQUIRED 결손으로 둔다).
-- 배포 시 전환(POST /api/v1/admin/apartment/relinks/name-partial-conversion) 뒤 0행이어야 한다. 행이 많을 수 있어 요약 1행
SELECT 'I12' AS invariant,
       'apartment_transaction' AS subject,
       'match_method=NAME_PARTIAL 저장 거래 ' || count(*) || '건' AS detail
FROM apartment_transaction t
WHERE t.match_method = 'NAME_PARTIAL'
HAVING count(*) > 0;

-- [INFO1] 정보(위반 아님): 원문(transaction_source_record)이 없는 저장 거래 수. 원문 보관(V71) 전에 저장돼 다시 수집되지 않은
-- 거래다. 관리자 API는 sourceAvailable=false로 보여 준다. 원문 보완 재수집(POST /api/v1/admin/apartment/transactions/recollect)으로 줄어든다.
SELECT 'INFO1' AS invariant,
       'apartment_transaction' AS subject,
       '원문 없는 저장 거래 ' || count(*) || '건' AS detail
FROM apartment_transaction t
WHERE NOT EXISTS (
    SELECT 1 FROM transaction_source_record s WHERE s.dedup_key = t.dedup_key
)
HAVING count(*) > 0;

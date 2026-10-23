-- S15P31F104-208 ADMIN-002 A0: AI 실행 이력 정합성 점검(docs/ERD.md ai_execution 절).
-- 업무 원본(report, checklist)과 실행 이력(ai_execution_run, ai_execution_attempt, ai_execution_event)이
-- 서로 맞는지 확인한다. 쿼리 1개 = 불변식 1개이며 위반 행을 돌려준다. 모든 쿼리가 0행이면 정상이다.
--
-- SELECT만 한다(쓰기 없음). Flyway 경로 밖이라 마이그레이션으로 실행되지 않는다.
--   psql -v ON_ERROR_STOP=1 -f backend/src/main/resources/db/ops/ai_execution_consistency_check.sql
-- 결과 열: invariant(I1~I6), subject(위반 대상), detail(비교한 값). 식별자와 코드만 출력한다.
--
-- 이력 테이블을 만든 마이그레이션 적용 시각 이후에 생성·갱신된 업무 행만 본다(그 전 행에는 이력이 없다).
-- 리포트 처리 중에는 정상 흐름도 잠깐 I2처럼 보이지 않는다(기록이 업무와 같은 트랜잭션에 들어간다).
-- 체크리스트는 저장 커밋과 결과 기록 커밋 사이의 짧은 틈에 I5가 위반으로 보일 수 있다.
--
-- 형식 규칙(테스트의 AiExecutionConsistencyChecker가 이 파일을 그대로 읽는다):
--   각 쿼리 바로 앞 주석 줄에 [I1] 같은 표시를 두고, 쿼리는 줄 끝 세미콜론으로 끝낸다.
--   문자열 안에 세미콜론과 주석 기호를 쓰지 않고, 줄 중간 주석을 두지 않는다.

-- [I1] 처리권을 한 번 이상 준 리포트에는 REPORT Run이 있다
SELECT 'I1' AS invariant,
       'report id=' || r.id AS subject,
       'processing_attempt=' || r.processing_attempt || ' status=' || r.status AS detail
FROM report r
WHERE r.processing_attempt >= 1
  AND r.updated_at >= (SELECT MIN(h.installed_on) FROM flyway_schema_history h
                       WHERE h.script LIKE '%create_ai_execution_history.sql' AND h.success)
  AND NOT EXISTS (SELECT 1 FROM ai_execution_run x
                  WHERE x.feature_type = 'REPORT' AND x.report_id = r.id)
ORDER BY r.id;

-- [I2] 리포트 상태와 그 리포트의 최신 Run 상태가 대응한다
SELECT 'I2' AS invariant,
       'report id=' || r.id || ' run id=' || x.id AS subject,
       'report.status=' || r.status || ' run.status=' || x.status AS detail
FROM report r
JOIN ai_execution_run x ON x.id = (SELECT MAX(y.id) FROM ai_execution_run y
                                   WHERE y.feature_type = 'REPORT' AND y.report_id = r.id)
WHERE r.updated_at >= (SELECT MIN(h.installed_on) FROM flyway_schema_history h
                       WHERE h.script LIKE '%create_ai_execution_history.sql' AND h.success)
  AND x.status <> CASE r.status WHEN 'DONE' THEN 'SUCCEEDED' ELSE r.status END
ORDER BY r.id;

-- [I3] Run의 attempt_count는 Attempt 행 수와 같고, 진행 중 Attempt는 Run당 최대 1개다
SELECT 'I3' AS invariant,
       'run id=' || x.id || ' feature=' || x.feature_type AS subject,
       'attempt_count=' || x.attempt_count || ' attempts=' || COUNT(a.id)
           || ' in_progress=' || COUNT(a.id) FILTER (WHERE a.status = 'IN_PROGRESS') AS detail
FROM ai_execution_run x
LEFT JOIN ai_execution_attempt a ON a.run_id = x.id
GROUP BY x.id, x.feature_type, x.attempt_count
HAVING x.attempt_count <> COUNT(a.id)
    OR COUNT(a.id) FILTER (WHERE a.status = 'IN_PROGRESS') > 1
ORDER BY x.id;

-- [I4] 리포트당 열린 Run(PENDING, IN_PROGRESS)은 최대 1개다
SELECT 'I4' AS invariant,
       'report id=' || x.report_id AS subject,
       'open_runs=' || COUNT(*) AS detail
FROM ai_execution_run x
WHERE x.feature_type = 'REPORT' AND x.status IN ('PENDING', 'IN_PROGRESS')
GROUP BY x.report_id
HAVING COUNT(*) > 1
ORDER BY x.report_id;

-- [I5] 체크리스트마다 같은 세션·회원의 성공한 CHECKLIST Run이 있다
SELECT 'I5' AS invariant,
       'checklist id=' || c.id AS subject,
       'session_id=' || c.session_id || ' member_id=' || c.member_id AS detail
FROM checklist c
WHERE c.generated_at >= (SELECT MIN(h.installed_on) FROM flyway_schema_history h
                         WHERE h.script LIKE '%create_ai_execution_history.sql' AND h.success)
  AND NOT EXISTS (SELECT 1 FROM ai_execution_run x
                  WHERE x.feature_type = 'CHECKLIST' AND x.field_session_id = c.session_id
                    AND x.member_id = c.member_id AND x.status = 'SUCCEEDED')
ORDER BY c.id;

-- [I6] 시도를 거쳐 끝난 CHECKLIST Run은 최종 Attempt의 결과 Event가 정확히 1개다
SELECT 'I6' AS invariant,
       'run id=' || x.id AS subject,
       'status=' || x.status || ' attempt_count=' || x.attempt_count
           || ' result_events=' || COUNT(e.id) AS detail
FROM ai_execution_run x
LEFT JOIN ai_execution_event e ON e.run_id = x.id AND e.attempt_no = x.attempt_count
    AND e.event_type IN ('CHECKLIST_RESULT', 'CONCURRENT_RESULT', 'FAILED')
WHERE x.feature_type = 'CHECKLIST' AND x.attempt_count >= 1
  AND x.status IN ('SUCCEEDED', 'FAILED')
GROUP BY x.id, x.status, x.attempt_count
HAVING COUNT(e.id) <> 1
ORDER BY x.id;

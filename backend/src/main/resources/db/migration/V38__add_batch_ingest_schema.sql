-- S15P31F104-157: 실거래·아파트 배치 적재용 스키마를 추가한다.
-- 1) apartment_transaction에 새 dedup_key 재계산·매칭 감사에 필요한 컬럼을 추가한다.
--    기존 행은 삭제·변환하지 않는다. 새 컬럼은 NULL(updated_at만 적용 시각)이며,
--    배포 후 정리 SQL과 TransactionSyncJob 전체 재적재로 채운다(docs/BATCH_INGEST.md).
-- 2) 작업 원장(apartment_ingest_task, transaction_ingest_task): 어떤 실행(run_key)이
--    어느 지역·월을 언제 처리했는지 남긴다. Batch 메타 테이블이 정리돼도 남아야 하므로
--    job_execution_id에는 FK를 두지 않는다.
-- 3) 결손 원장(ingest_gap): 저장하지 못한 원본과 사유를 남긴다. task_id는 두 원장을
--    가리키는 다형 참조라 FK 없이 task_type으로 구분한다.
-- 4) 수동 매칭 규칙(apartment_match_rule): 관리자가 aptSeq(+동)을 단지에 직접 연결한다.
--    자동 aptSeq 매핑 테이블은 만들지 않는다.
--    created_by에는 member FK를 두지 않는다. 데모 리셋(TRUNCATE member CASCADE)에 규칙이
--    함께 지워지지 않도록 하기 위해서이며, ingest_gap.resolved_by와 같은 방식이다.

-- =====================================================================
-- 1. apartment_transaction 컬럼 추가
-- =====================================================================

ALTER TABLE apartment_transaction
    ADD COLUMN apt_seq         VARCHAR(20),
    ADD COLUMN apt_dong        VARCHAR(30),
    ADD COLUMN canceled_date   DATE,
    ADD COLUMN match_method    VARCHAR(20),
    ADD COLUMN matcher_version VARCHAR(20),
    ADD COLUMN updated_at      TIMESTAMPTZ NOT NULL DEFAULT now();

-- match_method NOT NULL 전환은 재적재 완료 후 별도 마이그레이션에서 한다.
ALTER TABLE apartment_transaction
    ADD CONSTRAINT ck_apartment_transaction_match_method CHECK (
        match_method IS NULL
        OR match_method IN ('MANUAL_RULE', 'ROAD_ADDRESS', 'NAME', 'NAME_PARTIAL')
    );

CREATE INDEX idx_apartment_transaction_apt_seq
    ON apartment_transaction (apt_seq);

COMMENT ON COLUMN apartment_transaction.dedup_key IS
    '중복 방지 키. aptSeq|계약일(yyyy-MM-dd)|전용면적(소수 2자리)|층|aptDong. aptSeq·계약일은 필수다: 계약일이 없거나, aptSeq가 비었거나 20자를 넘으면(aptDong 30자 초과 포함) 거래를 저장하지 않고 INVALID_FIELD 결손으로 남긴다(gap_key는 RAW: 키). 그 밖에 값 없는 필드는 빈 문자열. 거래금액·해제 여부·등기일은 넣지 않는다.';
COMMENT ON COLUMN apartment_transaction.apt_seq IS '국토부 실거래 단지 일련번호(aptSeq)';
COMMENT ON COLUMN apartment_transaction.apt_dong IS '국토부 실거래 동(aptDong). 없으면 빈 문자열';
COMMENT ON COLUMN apartment_transaction.canceled_date IS '해제 사유 발생일(cdealDay). 해제되지 않았으면 NULL';
COMMENT ON COLUMN apartment_transaction.match_method IS
    '단지 매칭 방식: MANUAL_RULE, ROAD_ADDRESS, NAME, NAME_PARTIAL. 재적재 전 기존 행은 NULL';
COMMENT ON COLUMN apartment_transaction.matcher_version IS '매칭에 사용한 매처 버전';
COMMENT ON COLUMN apartment_transaction.updated_at IS '가격·해제 정보 등 마지막 갱신 시각';

-- =====================================================================
-- 2. 작업 원장
-- =====================================================================

CREATE TABLE apartment_ingest_task (
    id                 BIGSERIAL PRIMARY KEY,
    run_key            VARCHAR(12) NOT NULL,
    lawd_code          VARCHAR(5) NOT NULL,
    job_execution_id   BIGINT,
    status             VARCHAR(10) NOT NULL DEFAULT 'PENDING',
    fetched_count      INT NOT NULL DEFAULT 0,
    inserted_count     INT NOT NULL DEFAULT 0,
    updated_count      INT NOT NULL DEFAULT 0,
    gap_count          INT NOT NULL DEFAULT 0,
    retry_count        INT NOT NULL DEFAULT 0,
    started_at         TIMESTAMPTZ,
    finished_at        TIMESTAMPTZ,
    last_error_code    VARCHAR(50),
    last_error_message VARCHAR(1000),
    created_at         TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at         TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uk_apartment_ingest_task_run_lawd UNIQUE (run_key, lawd_code),
    CONSTRAINT ck_apartment_ingest_task_run_key CHECK (run_key ~ '^[0-9]{8}_[0-9]{3}$'),
    CONSTRAINT ck_apartment_ingest_task_lawd_code CHECK (lawd_code ~ '^[0-9]{5}$'),
    CONSTRAINT ck_apartment_ingest_task_status CHECK (
        status IN ('PENDING', 'RUNNING', 'DONE', 'FAILED')
    ),
    CONSTRAINT ck_apartment_ingest_task_counts CHECK (
        fetched_count >= 0
        AND inserted_count >= 0
        AND updated_count >= 0
        AND gap_count >= 0
        AND retry_count >= 0
    )
);

COMMENT ON TABLE apartment_ingest_task IS 'K-apt 단지 기준정보 적재 작업 원장. (run_key, lawd_code)당 1행';
COMMENT ON COLUMN apartment_ingest_task.run_key IS '실행 식별자 yyyyMMdd_NNN(하루 999회까지)';
COMMENT ON COLUMN apartment_ingest_task.lawd_code IS '시군구 코드 5자리';
COMMENT ON COLUMN apartment_ingest_task.job_execution_id IS 'Spring Batch JOB_EXECUTION_ID. Batch 메타 정리와 무관하게 남도록 FK 없음';
COMMENT ON COLUMN apartment_ingest_task.fetched_count IS 'K-apt 목록 API에서 받은 단지 수';
COMMENT ON COLUMN apartment_ingest_task.inserted_count IS 'apartment에 새로 저장한 단지 수';
COMMENT ON COLUMN apartment_ingest_task.updated_count IS '기존 apartment 행의 값을 바꾼 단지 수(값이 같으면 세지 않음)';
COMMENT ON COLUMN apartment_ingest_task.gap_count IS 'ingest_gap에 기록(신규 또는 last_seen_at 갱신)한 단지 수';
COMMENT ON COLUMN apartment_ingest_task.retry_count IS '같은 원장 행을 다시 실행한 횟수';

CREATE TABLE transaction_ingest_task (
    id                 BIGSERIAL PRIMARY KEY,
    run_key            VARCHAR(12) NOT NULL,
    lawd_code          VARCHAR(5) NOT NULL,
    deal_ym            VARCHAR(6) NOT NULL,
    job_execution_id   BIGINT,
    status             VARCHAR(10) NOT NULL DEFAULT 'PENDING',
    fetched_count      INT NOT NULL DEFAULT 0,
    matched_count      INT NOT NULL DEFAULT 0,
    inserted_count     INT NOT NULL DEFAULT 0,
    updated_count      INT NOT NULL DEFAULT 0,
    gap_count          INT NOT NULL DEFAULT 0,
    page_count         INT NOT NULL DEFAULT 0,
    retry_count        INT NOT NULL DEFAULT 0,
    started_at         TIMESTAMPTZ,
    finished_at        TIMESTAMPTZ,
    last_error_code    VARCHAR(50),
    last_error_message VARCHAR(1000),
    created_at         TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at         TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uk_transaction_ingest_task_run_lawd_ym UNIQUE (run_key, lawd_code, deal_ym),
    CONSTRAINT ck_transaction_ingest_task_run_key CHECK (run_key ~ '^[0-9]{8}_[0-9]{3}$'),
    CONSTRAINT ck_transaction_ingest_task_lawd_code CHECK (lawd_code ~ '^[0-9]{5}$'),
    CONSTRAINT ck_transaction_ingest_task_deal_ym CHECK (deal_ym ~ '^[0-9]{4}(0[1-9]|1[0-2])$'),
    CONSTRAINT ck_transaction_ingest_task_status CHECK (
        status IN ('PENDING', 'RUNNING', 'DONE', 'FAILED')
    ),
    CONSTRAINT ck_transaction_ingest_task_counts CHECK (
        fetched_count >= 0
        AND matched_count >= 0
        AND inserted_count >= 0
        AND updated_count >= 0
        AND gap_count >= 0
        AND page_count >= 0
        AND retry_count >= 0
    )
);

-- BE-005: 지역·월별 마지막 성공 수집 시각 조회용
CREATE INDEX idx_transaction_ingest_task_last_success
    ON transaction_ingest_task (lawd_code, deal_ym, status, finished_at DESC);

COMMENT ON TABLE transaction_ingest_task IS '국토부 매매 실거래 적재 작업 원장. (run_key, lawd_code, deal_ym)당 1행';
COMMENT ON COLUMN transaction_ingest_task.run_key IS '실행 식별자 yyyyMMdd_NNN(하루 999회까지)';
COMMENT ON COLUMN transaction_ingest_task.lawd_code IS '시군구 코드 5자리(LAWD_CD)';
COMMENT ON COLUMN transaction_ingest_task.deal_ym IS '계약년월 yyyyMM(DEAL_YMD)';
COMMENT ON COLUMN transaction_ingest_task.job_execution_id IS 'Spring Batch JOB_EXECUTION_ID. Batch 메타 정리와 무관하게 남도록 FK 없음';
COMMENT ON COLUMN transaction_ingest_task.fetched_count IS '실거래 API에서 받은 원본 거래 수. fetched = matched + gap';
COMMENT ON COLUMN transaction_ingest_task.matched_count IS '필드 검증과 단지 매칭을 통과한 거래 수. matched >= inserted + updated';
COMMENT ON COLUMN transaction_ingest_task.inserted_count IS '새 dedup_key로 저장한 거래 수';
COMMENT ON COLUMN transaction_ingest_task.updated_count IS '같은 dedup_key 행의 가격·해제 정보를 바꾼 거래 수(값이 같으면 세지 않음)';
COMMENT ON COLUMN transaction_ingest_task.gap_count IS 'ingest_gap에 기록(신규 또는 last_seen_at 갱신)한 거래 수';
COMMENT ON COLUMN transaction_ingest_task.page_count IS '호출한 API 페이지 수';
COMMENT ON COLUMN transaction_ingest_task.retry_count IS '같은 원장 행을 다시 실행한 횟수';

-- =====================================================================
-- 3. 결손 원장
-- =====================================================================

CREATE TABLE ingest_gap (
    id              BIGSERIAL PRIMARY KEY,
    data_type       VARCHAR(20) NOT NULL,
    task_type       VARCHAR(30),
    task_id         BIGINT,
    gap_key         VARCHAR(200) NOT NULL,
    payload         JSONB NOT NULL,
    reason_code     VARCHAR(50) NOT NULL,
    reason_detail   VARCHAR(1000),
    matcher_version VARCHAR(20),
    status          VARCHAR(10) NOT NULL DEFAULT 'PENDING',
    retry_count     INT NOT NULL DEFAULT 0,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    last_seen_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    last_retried_at TIMESTAMPTZ,
    resolved_at     TIMESTAMPTZ,
    resolved_by     VARCHAR(30),
    CONSTRAINT ck_ingest_gap_data_type CHECK (data_type IN ('APARTMENT', 'TRANSACTION')),
    CONSTRAINT ck_ingest_gap_task_type CHECK (
        task_type IS NULL
        OR task_type IN ('APARTMENT_INGEST', 'TRANSACTION_INGEST', 'GAP_REPROCESS')
    ),
    CONSTRAINT ck_ingest_gap_status CHECK (status IN ('PENDING', 'RESOLVED', 'IGNORED')),
    CONSTRAINT ck_ingest_gap_resolved_by CHECK (
        resolved_by IS NULL OR resolved_by ~ '^(BATCH|ADMIN:[0-9]+)$'
    ),
    CONSTRAINT ck_ingest_gap_resolution CHECK (
        (status = 'PENDING' AND resolved_at IS NULL AND resolved_by IS NULL)
        OR (status <> 'PENDING' AND resolved_at IS NOT NULL AND resolved_by IS NOT NULL)
    )
);

-- 같은 결손은 PENDING 1건만 둔다. 해결 후 재발하면 새 PENDING 행을 만든다(이력 보존).
CREATE UNIQUE INDEX uq_ingest_gap_pending
    ON ingest_gap (data_type, gap_key)
    WHERE status = 'PENDING';

CREATE INDEX idx_ingest_gap_status_type_reason
    ON ingest_gap (status, data_type, reason_code);

COMMENT ON TABLE ingest_gap IS '적재하지 못한 원본 데이터와 사유를 남기는 결손 원장';
COMMENT ON COLUMN ingest_gap.task_type IS 'task_id가 가리키는 원장: APARTMENT_INGEST, TRANSACTION_INGEST, GAP_REPROCESS';
COMMENT ON COLUMN ingest_gap.task_id IS '마지막으로 이 결손을 기록한 원장 id(다형 참조라 FK 없음)';
COMMENT ON COLUMN ingest_gap.gap_key IS
    '실거래는 dedup_key, 아파트는 단지코드. 키를 계산할 수 없으면 RAW:+sha256(정규화 payload JSON)';
COMMENT ON COLUMN ingest_gap.payload IS 'API 원본 항목(서비스 키 등 비밀값 제외)';
COMMENT ON COLUMN ingest_gap.reason_code IS
    'Java enum으로 관리. 실거래: APARTMENT_NOT_FOUND(K-apt 미등록 단지 포함 미매칭), AMBIGUOUS_MATCH(후보 여럿, 확정 불가), INVALID_FIELD, PARSE_ERROR / 아파트: BASIC_INFO_NOT_FOUND, GEOCODING_FAILED';
COMMENT ON COLUMN ingest_gap.retry_count IS '결손 재처리를 시도한 횟수';
COMMENT ON COLUMN ingest_gap.last_seen_at IS '같은 PENDING 결손이 마지막으로 다시 관측된 시각';
COMMENT ON COLUMN ingest_gap.resolved_by IS 'BATCH(재처리 성공) 또는 ADMIN:{member_id}(관리자 처리)';

-- =====================================================================
-- 4. 수동 매칭 규칙
-- =====================================================================

CREATE TABLE apartment_match_rule (
    id           BIGSERIAL PRIMARY KEY,
    apt_seq      VARCHAR(20) NOT NULL,
    apt_dong     VARCHAR(30) NOT NULL DEFAULT '',
    apartment_id BIGINT NOT NULL,
    created_by   BIGINT,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uk_apartment_match_rule_apt_seq_dong UNIQUE (apt_seq, apt_dong),
    CONSTRAINT fk_apartment_match_rule_apartment
        FOREIGN KEY (apartment_id) REFERENCES apartment (id)
);

COMMENT ON TABLE apartment_match_rule IS '관리자 수동 매칭 규칙. 자동 매칭보다 우선한다';
COMMENT ON COLUMN apartment_match_rule.apt_dong IS '빈 문자열이면 aptSeq 단지 전체에 적용';
COMMENT ON COLUMN apartment_match_rule.created_by IS
    '규칙을 만든 관리자 member.id. 운영 SQL로 넣은 규칙은 NULL. 데모 리셋(TRUNCATE member CASCADE)에 규칙이 함께 지워지지 않도록 FK 없음(ingest_gap.resolved_by와 같은 방식)';

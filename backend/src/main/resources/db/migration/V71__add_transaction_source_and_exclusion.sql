-- S15P31F104-207(ADMIN-BE-002): 실거래 원문 보관과 결손 제외 규칙.
-- 1) transaction_source_record: TransactionSyncJob이 받은 실거래 API 항목 원문(매칭 성공·결손·제외 모두)을 내용 해시
--    (content_hash = 정규화 payload JSON의 sha256) 기준으로 1행씩 보관한다. 같은 내용이 다시 오면 마지막 관측
--    (last_seen_run_key·last_seen_at·seen_count)만 갱신하고, 정정·쌍둥이처럼 내용이 다를 때만 새 행을 만든다.
--    거래(dedup_key)·결손(gap_key)·수집 단위(lawd_code, deal_ym)로 연결한다. 서비스 키 등 요청 값은 넣지 않는다.
--    이 마이그레이션 전에 저장된 거래는 원문이 없다(조회 API가 sourceAvailable=false로 표시).
-- 2) ingest_exclusion_rule: 관리자가 연결하지 않기로 한 실거래를 개별 거래(TRANSACTION, gap_key 1개) 또는 단지
--    (COMPLEX, apt_seq + 선택 apt_dong) 단위로 정규 수집·재처리에서 뺀다. 소프트 삭제(deleted_at)하고 살아 있는 규칙끼리만
--    부분 UNIQUE로 중복을 막는다. created_by·deleted_by는 ingest_gap.resolved_by와 같은 'ADMIN:{member_id}' 문자열이다
--    (데모 리셋 TRUNCATE member CASCADE에 지워지지 않도록 member FK 없음).
-- 3) transaction_ingest_task.excluded_count: 제외 규칙으로 저장·결손 없이 센 거래 수. 원장 불변식은
--    fetched = matched + gap + excluded가 된다. 기존 행은 0이다.
-- 4) ingest_gap.exclusion_rule_id: 제외 규칙으로 IGNORED가 된 결손의 규칙 id. 해제 시 이 값으로 되돌린다.
-- 기존 행은 바꾸지 않는다.

-- =====================================================================
-- 1. 실거래 원문
-- =====================================================================

CREATE TABLE transaction_source_record (
    id                 BIGSERIAL    PRIMARY KEY,
    content_hash       VARCHAR(64)  NOT NULL,
    dedup_key          VARCHAR(200),
    gap_key            VARCHAR(200) NOT NULL,
    lawd_code          VARCHAR(5)   NOT NULL,
    deal_ym            VARCHAR(6)   NOT NULL,
    payload            JSONB        NOT NULL,
    first_seen_run_key VARCHAR(12)  NOT NULL,
    last_seen_run_key  VARCHAR(12)  NOT NULL,
    first_seen_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    last_seen_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    seen_count         INT          NOT NULL DEFAULT 1,
    CONSTRAINT uk_transaction_source_record_content_hash UNIQUE (content_hash),
    CONSTRAINT ck_transaction_source_record_content_hash CHECK (content_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT ck_transaction_source_record_seen_count CHECK (seen_count >= 1)
);

CREATE INDEX idx_transaction_source_record_dedup_key
    ON transaction_source_record (dedup_key);

CREATE INDEX idx_transaction_source_record_gap_key
    ON transaction_source_record (gap_key);

CREATE INDEX idx_transaction_source_record_lawd_deal_ym
    ON transaction_source_record (lawd_code, deal_ym);

COMMENT ON TABLE transaction_source_record IS
    '실거래 API 항목 원문. 내용(content_hash)이 다를 때만 새 행, 같으면 마지막 관측만 갱신. 정리 정책은 운영 후 결정';
COMMENT ON COLUMN transaction_source_record.content_hash IS
    '정규화 payload JSON(키 사전순, 값 trim, 빈 값 제외)의 sha256 소문자 16진수 64자';
COMMENT ON COLUMN transaction_source_record.dedup_key IS
    '원문으로 계산한 dedup_key. 키를 만들 수 없거나 숫자 해석에 실패한 원문은 NULL';
COMMENT ON COLUMN transaction_source_record.gap_key IS
    '이 원문이 결손이면 쓰였을(또는 쓰인) ingest_gap.gap_key. 정상 원문은 dedup_key와 같다';
COMMENT ON COLUMN transaction_source_record.payload IS
    '160 결손 payload 필드 + jibun, buildYear(값 있는 필드만). 서비스 키 등 요청 값 없음';
COMMENT ON COLUMN transaction_source_record.seen_count IS '이 내용을 받은 횟수(항목 단위)';

-- =====================================================================
-- 2. 결손 제외 규칙
-- =====================================================================

CREATE TABLE ingest_exclusion_rule (
    id         BIGSERIAL    PRIMARY KEY,
    scope      VARCHAR(20)  NOT NULL,
    gap_key    VARCHAR(200),
    apt_seq    VARCHAR(20),
    apt_dong   VARCHAR(30),
    reason     VARCHAR(500) NOT NULL,
    created_by VARCHAR(30)  NOT NULL,
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    deleted_at TIMESTAMPTZ,
    deleted_by VARCHAR(30),
    CONSTRAINT ck_ingest_exclusion_rule_scope CHECK (scope IN ('TRANSACTION', 'COMPLEX')),
    CONSTRAINT ck_ingest_exclusion_rule_target CHECK (
        (scope = 'TRANSACTION' AND gap_key IS NOT NULL AND apt_seq IS NULL AND apt_dong IS NULL)
        OR (scope = 'COMPLEX' AND gap_key IS NULL AND apt_seq IS NOT NULL AND apt_dong IS NOT NULL)
    ),
    CONSTRAINT ck_ingest_exclusion_rule_reason CHECK (char_length(btrim(reason)) BETWEEN 1 AND 500),
    CONSTRAINT ck_ingest_exclusion_rule_actor CHECK (
        created_by ~ '^ADMIN:[0-9]+$'
        AND (deleted_by IS NULL OR deleted_by ~ '^ADMIN:[0-9]+$')
    ),
    CONSTRAINT ck_ingest_exclusion_rule_deletion CHECK ((deleted_at IS NULL) = (deleted_by IS NULL))
);

-- 살아 있는 규칙끼리만 같은 대상을 막는다. 같은 대상의 지운 규칙은 여러 개 쌓일 수 있다.
CREATE UNIQUE INDEX uq_ingest_exclusion_rule_active_transaction
    ON ingest_exclusion_rule (gap_key)
    WHERE scope = 'TRANSACTION' AND deleted_at IS NULL;

CREATE UNIQUE INDEX uq_ingest_exclusion_rule_active_complex
    ON ingest_exclusion_rule (apt_seq, apt_dong)
    WHERE scope = 'COMPLEX' AND deleted_at IS NULL;

COMMENT ON TABLE ingest_exclusion_rule IS
    '실거래 결손 제외 규칙. 살아 있는 규칙 범위의 거래는 정규 수집·재처리에서 매칭 전에 빠지고 저장·결손 없이 excluded_count로만 센다';
COMMENT ON COLUMN ingest_exclusion_rule.scope IS 'TRANSACTION(gap_key 1개) 또는 COMPLEX(apt_seq + apt_dong, 빈 문자열이면 단지 전체)';
COMMENT ON COLUMN ingest_exclusion_rule.created_by IS '만든 관리자 ADMIN:{member_id}(비로그인 ADMIN:0). member FK 없음';
COMMENT ON COLUMN ingest_exclusion_rule.deleted_at IS '해제 시각(소프트 삭제). NULL이면 살아 있는 규칙';

-- =====================================================================
-- 3. 원장 제외 카운터, 결손의 제외 규칙
-- =====================================================================

ALTER TABLE transaction_ingest_task
    ADD COLUMN excluded_count INT NOT NULL DEFAULT 0;

ALTER TABLE transaction_ingest_task
    ADD CONSTRAINT ck_transaction_ingest_task_excluded_count CHECK (excluded_count >= 0);

COMMENT ON COLUMN transaction_ingest_task.excluded_count IS
    '제외 규칙(ingest_exclusion_rule)으로 저장·결손 없이 센 거래 수. fetched = matched + gap + excluded';
COMMENT ON COLUMN transaction_ingest_task.fetched_count IS
    '실거래 API에서 받은 원본 거래 수. fetched = matched + gap + excluded';

ALTER TABLE ingest_gap
    ADD COLUMN exclusion_rule_id BIGINT;

ALTER TABLE ingest_gap
    ADD CONSTRAINT fk_ingest_gap_exclusion_rule
        FOREIGN KEY (exclusion_rule_id) REFERENCES ingest_exclusion_rule (id);

CREATE INDEX idx_ingest_gap_exclusion_rule
    ON ingest_gap (exclusion_rule_id)
    WHERE exclusion_rule_id IS NOT NULL;

COMMENT ON COLUMN ingest_gap.exclusion_rule_id IS
    '제외 규칙으로 IGNORED가 된 결손의 규칙 id. 규칙 해제 시 이 결손을 PENDING으로 되돌린다';

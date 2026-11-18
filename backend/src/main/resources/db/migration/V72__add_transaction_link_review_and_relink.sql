-- S15P31F104-226(ADMIN-BE-003): 기존 매칭 검수·재연결.
-- 1) transaction_link_review: 저장 거래의 연결(apt_seq, apt_dong, apartment_id) 단위 검수 상태. apt_dong=''는 단지 전체 연결이다.
--    상태는 UNREVIEWED·CONFIRMED·ON_HOLD이고, 확인 당시 근거(매처 버전, 그 연결에 적용되던 살아 있는 수동 규칙 id, 그 aptSeq
--    원문 최대 id)를 함께 남긴다. 조회 때 현재 근거와 다르면 CONFIRMED를 STALE(재검수 필요)로 보여 준다(저장 값은 바꾸지 않는다).
-- 2) transaction_relink_history: 재연결 작업(규칙 적용·수정·해제, 재판정, 배포 시 NAME_PARTIAL 전환) 1건. 범위·목표는 JSONB,
--    진행 위치(rule_changed, last_transaction_id, transactions_done, recovery_done)로 재시도가 이어서 수렴한다.
--    규칙만 바뀌고 거래 갱신·결손 복구가 끝나지 않았으면 SUCCEEDED가 될 수 없다(CHECK).
-- 3) transaction_relink_item: 재연결이 판정한 저장 거래 1건의 변경 전·후 아파트와 결과(RELINKED·DETACHED·UNCHANGED·SKIPPED_NO_SOURCE).
-- 4) transaction_source_record 표현식 인덱스 (payload ->> 'aptSeq', id): 검수 STALE 판정의 "그 aptSeq 원문 최대 id" 조회용.
-- 검수·이력의 apartment_id에는 FK를 두지 않는다(병합으로 흡수된 아파트가 지워져도 이력이 남아야 하고, 흡수 아파트의 검수는
-- 현재 연결과 맞지 않아 보이지 않을 뿐 대표 연결은 다시 검수한다). 처리자는 ingest_gap.resolved_by와 같은 'ADMIN:{member_id}'
-- 문자열이다(데모 리셋 TRUNCATE member CASCADE에 지워지지 않도록 member FK 없음). 기존 행은 바꾸지 않는다.

-- =====================================================================
-- 1. 연결 검수
-- =====================================================================

CREATE TABLE transaction_link_review (
    id                    BIGSERIAL    PRIMARY KEY,
    apt_seq               VARCHAR(20)  NOT NULL,
    apt_dong              VARCHAR(30)  NOT NULL DEFAULT '',
    apartment_id          BIGINT       NOT NULL,
    status                VARCHAR(20)  NOT NULL,
    reviewed_by           VARCHAR(30)  NOT NULL,
    reviewed_at           TIMESTAMPTZ  NOT NULL DEFAULT now(),
    note                  VARCHAR(500),
    basis_matcher_version VARCHAR(20),
    basis_rule_id         BIGINT,
    basis_source_max_id   BIGINT,
    created_at            TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at            TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uk_transaction_link_review_link UNIQUE (apt_seq, apt_dong, apartment_id),
    CONSTRAINT ck_transaction_link_review_status CHECK (status IN ('UNREVIEWED', 'CONFIRMED', 'ON_HOLD')),
    CONSTRAINT ck_transaction_link_review_reviewed_by CHECK (reviewed_by ~ '^ADMIN:[0-9]+$')
);

COMMENT ON TABLE transaction_link_review IS
    '저장 실거래 연결(apt_seq, apt_dong, apartment_id) 단위 검수 상태. 행이 없으면 UNREVIEWED. apartment FK 없음';
COMMENT ON COLUMN transaction_link_review.apt_dong IS '빈 문자열이면 단지 전체 연결';
COMMENT ON COLUMN transaction_link_review.status IS 'UNREVIEWED, CONFIRMED, ON_HOLD. STALE은 저장하지 않고 조회 때 근거를 비교해 표시';
COMMENT ON COLUMN transaction_link_review.reviewed_by IS '검수한 관리자 ADMIN:{member_id}(비로그인 ADMIN:0)';
COMMENT ON COLUMN transaction_link_review.basis_matcher_version IS '검수 당시 매처 버전(ApartmentMatcher.MATCHER_VERSION)';
COMMENT ON COLUMN transaction_link_review.basis_rule_id IS '검수 당시 이 연결에 적용되던 살아 있는 수동 규칙 id(동 규칙 → 단지 전체 규칙). 없으면 NULL';
COMMENT ON COLUMN transaction_link_review.basis_source_max_id IS '검수 당시 그 aptSeq 원문(transaction_source_record) 최대 id. 없으면 NULL';

-- =====================================================================
-- 2. 재연결 이력
-- =====================================================================

CREATE TABLE transaction_relink_history (
    id                  BIGSERIAL    PRIMARY KEY,
    operation           VARCHAR(30)  NOT NULL,
    apt_seq             VARCHAR(20),
    apt_dong            VARCHAR(30),
    scope               JSONB        NOT NULL,
    target              JSONB        NOT NULL,
    reason              VARCHAR(500) NOT NULL,
    status              VARCHAR(10)  NOT NULL,
    counts              JSONB        NOT NULL DEFAULT '{}'::jsonb,
    rule_changed        BOOLEAN      NOT NULL DEFAULT FALSE,
    rule_id             BIGINT,
    last_transaction_id BIGINT       NOT NULL DEFAULT 0,
    transactions_done   BOOLEAN      NOT NULL DEFAULT FALSE,
    recovery_done       BOOLEAN      NOT NULL DEFAULT FALSE,
    attempt_count       INT          NOT NULL DEFAULT 1,
    last_error          VARCHAR(200),
    requested_by        VARCHAR(30)  NOT NULL,
    started_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    finished_at         TIMESTAMPTZ,
    updated_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT ck_transaction_relink_history_operation CHECK (
        operation IN ('RULE_APPLY', 'RULE_UPDATE', 'RULE_RELEASE', 'REMATCH', 'NAME_PARTIAL_CONVERSION')
    ),
    CONSTRAINT ck_transaction_relink_history_status CHECK (status IN ('RUNNING', 'SUCCEEDED', 'PARTIAL', 'FAILED')),
    CONSTRAINT ck_transaction_relink_history_scope CHECK (
        (operation = 'NAME_PARTIAL_CONVERSION' AND apt_seq IS NULL AND apt_dong IS NULL)
        OR (operation <> 'NAME_PARTIAL_CONVERSION' AND apt_seq IS NOT NULL AND apt_dong IS NOT NULL)
    ),
    CONSTRAINT ck_transaction_relink_history_reason CHECK (char_length(btrim(reason)) BETWEEN 1 AND 500),
    CONSTRAINT ck_transaction_relink_history_requested_by CHECK (requested_by ~ '^ADMIN:[0-9]+$'),
    CONSTRAINT ck_transaction_relink_history_progress CHECK (last_transaction_id >= 0 AND attempt_count >= 1),
    CONSTRAINT ck_transaction_relink_history_finished CHECK ((status = 'RUNNING') = (finished_at IS NULL)),
    CONSTRAINT ck_transaction_relink_history_succeeded CHECK (
        status <> 'SUCCEEDED'
        OR (
            transactions_done
            AND recovery_done
            AND (operation IN ('REMATCH', 'NAME_PARTIAL_CONVERSION') OR rule_changed)
        )
    )
);

CREATE INDEX idx_transaction_relink_history_apt_seq
    ON transaction_relink_history (apt_seq, id DESC);

CREATE INDEX idx_transaction_relink_history_status
    ON transaction_relink_history (status, id DESC);

COMMENT ON TABLE transaction_relink_history IS
    '저장 실거래 재연결 작업 이력. 규칙 변경 → 범위 안 저장 거래 재판정(500건 묶음) → 범위 안 PENDING 결손 복구 순서로 실행';
COMMENT ON COLUMN transaction_relink_history.operation IS
    'RULE_APPLY, RULE_UPDATE, RULE_RELEASE, REMATCH, NAME_PARTIAL_CONVERSION(배포 시 match_method=NAME_PARTIAL 저장 거래 전환)';
COMMENT ON COLUMN transaction_relink_history.scope IS '범위 JSON: aptSeq, aptDong, fromYm, toYm 또는 matchMethod';
COMMENT ON COLUMN transaction_relink_history.target IS '목표 JSON: type, apartmentId, ruleId(적용·수정으로 만든 규칙은 rule_id)';
COMMENT ON COLUMN transaction_relink_history.counts IS '건수 JSON: scanned, relinked, detached, unchanged, skippedNoSource, ruleDetached, recovery';
COMMENT ON COLUMN transaction_relink_history.rule_changed IS '규칙 변경(저장·수정·소프트 삭제)을 커밋했으면 TRUE. 재시도는 다시 바꾸지 않는다';
COMMENT ON COLUMN transaction_relink_history.rule_id IS '적용·수정으로 만든 규칙 또는 해제한 규칙 id(이력이라 FK 없음)';
COMMENT ON COLUMN transaction_relink_history.last_transaction_id IS '마지막으로 커밋한 거래 묶음의 마지막 apartment_transaction.id. 재시도는 이 id 다음부터';
COMMENT ON COLUMN transaction_relink_history.last_error IS '마지막 실패의 예외 클래스·SQLState(메시지·payload 값은 남기지 않음)';
COMMENT ON COLUMN transaction_relink_history.requested_by IS '요청한 관리자 ADMIN:{member_id}(비로그인 ADMIN:0). member FK 없음';

CREATE TABLE transaction_relink_item (
    id                  BIGSERIAL    PRIMARY KEY,
    history_id          BIGINT       NOT NULL,
    transaction_id      BIGINT,
    dedup_key           VARCHAR(200) NOT NULL,
    before_apartment_id BIGINT,
    after_apartment_id  BIGINT,
    before_match_method VARCHAR(20),
    after_match_method  VARCHAR(20),
    result              VARCHAR(20)  NOT NULL,
    gap_reason_code     VARCHAR(50),
    created_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT fk_transaction_relink_item_history
        FOREIGN KEY (history_id) REFERENCES transaction_relink_history (id),
    CONSTRAINT ck_transaction_relink_item_result CHECK (
        result IN ('RELINKED', 'DETACHED', 'UNCHANGED', 'SKIPPED_NO_SOURCE')
    ),
    CONSTRAINT ck_transaction_relink_item_detached CHECK (
        (result = 'DETACHED') = (after_apartment_id IS NULL)
        AND (result = 'DETACHED') = (gap_reason_code IS NOT NULL)
    )
);

CREATE INDEX idx_transaction_relink_item_history
    ON transaction_relink_item (history_id, id);

CREATE INDEX idx_transaction_relink_item_dedup_key
    ON transaction_relink_item (dedup_key);

COMMENT ON TABLE transaction_relink_item IS '재연결이 판정한 저장 실거래 1건. 삭제된 거래도 dedup_key로 추적한다(거래 FK 없음)';
COMMENT ON COLUMN transaction_relink_item.result IS
    'RELINKED(아파트 변경), DETACHED(행 삭제 + PENDING 결손), UNCHANGED(아파트 그대로), SKIPPED_NO_SOURCE(원문이 없어 재판정 못 함, 변경 없음)';
COMMENT ON COLUMN transaction_relink_item.gap_reason_code IS 'DETACHED일 때 남긴 결손 사유';

-- =====================================================================
-- 3. 원문 aptSeq 조회 인덱스
-- =====================================================================

CREATE INDEX idx_transaction_source_record_apt_seq
    ON transaction_source_record ((payload ->> 'aptSeq'), id);

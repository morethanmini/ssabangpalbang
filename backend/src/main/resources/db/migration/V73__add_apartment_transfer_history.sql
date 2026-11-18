-- S15P31F104-223 검토 반영(2026-10-26 결정 D1): 수동 단지 삭제·이관 이력.
-- 수동 단지(source='MANUAL')를 같은 시군구의 다른 아파트로 이관하고 지울 때 1행을 남긴다. 이관은 수동 단지에 붙은 저장 거래의
-- (apt_seq, apt_dong)마다 수동 규칙을 대상 아파트로 저장·수정하고 226 재연결(전체 기간)로 과거 거래를 옮긴 뒤(재연결 이력은
-- transaction_relink_history에 따로 남는다), 실거래 외 참조를 238 참조 이전 규칙으로 옮기고 수동 단지 행을 지운다.
-- manual_apartment_id·target_apartment_id에는 FK를 두지 않는다. 수동 단지는 이관과 함께 지워지고, 대상 아파트도 나중에 병합으로
-- 지워질 수 있어 이력이 남아야 한다. transferred_by도 데모 리셋(TRUNCATE member CASCADE) 때문에 member FK가 없다.
-- 기존 행은 바꾸지 않는다.

CREATE TABLE apartment_transfer_history (
    id                  BIGSERIAL    PRIMARY KEY,
    manual_apartment_id BIGINT       NOT NULL,
    target_apartment_id BIGINT       NOT NULL,
    manual_snapshot     JSONB        NOT NULL,
    rule_relinks        JSONB        NOT NULL,
    relink_history_ids  BIGINT[]     NOT NULL DEFAULT '{}',
    moved_counts        JSONB        NOT NULL,
    deleted_counts      JSONB        NOT NULL,
    reason              VARCHAR(500) NOT NULL,
    transferred_by      BIGINT,
    transferred_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT ck_apartment_transfer_history_target CHECK (manual_apartment_id <> target_apartment_id),
    CONSTRAINT ck_apartment_transfer_history_reason CHECK (char_length(btrim(reason)) BETWEEN 1 AND 500)
);

CREATE INDEX idx_apartment_transfer_history_manual
    ON apartment_transfer_history (manual_apartment_id);

CREATE INDEX idx_apartment_transfer_history_target
    ON apartment_transfer_history (target_apartment_id, transferred_at DESC);

COMMENT ON TABLE apartment_transfer_history IS
    '수동 단지 삭제·이관 이력(2026-10-26 결정 D1). 되돌리기 없음. 거래 재연결 상세는 transaction_relink_history';
COMMENT ON COLUMN apartment_transfer_history.manual_apartment_id IS '지운 수동 단지 apartment.id. 이력 보존을 위해 FK 없음';
COMMENT ON COLUMN apartment_transfer_history.target_apartment_id IS '이관 대상 apartment.id. 이력 보존을 위해 FK 없음';
COMMENT ON COLUMN apartment_transfer_history.manual_snapshot IS
    '삭제 직전 수동 단지 값(id, complexCode, name, address, legalDongCode, dongName, latitude, longitude, householdCount, parkingSpaceCount)';
COMMENT ON COLUMN apartment_transfer_history.rule_relinks IS
    '규칙·재연결 단계 배열(aptSeq, aptDong, operation RULE_APPLY|RULE_UPDATE, ruleId, relinkHistoryId, status)';
COMMENT ON COLUMN apartment_transfer_history.relink_history_ids IS '이 이관이 실행한 transaction_relink_history.id 목록';
COMMENT ON COLUMN apartment_transfer_history.moved_counts IS '테이블별 대상 아파트로 옮긴 행 수(238 참조 이전 규칙)';
COMMENT ON COLUMN apartment_transfer_history.deleted_counts IS '충돌로 지운 행 수(apartment_favorite, apartment_image)';
COMMENT ON COLUMN apartment_transfer_history.transferred_by IS '이관한 관리자 member.id. 비로그인은 NULL. 데모 리셋 때문에 FK 없음';

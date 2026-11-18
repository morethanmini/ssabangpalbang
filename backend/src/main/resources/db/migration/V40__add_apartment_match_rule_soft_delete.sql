-- S15P31F104-157·159 후속(2026-10-21 사용자 결정 D2): 수동 매칭 규칙을 소프트 삭제한다.
-- 1) 지운 규칙은 행을 남기고 deleted_at만 채운다. 매처는 지운 규칙을 "그 aptSeq(+동) 거래를 이 아파트에
--    자동 매칭하지 않는다"는 표시로 쓴다(docs/BATCH_INGEST.md 9.2). 살아 있는 규칙(deleted_at IS NULL)만
--    수동 매칭에 쓴다.
-- 2) UNIQUE (apt_seq, apt_dong)를 살아 있는 규칙끼리만 중복을 막는 부분 UNIQUE 인덱스로 바꾼다. 같은 키의
--    삭제된 규칙은 여러 개 쌓일 수 있다(같은 키를 여러 번 만들고 지운 경우).
-- 기존 행은 모두 살아 있는 규칙(deleted_at NULL)으로 남는다. V38 UNIQUE를 지켜 온 데이터라 새 인덱스와 충돌하지 않는다.

ALTER TABLE apartment_match_rule
    ADD COLUMN deleted_at TIMESTAMPTZ;

ALTER TABLE apartment_match_rule
    DROP CONSTRAINT uk_apartment_match_rule_apt_seq_dong;

CREATE UNIQUE INDEX uq_apartment_match_rule_active_apt_seq_dong
    ON apartment_match_rule (apt_seq, apt_dong)
    WHERE deleted_at IS NULL;

COMMENT ON TABLE apartment_match_rule IS
    '관리자 수동 매칭 규칙. 살아 있는 규칙(deleted_at IS NULL)은 자동 매칭보다 우선하고, 지운 규칙은 같은 aptSeq(+동) 거래를 그 아파트에 자동 매칭하지 않는 표시로 남는다';
COMMENT ON COLUMN apartment_match_rule.deleted_at IS
    '규칙 삭제 시각(소프트 삭제). NULL이면 살아 있는 규칙. (apt_seq, apt_dong)은 살아 있는 규칙끼리만 중복을 막는다';

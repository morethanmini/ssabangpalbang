-- BE-076(S15P31F104-236): 항목을 고르기 전 사진 초안과 항목 추천, 일괄 적용 출처.
-- 사진은 한 번 저장하고, 적용할 때 고른 항목마다 PHOTO·TEXT 기록을 만들어 이 초안을 출처로 남긴다.
-- 새 표와 새 열만 추가하므로 되돌릴 때는 열·표 삭제로 끝난다. 기존 행은 바꾸지 않는다.

CREATE TABLE field_photo_draft (
    id                  BIGSERIAL PRIMARY KEY,
    session_id          BIGINT       NOT NULL REFERENCES field_session(id),
    member_id           BIGINT       NOT NULL REFERENCES member(id),
    photo_file_id       BIGINT       NOT NULL REFERENCES file_meta(id),
    client_request_id   VARCHAR(100) NOT NULL,
    status              VARCHAR(20)  NOT NULL,
    analysis_state      VARCHAR(20)  NOT NULL,
    analysis_fail_code  VARCHAR(100),
    suggestion_version  VARCHAR(64),
    apply_request_id    VARCHAR(100),
    apply_fingerprint   VARCHAR(128),
    applied_at          TIMESTAMPTZ,
    canceled_at         TIMESTAMPTZ,
    created_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uk_field_photo_draft_client_request UNIQUE (client_request_id),
    CONSTRAINT uk_field_photo_draft_apply_request UNIQUE (apply_request_id),
    CONSTRAINT ck_field_photo_draft_status
        CHECK (status IN ('ANALYZING', 'READY', 'APPLIED', 'CANCELED')),
    CONSTRAINT ck_field_photo_draft_analysis_state
        CHECK (analysis_state IN ('NOT_RUN', 'RUNNING', 'SUCCEEDED', 'FAILED', 'FALLBACK')),
    CONSTRAINT ck_field_photo_draft_applied
        CHECK ((status = 'APPLIED') = (applied_at IS NOT NULL AND apply_request_id IS NOT NULL
                                       AND apply_fingerprint IS NOT NULL)),
    CONSTRAINT ck_field_photo_draft_canceled
        CHECK ((status = 'CANCELED') = (canceled_at IS NOT NULL))
);

CREATE INDEX idx_field_photo_draft_session_member
    ON field_photo_draft (session_id, member_id);

-- 같은 사진을 초안 두 개로 두 번 적용하지 않도록, 취소하지 않은 초안은 사진마다 하나만 둔다.
CREATE UNIQUE INDEX uk_field_photo_draft_active_photo
    ON field_photo_draft (session_id, member_id, photo_file_id)
    WHERE status <> 'CANCELED';

CREATE TABLE field_photo_draft_suggestion (
    id                 BIGSERIAL PRIMARY KEY,
    draft_id           BIGINT        NOT NULL REFERENCES field_photo_draft(id),
    observation_id     VARCHAR(50)   NOT NULL,
    checklist_item_id  BIGINT        NOT NULL REFERENCES checklist_item(id),
    observation_text   VARCHAR(2000) NOT NULL,
    reason             VARCHAR(500),
    uncertainty        VARCHAR(10)   NOT NULL,
    display_order      INT           NOT NULL,
    CONSTRAINT uk_field_photo_draft_suggestion_item UNIQUE (draft_id, checklist_item_id),
    CONSTRAINT ck_field_photo_draft_suggestion_uncertainty
        CHECK (uncertainty IN ('LOW', 'MEDIUM', 'HIGH'))
);

ALTER TABLE field_record
    ADD COLUMN source_photo_draft_id BIGINT NULL REFERENCES field_photo_draft(id),
    ADD COLUMN source_observation_id VARCHAR(50) NULL;

ALTER TABLE field_record
    ADD CONSTRAINT ck_field_record_photo_draft_source CHECK (
        (source_photo_draft_id IS NOT NULL OR source_observation_id IS NULL)
        AND (source_photo_draft_id IS NULL OR source_type IN ('TEXT', 'PHOTO'))
    );

CREATE INDEX idx_field_record_source_photo_draft_id
    ON field_record (source_photo_draft_id)
    WHERE source_photo_draft_id IS NOT NULL;

COMMENT ON TABLE field_photo_draft IS 'BE-076 항목 선택 전 사진 초안. 리포트 근거가 아니며 적용해야 field_record가 된다';
COMMENT ON COLUMN field_photo_draft.suggestion_version IS '저장한 항목 추천의 SHA-256. 오래된 추천으로 적용하는 것을 막는다. 추천이 없으면 NULL';
COMMENT ON COLUMN field_photo_draft.apply_request_id IS '일괄 적용 멱등 키. 같은 키 같은 내용이면 처음 결과를 돌려준다';
COMMENT ON TABLE field_photo_draft_suggestion IS 'BE-076/AI-005 항목 추천. 서버가 준 후보 항목만 저장한다';
COMMENT ON COLUMN field_record.source_photo_draft_id IS '사진 초안 일괄 적용으로 만든 기록의 출처 초안. 직접 쓴 기록은 NULL';
COMMENT ON COLUMN field_record.source_observation_id IS '적용할 때 쓴 추천 관찰 ID. 사용자가 직접 고른 항목이면 NULL';

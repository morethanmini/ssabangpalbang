-- BE-076(S15P31F104-236) 2단계: 사진 초안 AI 분석(AI-004 관찰 → AI-005 항목 추천)을 사진 작업 큐에 연결한다.
-- photo_job은 기록(field_record_id)이나 초안(draft_id) 중 하나에만 연결한다. 기존 품질 점검 작업은 모두 기록에 연결돼 있어
-- 새 제약을 그대로 만족한다. 열·표·제약 추가와 field_record_id NOT NULL 해제만 하며 기존 행은 바꾸지 않는다.
-- 되돌릴 때: 새 표·열·제약 삭제, 초안 작업 행 삭제 뒤 field_record_id NOT NULL 복구.

ALTER TABLE photo_job
    ALTER COLUMN field_record_id DROP NOT NULL,
    ADD COLUMN draft_id       BIGINT NULL REFERENCES field_photo_draft(id),
    ADD COLUMN model_version  VARCHAR(100),
    ADD COLUMN prompt_version VARCHAR(100);

ALTER TABLE photo_job DROP CONSTRAINT ck_photo_job_stage;
ALTER TABLE photo_job
    ADD CONSTRAINT ck_photo_job_stage
        CHECK (stage IN ('QUALITY_CHECK', 'OBSERVATION', 'ITEM_SUGGESTION')),
    ADD CONSTRAINT ck_photo_job_target
        CHECK ((field_record_id IS NULL) <> (draft_id IS NULL)),
    ADD CONSTRAINT ck_photo_job_draft_stage
        CHECK ((draft_id IS NOT NULL) = (stage IN ('OBSERVATION', 'ITEM_SUGGESTION')));

-- 초안·단계마다 작업 하나. 재시도는 같은 작업의 attempt를 올린다.
CREATE UNIQUE INDEX uk_photo_job_draft_stage
    ON photo_job (draft_id, stage)
    WHERE draft_id IS NOT NULL;

-- 분석 단계 요청의 추가 내용(draftId·photoVersion·관찰문·후보 항목) JSON. 품질 점검은 NULL.
ALTER TABLE photo_job_outbox
    ADD COLUMN request_payload TEXT NULL;

CREATE TABLE field_photo_draft_observation (
    id               BIGSERIAL PRIMARY KEY,
    draft_id         BIGINT        NOT NULL REFERENCES field_photo_draft(id),
    observation_id   VARCHAR(50)   NOT NULL,
    observation_text VARCHAR(1000) NOT NULL,
    display_order    INT           NOT NULL,
    CONSTRAINT uk_field_photo_draft_observation UNIQUE (draft_id, observation_id)
);

COMMENT ON COLUMN photo_job.draft_id IS 'BE-076 사진 초안 분석 단계(OBSERVATION·ITEM_SUGGESTION) 작업의 초안. 품질 점검은 NULL이고 field_record_id를 쓴다';
COMMENT ON COLUMN photo_job.model_version IS 'AI 결과 메타데이터의 모델 이름. 추적용이며 suggestion_version과 별개';
COMMENT ON COLUMN photo_job.prompt_version IS 'AI 결과 메타데이터의 프롬프트 버전';
COMMENT ON COLUMN photo_job_outbox.request_payload IS '분석 단계 요청의 추가 필드 JSON(schemaVersion 2). 품질 점검은 NULL';
COMMENT ON TABLE field_photo_draft_observation IS 'BE-076/AI-004 사진 초안 관찰문. AI-005 요청을 이 표에서 만들고, 제안의 관찰 ID 검증에 쓴다';

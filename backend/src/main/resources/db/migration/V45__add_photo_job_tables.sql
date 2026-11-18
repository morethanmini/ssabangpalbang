-- BE-015: 사진 처리 작업 큐 (AI-003 품질 점검 단계)
-- PHOTO 현장 기록마다 단계별 작업 1건을 두고, attempt_no로 재시도와 늦게 도착한 결과를 구분한다.
-- Kafka 발행은 STT와 같은 아웃박스 방식으로 처리한다.

CREATE TABLE photo_job (
    id                 BIGSERIAL PRIMARY KEY,
    job_id             VARCHAR(50) NOT NULL,
    field_record_id    BIGINT NOT NULL REFERENCES field_record(id),
    member_id          BIGINT NOT NULL REFERENCES member(id),
    study_id           BIGINT NOT NULL REFERENCES study(id),
    photo_file_id      BIGINT NOT NULL REFERENCES file_meta(id),
    stage              VARCHAR(30) NOT NULL,
    status             VARCHAR(20) NOT NULL,
    attempt_no         INT NOT NULL DEFAULT 1,
    quality_verdict    VARCHAR(30),
    quality_issues     VARCHAR(200),
    caption_policy     VARCHAR(30),
    criteria_version   VARCHAR(50),
    user_decision      VARCHAR(20),
    decided_at         TIMESTAMPTZ,
    fail_code          VARCHAR(100),
    fail_reason        VARCHAR(500),
    retryable          BOOLEAN NOT NULL DEFAULT FALSE,
    retry_count        INT NOT NULL DEFAULT 0,
    requested_at       TIMESTAMPTZ NOT NULL,
    started_at         TIMESTAMPTZ,
    completed_at       TIMESTAMPTZ,
    last_dispatched_at TIMESTAMPTZ,
    dispatch_count     INT NOT NULL DEFAULT 0,
    version            BIGINT NOT NULL DEFAULT 0,
    created_at         TIMESTAMPTZ NOT NULL,
    updated_at         TIMESTAMPTZ NOT NULL,
    CONSTRAINT uk_photo_job_job_id UNIQUE (job_id),
    CONSTRAINT uk_photo_job_record_stage UNIQUE (field_record_id, stage),
    CONSTRAINT ck_photo_job_stage
        CHECK (stage IN ('QUALITY_CHECK')),
    CONSTRAINT ck_photo_job_status
        CHECK (status IN ('PENDING', 'PROCESSING', 'REVIEW_REQUIRED',
                          'COMPLETED', 'FAILED', 'CANCELED')),
    CONSTRAINT ck_photo_job_attempt_no CHECK (attempt_no >= 1),
    CONSTRAINT ck_photo_job_retry_count CHECK (retry_count >= 0),
    CONSTRAINT ck_photo_job_dispatch_count CHECK (dispatch_count >= 0),
    CONSTRAINT ck_photo_job_quality_verdict
        CHECK (quality_verdict IS NULL
               OR quality_verdict IN ('OK', 'RETAKE_RECOMMENDED')),
    CONSTRAINT ck_photo_job_caption_policy
        CHECK (caption_policy IS NULL
               OR caption_policy IN ('NORMAL', 'UNCERTAIN_ONLY')),
    CONSTRAINT ck_photo_job_user_decision
        CHECK (user_decision IS NULL
               OR user_decision IN ('RETAKE', 'USE_AS_IS')),
    CONSTRAINT ck_photo_job_review_has_verdict
        CHECK (status <> 'REVIEW_REQUIRED' OR quality_verdict IS NOT NULL)
);

CREATE INDEX idx_photo_job_status_dispatched
    ON photo_job (status, last_dispatched_at);
CREATE INDEX idx_photo_job_status_updated
    ON photo_job (status, updated_at);

COMMENT ON TABLE photo_job IS
    'BE-015 사진 처리 작업. REVIEW_REQUIRED는 품질 점검 결과 재촬영 권장으로 사용자 선택(RETAKE/USE_AS_IS)을 기다리는 상태.';

CREATE TABLE photo_job_outbox (
    id              BIGSERIAL PRIMARY KEY,
    photo_job_id    BIGINT NOT NULL REFERENCES photo_job(id),
    job_id          VARCHAR(50) NOT NULL,
    attempt_no      INT NOT NULL,
    stage           VARCHAR(30) NOT NULL,
    photo_file_id   BIGINT NOT NULL REFERENCES file_meta(id),
    object_key      VARCHAR(500) NOT NULL,
    content_type    VARCHAR(100) NOT NULL,
    status          VARCHAR(20) NOT NULL,
    attempt_count   INT NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMPTZ NOT NULL,
    last_error      VARCHAR(500),
    published_at    TIMESTAMPTZ,
    created_at      TIMESTAMPTZ NOT NULL,
    updated_at      TIMESTAMPTZ NOT NULL,
    CONSTRAINT uk_photo_job_outbox_attempt UNIQUE (job_id, attempt_no),
    CONSTRAINT ck_photo_job_outbox_attempt_no CHECK (attempt_no >= 1),
    CONSTRAINT ck_photo_job_outbox_attempt_count CHECK (attempt_count >= 0),
    CONSTRAINT ck_photo_job_outbox_status
        CHECK (status IN ('PENDING', 'PUBLISHED', 'FAILED'))
);

CREATE INDEX idx_photo_job_outbox_ready
    ON photo_job_outbox (status, next_attempt_at, id);

-- S15P31F104-291 AI-019 팔방이 음성 안내(TTS).
-- 서비스가 만든 문장 하나당 음성 하나. 같은 문장(목소리+문장 해시)은 다시 만들지 않고 함께 쓴다.
-- GPU 워커가 /internal/v1/deidentification/tts-tasks로 폴링해 맡고(임대), 음성을 올린 뒤 완료한다.
CREATE TABLE tts_job (
    id               BIGSERIAL PRIMARY KEY,
    text_hash        VARCHAR(64)  NOT NULL,
    voice            VARCHAR(30)  NOT NULL,
    text_content     TEXT         NOT NULL,
    status           VARCHAR(20)  NOT NULL,
    attempt_count    INT          NOT NULL DEFAULT 0,
    lease_token      VARCHAR(64),
    lease_expires_at TIMESTAMPTZ,
    upload_file_id   BIGINT REFERENCES file_meta(id),
    audio_file_id    BIGINT REFERENCES file_meta(id),
    owner_id         BIGINT       NOT NULL REFERENCES member(id),
    fail_code        VARCHAR(100),
    requested_at     TIMESTAMPTZ  NOT NULL,
    finished_at      TIMESTAMPTZ,
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uk_tts_job_text_hash UNIQUE (text_hash),
    CONSTRAINT ck_tts_job_status CHECK (status IN ('PENDING', 'PROCESSING', 'DONE', 'FAILED')),
    CONSTRAINT ck_tts_job_attempt CHECK (attempt_count >= 0),
    CONSTRAINT ck_tts_job_text CHECK (btrim(text_content) <> ''),
    CONSTRAINT ck_tts_job_done CHECK (status <> 'DONE' OR audio_file_id IS NOT NULL)
);

-- 워커는 지금 기다리는(최근에 요청된) 작업부터 맡는다.
CREATE INDEX idx_tts_job_claim ON tts_job (requested_at DESC) WHERE status IN ('PENDING', 'PROCESSING');

COMMENT ON TABLE tts_job IS 'AI-019 팔방이 음성 작업. 문장은 서비스가 만든 안내문만(사용자 글·녹음 내용·주소 없음).';
COMMENT ON COLUMN tts_job.requested_at IS '마지막으로 앱이 이 음성을 원한 시각. 오래된 대기 작업은 워커가 맡지 않는다.';

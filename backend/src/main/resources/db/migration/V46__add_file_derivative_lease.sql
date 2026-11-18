-- AI-002: GPU 비식별화 처리기가 폴링으로 가져가는 작업의 임대(lease) 정보
-- EC2 → GPU 인바운드가 막혀 있어, GPU가 주기적으로 PENDING 공개 사본 작업을 맡아 가고
-- 가린 사본을 올린 뒤 결과를 제출한다. 임대가 만료되면 다른 처리기가 다시 맡을 수 있다.

ALTER TABLE file_derivative
    ADD COLUMN lease_token      VARCHAR(64),
    ADD COLUMN leased_by        VARCHAR(100),
    ADD COLUMN lease_expires_at TIMESTAMPTZ,
    ADD COLUMN attempt_count    INT NOT NULL DEFAULT 0,
    ADD COLUMN upload_file_id   BIGINT REFERENCES file_meta(id),
    ADD COLUMN pipeline_version VARCHAR(50),
    ADD COLUMN detections       JSONB;

ALTER TABLE file_derivative
    ADD CONSTRAINT ck_file_derivative_attempt_count_non_negative
        CHECK (attempt_count >= 0),
    ADD CONSTRAINT ck_file_derivative_lease_complete
        CHECK ((lease_token IS NULL) = (lease_expires_at IS NULL));

CREATE INDEX idx_file_derivative_claimable
    ON file_derivative (derivative_kind, status, lease_expires_at, id);

COMMENT ON COLUMN file_derivative.lease_token IS
    'AI-002 처리기가 작업을 맡을 때 발급한 임대 토큰. 결과 제출 시 같은 토큰이어야 한다.';
COMMENT ON COLUMN file_derivative.upload_file_id IS
    'AI-002 처리기에게 발급한 업로드 대상 file_meta(PENDING). 완료 시 derivative_file_id로 연결된다.';
COMMENT ON COLUMN file_derivative.detections IS
    'AI-002 탐지 결과(얼굴·번호판 박스, 신뢰도, 검토 사유). 탐지 모델 교체 시 비교용.';

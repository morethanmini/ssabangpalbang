-- BE-009: 사진 원본과 공개용 사본(비식별 사본·썸네일) 저장 분리
-- 원본 file_meta 행은 그대로 두고, 사본도 별도 file_meta 행(별도 s3_key)으로 저장한 뒤
-- file_derivative가 원본 → 사본 연결, 사본 버전, 처리 상태를 관리한다.

ALTER TABLE file_meta
    ADD COLUMN content_etag VARCHAR(200);

COMMENT ON COLUMN file_meta.content_etag IS
    'BE-009 업로드 완료 검증 시 게이트웨이가 돌려준 최종 객체 ETag. 사본 재처리 전후 원본 불변 확인용. V43 이전 파일은 NULL.';

CREATE TABLE file_derivative (
    id                 BIGSERIAL PRIMARY KEY,
    source_file_id     BIGINT NOT NULL REFERENCES file_meta(id),
    derivative_file_id BIGINT REFERENCES file_meta(id),
    derivative_kind    VARCHAR(30) NOT NULL,
    version            INT NOT NULL,
    status             VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    source_etag        VARCHAR(200),
    processor          VARCHAR(100),
    failure_code       VARCHAR(50),
    created_at         TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at         TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_file_derivative_source_kind_version
        UNIQUE (source_file_id, derivative_kind, version),
    CONSTRAINT uq_file_derivative_derivative_file_id
        UNIQUE (derivative_file_id),
    CONSTRAINT ck_file_derivative_kind
        CHECK (derivative_kind IN ('PUBLIC_REDACTED', 'THUMBNAIL')),
    CONSTRAINT ck_file_derivative_status
        CHECK (status IN ('PENDING', 'READY', 'REVIEW_REQUIRED', 'FAILED')),
    CONSTRAINT ck_file_derivative_version_positive
        CHECK (version >= 1),
    CONSTRAINT ck_file_derivative_not_self
        CHECK (derivative_file_id IS NULL OR derivative_file_id <> source_file_id),
    CONSTRAINT ck_file_derivative_ready_has_file
        CHECK (status NOT IN ('READY', 'REVIEW_REQUIRED') OR derivative_file_id IS NOT NULL)
);

CREATE INDEX idx_file_derivative_source_file_id
    ON file_derivative (source_file_id);

COMMENT ON TABLE file_derivative IS
    'BE-009 사진 원본(source_file_id)에서 만든 공개용 사본(derivative_file_id)의 버전·처리 상태. 원본은 덮어쓰지 않는다.';

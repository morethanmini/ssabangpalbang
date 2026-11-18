-- S15P31F104-32(BE-010) 2단계: 공개 전 점검에서 개인정보 확인이 필요하다고 나온 문장을 스터디장이 가리거나 고친 내용.
-- 원본 report.result_json은 바꾸지 않는다. 공개본을 만들 때 원본 문장의 SHA-256이 같을 때만 적용한다
-- (리포트가 다시 생성돼 문장이 바뀌면 자동으로 무효가 되고 다시 위험으로 보인다).
-- 표 추가만 하며 기존 행은 바꾸지 않는다. 되돌릴 때: DROP TABLE report_publication_text_override;

CREATE TABLE report_publication_text_override (
    id                 BIGSERIAL PRIMARY KEY,
    report_id          BIGINT        NOT NULL REFERENCES report(id),
    field_key          VARCHAR(100)  NOT NULL,
    action             VARCHAR(10)   NOT NULL,
    replacement_text   VARCHAR(2000),
    source_text_sha256 CHAR(64)      NOT NULL,
    updated_by         BIGINT        NOT NULL REFERENCES member(id),
    updated_at         TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT uk_report_publication_text_override UNIQUE (report_id, field_key),
    CONSTRAINT ck_report_publication_text_override_action CHECK (
        (action = 'HIDE' AND replacement_text IS NULL)
        OR (action = 'REPLACE' AND replacement_text IS NOT NULL)
    )
);

COMMENT ON TABLE report_publication_text_override IS 'BE-010 공개본 문장 가림·수정(스터디장). 원본 result_json은 불변';
COMMENT ON COLUMN report_publication_text_override.field_key IS '공개본 텍스트 필드 키(예: summary, categories.0.participantOpinions.1.summary)';
COMMENT ON COLUMN report_publication_text_override.source_text_sha256 IS '저장 당시 원본 문장의 SHA-256(hex). 현재 원본과 다르면 적용하지 않는다';

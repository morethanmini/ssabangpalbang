-- FE-007(S15P31F104-45): 음성 분배를 사용자가 확인해 항목별 TEXT 기록으로 반영할 때의 출처.
-- 원래 STT 기록은 그대로 두고, 새 TEXT 기록이 어느 녹음의 어느 문장에서 왔는지만 남긴다.

ALTER TABLE field_record
    ADD COLUMN source_record_id BIGINT NULL REFERENCES field_record(id),
    ADD COLUMN source_version   VARCHAR(64) NULL,
    ADD COLUMN source_spans     JSONB NULL;

ALTER TABLE field_record
    ADD CONSTRAINT ck_field_record_voice_source CHECK (
        (source_record_id IS NULL AND source_version IS NULL AND source_spans IS NULL)
        OR (source_type = 'TEXT'
            AND source_record_id IS NOT NULL
            AND source_version IS NOT NULL
            AND source_spans IS NOT NULL
            AND jsonb_typeof(source_spans) = 'array')
    );

CREATE INDEX idx_field_record_source_record_id
    ON field_record (source_record_id)
    WHERE source_record_id IS NOT NULL;

COMMENT ON COLUMN field_record.source_record_id IS '음성 분배로 만든 TEXT 기록의 출처 STT 기록 id. 직접 쓴 기록은 NULL';
COMMENT ON COLUMN field_record.source_version IS '반영할 때 출처 STT 문장의 SHA-256. 이후 원문을 고치면 값이 달라진다';
COMMENT ON COLUMN field_record.source_spans IS '출처 문장 범위 배열 [{seq, charStart, charEnd, startMs, endMs}]. 글자 위치는 코드 포인트 기준';

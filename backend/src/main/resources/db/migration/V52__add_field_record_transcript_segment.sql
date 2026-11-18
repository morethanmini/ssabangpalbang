-- AI-007(S15P31F104-43): 긴 음성 받아쓰기의 구간별 시작·종료 시각과 문장.
-- STT 결과(DONE)에 segments가 있을 때만 저장한다. 기존 field_record.text_content는 그대로 전체 문장이다.

CREATE TABLE field_record_transcript_segment (
    id              BIGSERIAL PRIMARY KEY,
    field_record_id BIGINT NOT NULL REFERENCES field_record(id) ON DELETE CASCADE,
    seq             INT NOT NULL,
    start_ms        INT NOT NULL,
    end_ms          INT NOT NULL,
    text_content    VARCHAR(2000) NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uk_field_record_transcript_segment_seq UNIQUE (field_record_id, seq),
    CONSTRAINT ck_field_record_transcript_segment_range CHECK (
        seq >= 0 AND start_ms >= 0 AND end_ms >= start_ms
    )
);

COMMENT ON TABLE field_record_transcript_segment IS 'STT 현장 기록의 받아쓰기 구간(녹음 시작 기준 밀리초). 녹음 1개 = 기록 1개, 구간은 기록에 딸린다';
COMMENT ON COLUMN field_record_transcript_segment.seq IS '녹음 안에서의 순서(0부터, 시작 시각 오름차순)';
COMMENT ON COLUMN field_record_transcript_segment.start_ms IS '녹음 시작부터 구간 시작까지 밀리초';
COMMENT ON COLUMN field_record_transcript_segment.end_ms IS '녹음 시작부터 구간 끝까지 밀리초';

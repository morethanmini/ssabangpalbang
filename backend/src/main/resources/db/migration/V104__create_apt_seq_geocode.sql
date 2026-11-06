-- 미매칭 실거래 거리 추천(spec-geo-candidate-recommend): aptSeq 묶음 대표 주소의 카카오 좌표 캐시.
-- aptSeq마다 1행. 대표 주소(최빈 지번, 없거나 못 찾으면 최빈 도로명)와 카카오 결과(좌표·건물명)만 둔다.
-- 후보 단지·근거는 저장하지 않고 조회 때 현재 apartment·apartment_transaction·apartment_match_rule·ingest_gap에서 계산한다.
-- apartment FK 없음(병합·이관·데모 리셋과 무관). 기존 행 변경 없음. 인덱스는 PK만(행 수 상한 ≈ aptSeq 수).
-- V101·V103은 다른 열린 브랜치가 쓰고 있어 V104를 쓴다. 병합 시점에 develop 최신 번호보다 낮으면 최신+1로 다시 맞춘다.
CREATE TABLE apt_seq_geocode (
    apt_seq          VARCHAR(20)      PRIMARY KEY,
    status           VARCHAR(25)      NOT NULL,
    address_kind     VARCHAR(10),
    legal_dong_code  VARCHAR(10),
    legal_dong_name  VARCHAR(50),
    jibun_address    VARCHAR(300),
    jibun_count      INT,
    road_address     VARCHAR(300),
    road_count       INT,
    address_total    INT              NOT NULL DEFAULT 0,
    longitude        DOUBLE PRECISION,
    latitude         DOUBLE PRECISION,
    kakao_address    VARCHAR(300),
    building_name    VARCHAR(200),
    source_max_id    BIGINT,
    error_code       VARCHAR(50),
    attempt_count    INT              NOT NULL DEFAULT 1,
    geocoded_at      TIMESTAMPTZ      NOT NULL DEFAULT now(),
    CONSTRAINT ck_apt_seq_geocode_status CHECK (
        status IN ('GEOCODED', 'NOT_FOUND', 'NO_ADDRESS', 'SKIPPED_NO_APARTMENT', 'FAILED')
    ),
    CONSTRAINT ck_apt_seq_geocode_address_kind CHECK (address_kind IS NULL OR address_kind IN ('JIBUN', 'ROAD')),
    CONSTRAINT ck_apt_seq_geocode_coordinate CHECK (
        (status = 'GEOCODED') = (longitude IS NOT NULL AND latitude IS NOT NULL AND address_kind IS NOT NULL)
    ),
    CONSTRAINT ck_apt_seq_geocode_attempt_count CHECK (attempt_count >= 1)
);

COMMENT ON TABLE apt_seq_geocode IS
    'aptSeq 묶음 대표 주소의 카카오 좌표 캐시(미매칭 실거래 거리 추천). 후보·근거는 저장하지 않고 조회 때 계산한다';
COMMENT ON COLUMN apt_seq_geocode.status IS
    'GEOCODED, NOT_FOUND(지번·도로명 모두 법정동 일치 결과 없음), NO_ADDRESS, SKIPPED_NO_APARTMENT(법정동에 단지 없음, 호출 안 함), FAILED';
COMMENT ON COLUMN apt_seq_geocode.address_kind IS '좌표를 채택한 대표 주소 종류 JIBUN 또는 ROAD. GEOCODED일 때만';
COMMENT ON COLUMN apt_seq_geocode.jibun_address IS '카카오에 보낸(보낼) 최빈 지번 주소(시도·시군구 접두 포함)';
COMMENT ON COLUMN apt_seq_geocode.road_address IS '카카오에 보낸(보낼) 최빈 도로명 주소(시도·시군구 접두 포함)';
COMMENT ON COLUMN apt_seq_geocode.address_total IS '대표 주소 계산에 쓴 원문 건수(gap_key별 최신 1건 기준)';
COMMENT ON COLUMN apt_seq_geocode.building_name IS '카카오 road_address.building_name(참고용, 후보를 거르거나 정렬하지 않는다)';
COMMENT ON COLUMN apt_seq_geocode.source_max_id IS
    '계산 때 그 aptSeq transaction_source_record.id 최댓값. 원문 없이 결손 payload로 계산했으면 NULL';
COMMENT ON COLUMN apt_seq_geocode.error_code IS 'FAILED일 때만 KAKAO_HTTP_{status} 또는 KAKAO_IO. 메시지·URL 없음';
COMMENT ON COLUMN apt_seq_geocode.attempt_count IS '같은 상태로 다시 계산한 횟수(GEOCODED가 되면 1)';

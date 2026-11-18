-- S15P31F104-223(ADMIN-BE-001): 관리자 아파트 수동 등록과 K-apt 연결 결정을 위한 스키마.
-- 1) apartment에 출처(source)·등록 근거(source_note)·등록/수정 관리자(created_by, updated_by)를 추가한다.
--    기존 행(K-apt 동기화로 들어온 단지)은 source='KAPT'이고 나머지 새 컬럼은 NULL이다. 행을 바꾸지 않는다.
--    수동 단지는 complex_code = 'MANUAL-{UUID v4}'이며, source와 접두사가 항상 맞도록 CHECK로 묶는다.
--    created_by·updated_by에는 member FK를 두지 않는다. FK가 있으면 데모 리셋(TRUNCATE member CASCADE)이
--    apartment까지 비우기 때문이며, apartment_match_rule.created_by와 같은 방식이다.
-- 2) apartment_kapt_link_decision: K-apt 신규 단지가 수동 단지와 같아 보여 동기화가 보류(ingest_gap
--    MANUAL_DUPLICATE_SUSPECTED)했을 때 관리자 결정(CONVERTED 전환, DISTINCT 별개 확정)을 kaptCode당 1행 남긴다.
--    decided_by도 같은 이유로 member FK가 없다.
-- 3) 같은 시군구의 수동 단지를 찾는 인덱스(동기화 보류 판정, 관리자 목록 필터).

ALTER TABLE apartment
    ADD COLUMN source      VARCHAR(10) NOT NULL DEFAULT 'KAPT',
    ADD COLUMN source_note VARCHAR(500),
    ADD COLUMN created_by  BIGINT,
    ADD COLUMN updated_by  BIGINT;

ALTER TABLE apartment
    ADD CONSTRAINT ck_apartment_source CHECK (source IN ('KAPT', 'MANUAL')),
    ADD CONSTRAINT ck_apartment_source_complex_code CHECK (
        (source = 'MANUAL') = (complex_code LIKE 'MANUAL-%')
    );

CREATE INDEX idx_apartment_district_source
    ON apartment (district_code, source);

COMMENT ON COLUMN apartment.source IS
    '단지 출처. KAPT(K-apt 동기화, complex_code = kaptCode), MANUAL(관리자 수동 등록, complex_code = MANUAL-{UUID})';
COMMENT ON COLUMN apartment.source_note IS '수동 등록 근거·출처(관리자 입력). K-apt 단지는 NULL(전환된 단지는 등록 당시 값 유지)';
COMMENT ON COLUMN apartment.created_by IS '수동 등록한 관리자 member.id. K-apt 단지·비로그인 등록은 NULL. 데모 리셋 때문에 FK 없음';
COMMENT ON COLUMN apartment.updated_by IS '마지막으로 수정·전환한 관리자 member.id. 비로그인은 NULL. 데모 리셋 때문에 FK 없음';

CREATE TABLE apartment_kapt_link_decision (
    kapt_code    VARCHAR(50) PRIMARY KEY,
    decision     VARCHAR(10) NOT NULL,
    apartment_id BIGINT,
    decided_by   BIGINT,
    decided_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    note         VARCHAR(500),
    CONSTRAINT ck_apartment_kapt_link_decision_decision CHECK (decision IN ('CONVERTED', 'DISTINCT')),
    CONSTRAINT ck_apartment_kapt_link_decision_converted CHECK (
        decision <> 'CONVERTED' OR apartment_id IS NOT NULL
    ),
    CONSTRAINT ck_apartment_kapt_link_decision_kapt_code CHECK (kapt_code NOT LIKE 'MANUAL-%'),
    CONSTRAINT fk_apartment_kapt_link_decision_apartment
        FOREIGN KEY (apartment_id) REFERENCES apartment (id)
);

COMMENT ON TABLE apartment_kapt_link_decision IS
    'K-apt 신규 단지와 수동 단지의 연결 결정. 동기화가 MANUAL_DUPLICATE_SUSPECTED로 보류한 kaptCode당 1행';
COMMENT ON COLUMN apartment_kapt_link_decision.decision IS
    'CONVERTED: 수동 단지(apartment_id)의 complex_code를 이 kaptCode로 바꿔 K-apt 단지로 전환. DISTINCT: 별개 단지로 확정해 다음 동기화가 새 행으로 저장';
COMMENT ON COLUMN apartment_kapt_link_decision.apartment_id IS 'CONVERTED면 전환한 apartment.id(id 불변). DISTINCT면 NULL';
COMMENT ON COLUMN apartment_kapt_link_decision.decided_by IS '결정한 관리자 member.id. 비로그인은 NULL. 데모 리셋 때문에 FK 없음';

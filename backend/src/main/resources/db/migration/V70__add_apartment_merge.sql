-- S15P31F104-238(ADMIN-BE-004): 분할 단지 병합(K-apt 단지코드 여러 개를 아파트 1개로).
-- 1) apartment_kapt_alias: 병합된 아파트의 K-apt 단지코드를 1행씩 둔다(대표 자신의 코드 PRIMARY, 흡수한 코드 ABSORBED).
--    각 행은 그 단지코드의 마지막 K-apt 값을 보관한다. 대표 아파트의 세대수·주차는 이 표의 합계다.
--    ApartmentSyncJob은 이 표에 있는 kaptCode를 apartment에 INSERT하지 않고 이 행을 갱신한다(흡수된 단지가 다시 생기지 않게).
--    dong_name은 단지 매칭·중복 확인 이름키의 동 접두 정리에 쓴다.
--    수동 단지(MANUAL-…)는 K-apt 코드가 없어 별칭을 만들지 않는다.
-- 2) apartment_merge_history: 병합 이력(대표·흡수 id, 흡수 아파트 스냅샷, 테이블별 이전·삭제 건수). 되돌리기는 없다.
--    representative_apartment_id에는 FK를 두지 않는다. 대표가 나중에 다른 병합에 흡수돼 행이 지워져도 이력은 남아야 하고,
--    absorbed_apartment_ids는 병합과 함께 지워진 id다. merged_by도 데모 리셋(TRUNCATE member CASCADE) 때문에 member FK가 없다.
-- 기존 행은 바꾸지 않는다.

CREATE TABLE apartment_kapt_alias (
    kapt_code           VARCHAR(50)  PRIMARY KEY,
    apartment_id        BIGINT       NOT NULL,
    role                VARCHAR(10)  NOT NULL,
    name                VARCHAR(200) NOT NULL,
    address             VARCHAR(300),
    legal_dong_code     VARCHAR(20),
    dong_name           VARCHAR(50),
    household_count     INT,
    parking_space_count INT,
    created_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT ck_apartment_kapt_alias_role CHECK (role IN ('PRIMARY', 'ABSORBED')),
    CONSTRAINT ck_apartment_kapt_alias_kapt_code CHECK (kapt_code NOT LIKE 'MANUAL-%'),
    CONSTRAINT ck_apartment_kapt_alias_counts CHECK (
        (household_count IS NULL OR household_count >= 0)
        AND (parking_space_count IS NULL OR parking_space_count >= 0)
    ),
    CONSTRAINT fk_apartment_kapt_alias_apartment
        FOREIGN KEY (apartment_id) REFERENCES apartment (id)
);

-- 아파트당 PRIMARY는 1개다.
CREATE UNIQUE INDEX uq_apartment_kapt_alias_primary
    ON apartment_kapt_alias (apartment_id)
    WHERE role = 'PRIMARY';

CREATE INDEX idx_apartment_kapt_alias_apartment
    ON apartment_kapt_alias (apartment_id);

COMMENT ON TABLE apartment_kapt_alias IS
    '병합된 아파트의 K-apt 단지코드별 마지막 K-apt 값. 대표 코드 PRIMARY 1행 + 흡수 코드 ABSORBED N행';
COMMENT ON COLUMN apartment_kapt_alias.role IS
    'PRIMARY: 대표 아파트 자신의 complex_code. ABSORBED: 병합으로 흡수한 단지코드(그 apartment 행은 삭제됨)';
COMMENT ON COLUMN apartment_kapt_alias.household_count IS
    '이 단지코드의 K-apt 세대수. 대표 apartment.household_count는 별칭 행 합계(값 있는 것만, 모두 NULL이면 NULL)';

CREATE TABLE apartment_merge_history (
    id                          BIGSERIAL   PRIMARY KEY,
    representative_apartment_id BIGINT      NOT NULL,
    absorbed_apartment_ids      BIGINT[]    NOT NULL,
    absorbed_snapshot           JSONB       NOT NULL,
    moved_counts                JSONB       NOT NULL,
    deleted_counts              JSONB       NOT NULL,
    merged_by                   BIGINT,
    merged_at                   TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_apartment_merge_history_absorbed CHECK (
        cardinality(absorbed_apartment_ids) BETWEEN 1 AND 5
    )
);

CREATE INDEX idx_apartment_merge_history_representative
    ON apartment_merge_history (representative_apartment_id, merged_at DESC);

COMMENT ON TABLE apartment_merge_history IS
    '아파트 병합 이력. 건수·스냅샷만 남기고 옮긴 행 id는 남기지 않는다(되돌리기 없음, 2026-10-22 사용자 결정)';
COMMENT ON COLUMN apartment_merge_history.representative_apartment_id IS '대표 apartment.id. 이력 보존을 위해 FK 없음';
COMMENT ON COLUMN apartment_merge_history.absorbed_snapshot IS
    '흡수 아파트 병합 직전 값 배열(id, complexCode, source, name, address, latitude, longitude, householdCount, parkingSpaceCount)';
COMMENT ON COLUMN apartment_merge_history.moved_counts IS '테이블별 대표로 옮긴 행 수';
COMMENT ON COLUMN apartment_merge_history.deleted_counts IS '충돌로 지운 행 수(apartment_favorite, apartment_image)';
COMMENT ON COLUMN apartment_merge_history.merged_by IS '병합한 관리자 member.id. 비로그인은 NULL. 데모 리셋 때문에 FK 없음';

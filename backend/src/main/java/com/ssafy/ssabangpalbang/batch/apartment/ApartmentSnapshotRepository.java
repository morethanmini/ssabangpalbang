package com.ssafy.ssabangpalbang.batch.apartment;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * Processor가 좌표 재조회 여부와 수동 단지 중복 보류를 판단할 때 쓰는 단지 조회. JPA 영속성 컨텍스트에 Chunk 크기만큼
 * 엔티티가 쌓이지 않도록 필요한 컬럼만 JDBC로 읽는다.
 */
@Repository
@RequiredArgsConstructor
public class ApartmentSnapshotRepository {

    private final JdbcTemplate jdbcTemplate;

    /** K-apt 단지({@code source = 'KAPT'})만 찾는다. 수동 단지는 동기화가 갱신하지 않는다(S15P31F104-223). */
    public Optional<ApartmentSnapshot> findByComplexCode(String complexCode) {
        return jdbcTemplate.query("""
                        SELECT name, address, longitude, latitude
                        FROM apartment
                        WHERE complex_code = ?
                          AND source = 'KAPT'
                        """,
                (resultSet, rowNumber) -> new ApartmentSnapshot(
                        resultSet.getString("name"),
                        resultSet.getString("address"),
                        resultSet.getObject("longitude", Double.class),
                        resultSet.getObject("latitude", Double.class)
                ),
                complexCode
        ).stream().findFirst();
    }

    /** 같은 시군구의 수동 등록 단지(id 오름차순). 신규 kaptCode의 중복 보류 판정에 쓴다. */
    public List<ManualApartment> findManualApartments(String districtCode) {
        return jdbcTemplate.query("""
                        SELECT id, name, address, dong_name, legal_dong_code
                        FROM apartment
                        WHERE district_code = ?
                          AND source = 'MANUAL'
                        ORDER BY id
                        """,
                (resultSet, rowNumber) -> new ManualApartment(
                        resultSet.getLong("id"),
                        resultSet.getString("name"),
                        resultSet.getString("address"),
                        resultSet.getString("dong_name"),
                        resultSet.getString("legal_dong_code")
                ),
                districtCode
        );
    }

    /**
     * 병합으로 흡수된 단지코드({@code apartment_kapt_alias.role = 'ABSORBED'}, V70, S15P31F104-238)면 그 별칭의 현재 이름을 돌려준다.
     * 이 단지코드는 {@code apartment}에 INSERT하지 않고 별칭만 갱신한다.
     */
    public Optional<AbsorbedAlias> findAbsorbedAlias(String kaptCode) {
        return jdbcTemplate.query("""
                        SELECT apartment_id, name
                        FROM apartment_kapt_alias
                        WHERE kapt_code = ?
                          AND role = 'ABSORBED'
                        """,
                (resultSet, rowNumber) -> new AbsorbedAlias(resultSet.getLong("apartment_id"), resultSet.getString("name")),
                kaptCode
        ).stream().findFirst();
    }

    /** 관리자가 이 kaptCode를 수동 단지와 별개 단지로 확정했는지. */
    public boolean hasDistinctDecision(String kaptCode) {
        Boolean exists = jdbcTemplate.queryForObject("""
                        SELECT EXISTS (
                            SELECT 1
                            FROM apartment_kapt_link_decision
                            WHERE kapt_code = ?
                              AND decision = 'DISTINCT'
                        )
                        """,
                Boolean.class,
                kaptCode
        );
        return Boolean.TRUE.equals(exists);
    }

    public record ApartmentSnapshot(String name, String address, Double longitude, Double latitude) {

        public boolean hasCoordinate() {
            return longitude != null && latitude != null;
        }
    }

    public record ManualApartment(long id, String name, String address, String dongName, String legalDongCode) {
    }

    /** @param apartmentId 이 단지코드가 묶인 대표 아파트 id */
    public record AbsorbedAlias(long apartmentId, String name) {
    }
}

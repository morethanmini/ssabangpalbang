package com.ssafy.ssabangpalbang.batch.apartment;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.Optional;

/**
 * Processor가 좌표 재조회 여부를 판단할 때 쓰는 기존 단지 조회. JPA 영속성 컨텍스트에 Chunk 크기만큼
 * 엔티티가 쌓이지 않도록 필요한 컬럼만 JDBC로 읽는다.
 */
@Repository
@RequiredArgsConstructor
public class ApartmentSnapshotRepository {

    private final JdbcTemplate jdbcTemplate;

    public Optional<ApartmentSnapshot> findByComplexCode(String complexCode) {
        return jdbcTemplate.query("""
                        SELECT name, address, longitude, latitude
                        FROM apartment
                        WHERE complex_code = ?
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

    public record ApartmentSnapshot(String name, String address, Double longitude, Double latitude) {

        public boolean hasCoordinate() {
            return longitude != null && latitude != null;
        }
    }
}

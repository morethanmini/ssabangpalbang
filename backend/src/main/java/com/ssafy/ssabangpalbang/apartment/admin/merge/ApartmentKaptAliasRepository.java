package com.ssafy.ssabangpalbang.apartment.admin.merge;

import com.ssafy.ssabangpalbang.apartment.admin.domain.KaptAliasRole;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Types;
import java.util.Collection;
import java.util.List;

/**
 * 병합 별칭({@code apartment_kapt_alias}, V70) JDBC 접근(S15P31F104-238). 변경 메서드는 호출자 트랜잭션 안에서 부른다.
 *
 * <p>동기화(ApartmentSyncJob)·매칭 스냅샷은 이 클래스를 쓰지 않고 각자 SQL로 읽고 갱신한다(배치 → 관리자 패키지 의존을 두지 않는다).
 * 대표 세대수·주차 합계 식은 {@code ApartmentSyncWriter}와 같아야 한다.
 */
@Repository
@RequiredArgsConstructor
public class ApartmentKaptAliasRepository {

    private final JdbcTemplate jdbcTemplate;

    /** 아파트들의 별칭 전부(아파트 id, PRIMARY 먼저, 단지코드 오름차순). */
    public List<KaptAliasRow> findByApartmentIds(Collection<Long> apartmentIds) {
        if (apartmentIds.isEmpty()) {
            return List.of();
        }
        return jdbcTemplate.query(
                connection -> MergeStatements.prepare(connection, """
                        SELECT kapt_code, apartment_id, role, name, address, legal_dong_code, dong_name,
                               household_count, parking_space_count
                        FROM apartment_kapt_alias
                        WHERE apartment_id = ANY (?)
                        ORDER BY apartment_id, CASE role WHEN 'PRIMARY' THEN 0 ELSE 1 END, kapt_code
                        """, (Object) MergeStatements.ids(apartmentIds)),
                (resultSet, rowNumber) -> new KaptAliasRow(
                        resultSet.getString("kapt_code"),
                        resultSet.getLong("apartment_id"),
                        KaptAliasRole.valueOf(resultSet.getString("role")),
                        resultSet.getString("name"),
                        resultSet.getString("address"),
                        resultSet.getString("legal_dong_code"),
                        resultSet.getString("dong_name"),
                        resultSet.getObject("household_count", Integer.class),
                        resultSet.getObject("parking_space_count", Integer.class)
                )
        );
    }

    public void insert(KaptAliasRow alias) {
        jdbcTemplate.update("""
                        INSERT INTO apartment_kapt_alias (
                            kapt_code, apartment_id, role, name, address, legal_dong_code, dong_name,
                            household_count, parking_space_count, created_at, updated_at
                        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, now(), now())
                        """,
                statement -> {
                    statement.setString(1, alias.kaptCode());
                    statement.setLong(2, alias.apartmentId());
                    statement.setString(3, alias.role().name());
                    statement.setString(4, alias.name());
                    statement.setObject(5, alias.address(), Types.VARCHAR);
                    statement.setObject(6, alias.legalDongCode(), Types.VARCHAR);
                    statement.setObject(7, alias.dongName(), Types.VARCHAR);
                    statement.setObject(8, alias.householdCount(), Types.INTEGER);
                    statement.setObject(9, alias.parkingSpaceCount(), Types.INTEGER);
                }
        );
    }

    /**
     * 대표 아파트의 세대수·주차를 별칭 행 합계로 맞춘다(값이 있는 행만 더하고 모두 NULL이면 NULL). 별칭이 없으면 바꾸지 않는다.
     * 값이 바뀐 경우에만 UPDATE하며 바꾼 행 수를 돌려준다.
     */
    public int applyAliasTotals(long apartmentId) {
        return jdbcTemplate.update("""
                        UPDATE apartment a
                        SET household_count = s.household_count,
                            parking_space_count = s.parking_space_count,
                            updated_at = now()
                        FROM (
                            SELECT apartment_id,
                                   SUM(household_count)::int AS household_count,
                                   SUM(parking_space_count)::int AS parking_space_count
                            FROM apartment_kapt_alias
                            WHERE apartment_id = ?
                            GROUP BY apartment_id
                        ) s
                        WHERE a.id = s.apartment_id
                          AND (a.household_count, a.parking_space_count)
                              IS DISTINCT FROM (s.household_count, s.parking_space_count)
                        """,
                apartmentId
        );
    }

    /** 별칭 1행. {@code apartmentId}는 그 단지코드가 묶인 아파트(대표) id다. */
    public record KaptAliasRow(
            String kaptCode,
            long apartmentId,
            KaptAliasRole role,
            String name,
            String address,
            String legalDongCode,
            String dongName,
            Integer householdCount,
            Integer parkingSpaceCount
    ) {
    }
}

package com.ssafy.ssabangpalbang.apartment.admin.merge;

import com.ssafy.ssabangpalbang.apartment.admin.domain.ApartmentSource;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;

/**
 * 병합 대상 아파트 조회·잠금·삭제, 병합 이력, 병합 후보 JDBC 접근(S15P31F104-238). 변경 메서드는 호출자 트랜잭션 안에서 부른다.
 */
@Repository
@RequiredArgsConstructor
public class ApartmentMergeRepository {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private static final String APARTMENT_COLUMNS = """
            id, complex_code, source, name, address, district_code, dong_name, legal_dong_code,
            latitude, longitude, household_count, parking_space_count
            """;
    private static final RowMapper<MergeApartmentRow> APARTMENT_ROW_MAPPER = (resultSet, rowNumber) -> new MergeApartmentRow(
            resultSet.getLong("id"),
            resultSet.getString("complex_code"),
            ApartmentSource.valueOf(resultSet.getString("source")),
            resultSet.getString("name"),
            resultSet.getString("address"),
            resultSet.getString("district_code"),
            resultSet.getString("dong_name"),
            resultSet.getString("legal_dong_code"),
            resultSet.getObject("latitude", Double.class),
            resultSet.getObject("longitude", Double.class),
            resultSet.getObject("household_count", Integer.class),
            resultSet.getObject("parking_space_count", Integer.class)
    );

    private final JdbcTemplate jdbcTemplate;

    /** 잠그지 않고 읽는다(미리보기). 없는 id는 결과에 없다(id 오름차순). */
    public List<MergeApartmentRow> findApartments(Collection<Long> ids) {
        return jdbcTemplate.query(
                connection -> MergeStatements.prepare(connection,
                        "SELECT " + APARTMENT_COLUMNS + " FROM apartment WHERE id = ANY (?) ORDER BY id",
                        (Object) MergeStatements.ids(ids)),
                APARTMENT_ROW_MAPPER
        );
    }

    /**
     * id 오름차순으로 행을 잠그고 읽는다({@code FOR UPDATE}). 순서를 고정해 서로 엇갈린 병합 요청이 교착하지 않게 하고, 같은 병합이
     * 동시에 오면 뒤 요청은 앞 요청 커밋 뒤 지워진 흡수 행을 보지 못한다. 없는 id는 결과에 없다.
     */
    public List<MergeApartmentRow> lockApartments(Collection<Long> ids) {
        return jdbcTemplate.query(
                connection -> MergeStatements.prepare(connection,
                        "SELECT " + APARTMENT_COLUMNS + " FROM apartment WHERE id = ANY (?) ORDER BY id FOR UPDATE",
                        (Object) MergeStatements.ids(ids)),
                APARTMENT_ROW_MAPPER
        );
    }

    /** 지운 행 수를 돌려준다. 참조가 남아 있으면 FK 위반 예외가 난다. */
    public int deleteApartments(Collection<Long> ids) {
        return jdbcTemplate.update(connection -> MergeStatements.prepare(connection,
                "DELETE FROM apartment WHERE id = ANY (?)", (Object) MergeStatements.ids(ids)));
    }

    /** 생성 대기·진행 중({@code PENDING}·{@code IN_PROGRESS}) 리포트 수. */
    public int countReportsInProgress(Collection<Long> apartmentIds) {
        return count("""
                SELECT COUNT(*) FROM report
                WHERE apartment_id = ANY (?)
                  AND status IN ('PENDING', 'IN_PROGRESS')
                """, MergeStatements.ids(apartmentIds));
    }

    /** 지운 수동 매칭 규칙({@code deleted_at IS NOT NULL}) 수. */
    public int countDeletedMatchRules(Collection<Long> apartmentIds) {
        return count("""
                SELECT COUNT(*) FROM apartment_match_rule
                WHERE apartment_id = ANY (?)
                  AND deleted_at IS NOT NULL
                """, MergeStatements.ids(apartmentIds));
    }

    /**
     * 이 아파트들을 목표로 한 미완료 재연결(226 {@code transaction_relink_history}의 {@code RUNNING}·{@code PARTIAL}·{@code FAILED}) 수.
     * 목표 JSON의 {@code apartmentId}가 이 아파트이거나, 이력의 규칙({@code rule_id})이 지금 이 아파트를 가리키면 센다.
     */
    public int countUnfinishedRelinks(Collection<Long> apartmentIds) {
        Long[] ids = MergeStatements.ids(apartmentIds);
        Integer count = jdbcTemplate.query(
                connection -> MergeStatements.prepare(connection, """
                        SELECT COUNT(*)
                        FROM transaction_relink_history h
                        WHERE h.status IN ('RUNNING', 'PARTIAL', 'FAILED')
                          AND (
                              (CASE WHEN (h.target ->> 'apartmentId') ~ '^[0-9]{1,18}$'
                                    THEN (h.target ->> 'apartmentId')::bigint END) = ANY (?)
                              OR EXISTS (
                                  SELECT 1 FROM apartment_match_rule r
                                  WHERE r.id = h.rule_id AND r.apartment_id = ANY (?)
                              )
                          )
                        """, ids, ids),
                resultSet -> resultSet.next() ? resultSet.getInt(1) : 0
        );
        return count == null ? 0 : count;
    }

    public long insertHistory(
            long representativeId,
            List<Long> absorbedIds,
            String absorbedSnapshotJson,
            String movedCountsJson,
            String deletedCountsJson,
            Long mergedBy
    ) {
        Long id = jdbcTemplate.query(
                connection -> {
                    var statement = connection.prepareStatement("""
                            INSERT INTO apartment_merge_history (
                                representative_apartment_id, absorbed_apartment_ids, absorbed_snapshot,
                                moved_counts, deleted_counts, merged_by, merged_at
                            ) VALUES (?, ?, CAST(? AS jsonb), CAST(? AS jsonb), CAST(? AS jsonb), ?, now())
                            RETURNING id
                            """);
                    statement.setLong(1, representativeId);
                    statement.setArray(2, connection.createArrayOf("bigint", MergeStatements.ids(absorbedIds)));
                    statement.setString(3, absorbedSnapshotJson);
                    statement.setString(4, movedCountsJson);
                    statement.setString(5, deletedCountsJson);
                    statement.setObject(6, mergedBy, Types.BIGINT);
                    return statement;
                },
                resultSet -> resultSet.next() ? resultSet.getLong(1) : null
        );
        if (id == null) {
            throw new IllegalStateException("병합 이력 INSERT가 id를 돌려주지 않았습니다.");
        }
        return id;
    }

    /** 이 아파트가 대표였거나 흡수된 병합 이력(최근순). JSON 컬럼은 원문 문자열로 돌려준다. */
    public List<MergeHistoryRow> findHistory(long apartmentId) {
        return jdbcTemplate.query("""
                        SELECT id, representative_apartment_id, absorbed_apartment_ids,
                               absorbed_snapshot::text AS absorbed_snapshot,
                               moved_counts::text AS moved_counts,
                               deleted_counts::text AS deleted_counts,
                               merged_by, merged_at
                        FROM apartment_merge_history
                        WHERE representative_apartment_id = ?
                           OR ? = ANY (absorbed_apartment_ids)
                        ORDER BY merged_at DESC, id DESC
                        """,
                (resultSet, rowNumber) -> new MergeHistoryRow(
                        resultSet.getLong("id"),
                        resultSet.getLong("representative_apartment_id"),
                        longs(resultSet.getArray("absorbed_apartment_ids")),
                        resultSet.getString("absorbed_snapshot"),
                        resultSet.getString("moved_counts"),
                        resultSet.getString("deleted_counts"),
                        resultSet.getObject("merged_by", Long.class),
                        seoulTime(resultSet, "merged_at")
                ),
                apartmentId, apartmentId
        );
    }

    /**
     * 저장된 실거래에서 같은 {@code apt_seq}가 같은 시군구 아파트 2개 이상에 연결된 경우(병합 후보). 이름에 {@code 임대}가 들어간
     * 아파트(2026-10-22 사용자 결정)와 수동 단지(2026-10-26 결정 D1, 병합은 K-apt 단지끼리만)는 먼저 뺀다. 결과는 aptSeq·시군구·아파트
     * id 오름차순이다.
     *
     * @param districtCode 시군구 코드 5자리. null이면 전체
     */
    public List<CandidateLinkRow> findCandidateLinks(String districtCode) {
        List<Object> arguments = new ArrayList<>();
        StringBuilder districtFilter = new StringBuilder();
        if (districtCode != null) {
            districtFilter.append("  AND a.district_code = ?\n");
            arguments.add(districtCode);
        }
        return jdbcTemplate.query("""
                        WITH linked AS (
                            SELECT t.apt_seq, a.district_code, a.id, a.name, COUNT(*) AS transaction_count
                            FROM apartment_transaction t
                            JOIN apartment a ON a.id = t.apartment_id
                            WHERE t.apt_seq IS NOT NULL
                              AND btrim(t.apt_seq) <> ''
                              AND a.district_code IS NOT NULL
                              AND a.source = 'KAPT'
                              AND strpos(a.name, '임대') = 0
                        """ + districtFilter + """
                            GROUP BY t.apt_seq, a.district_code, a.id, a.name
                        ),
                        counted AS (
                            SELECT linked.*, COUNT(*) OVER (PARTITION BY apt_seq, district_code) AS apartment_count
                            FROM linked
                        )
                        SELECT apt_seq, district_code, id, name, transaction_count
                        FROM counted
                        WHERE apartment_count >= 2
                        ORDER BY apt_seq, district_code, id
                        """,
                (resultSet, rowNumber) -> new CandidateLinkRow(
                        resultSet.getString("apt_seq"),
                        resultSet.getString("district_code"),
                        resultSet.getLong("id"),
                        resultSet.getString("name"),
                        resultSet.getLong("transaction_count")
                ),
                arguments.toArray()
        );
    }

    private int count(String sql, Long[] ids) {
        Integer count = jdbcTemplate.query(
                connection -> MergeStatements.prepare(connection, sql, (Object) ids),
                resultSet -> resultSet.next() ? resultSet.getInt(1) : 0
        );
        return count == null ? 0 : count;
    }

    private static List<Long> longs(Array array) throws SQLException {
        if (array == null) {
            return List.of();
        }
        Object values = array.getArray();
        if (values instanceof Long[] longs) {
            return List.of(longs);
        }
        return Arrays.stream((Object[]) values).map(value -> ((Number) value).longValue()).toList();
    }

    private static OffsetDateTime seoulTime(ResultSet resultSet, String column) throws SQLException {
        OffsetDateTime value = resultSet.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.atZoneSameInstant(SEOUL).toOffsetDateTime();
    }

    /** 병합 검증·별칭·스냅샷에 쓰는 아파트 컬럼. */
    public record MergeApartmentRow(
            long id,
            String complexCode,
            ApartmentSource source,
            String name,
            String address,
            String districtCode,
            String dongName,
            String legalDongCode,
            Double latitude,
            Double longitude,
            Integer householdCount,
            Integer parkingSpaceCount
    ) {
    }

    public record MergeHistoryRow(
            long id,
            long representativeId,
            List<Long> absorbedIds,
            String absorbedSnapshotJson,
            String movedCountsJson,
            String deletedCountsJson,
            Long mergedBy,
            OffsetDateTime mergedAt
    ) {
    }

    public record CandidateLinkRow(
            String aptSeq,
            String districtCode,
            long apartmentId,
            String name,
            long transactionCount
    ) {
    }
}

package com.ssafy.ssabangpalbang.apartment.admin;

import com.ssafy.ssabangpalbang.apartment.admin.domain.ApartmentSource;
import com.ssafy.ssabangpalbang.apartment.admin.domain.KaptAliasRole;
import com.ssafy.ssabangpalbang.apartment.admin.dto.request.AdminApartmentSearchCondition;
import com.ssafy.ssabangpalbang.apartment.admin.dto.response.AdminApartmentDetailResponse;
import com.ssafy.ssabangpalbang.apartment.admin.dto.response.AdminApartmentListItem;
import com.ssafy.ssabangpalbang.apartment.admin.dto.response.KaptAliasItem;
import com.ssafy.ssabangpalbang.apartment.admin.matchkey.MatchKeySets;
import com.ssafy.ssabangpalbang.batch.gap.ApartmentGapReason;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Repository;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 관리자 아파트 API의 {@code apartment}·{@code ingest_gap} JDBC 접근(S15P31F104-223).
 *
 * <p>{@code Apartment} JPA 엔티티는 V69 컬럼을 매핑하지 않는다. H2 스키마로 엔티티를 쓰는 기존 테스트가 많아, 새 컬럼은
 * 배치와 같은 방식(JdbcTemplate)으로만 다룬다. 앱의 다른 JPA INSERT는 DB 기본값으로 {@code source = 'KAPT'}가 된다.
 */
@Repository
@RequiredArgsConstructor
public class AdminApartmentRepository {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private static final int MAX_LINKED_APT_SEQS = 5;
    private static final String DETAIL_COLUMNS = """
            id, complex_code, name, address, district_code, district_name, dong_name, legal_dong_code,
            latitude, longitude, household_count, completion_year_month, parking_space_count,
            source, source_note, created_by, updated_by, created_at, updated_at
            """;

    private final JdbcTemplate jdbcTemplate;

    // ---------------------------------------------------------------------
    // 조회
    // ---------------------------------------------------------------------

    public Optional<AdminApartmentDetailResponse> findDetail(long id) {
        return jdbcTemplate.query(
                "SELECT " + DETAIL_COLUMNS + " FROM apartment WHERE id = ?",
                (resultSet, rowNumber) -> toDetail(resultSet),
                id
        ).stream().findFirst();
    }

    /**
     * 목록 1페이지. 연결 실거래 집계(S15P31F104-227 후속)는 페이지 아파트 id에 대한 grouped 쿼리 1회로 붙인다(페이지가 비면 생략).
     */
    public List<AdminApartmentListItem> search(AdminApartmentSearchCondition condition) {
        List<Object> arguments = new ArrayList<>();
        String where = where(condition, arguments);
        arguments.add(condition.size());
        arguments.add(condition.offset());
        List<AdminApartmentListItem> items = jdbcTemplate.query("""
                        SELECT id, complex_code, name, address, district_name, dong_name, source,
                               household_count, updated_at
                        FROM apartment
                        """ + where + """
                        ORDER BY updated_at DESC, id DESC
                        LIMIT ? OFFSET ?
                        """,
                (resultSet, rowNumber) -> new AdminApartmentListItem(
                        resultSet.getLong("id"),
                        resultSet.getString("complex_code"),
                        resultSet.getString("name"),
                        resultSet.getString("address"),
                        resultSet.getString("district_name"),
                        resultSet.getString("dong_name"),
                        ApartmentSource.valueOf(resultSet.getString("source")),
                        resultSet.getObject("household_count", Integer.class),
                        seoulTime(resultSet, "updated_at"),
                        0,
                        0,
                        List.of()
                ),
                arguments.toArray()
        );
        if (items.isEmpty()) {
            return items;
        }
        Map<Long, LinkedTransactions> linked = findLinkedTransactions(
                items.stream().map(AdminApartmentListItem::id).toList()
        );
        return items.stream()
                .map(item -> {
                    LinkedTransactions summary = linked.get(item.id());
                    return summary == null
                            ? item
                            : item.withLinkedTransactions(
                                    summary.transactionCount(), summary.aptSeqCount(), summary.topAptSeqs()
                            );
                })
                .toList();
    }

    /**
     * 아파트별 연결 실거래 집계(쿼리 1회). 거래 수는 apt_seq가 없는 옛 행·취소 거래도 센다. aptSeq는 거래 수 내림차순 → aptSeq
     * 오름차순으로 최대 5개. 거래가 없는 아파트는 결과에 없다.
     */
    private Map<Long, LinkedTransactions> findLinkedTransactions(List<Long> apartmentIds) {
        Map<Long, List<AptSeqCount>> grouped = new HashMap<>();
        jdbcTemplate.query(
                connection -> {
                    PreparedStatement statement = connection.prepareStatement("""
                            SELECT apartment_id, apt_seq, COUNT(*) AS transaction_count
                            FROM apartment_transaction
                            WHERE apartment_id = ANY (?)
                            GROUP BY apartment_id, apt_seq
                            """);
                    statement.setArray(1, connection.createArrayOf("bigint", apartmentIds.toArray()));
                    return statement;
                },
                (RowCallbackHandler) resultSet -> grouped
                        .computeIfAbsent(resultSet.getLong("apartment_id"), id -> new ArrayList<>())
                        .add(new AptSeqCount(resultSet.getString("apt_seq"), resultSet.getLong("transaction_count")))
        );
        Map<Long, LinkedTransactions> result = new HashMap<>();
        grouped.forEach((apartmentId, counts) -> {
            long total = counts.stream().mapToLong(AptSeqCount::count).sum();
            List<AptSeqCount> withAptSeq = counts.stream().filter(count -> count.aptSeq() != null).toList();
            List<String> top = withAptSeq.stream()
                    .sorted(Comparator.comparingLong(AptSeqCount::count).reversed()
                            .thenComparing(AptSeqCount::aptSeq))
                    .limit(MAX_LINKED_APT_SEQS)
                    .map(AptSeqCount::aptSeq)
                    .toList();
            result.put(apartmentId, new LinkedTransactions(total, withAptSeq.size(), top));
        });
        return result;
    }

    public long count(AdminApartmentSearchCondition condition) {
        List<Object> arguments = new ArrayList<>();
        String where = where(condition, arguments);
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM apartment\n" + where, Long.class, arguments.toArray()
        );
        return count == null ? 0 : count;
    }

    /**
     * 이 법정동 아파트에 저장된 동 이름(가장 많이 쓰인 값). 중복 확인 요청에는 동 이름이 없어, 매칭 영향 경고가 단지명 키의 동 접두를
     * 뗄 때 쓴다. 그 법정동 아파트가 없으면 빈 값.
     */
    public Optional<String> findDongName(String legalDongCode) {
        return jdbcTemplate.query("""
                        SELECT dong_name
                        FROM apartment
                        WHERE legal_dong_code = ?
                          AND dong_name IS NOT NULL
                          AND btrim(dong_name) <> ''
                        GROUP BY dong_name
                        ORDER BY COUNT(*) DESC, dong_name
                        LIMIT 1
                        """,
                (resultSet, rowNumber) -> resultSet.getString("dong_name"),
                legalDongCode
        ).stream().findFirst();
    }

    /** 같은 시군구의 모든 단지(K-apt·수동, id 오름차순). 중복 확인 후보 계산용. */
    public List<ApartmentKeyRow> findApartmentsInDistrict(String districtCode) {
        return jdbcTemplate.query("""
                        SELECT id, name, address, dong_name, legal_dong_code, source
                        FROM apartment
                        WHERE district_code = ?
                        ORDER BY id
                        """,
                (resultSet, rowNumber) -> new ApartmentKeyRow(
                        resultSet.getLong("id"),
                        resultSet.getString("name"),
                        resultSet.getString("address"),
                        resultSet.getString("dong_name"),
                        resultSet.getString("legal_dong_code"),
                        ApartmentSource.valueOf(resultSet.getString("source"))
                ),
                districtCode
        );
    }

    /**
     * 같은 시군구 병합 아파트의 흡수 별칭({@code role = ABSORBED}, V70). 중복 확인이 흡수된 단지의 이름·주소로도 대표 아파트를
     * 후보로 찾게 한다(S15P31F104-238). {@code apartmentId}는 대표 아파트 id다(대표 id, 단지코드 오름차순).
     */
    public List<AbsorbedAliasRow> findAbsorbedAliasesInDistrict(String districtCode) {
        return jdbcTemplate.query("""
                        SELECT k.apartment_id, k.name, k.address, k.dong_name, k.legal_dong_code
                        FROM apartment_kapt_alias k
                        JOIN apartment a ON a.id = k.apartment_id
                        WHERE k.role = 'ABSORBED'
                          AND a.district_code = ?
                        ORDER BY k.apartment_id, k.kapt_code
                        """,
                (resultSet, rowNumber) -> new AbsorbedAliasRow(
                        resultSet.getLong("apartment_id"),
                        resultSet.getString("name"),
                        resultSet.getString("address"),
                        resultSet.getString("dong_name"),
                        resultSet.getString("legal_dong_code")
                ),
                districtCode
        );
    }

    /**
     * 아파트의 K-apt 단지코드 별칭(PRIMARY 먼저, 그다음 단지코드 오름차순). 병합되지 않은 아파트는 빈 목록. 흡수 별칭(ABSORBED)에는
     * 매처 스냅샷과 같은 기준 값(시군구는 대표 아파트 값)을 붙인다.
     */
    public List<KaptAliasItem> findKaptAliases(long apartmentId) {
        return jdbcTemplate.query("""
                        SELECT k.kapt_code, k.role, k.name, k.address, k.legal_dong_code, k.dong_name, a.district_code
                        FROM apartment_kapt_alias k
                        JOIN apartment a ON a.id = k.apartment_id
                        WHERE k.apartment_id = ?
                        ORDER BY CASE k.role WHEN 'PRIMARY' THEN 0 ELSE 1 END, k.kapt_code
                        """,
                (resultSet, rowNumber) -> {
                    KaptAliasRole role = KaptAliasRole.valueOf(resultSet.getString("role"));
                    String name = resultSet.getString("name");
                    String address = resultSet.getString("address");
                    return new KaptAliasItem(
                            resultSet.getString("kapt_code"),
                            role,
                            name,
                            address,
                            role == KaptAliasRole.ABSORBED
                                    ? MatchKeySets.ofApartment(
                                            name,
                                            address,
                                            resultSet.getString("dong_name"),
                                            resultSet.getString("legal_dong_code"),
                                            resultSet.getString("district_code")
                                    )
                                    : null
                    );
                },
                apartmentId
        );
    }

    /**
     * 같은 시군구({@code payload.bjdCode} 앞 5자리)의 K-apt 적재 실패 결손: PENDING 아파트 결손 중 사유가
     * {@code BASIC_INFO_NOT_FOUND}·{@code GEOCODING_FAILED}이고 그 kaptCode의 단지가 아직 없는 것(id 오름차순).
     * 병합 별칭에 있는 kaptCode는 이미 대표 아파트에 묶인 단지라 빼낸다(S15P31F104-238).
     */
    public List<KaptLoadGapRow> findKaptLoadFailureGaps(String districtCode) {
        return jdbcTemplate.query("""
                        SELECT g.id, g.gap_key, g.reason_code,
                               g.payload ->> 'kaptName' AS kapt_name,
                               g.payload ->> 'bjdCode' AS bjd_code,
                               g.payload ->> 'as3' AS dong_name,
                               g.payload ->> 'doroJuso' AS doro_juso,
                               g.payload ->> 'kaptAddr' AS kapt_addr
                        FROM ingest_gap g
                        WHERE g.data_type = 'APARTMENT'
                          AND g.status = 'PENDING'
                          AND g.reason_code IN (?, ?)
                          AND left(g.payload ->> 'bjdCode', 5) = ?
                          AND NOT EXISTS (SELECT 1 FROM apartment a WHERE a.complex_code = g.gap_key)
                          AND NOT EXISTS (SELECT 1 FROM apartment_kapt_alias k WHERE k.kapt_code = g.gap_key)
                        ORDER BY g.id
                        """,
                (resultSet, rowNumber) -> new KaptLoadGapRow(
                        resultSet.getLong("id"),
                        resultSet.getString("gap_key"),
                        resultSet.getString("reason_code"),
                        resultSet.getString("kapt_name"),
                        resultSet.getString("bjd_code"),
                        resultSet.getString("dong_name"),
                        resultSet.getString("doro_juso"),
                        resultSet.getString("kapt_addr")
                ),
                ApartmentGapReason.BASIC_INFO_NOT_FOUND.name(),
                ApartmentGapReason.GEOCODING_FAILED.name(),
                districtCode
        );
    }

    /** 동기화가 수동 단지 중복 의심으로 보류한 PENDING 결손(최근 관측순). */
    public List<ManualDuplicateGapRow> findPendingManualDuplicateGaps() {
        return jdbcTemplate.query("""
                        SELECT id, gap_key, reason_detail, last_seen_at,
                               payload ->> 'kaptName' AS kapt_name,
                               COALESCE(payload ->> 'doroJuso', payload ->> 'kaptAddr') AS address
                        FROM ingest_gap
                        WHERE data_type = 'APARTMENT'
                          AND status = 'PENDING'
                          AND reason_code = ?
                        ORDER BY last_seen_at DESC, id DESC
                        """,
                (resultSet, rowNumber) -> new ManualDuplicateGapRow(
                        resultSet.getLong("id"),
                        resultSet.getString("gap_key"),
                        resultSet.getString("kapt_name"),
                        resultSet.getString("address"),
                        resultSet.getString("reason_detail"),
                        seoulTime(resultSet, "last_seen_at")
                ),
                ApartmentGapReason.MANUAL_DUPLICATE_SUSPECTED.name()
        );
    }

    // ---------------------------------------------------------------------
    // 잠금·변경(호출자 트랜잭션 안에서 호출한다)
    // ---------------------------------------------------------------------

    /**
     * 같은 시군구의 수동 등록을 트랜잭션 끝까지 한 건씩 처리한다. 중복 확인과 INSERT 사이에 다른 등록이 끼어 같은 단지가
     * 두 번 들어가지 않게 한다(트랜잭션 범위 advisory lock).
     */
    public void lockDistrictForRegistration(String districtCode) {
        jdbcTemplate.query(
                "SELECT pg_advisory_xact_lock(hashtext(?))",
                (RowCallbackHandler) resultSet -> {
                },
                "admin-apartment-register:" + districtCode
        );
    }

    /** 행을 잠그고 출처를 돌려준다. 없으면 빈 값. */
    public Optional<ApartmentSource> lockSource(long id) {
        return jdbcTemplate.query(
                "SELECT source FROM apartment WHERE id = ? FOR UPDATE",
                (resultSet, rowNumber) -> ApartmentSource.valueOf(resultSet.getString("source")),
                id
        ).stream().findFirst();
    }

    /**
     * 이 단지코드의 아파트 행이 있거나, 병합 별칭(V70, S15P31F104-238)으로 이미 어떤 아파트에 묶여 있으면 true. 흡수된
     * 단지코드로 수동 단지를 전환하면 같은 K-apt 단지가 두 행이 되므로 행이 있는 것과 같이 본다.
     */
    public boolean existsByComplexCode(String complexCode) {
        Boolean exists = jdbcTemplate.queryForObject("""
                        SELECT EXISTS (SELECT 1 FROM apartment WHERE complex_code = ?)
                            OR EXISTS (SELECT 1 FROM apartment_kapt_alias WHERE kapt_code = ?)
                        """,
                Boolean.class, complexCode, complexCode
        );
        return Boolean.TRUE.equals(exists);
    }

    public long insertManual(String complexCode, ManualApartmentValues values, String sourceNote, Long actorId) {
        Long id = jdbcTemplate.queryForObject("""
                        INSERT INTO apartment (
                            complex_code, name, address, district_code, district_name, dong_name, legal_dong_code,
                            longitude, latitude, household_count, completion_year_month, parking_space_count,
                            source, source_note, created_by, updated_by, created_at, updated_at
                        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'MANUAL', ?, ?, ?, now(), now())
                        RETURNING id
                        """,
                Long.class,
                complexCode, values.name(), values.address(), values.districtCode(), values.districtName(),
                values.dongName(), values.legalDongCode(), values.longitude(), values.latitude(),
                values.householdCount(), values.completionYearMonth(), values.parkingSpaceCount(),
                sourceNote, actorId, actorId
        );
        if (id == null) {
            throw new IllegalStateException("수동 단지 INSERT가 id를 돌려주지 않았습니다.");
        }
        return id;
    }

    /** {@code source = 'MANUAL'} 행만 바꾼다. 바꾼 행 수를 돌려준다. */
    public int updateManual(long id, ManualApartmentValues values, String sourceNote, Long actorId) {
        return jdbcTemplate.update("""
                        UPDATE apartment
                        SET name = ?, address = ?, district_code = ?, district_name = ?, dong_name = ?,
                            legal_dong_code = ?, longitude = ?, latitude = ?, household_count = ?,
                            completion_year_month = ?, parking_space_count = ?, source_note = ?,
                            updated_by = ?, updated_at = now()
                        WHERE id = ?
                          AND source = 'MANUAL'
                        """,
                values.name(), values.address(), values.districtCode(), values.districtName(), values.dongName(),
                values.legalDongCode(), values.longitude(), values.latitude(), values.householdCount(),
                values.completionYearMonth(), values.parkingSpaceCount(), sourceNote, actorId, id
        );
    }

    /**
     * 수동 단지를 K-apt 단지로 전환한다. {@code id}는 그대로이고 식별 키만 kaptCode로 바뀐다. 다음 동기화가 이 행을 K-apt 값으로
     * 갱신한다. 바꾼 행 수를 돌려준다. 같은 kaptCode 행이 있으면 UNIQUE 위반 예외가 난다.
     */
    public int convertToKapt(long id, String kaptCode, Long actorId) {
        return jdbcTemplate.update("""
                        UPDATE apartment
                        SET complex_code = ?, source = 'KAPT', updated_by = ?, updated_at = now()
                        WHERE id = ?
                          AND source = 'MANUAL'
                        """,
                kaptCode, actorId, id
        );
    }

    /** 이 kaptCode의 PENDING 수동 중복 의심 결손을 잠그고 id를 돌려준다. */
    public Optional<Long> lockPendingManualDuplicateGap(String kaptCode) {
        return jdbcTemplate.query("""
                        SELECT id
                        FROM ingest_gap
                        WHERE data_type = 'APARTMENT'
                          AND status = 'PENDING'
                          AND reason_code = ?
                          AND gap_key = ?
                        FOR UPDATE
                        """,
                (resultSet, rowNumber) -> resultSet.getLong("id"),
                ApartmentGapReason.MANUAL_DUPLICATE_SUSPECTED.name(),
                kaptCode
        ).stream().findFirst();
    }

    private static String where(AdminApartmentSearchCondition condition, List<Object> arguments) {
        StringBuilder where = new StringBuilder("WHERE 1 = 1\n");
        if (condition.keyword() != null) {
            String pattern = "%" + escapeLike(condition.keyword()) + "%";
            where.append("""
                      AND (name ILIKE ? ESCAPE '\\' OR address ILIKE ? ESCAPE '\\' OR complex_code ILIKE ? ESCAPE '\\')
                    """);
            arguments.add(pattern);
            arguments.add(pattern);
            arguments.add(pattern);
        }
        if (condition.districtCode() != null) {
            where.append("  AND district_code = ?\n");
            arguments.add(condition.districtCode());
        }
        if (condition.source() != null) {
            where.append("  AND source = ?\n");
            arguments.add(condition.source().name());
        }
        return where.toString();
    }

    private static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private static AdminApartmentDetailResponse toDetail(ResultSet resultSet) throws SQLException {
        return new AdminApartmentDetailResponse(
                resultSet.getLong("id"),
                resultSet.getString("complex_code"),
                resultSet.getString("name"),
                resultSet.getString("address"),
                resultSet.getString("district_code"),
                resultSet.getString("district_name"),
                resultSet.getString("dong_name"),
                resultSet.getString("legal_dong_code"),
                resultSet.getObject("latitude", Double.class),
                resultSet.getObject("longitude", Double.class),
                resultSet.getObject("household_count", Integer.class),
                resultSet.getString("completion_year_month"),
                resultSet.getObject("parking_space_count", Integer.class),
                ApartmentSource.valueOf(resultSet.getString("source")),
                resultSet.getString("source_note"),
                resultSet.getObject("created_by", Long.class),
                resultSet.getObject("updated_by", Long.class),
                seoulTime(resultSet, "created_at"),
                seoulTime(resultSet, "updated_at"),
                null,
                List.of(),
                null
        );
    }

    static OffsetDateTime seoulTime(ResultSet resultSet, String column) throws SQLException {
        OffsetDateTime value = resultSet.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.atZoneSameInstant(SEOUL).toOffsetDateTime();
    }

    /** 아파트 1개의 연결 실거래 집계. */
    private record LinkedTransactions(long transactionCount, int aptSeqCount, List<String> topAptSeqs) {
    }

    /** {@code apartment_transaction} (apartment_id, apt_seq) 그룹 1행. {@code aptSeq}는 V38 이전 옛 행이면 null. */
    private record AptSeqCount(String aptSeq, long count) {
    }

    /** 중복 확인 후보 계산에 쓰는 단지 컬럼. */
    public record ApartmentKeyRow(
            long id,
            String name,
            String address,
            String dongName,
            String legalDongCode,
            ApartmentSource source
    ) {
    }

    /** 흡수 별칭의 매칭 키 컬럼. {@code apartmentId}는 대표 아파트 id다. */
    public record AbsorbedAliasRow(
            long apartmentId,
            String name,
            String address,
            String dongName,
            String legalDongCode
    ) {
    }

    /** K-apt 적재 실패 결손의 payload 값. {@code dongName}은 payload {@code as3}이다. */
    public record KaptLoadGapRow(
            long id,
            String kaptCode,
            String reasonCode,
            String kaptName,
            String bjdCode,
            String dongName,
            String doroJuso,
            String kaptAddr
    ) {
    }

    public record ManualDuplicateGapRow(
            long id,
            String kaptCode,
            String kaptName,
            String address,
            String reasonDetail,
            OffsetDateTime lastSeenAt
    ) {
    }

    /** INSERT·UPDATE할 수동 단지 값. 서비스가 정규화·검증한 값이다({@code districtCode}는 법정동코드 앞 5자리). */
    public record ManualApartmentValues(
            String name,
            String address,
            String districtCode,
            String districtName,
            String dongName,
            String legalDongCode,
            Double latitude,
            Double longitude,
            Integer householdCount,
            String completionYearMonth,
            Integer parkingSpaceCount
    ) {
    }
}

package com.ssafy.ssabangpalbang.apartment.admin.transaction;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Array;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 관리자 실거래 API(S15P31F104-207)의 조회·규칙 저장 JDBC 접근. 결손({@code ingest_gap})·실거래·수동 매칭 규칙을 직접 읽는다
 * (223 {@code AdminApartmentRepository}와 같은 방식). 결손 묶음 키는 payload {@code aptSeq}다(160 payload는 값이 trim돼 있다).
 */
@Repository
@RequiredArgsConstructor
public class AdminTransactionGapRepository {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private static final String PENDING_TRANSACTION_GAP = """
            data_type = 'TRANSACTION'
              AND status = 'PENDING'
            """;

    private static final RowMapper<GapRow> GAP_ROW_MAPPER = (resultSet, rowNumber) -> new GapRow(
            resultSet.getLong("id"),
            resultSet.getString("gap_key"),
            resultSet.getString("payload"),
            resultSet.getString("reason_code"),
            resultSet.getString("reason_detail"),
            resultSet.getString("matcher_version"),
            resultSet.getInt("retry_count"),
            seoulTime(resultSet, "created_at"),
            seoulTime(resultSet, "last_seen_at"),
            seoulTime(resultSet, "last_retried_at")
    );

    private static final String GAP_COLUMNS = """
            SELECT id, gap_key, payload::text AS payload, reason_code, reason_detail, matcher_version, retry_count,
                   created_at, last_seen_at, last_retried_at
            FROM ingest_gap
            """;

    private final JdbcTemplate jdbcTemplate;

    // ---------------------------------------------------------------------
    // 결손 묶음·목록
    // ---------------------------------------------------------------------

    /** 묶음(payload aptSeq) 수. aptSeq가 없는 결손은 묶을 수 없어 뺀다. */
    public long countGroups(GroupFilter filter) {
        List<Object> parameters = new ArrayList<>();
        String where = groupWhere(filter, parameters);
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(DISTINCT payload ->> 'aptSeq') FROM ingest_gap WHERE " + where,
                Long.class,
                parameters.toArray()
        );
        return count == null ? 0 : count;
    }

    /** 묶음 키 한 페이지. 결손이 많은 순, 같으면 aptSeq 오름차순. */
    public List<GroupKeyRow> findGroupKeys(GroupFilter filter, int limit, long offset) {
        List<Object> parameters = new ArrayList<>();
        String where = groupWhere(filter, parameters);
        parameters.add(limit);
        parameters.add(offset);
        return jdbcTemplate.query("""
                        SELECT payload ->> 'aptSeq' AS apt_seq, COUNT(*) AS gap_count, MAX(last_seen_at) AS last_seen_at
                        FROM ingest_gap
                        WHERE""" + " " + where + """
                        GROUP BY payload ->> 'aptSeq'
                        ORDER BY gap_count DESC, apt_seq
                        LIMIT ? OFFSET ?
                        """,
                (resultSet, rowNumber) -> new GroupKeyRow(
                        resultSet.getString("apt_seq"),
                        resultSet.getInt("gap_count"),
                        seoulTime(resultSet, "last_seen_at")
                ),
                parameters.toArray()
        );
    }

    /** 묶음들의 PENDING 결손 전부(같은 필터). id 오름차순. */
    public List<GapRow> findGroupGaps(Collection<String> aptSeqs, GroupFilter filter) {
        if (aptSeqs.isEmpty()) {
            return List.of();
        }
        List<Object> parameters = new ArrayList<>();
        String where = groupWhere(filter, parameters);
        return jdbcTemplate.query(
                connection -> {
                    PreparedStatement statement = connection.prepareStatement(GAP_COLUMNS + "WHERE " + where
                            + "  AND payload ->> 'aptSeq' = ANY (?)\nORDER BY id\n");
                    int index = bind(statement, parameters);
                    statement.setArray(index, varcharArray(connection, aptSeqs));
                    return statement;
                },
                GAP_ROW_MAPPER
        );
    }

    public long countGaps(GapFilter filter) {
        List<Object> parameters = new ArrayList<>();
        String where = gapWhere(filter, parameters);
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM ingest_gap WHERE " + where, Long.class, parameters.toArray()
        );
        return count == null ? 0 : count;
    }

    /** PENDING 실거래 결손 목록. 최근 id 순. */
    public List<GapRow> findGaps(GapFilter filter, int limit, long offset) {
        List<Object> parameters = new ArrayList<>();
        String where = gapWhere(filter, parameters);
        parameters.add(limit);
        parameters.add(offset);
        return jdbcTemplate.query(
                GAP_COLUMNS + "WHERE " + where + "ORDER BY id DESC\nLIMIT ? OFFSET ?\n",
                GAP_ROW_MAPPER,
                parameters.toArray()
        );
    }

    /** 한 aptSeq의 PENDING 실거래 결손 전부(규칙 미리보기용). id 오름차순. */
    public List<GapRow> findPendingGapsByAptSeq(String aptSeq) {
        return jdbcTemplate.query(
                GAP_COLUMNS + "WHERE " + PENDING_TRANSACTION_GAP + "  AND payload ->> 'aptSeq' = ?\nORDER BY id\n",
                GAP_ROW_MAPPER,
                aptSeq
        );
    }

    // ---------------------------------------------------------------------
    // 아파트·저장 거래
    // ---------------------------------------------------------------------

    public Optional<String> findApartmentName(long apartmentId) {
        return jdbcTemplate.queryForList("SELECT name FROM apartment WHERE id = ?", String.class, apartmentId)
                .stream().findFirst();
    }

    /**
     * 결손 후보 아파트 비교 정보(2026-10-26 결정 D5). 없는 id(병합·삭제로 사라진 후보)는 결과에 없다.
     */
    public Map<Long, CandidateApartmentRow> findCandidateApartments(Collection<Long> apartmentIds) {
        Map<Long, CandidateApartmentRow> result = new HashMap<>();
        if (apartmentIds.isEmpty()) {
            return result;
        }
        jdbcTemplate.query(
                connection -> {
                    PreparedStatement statement = connection.prepareStatement("""
                            SELECT id, name, address, legal_dong_code, completion_year_month
                            FROM apartment
                            WHERE id = ANY (?)
                            """);
                    statement.setArray(1, connection.createArrayOf("bigint", apartmentIds.toArray()));
                    return statement;
                },
                (RowCallbackHandler) resultSet -> result.put(resultSet.getLong("id"), new CandidateApartmentRow(
                        resultSet.getLong("id"),
                        resultSet.getString("name"),
                        resultSet.getString("address"),
                        resultSet.getString("legal_dong_code"),
                        resultSet.getString("completion_year_month")
                ))
        );
        return result;
    }

    /** 규칙 저장 트랜잭션에서 대상 아파트를 공유 잠금한다(병합으로 지워지지 않게). 없으면 false. */
    public boolean lockApartmentForShare(long apartmentId) {
        return !jdbcTemplate.queryForList(
                "SELECT id FROM apartment WHERE id = ? FOR SHARE", Long.class, apartmentId
        ).isEmpty();
    }

    /** aptSeq별·아파트별 저장 거래 수와 아파트 이름. 거래가 많은 순. */
    public List<StoredLinkRow> findStoredLinks(Collection<String> aptSeqs) {
        if (aptSeqs.isEmpty()) {
            return List.of();
        }
        return jdbcTemplate.query(
                connection -> {
                    PreparedStatement statement = connection.prepareStatement("""
                            SELECT t.apt_seq, t.apartment_id, a.name, COUNT(*) AS transaction_count
                            FROM apartment_transaction t
                            JOIN apartment a ON a.id = t.apartment_id
                            WHERE t.apt_seq = ANY (?)
                            GROUP BY t.apt_seq, t.apartment_id, a.name
                            ORDER BY t.apt_seq, transaction_count DESC, t.apartment_id
                            """);
                    statement.setArray(1, varcharArray(connection, aptSeqs));
                    return statement;
                },
                (resultSet, rowNumber) -> new StoredLinkRow(
                        resultSet.getString("apt_seq"),
                        resultSet.getLong("apartment_id"),
                        resultSet.getString("name"),
                        resultSet.getInt("transaction_count")
                )
        );
    }

    /**
     * 규칙을 적용하면 바뀔 저장 거래 수: 이 aptSeq(+동)으로 저장된 거래 중 {@code apartment_id}가 대상이 아닌 것.
     * 단지 전체 규칙이면 살아 있는 동 규칙이 따로 있는 동의 거래는 뺀다(매처가 동 규칙을 먼저 쓴다).
     */
    public int countExistingTransactionsAffected(String aptSeq, String aptDong, long apartmentId) {
        Integer count;
        if (aptDong.isEmpty()) {
            count = jdbcTemplate.queryForObject("""
                    SELECT COUNT(*)
                    FROM apartment_transaction t
                    WHERE t.apt_seq = ?
                      AND t.apartment_id <> ?
                      AND NOT EXISTS (
                          SELECT 1
                          FROM apartment_match_rule live
                          WHERE live.deleted_at IS NULL
                            AND btrim(live.apt_dong) <> ''
                            AND btrim(live.apt_seq) = t.apt_seq
                            AND btrim(live.apt_dong) = t.apt_dong
                      )
                    """, Integer.class, aptSeq, apartmentId);
        } else {
            count = jdbcTemplate.queryForObject("""
                    SELECT COUNT(*)
                    FROM apartment_transaction t
                    WHERE t.apt_seq = ?
                      AND t.apt_dong = ?
                      AND t.apartment_id <> ?
                    """, Integer.class, aptSeq, aptDong, apartmentId);
        }
        return count == null ? 0 : count;
    }

    /** 이 aptSeq로 저장된 거래가 연결된 아파트 id(동 무관). */
    public Set<Long> findStoredApartmentIds(String aptSeq) {
        return new LinkedHashSet<>(jdbcTemplate.queryForList("""
                SELECT DISTINCT apartment_id FROM apartment_transaction WHERE apt_seq = ? ORDER BY apartment_id
                """, Long.class, aptSeq));
    }

    /** dedup_key로 저장된 실거래(원문 조회 화면용). */
    public Optional<StoredTransactionRow> findStoredTransaction(String dedupKey) {
        return jdbcTemplate.query("""
                        SELECT id, apartment_id, match_method, price, is_canceled
                        FROM apartment_transaction
                        WHERE dedup_key = ?
                        """,
                (resultSet, rowNumber) -> new StoredTransactionRow(
                        resultSet.getLong("id"),
                        resultSet.getLong("apartment_id"),
                        resultSet.getString("match_method"),
                        resultSet.getLong("price"),
                        resultSet.getBoolean("is_canceled")
                ),
                dedupKey
        ).stream().findFirst();
    }

    // ---------------------------------------------------------------------
    // 수동 매칭 규칙
    // ---------------------------------------------------------------------

    /** aptSeq들의 살아 있는 규칙과 아파트 이름. */
    public List<RuleRow> findActiveRules(Collection<String> aptSeqs) {
        if (aptSeqs.isEmpty()) {
            return List.of();
        }
        return jdbcTemplate.query(
                connection -> {
                    PreparedStatement statement = connection.prepareStatement(RULE_SELECT + """
                            WHERE r.deleted_at IS NULL
                              AND btrim(r.apt_seq) = ANY (?)
                            ORDER BY r.apt_seq, r.apt_dong, r.id
                            """);
                    statement.setArray(1, varcharArray(connection, aptSeqs));
                    return statement;
                },
                RULE_ROW_MAPPER
        );
    }

    /** 규칙 목록(관리자). aptSeq가 null이면 전체. 최근 생성순. */
    public List<RuleRow> findRules(String aptSeq, boolean includeDeleted) {
        List<Object> parameters = new ArrayList<>();
        StringBuilder sql = new StringBuilder(RULE_SELECT).append("WHERE 1 = 1\n");
        if (aptSeq != null) {
            sql.append("  AND btrim(r.apt_seq) = ?\n");
            parameters.add(aptSeq);
        }
        if (!includeDeleted) {
            sql.append("  AND r.deleted_at IS NULL\n");
        }
        sql.append("ORDER BY r.created_at DESC, r.id DESC\n");
        return jdbcTemplate.query(sql.toString(), RULE_ROW_MAPPER, parameters.toArray());
    }

    /** 같은 키의 살아 있는 규칙을 잠그고 읽는다. */
    public Optional<RuleRow> lockActiveRule(String aptSeq, String aptDong) {
        return jdbcTemplate.query(RULE_SELECT + """
                WHERE r.deleted_at IS NULL
                  AND btrim(r.apt_seq) = ?
                  AND btrim(r.apt_dong) = ?
                FOR UPDATE OF r
                """, RULE_ROW_MAPPER, aptSeq, aptDong).stream().findFirst();
    }

    /**
     * 규칙을 만든다. 같은 키의 살아 있는 규칙이 있으면(동시 생성 포함, V40 부분 UNIQUE) 아무것도 하지 않고 빈 값이다.
     *
     * @param createdBy 관리자 계정(admin_account) id. 운영 SQL 등 관리자가 없으면 null
     */
    public Optional<Long> insertRule(String aptSeq, String aptDong, long apartmentId, Long createdBy) {
        return jdbcTemplate.queryForList("""
                        INSERT INTO apartment_match_rule (apt_seq, apt_dong, apartment_id, created_by, created_at, updated_at)
                        VALUES (?, ?, ?, ?, now(), now())
                        ON CONFLICT DO NOTHING
                        RETURNING id
                        """, Long.class, aptSeq, aptDong, apartmentId, createdBy)
                .stream().findFirst();
    }

    // ---------------------------------------------------------------------
    // 제외 규칙
    // ---------------------------------------------------------------------

    /** 제외 규칙별 지금 IGNORED인 결손 수. */
    public Map<Long, Integer> countIgnoredGapsByExclusion(Collection<Long> exclusionIds) {
        Map<Long, Integer> counts = new HashMap<>();
        if (exclusionIds.isEmpty()) {
            return counts;
        }
        jdbcTemplate.query(
                connection -> {
                    PreparedStatement statement = connection.prepareStatement("""
                            SELECT exclusion_rule_id, COUNT(*) AS gap_count
                            FROM ingest_gap
                            WHERE exclusion_rule_id = ANY (?)
                              AND status = 'IGNORED'
                            GROUP BY exclusion_rule_id
                            """);
                    statement.setArray(1, connection.createArrayOf("bigint", exclusionIds.toArray()));
                    return statement;
                },
                (RowCallbackHandler) resultSet -> counts.put(
                        resultSet.getLong("exclusion_rule_id"), resultSet.getInt("gap_count")
                )
        );
        return counts;
    }

    // ---------------------------------------------------------------------

    private static final String RULE_SELECT = """
            SELECT r.id, btrim(r.apt_seq) AS apt_seq, btrim(r.apt_dong) AS apt_dong, r.apartment_id, a.name AS apartment_name,
                   r.created_by, r.created_at, r.updated_at, r.deleted_at
            FROM apartment_match_rule r
            JOIN apartment a ON a.id = r.apartment_id
            """;

    private static final RowMapper<RuleRow> RULE_ROW_MAPPER = (resultSet, rowNumber) -> new RuleRow(
            resultSet.getLong("id"),
            resultSet.getString("apt_seq"),
            resultSet.getString("apt_dong"),
            resultSet.getLong("apartment_id"),
            resultSet.getString("apartment_name"),
            (Long) resultSet.getObject("created_by"),
            seoulTime(resultSet, "created_at"),
            seoulTime(resultSet, "updated_at"),
            seoulTime(resultSet, "deleted_at")
    );

    private static String groupWhere(GroupFilter filter, List<Object> parameters) {
        StringBuilder where = new StringBuilder(PENDING_TRANSACTION_GAP).append("  AND payload ->> 'aptSeq' IS NOT NULL\n");
        if (filter.aptSeq() != null) {
            where.append("  AND payload ->> 'aptSeq' = ?\n");
            parameters.add(filter.aptSeq());
        }
        if (filter.districtCode() != null) {
            where.append("  AND payload ->> 'sggCd' = ?\n");
            parameters.add(filter.districtCode());
        }
        if (filter.reasonCode() != null) {
            where.append("  AND reason_code = ?\n");
            parameters.add(filter.reasonCode());
        }
        return where.toString();
    }

    private static String gapWhere(GapFilter filter, List<Object> parameters) {
        StringBuilder where = new StringBuilder(PENDING_TRANSACTION_GAP);
        if (filter.aptSeq() != null) {
            where.append("  AND payload ->> 'aptSeq' = ?\n");
            parameters.add(filter.aptSeq());
        }
        if (filter.aptDong() != null) {
            where.append("  AND COALESCE(payload ->> 'aptDong', '') = ?\n");
            parameters.add(filter.aptDong());
        }
        // 계약월 = dealYear + 두 자리 dealMonth. 값이 없거나 형식이 다른 결손은 기간 조건에서 빠진다.
        if (filter.fromYm() != null) {
            where.append("  AND (payload ->> 'dealYear') || lpad(payload ->> 'dealMonth', 2, '0') >= ?\n");
            parameters.add(filter.fromYm());
        }
        if (filter.toYm() != null) {
            where.append("  AND (payload ->> 'dealYear') || lpad(payload ->> 'dealMonth', 2, '0') <= ?\n");
            parameters.add(filter.toYm());
        }
        if (filter.reasonCode() != null) {
            where.append("  AND reason_code = ?\n");
            parameters.add(filter.reasonCode());
        }
        return where.toString();
    }

    private static int bind(PreparedStatement statement, List<Object> parameters) throws SQLException {
        int index = 1;
        for (Object parameter : parameters) {
            statement.setObject(index++, parameter);
        }
        return index;
    }

    private static Array varcharArray(Connection connection, Collection<String> values) throws SQLException {
        return connection.createArrayOf("varchar", values.toArray());
    }

    private static OffsetDateTime seoulTime(ResultSet resultSet, String column) throws SQLException {
        OffsetDateTime value = resultSet.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.atZoneSameInstant(SEOUL).toOffsetDateTime();
    }

    /** 묶음 조회 필터. null이면 거르지 않는다. {@code aptSeq}는 payload aptSeq 정확 일치(225 화면, 2026-10-27). */
    public record GroupFilter(String aptSeq, String districtCode, String reasonCode) {
    }

    /** 결손 목록 필터. null이면 거르지 않는다. {@code fromYm}·{@code toYm}은 yyyyMM. */
    public record GapFilter(String aptSeq, String aptDong, String fromYm, String toYm, String reasonCode) {
    }

    public record GroupKeyRow(String aptSeq, int gapCount, OffsetDateTime lastSeenAt) {
    }

    public record GapRow(
            long id,
            String gapKey,
            String payloadJson,
            String reasonCode,
            String reasonDetail,
            String matcherVersion,
            int retryCount,
            OffsetDateTime createdAt,
            OffsetDateTime lastSeenAt,
            OffsetDateTime lastRetriedAt
    ) {
    }

    /** 후보 아파트 비교 정보(D5). */
    public record CandidateApartmentRow(
            long id,
            String name,
            String address,
            String legalDongCode,
            String completionYearMonth
    ) {
    }

    public record StoredLinkRow(String aptSeq, long apartmentId, String apartmentName, int transactionCount) {
    }

    public record StoredTransactionRow(long id, long apartmentId, String matchMethod, long price, boolean canceled) {
    }

    /** @param aptDong 빈 문자열이면 단지 전체 규칙 */
    public record RuleRow(
            long id,
            String aptSeq,
            String aptDong,
            long apartmentId,
            String apartmentName,
            Long createdBy,
            OffsetDateTime createdAt,
            OffsetDateTime updatedAt,
            OffsetDateTime deletedAt
    ) {
    }
}

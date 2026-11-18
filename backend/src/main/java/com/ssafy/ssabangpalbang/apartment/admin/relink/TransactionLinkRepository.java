package com.ssafy.ssabangpalbang.apartment.admin.relink;

import com.ssafy.ssabangpalbang.apartment.admin.relink.domain.LinkReviewStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.Array;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 연결 검수 조회·저장 JDBC 접근(S15P31F104-226).
 *
 * <p><b>연결</b> = 저장 거래의 {@code (apt_seq, 연결 동, apartment_id)}. 연결 동은 거래의 동에 살아 있는 동 규칙이 있으면 그 동,
 * 아니면 ''(단지 전체)다. 같은 근거로 붙은 거래를 한 연결로 묶기 위해서다(동 규칙으로 붙은 거래는 그 동 연결).
 * {@code apt_seq}가 없는 행(V38 재적재 전 기존 행)은 대상이 아니다.
 *
 * <p><b>검수 상태</b>: 검수 행이 없으면 {@code UNREVIEWED}. {@code CONFIRMED}의 근거(매처 버전, 이 연결에 적용되는 살아 있는 규칙
 * id(동 규칙 → 단지 전체 규칙), aptSeq 원문 최대 id) 중 하나라도 지금 값과 다르면 {@code STALE}이다.
 */
@Repository
public class TransactionLinkRepository {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    /** {@code t}(apartment_transaction)의 연결 동. */
    private static final String LINK_DONG = """
            CASE WHEN EXISTS (
                SELECT 1
                FROM apartment_match_rule dong_rule
                WHERE dong_rule.deleted_at IS NULL
                  AND btrim(dong_rule.apt_dong) <> ''
                  AND btrim(dong_rule.apt_seq) = t.apt_seq
                  AND btrim(dong_rule.apt_dong) = t.apt_dong
            ) THEN t.apt_dong ELSE '' END""";

    private final JdbcTemplate jdbcTemplate;

    public TransactionLinkRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate);
    }

    // ---------------------------------------------------------------------
    // 연결 목록
    // ---------------------------------------------------------------------

    public long countLinks(LinkFilter filter) {
        List<Object> parameters = new ArrayList<>();
        String sql = "SELECT COUNT(*) FROM (\n" + linkQuery(filter, parameters) + "\n) counted";
        Long count = jdbcTemplate.queryForObject(sql, Long.class, parameters.toArray());
        return count == null ? 0 : count;
    }

    /**
     * 연결 목록. 정렬: 부분일치(옛 match-v1 저장분)·이름 일치가 있는 연결 먼저(검수 우선 대상), 거래 많은 순, aptSeq·동·아파트 id.
     *
     * @param limit null이면 전체(경고 필터처럼 메모리에서 거를 때)
     */
    public List<LinkRow> findLinks(LinkFilter filter, Integer limit, long offset) {
        List<Object> parameters = new ArrayList<>();
        StringBuilder sql = new StringBuilder(linkQuery(filter, parameters));
        sql.append("\nORDER BY priority, transaction_count DESC, apt_seq, link_dong, apartment_id\n");
        if (limit != null) {
            sql.append("LIMIT ? OFFSET ?\n");
            parameters.add(limit);
            parameters.add(offset);
        }
        return jdbcTemplate.query(sql.toString(), this::linkRow, parameters.toArray());
    }

    private static String linkQuery(LinkFilter filter, List<Object> parameters) {
        StringBuilder link = new StringBuilder("""
                WITH link AS (
                    SELECT t.apt_seq,
                """).append("           ").append(LINK_DONG.replace("\n", "\n           ")).append(" AS link_dong,\n")
                .append("""
                               t.apartment_id, t.match_method, t.matcher_version, t.dedup_key
                        FROM apartment_transaction t
                        JOIN apartment scope_apartment ON scope_apartment.id = t.apartment_id
                        WHERE t.apt_seq IS NOT NULL
                        """);
        if (filter.districtCode() != null) {
            link.append("      AND scope_apartment.district_code = ?\n");
            parameters.add(filter.districtCode());
        }
        if (filter.aptSeq() != null) {
            link.append("      AND t.apt_seq = ?\n");
            parameters.add(filter.aptSeq());
        }
        if (filter.apartmentId() != null) {
            link.append("      AND t.apartment_id = ?\n");
            parameters.add(filter.apartmentId());
        }
        link.append("""
                ), grouped AS (
                    SELECT l.apt_seq, l.link_dong, l.apartment_id,
                           COUNT(*) AS transaction_count,
                           COALESCE(array_agg(DISTINCT l.match_method::text) FILTER (WHERE l.match_method IS NOT NULL),
                                    '{}'::text[]) AS match_methods,
                           COALESCE(array_agg(DISTINCT l.matcher_version::text) FILTER (WHERE l.matcher_version IS NOT NULL),
                                    '{}'::text[]) AS matcher_versions,
                           COUNT(*) FILTER (WHERE NOT EXISTS (
                               SELECT 1 FROM transaction_source_record s WHERE s.dedup_key = l.dedup_key
                           )) AS source_missing
                    FROM link l
                    GROUP BY l.apt_seq, l.link_dong, l.apartment_id
                ), resolved AS (
                    SELECT g.apt_seq, g.link_dong, g.apartment_id, g.transaction_count, g.match_methods, g.matcher_versions,
                           g.source_missing,
                           a.name AS apartment_name, a.address, a.completion_year_month, a.legal_dong_code, a.district_code,
                           a.dong_name,
                           rv.reviewed_by, rv.reviewed_at, rv.note,
                           active_rule.rule_id AS active_rule_id,
                           source_max.max_id AS source_max_id,
                           CASE
                               WHEN rv.status IS NULL THEN 'UNREVIEWED'
                               WHEN rv.status = 'CONFIRMED' AND (
                                   rv.basis_matcher_version IS DISTINCT FROM ?
                                   OR rv.basis_rule_id IS DISTINCT FROM active_rule.rule_id
                                   OR rv.basis_source_max_id IS DISTINCT FROM source_max.max_id
                               ) THEN 'STALE'
                               ELSE rv.status
                           END AS review_status,
                           CASE
                               WHEN 'NAME_PARTIAL' = ANY (g.match_methods) THEN 0
                               WHEN 'NAME' = ANY (g.match_methods) THEN 1
                               ELSE 2
                           END AS priority
                    FROM grouped g
                    JOIN apartment a ON a.id = g.apartment_id
                    LEFT JOIN transaction_link_review rv
                        ON rv.apt_seq = g.apt_seq AND rv.apt_dong = g.link_dong AND rv.apartment_id = g.apartment_id
                    LEFT JOIN LATERAL (
                        SELECT r.id AS rule_id
                        FROM apartment_match_rule r
                        WHERE r.deleted_at IS NULL
                          AND btrim(r.apt_seq) = g.apt_seq
                          AND (btrim(r.apt_dong) = g.link_dong OR btrim(r.apt_dong) = '')
                        ORDER BY btrim(r.apt_dong) = g.link_dong DESC, r.id
                        LIMIT 1
                    ) active_rule ON TRUE
                    LEFT JOIN LATERAL (
                        SELECT MAX(s.id) AS max_id
                        FROM transaction_source_record s
                        WHERE s.payload ->> 'aptSeq' = g.apt_seq
                    ) source_max ON TRUE
                )
                SELECT *
                FROM resolved
                WHERE TRUE
                """);
        parameters.add(filter.currentMatcherVersion());
        if (filter.matchMethod() != null) {
            link.append("  AND ? = ANY (match_methods)\n");
            parameters.add(filter.matchMethod());
        }
        if (filter.matcherVersion() != null) {
            link.append("  AND ? = ANY (matcher_versions)\n");
            parameters.add(filter.matcherVersion());
        }
        if (filter.reviewStatus() != null) {
            link.append("  AND review_status = ?\n");
            parameters.add(filter.reviewStatus().name());
        }
        if (filter.sourceAvailable() != null) {
            link.append(filter.sourceAvailable() ? "  AND source_missing = 0\n" : "  AND source_missing > 0\n");
        }
        return link.toString();
    }

    private LinkRow linkRow(ResultSet resultSet, int rowNumber) throws SQLException {
        return new LinkRow(
                resultSet.getString("apt_seq"),
                resultSet.getString("link_dong"),
                resultSet.getLong("apartment_id"),
                resultSet.getString("apartment_name"),
                resultSet.getString("address"),
                resultSet.getString("completion_year_month"),
                resultSet.getString("legal_dong_code"),
                resultSet.getString("district_code"),
                resultSet.getString("dong_name"),
                resultSet.getInt("transaction_count"),
                strings(resultSet.getArray("match_methods")),
                strings(resultSet.getArray("matcher_versions")),
                resultSet.getInt("source_missing"),
                LinkReviewStatus.valueOf(resultSet.getString("review_status")),
                resultSet.getString("reviewed_by"),
                seoul(resultSet, "reviewed_at"),
                resultSet.getString("note"),
                (Long) resultSet.getObject("active_rule_id"),
                (Long) resultSet.getObject("source_max_id")
        );
    }

    /** 연결별 가장 최근 원문 1건(원문 id 내림차순). 원문이 없는 연결은 결과에 없다. */
    public Map<LinkKey, SourceSampleRow> findSourceSamples(Collection<String> aptSeqs) {
        Map<LinkKey, SourceSampleRow> result = new LinkedHashMap<>();
        if (aptSeqs.isEmpty()) {
            return result;
        }
        String sql = """
                SELECT DISTINCT ON (x.apt_seq, x.link_dong, x.apartment_id)
                       x.apt_seq, x.link_dong, x.apartment_id, x.source_id, x.dedup_key, x.payload
                FROM (
                    SELECT t.apt_seq,
                """ + "           " + LINK_DONG.replace("\n", "\n           ") + " AS link_dong,\n" + """
                               t.apartment_id, s.id AS source_id, s.dedup_key, s.payload::text AS payload
                        FROM apartment_transaction t
                        JOIN transaction_source_record s ON s.dedup_key = t.dedup_key
                        WHERE t.apt_seq = ANY (?)
                    ) x
                    ORDER BY x.apt_seq, x.link_dong, x.apartment_id, x.source_id DESC
                    """;
        jdbcTemplate.query(
                connection -> {
                    PreparedStatement statement = connection.prepareStatement(sql);
                    statement.setArray(1, connection.createArrayOf("varchar", aptSeqs.toArray()));
                    return statement;
                },
                (RowCallbackHandler) resultSet -> result.put(
                        new LinkKey(resultSet.getString("apt_seq"), resultSet.getString("link_dong"),
                                resultSet.getLong("apartment_id")),
                        new SourceSampleRow(resultSet.getLong("source_id"), resultSet.getString("dedup_key"),
                                resultSet.getString("payload"))
                )
        );
        return result;
    }

    // ---------------------------------------------------------------------
    // 연결의 저장 거래
    // ---------------------------------------------------------------------

    public long countLinkTransactions(String aptSeq, String aptDong, Long apartmentId) {
        List<Object> parameters = new ArrayList<>();
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM apartment_transaction t\n" + transactionWhere(aptSeq, aptDong, apartmentId, parameters),
                Long.class,
                parameters.toArray()
        );
        return count == null ? 0 : count;
    }

    public List<LinkTransactionRow> findLinkTransactions(
            String aptSeq,
            String aptDong,
            Long apartmentId,
            int limit,
            long offset
    ) {
        List<Object> parameters = new ArrayList<>();
        String sql = """
                SELECT t.id, t.dedup_key, t.apartment_id, t.deal_date, t.exclusive_area, t.price, t.floor, t.apt_dong,
                       t.is_canceled, t.canceled_date, t.match_method, t.matcher_version,
                       latest.id AS source_id, latest.payload AS source_payload
                FROM apartment_transaction t
                LEFT JOIN LATERAL (
                    SELECT s.id, s.payload::text AS payload
                    FROM transaction_source_record s
                    WHERE s.dedup_key = t.dedup_key
                    ORDER BY s.last_seen_at DESC, s.id DESC
                    LIMIT 1
                ) latest ON TRUE
                """ + transactionWhere(aptSeq, aptDong, apartmentId, parameters) + """
                ORDER BY t.deal_date DESC, t.id DESC
                LIMIT ? OFFSET ?
                """;
        parameters.add(limit);
        parameters.add(offset);
        return jdbcTemplate.query(sql, (resultSet, rowNumber) -> new LinkTransactionRow(
                resultSet.getLong("id"),
                resultSet.getString("dedup_key"),
                resultSet.getLong("apartment_id"),
                resultSet.getObject("deal_date", LocalDate.class),
                resultSet.getBigDecimal("exclusive_area"),
                (Long) resultSet.getObject("price"),
                (Integer) resultSet.getObject("floor"),
                resultSet.getString("apt_dong"),
                resultSet.getBoolean("is_canceled"),
                resultSet.getObject("canceled_date", LocalDate.class),
                resultSet.getString("match_method"),
                resultSet.getString("matcher_version"),
                (Long) resultSet.getObject("source_id"),
                resultSet.getString("source_payload")
        ), parameters.toArray());
    }

    private static String transactionWhere(String aptSeq, String aptDong, Long apartmentId, List<Object> parameters) {
        StringBuilder where = new StringBuilder("WHERE t.apt_seq = ?\n");
        parameters.add(aptSeq);
        if (aptDong != null && !aptDong.isEmpty()) {
            where.append("  AND t.apt_dong = ?\n");
            parameters.add(aptDong);
        }
        if (apartmentId != null) {
            where.append("  AND t.apartment_id = ?\n");
            parameters.add(apartmentId);
        }
        return where.toString();
    }

    // ---------------------------------------------------------------------
    // 검수 저장
    // ---------------------------------------------------------------------

    /** 목록과 같은 연결 기준(연결 동)으로 그 연결의 저장 거래가 있으면 true. */
    public boolean linkExists(String aptSeq, String aptDong, long apartmentId) {
        String sql = "SELECT EXISTS (\n"
                + "    SELECT 1\n"
                + "    FROM apartment_transaction t\n"
                + "    WHERE t.apt_seq = ?\n"
                + "      AND t.apartment_id = ?\n"
                + "      AND (" + LINK_DONG + ") = ?\n"
                + ")";
        Boolean exists = jdbcTemplate.queryForObject(sql, Boolean.class, aptSeq, apartmentId, aptDong);
        return Boolean.TRUE.equals(exists);
    }

    /** 이 연결에 지금 적용되는 살아 있는 규칙 id(동 규칙 → 단지 전체 규칙). 없으면 null. */
    public Long findActiveRuleId(String aptSeq, String aptDong) {
        return jdbcTemplate.query("""
                        SELECT r.id
                        FROM apartment_match_rule r
                        WHERE r.deleted_at IS NULL
                          AND btrim(r.apt_seq) = ?
                          AND (btrim(r.apt_dong) = ? OR btrim(r.apt_dong) = '')
                        ORDER BY btrim(r.apt_dong) = ? DESC, r.id
                        LIMIT 1
                        """, (resultSet, rowNumber) -> resultSet.getLong("id"), aptSeq, aptDong, aptDong)
                .stream().findFirst().orElse(null);
    }

    /** 그 aptSeq 원문 최대 id. 없으면 null. */
    public Long findSourceMaxId(String aptSeq) {
        return jdbcTemplate.queryForObject(
                "SELECT MAX(id) FROM transaction_source_record WHERE payload ->> 'aptSeq' = ?", Long.class, aptSeq
        );
    }

    /** 검수 상태를 저장한다(연결당 1행). 검수 시각을 돌려준다. */
    public OffsetDateTime upsertReview(ReviewUpsert review) {
        OffsetDateTime reviewedAt = jdbcTemplate.queryForObject("""
                        INSERT INTO transaction_link_review (
                            apt_seq, apt_dong, apartment_id, status, reviewed_by, reviewed_at, note,
                            basis_matcher_version, basis_rule_id, basis_source_max_id, created_at, updated_at
                        ) VALUES (?, ?, ?, ?, ?, now(), ?, ?, ?, ?, now(), now())
                        ON CONFLICT (apt_seq, apt_dong, apartment_id) DO UPDATE SET
                            status = EXCLUDED.status,
                            reviewed_by = EXCLUDED.reviewed_by,
                            reviewed_at = now(),
                            note = EXCLUDED.note,
                            basis_matcher_version = EXCLUDED.basis_matcher_version,
                            basis_rule_id = EXCLUDED.basis_rule_id,
                            basis_source_max_id = EXCLUDED.basis_source_max_id,
                            updated_at = now()
                        RETURNING reviewed_at
                        """,
                OffsetDateTime.class,
                review.aptSeq(),
                review.aptDong(),
                review.apartmentId(),
                review.status().name(),
                review.reviewedBy(),
                review.note(),
                review.basisMatcherVersion(),
                review.basisRuleId(),
                review.basisSourceMaxId()
        );
        return reviewedAt == null ? null : reviewedAt.atZoneSameInstant(SEOUL).toOffsetDateTime();
    }

    // ---------------------------------------------------------------------
    // 도우미·행
    // ---------------------------------------------------------------------

    private static List<String> strings(Array array) throws SQLException {
        if (array == null) {
            return List.of();
        }
        Object[] values = (Object[]) array.getArray();
        return Arrays.stream(values).map(String::valueOf).sorted().toList();
    }

    private static OffsetDateTime seoul(ResultSet resultSet, String column) throws SQLException {
        OffsetDateTime value = resultSet.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.atZoneSameInstant(SEOUL).toOffsetDateTime();
    }

    /**
     * @param currentMatcherVersion STALE 판정에 쓸 지금 매처 버전
     * @param apartmentId           그 아파트에 붙은 연결만(S15P31F104-227 후속). null이면 거르지 않음
     * @param sourceAvailable       true: 모든 거래에 원문 있음, false: 원문 없는 거래가 있음, null: 거르지 않음
     */
    public record LinkFilter(
            String districtCode,
            String aptSeq,
            Long apartmentId,
            String matchMethod,
            String matcherVersion,
            LinkReviewStatus reviewStatus,
            Boolean sourceAvailable,
            String currentMatcherVersion
    ) {
    }

    public record LinkKey(String aptSeq, String aptDong, long apartmentId) {
    }

    public record LinkRow(
            String aptSeq,
            String aptDong,
            long apartmentId,
            String apartmentName,
            String address,
            String completionYearMonth,
            String legalDongCode,
            String districtCode,
            String dongName,
            int transactionCount,
            List<String> matchMethods,
            List<String> matcherVersions,
            int sourceMissingCount,
            LinkReviewStatus reviewStatus,
            String reviewedBy,
            OffsetDateTime reviewedAt,
            String reviewNote,
            Long activeRuleId,
            Long sourceMaxId
    ) {

        public LinkKey key() {
            return new LinkKey(aptSeq, aptDong, apartmentId);
        }
    }

    public record SourceSampleRow(long sourceId, String dedupKey, String payloadJson) {
    }

    public record LinkTransactionRow(
            long id,
            String dedupKey,
            long apartmentId,
            LocalDate dealDate,
            BigDecimal exclusiveArea,
            Long price,
            Integer floor,
            String aptDong,
            boolean canceled,
            LocalDate canceledDate,
            String matchMethod,
            String matcherVersion,
            Long sourceId,
            String sourcePayloadJson
    ) {
    }

    public record ReviewUpsert(
            String aptSeq,
            String aptDong,
            long apartmentId,
            LinkReviewStatus status,
            String reviewedBy,
            String note,
            String basisMatcherVersion,
            Long basisRuleId,
            Long basisSourceMaxId
    ) {
    }
}

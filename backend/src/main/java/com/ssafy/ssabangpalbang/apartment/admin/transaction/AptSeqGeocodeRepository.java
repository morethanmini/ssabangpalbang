package com.ssafy.ssabangpalbang.apartment.admin.transaction;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 미매칭 묶음 거리 추천 JDBC 접근: {@code apt_seq_geocode}(V104) 캐시와, 추천 계산에 쓰는 원문·결손·단지·저장 거래·규칙 조회.
 *
 * <p>aptSeq 원문은 {@code transaction_source_record}의 {@code (payload ->> 'aptSeq', id)} 인덱스(V72)로 읽고, {@code gap_key}별
 * 최신 1건(마지막 관측 시각 → id 내림차순, 15.3 D3과 같은 규칙)만 쓴다. 정정·재관측({@code seen_count})이 최빈 계산을 왜곡하지 않게 하기
 * 위해서다.
 */
@Repository
@RequiredArgsConstructor
public class AptSeqGeocodeRepository {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    // apt_seq_geocode.apt_seq VARCHAR(20). 더 긴 aptSeq는 대상에서 뺀다(관리자 API도 20자 이하만 받는다).
    private static final int MAX_APT_SEQ_LENGTH = 20;

    private static final RowMapper<CacheRow> CACHE_ROW_MAPPER = (resultSet, rowNumber) -> new CacheRow(
            resultSet.getString("apt_seq"),
            AptSeqGeocodeStatus.valueOf(resultSet.getString("status")),
            resultSet.getString("address_kind"),
            resultSet.getString("legal_dong_code"),
            resultSet.getString("legal_dong_name"),
            resultSet.getString("jibun_address"),
            (Integer) resultSet.getObject("jibun_count"),
            resultSet.getString("road_address"),
            (Integer) resultSet.getObject("road_count"),
            resultSet.getInt("address_total"),
            (Double) resultSet.getObject("longitude"),
            (Double) resultSet.getObject("latitude"),
            resultSet.getString("kakao_address"),
            resultSet.getString("building_name"),
            (Long) resultSet.getObject("source_max_id"),
            resultSet.getString("error_code"),
            resultSet.getInt("attempt_count"),
            seoulTime(resultSet, "geocoded_at")
    );

    private static final RowMapper<ApartmentRow> APARTMENT_ROW_MAPPER = (resultSet, rowNumber) -> new ApartmentRow(
            resultSet.getLong("id"),
            resultSet.getString("name"),
            resultSet.getString("address"),
            resultSet.getString("source"),
            resultSet.getString("legal_dong_code"),
            resultSet.getString("dong_name"),
            resultSet.getString("completion_year_month"),
            resultSet.getDouble("latitude"),
            resultSet.getDouble("longitude")
    );

    private static final String PENDING_TRANSACTION_GAP = """
            data_type = 'TRANSACTION'
              AND status = 'PENDING'
            """;

    private final JdbcTemplate jdbcTemplate;

    // ---------------------------------------------------------------------
    // 캐시
    // ---------------------------------------------------------------------

    public Optional<CacheRow> find(String aptSeq) {
        return jdbcTemplate.query("SELECT * FROM apt_seq_geocode WHERE apt_seq = ?", CACHE_ROW_MAPPER, aptSeq)
                .stream().findFirst();
    }

    /**
     * 캐시를 쓴다. {@code attempt_count}는 GEOCODED면 1, 이전과 같은 상태로 다시 계산했으면 +1, 상태가 바뀌었으면 1이다.
     * 같은 aptSeq 동시 쓰기는 마지막 값이 남는다.
     */
    public void upsert(CacheWrite write) {
        jdbcTemplate.update("""
                        INSERT INTO apt_seq_geocode AS g (
                            apt_seq, status, address_kind, legal_dong_code, legal_dong_name, jibun_address, jibun_count,
                            road_address, road_count, address_total, longitude, latitude, kakao_address, building_name,
                            source_max_id, error_code, attempt_count, geocoded_at
                        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 1, now())
                        ON CONFLICT (apt_seq) DO UPDATE SET
                            status = EXCLUDED.status,
                            address_kind = EXCLUDED.address_kind,
                            legal_dong_code = EXCLUDED.legal_dong_code,
                            legal_dong_name = EXCLUDED.legal_dong_name,
                            jibun_address = EXCLUDED.jibun_address,
                            jibun_count = EXCLUDED.jibun_count,
                            road_address = EXCLUDED.road_address,
                            road_count = EXCLUDED.road_count,
                            address_total = EXCLUDED.address_total,
                            longitude = EXCLUDED.longitude,
                            latitude = EXCLUDED.latitude,
                            kakao_address = EXCLUDED.kakao_address,
                            building_name = EXCLUDED.building_name,
                            source_max_id = EXCLUDED.source_max_id,
                            error_code = EXCLUDED.error_code,
                            attempt_count = CASE
                                WHEN EXCLUDED.status = 'GEOCODED' THEN 1
                                WHEN g.status = EXCLUDED.status THEN g.attempt_count + 1
                                ELSE 1
                            END,
                            geocoded_at = now()
                        """,
                write.aptSeq(),
                write.status().name(),
                write.addressKind(),
                write.legalDongCode(),
                truncate(write.legalDongName(), 50),
                truncate(write.jibunAddress(), 300),
                write.jibunCount(),
                truncate(write.roadAddress(), 300),
                write.roadCount(),
                write.addressTotal(),
                write.longitude(),
                write.latitude(),
                truncate(write.kakaoAddress(), 300),
                truncate(write.buildingName(), 200),
                write.sourceMaxId(),
                write.errorCode()
        );
    }

    /** 대표 주소가 그대로일 때 원문 최대 id만 갱신한다(카카오 호출 없음). */
    public void updateSourceMaxId(String aptSeq, Long sourceMaxId) {
        jdbcTemplate.update("UPDATE apt_seq_geocode SET source_max_id = ? WHERE apt_seq = ?", sourceMaxId, aptSeq);
    }

    // ---------------------------------------------------------------------
    // 원문·결손
    // ---------------------------------------------------------------------

    /** 이 aptSeq 원문의 {@code gap_key}별 최신 1건 payload. */
    public List<String> findLatestSourcePayloads(String aptSeq) {
        return jdbcTemplate.queryForList("""
                SELECT payload
                FROM (
                    SELECT DISTINCT ON (gap_key) payload::text AS payload
                    FROM transaction_source_record
                    WHERE payload ->> 'aptSeq' = ?
                    ORDER BY gap_key, last_seen_at DESC, id DESC
                ) latest
                """, String.class, aptSeq);
    }

    /** 이 aptSeq 원문 id 최댓값. 원문이 없으면 null. */
    public Long findSourceMaxId(String aptSeq) {
        return jdbcTemplate.queryForObject(
                "SELECT MAX(id) FROM transaction_source_record WHERE payload ->> 'aptSeq' = ?", Long.class, aptSeq
        );
    }

    /** 이 aptSeq의 PENDING 실거래 결손 payload와 {@code reason_detail}. id 오름차순. */
    public List<PendingGapRow> findPendingGaps(String aptSeq) {
        return jdbcTemplate.query(
                "SELECT payload::text AS payload, reason_detail FROM ingest_gap WHERE " + PENDING_TRANSACTION_GAP
                        + "  AND payload ->> 'aptSeq' = ?\nORDER BY id\n",
                (resultSet, rowNumber) -> new PendingGapRow(
                        resultSet.getString("payload"), resultSet.getString("reason_detail")
                ),
                aptSeq
        );
    }

    // ---------------------------------------------------------------------
    // 단지·저장 거래·규칙
    // ---------------------------------------------------------------------

    /** 법정동의 현재 단지(병합으로 지워진 행은 없다). {@code includeManual=false}면 K-apt 단지만. id 오름차순. */
    public List<ApartmentRow> findApartmentsInLegalDong(String legalDongCode, boolean includeManual) {
        if (legalDongCode == null) {
            return List.of();
        }
        return jdbcTemplate.query("""
                        SELECT id, name, address, source, legal_dong_code, dong_name, completion_year_month, latitude, longitude
                        FROM apartment
                        WHERE legal_dong_code = ?
                          AND (? OR source = 'KAPT')
                        ORDER BY id
                        """,
                APARTMENT_ROW_MAPPER, legalDongCode, includeManual
        );
    }

    public boolean existsApartmentInLegalDong(String legalDongCode, boolean includeManual) {
        if (legalDongCode == null) {
            return false;
        }
        return Boolean.TRUE.equals(jdbcTemplate.queryForObject("""
                SELECT EXISTS (
                    SELECT 1 FROM apartment WHERE legal_dong_code = ? AND (? OR source = 'KAPT')
                )
                """, Boolean.class, legalDongCode, includeManual));
    }

    /** 이 aptSeq로 저장된 거래 수(아파트별). */
    public Map<Long, Integer> countLinkedTransactions(String aptSeq) {
        Map<Long, Integer> counts = new HashMap<>();
        jdbcTemplate.query("""
                        SELECT apartment_id, COUNT(*) AS transaction_count
                        FROM apartment_transaction
                        WHERE apt_seq = ?
                        GROUP BY apartment_id
                        """,
                (RowCallbackHandler) resultSet -> counts.put(
                        resultSet.getLong("apartment_id"), resultSet.getInt("transaction_count")
                ),
                aptSeq
        );
        return counts;
    }

    /** 이 aptSeq(어떤 동이든)의 삭제된 수동 규칙이 가리키는 아파트 id. */
    public Set<Long> findRemovedRuleApartmentIds(String aptSeq) {
        return new LinkedHashSet<>(jdbcTemplate.queryForList("""
                SELECT DISTINCT apartment_id
                FROM apartment_match_rule
                WHERE deleted_at IS NOT NULL
                  AND btrim(apt_seq) = ?
                ORDER BY apartment_id
                """, Long.class, aptSeq));
    }

    // ---------------------------------------------------------------------
    // 백필·보정 측정
    // ---------------------------------------------------------------------

    /**
     * PENDING 백필 대상: PENDING 실거래 결손 aptSeq 중 캐시 없음, 원문 최대 id가 캐시보다 큼, {@code SKIPPED_NO_APARTMENT}인데 그 법정동에
     * 단지가 생김, ({@code retryFailed}면) {@code FAILED}. 결손 수 많은 순 → aptSeq 순.
     */
    public List<String> findPendingTargets(boolean retryFailed, boolean includeManual, int limit) {
        return jdbcTemplate.queryForList(PENDING_TARGETS + "ORDER BY p.gap_count DESC, p.apt_seq\nLIMIT ?\n",
                String.class, includeManual, retryFailed, limit);
    }

    public int countPendingTargets(boolean retryFailed, boolean includeManual) {
        Integer count = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM (" + PENDING_TARGETS + ") targets",
                Integer.class, includeManual, retryFailed);
        return count == null ? 0 : count;
    }

    /**
     * LINKED(보정 표본) 백필 대상: 저장 거래가 단지 1개에만 연결되고 PENDING 결손이 없고 원문이 있는 aptSeq 중 캐시 없음
     * (({@code retryFailed}면) {@code FAILED} 포함). {@code md5(apt_seq)} 순(구·단지 크기에 치우치지 않는 고정 표본).
     */
    public List<String> findLinkedTargets(boolean retryFailed, int limit) {
        return jdbcTemplate.queryForList(LINKED_TARGETS + "ORDER BY md5(l.apt_seq), l.apt_seq\nLIMIT ?\n",
                String.class, retryFailed, limit);
    }

    public int countLinkedTargets(boolean retryFailed) {
        Integer count = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM (" + LINKED_TARGETS + ") targets",
                Integer.class, retryFailed);
        return count == null ? 0 : count;
    }

    /** 보정 표본: 캐시가 있고 저장 거래가 단지 1개에만 연결된 aptSeq와 그 단지(정답). aptSeq 순. */
    public List<CalibrationRow> findCalibrationSamples() {
        return jdbcTemplate.query("""
                        SELECT g.*, a.id AS correct_id, a.name AS correct_name, a.legal_dong_code AS correct_legal_dong_code,
                               a.latitude AS correct_latitude, a.longitude AS correct_longitude,
                               a.completion_year_month AS correct_completion_year_month
                        FROM apt_seq_geocode g
                        JOIN (
                            SELECT apt_seq, MIN(apartment_id) AS apartment_id
                            FROM apartment_transaction
                            WHERE apt_seq IN (SELECT apt_seq FROM apt_seq_geocode)
                            GROUP BY apt_seq
                            HAVING COUNT(DISTINCT apartment_id) = 1
                        ) linked ON linked.apt_seq = g.apt_seq
                        JOIN apartment a ON a.id = linked.apartment_id
                        ORDER BY g.apt_seq
                        """,
                (resultSet, rowNumber) -> new CalibrationRow(
                        CACHE_ROW_MAPPER.mapRow(resultSet, rowNumber),
                        resultSet.getLong("correct_id"),
                        resultSet.getString("correct_name"),
                        resultSet.getString("correct_legal_dong_code"),
                        resultSet.getDouble("correct_latitude"),
                        resultSet.getDouble("correct_longitude"),
                        resultSet.getString("correct_completion_year_month")
                )
        );
    }

    // ---------------------------------------------------------------------

    // 바인딩: includeManual, retryFailed
    private static final String PENDING_TARGETS = """
            WITH pending AS (
                SELECT payload ->> 'aptSeq' AS apt_seq, COUNT(*) AS gap_count
                FROM ingest_gap
                WHERE data_type = 'TRANSACTION'
                  AND status = 'PENDING'
                  AND payload ->> 'aptSeq' IS NOT NULL
                  AND char_length(payload ->> 'aptSeq') <= %d
                GROUP BY payload ->> 'aptSeq'
            )
            SELECT p.apt_seq
            FROM pending p
            LEFT JOIN apt_seq_geocode g ON g.apt_seq = p.apt_seq
            WHERE g.apt_seq IS NULL
               OR COALESCE((
                      SELECT MAX(s.id) FROM transaction_source_record s WHERE s.payload ->> 'aptSeq' = p.apt_seq
                  ), 0) > COALESCE(g.source_max_id, 0)
               OR (g.status = 'SKIPPED_NO_APARTMENT' AND EXISTS (
                      SELECT 1 FROM apartment a WHERE a.legal_dong_code = g.legal_dong_code AND (? OR a.source = 'KAPT')
                  ))
               OR (? AND g.status = 'FAILED')
            """.formatted(MAX_APT_SEQ_LENGTH);

    // 바인딩: retryFailed
    private static final String LINKED_TARGETS = """
            WITH linked AS (
                SELECT apt_seq
                FROM apartment_transaction
                WHERE apt_seq IS NOT NULL
                  AND char_length(apt_seq) <= %d
                GROUP BY apt_seq
                HAVING COUNT(DISTINCT apartment_id) = 1
            )
            SELECT l.apt_seq
            FROM linked l
            LEFT JOIN apt_seq_geocode g ON g.apt_seq = l.apt_seq
            WHERE NOT EXISTS (
                      SELECT 1 FROM ingest_gap i
                      WHERE i.data_type = 'TRANSACTION' AND i.status = 'PENDING' AND i.payload ->> 'aptSeq' = l.apt_seq
                  )
              AND EXISTS (SELECT 1 FROM transaction_source_record s WHERE s.payload ->> 'aptSeq' = l.apt_seq)
              AND (g.apt_seq IS NULL OR (? AND g.status = 'FAILED'))
            """.formatted(MAX_APT_SEQ_LENGTH);

    private static String truncate(String value, int max) {
        return value == null || value.length() <= max ? value : value.substring(0, max);
    }

    private static OffsetDateTime seoulTime(ResultSet resultSet, String column) throws SQLException {
        OffsetDateTime value = resultSet.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.atZoneSameInstant(SEOUL).toOffsetDateTime();
    }

    /** {@code apt_seq_geocode} 1행. */
    public record CacheRow(
            String aptSeq,
            AptSeqGeocodeStatus status,
            String addressKind,
            String legalDongCode,
            String legalDongName,
            String jibunAddress,
            Integer jibunCount,
            String roadAddress,
            Integer roadCount,
            int addressTotal,
            Double longitude,
            Double latitude,
            String kakaoAddress,
            String buildingName,
            Long sourceMaxId,
            String errorCode,
            int attemptCount,
            OffsetDateTime geocodedAt
    ) {
    }

    /** 캐시 쓰기 값. {@code attempt_count}·{@code geocoded_at}은 저장소가 정한다. */
    public record CacheWrite(
            String aptSeq,
            AptSeqGeocodeStatus status,
            String addressKind,
            String legalDongCode,
            String legalDongName,
            String jibunAddress,
            Integer jibunCount,
            String roadAddress,
            Integer roadCount,
            int addressTotal,
            Double longitude,
            Double latitude,
            String kakaoAddress,
            String buildingName,
            Long sourceMaxId,
            String errorCode
    ) {
    }

    public record PendingGapRow(String payloadJson, String reasonDetail) {
    }

    public record ApartmentRow(
            long id,
            String name,
            String address,
            String source,
            String legalDongCode,
            String dongName,
            String completionYearMonth,
            double latitude,
            double longitude
    ) {
    }

    /** 보정 표본 1개: 캐시 + 정답 단지(저장 거래가 연결된 유일한 단지). */
    public record CalibrationRow(
            CacheRow cache,
            long correctApartmentId,
            String correctName,
            String correctLegalDongCode,
            double correctLatitude,
            double correctLongitude,
            String correctCompletionYearMonth
    ) {
    }
}

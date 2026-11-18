package com.ssafy.ssabangpalbang.apartment.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

/**
 * 시군구 단위 실거래 자료 상태 조회(BE-005). 실거래·실거래 원장·결손만 읽는다. 원장 시각은 {@code TIMESTAMPTZ}다.
 */
@Repository
@RequiredArgsConstructor
public class TransactionDataStatusQueryRepository {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private final JdbcTemplate jdbcTemplate;

    /**
     * 그 시군구 단지의 해제되지 않은 실거래 최신 계약일. 상세 조회마다 불리므로 시군구 전체 거래를 모으지 않고 단지별 최신 1건만
     * {@code idx_transaction_recent(apartment_id, deal_date DESC)}로 읽는다.
     */
    public Optional<LocalDate> findLatestDealDate(String lawdCode) {
        LocalDate date = jdbcTemplate.queryForObject("""
                SELECT MAX(latest.deal_date)
                FROM apartment a
                CROSS JOIN LATERAL (
                    SELECT t.deal_date
                    FROM apartment_transaction t
                    WHERE t.apartment_id = a.id
                      AND t.is_canceled = false
                    ORDER BY t.deal_date DESC
                    LIMIT 1
                ) latest
                WHERE a.district_code = ?
                """, LocalDate.class, lawdCode);
        return Optional.ofNullable(date);
    }

    /** 그 시군구의 계약월별 마지막 성공·실패 종료 시각(계약월 오름차순). 실행 중·대기 원장은 보지 않는다. */
    public List<MonthOutcome> findMonthOutcomes(String lawdCode) {
        return jdbcTemplate.query("""
                SELECT deal_ym,
                       MAX(CASE WHEN status = 'DONE' THEN finished_at END) AS last_success_at,
                       MAX(CASE WHEN status = 'FAILED' THEN finished_at END) AS last_failure_at
                FROM transaction_ingest_task
                WHERE lawd_code = ?
                  AND status IN ('DONE', 'FAILED')
                GROUP BY deal_ym
                ORDER BY deal_ym
                """, (rs, rowNum) -> new MonthOutcome(
                        rs.getString("deal_ym"),
                        seoul(rs.getObject("last_success_at", OffsetDateTime.class)),
                        seoul(rs.getObject("last_failure_at", OffsetDateTime.class))
                ), lawdCode);
    }

    /**
     * 그 시군구의 {@code PENDING} 실거래 결손 수. 결손 재처리가 {@code task_id}를 바꾸므로 원장이 아니라 payload의
     * {@code sggCd}(국토부 원본 시군구 코드)로 거른다.
     */
    public long countPendingGaps(String lawdCode) {
        Long count = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM ingest_gap
                WHERE status = 'PENDING'
                  AND data_type = 'TRANSACTION'
                  AND TRIM(payload ->> 'sggCd') = ?
                """, Long.class, lawdCode);
        return count == null ? 0 : count;
    }

    private static OffsetDateTime seoul(OffsetDateTime value) {
        return value == null ? null : value.atZoneSameInstant(SEOUL).toOffsetDateTime();
    }

    /**
     * @param lastSuccessAt 그 계약월 {@code DONE} 원장의 마지막 종료 시각. 없으면 null
     * @param lastFailureAt 그 계약월 {@code FAILED} 원장의 마지막 종료 시각. 없으면 null
     */
    public record MonthOutcome(String dealYm, OffsetDateTime lastSuccessAt, OffsetDateTime lastFailureAt) {

        public boolean failedLast() {
            return lastFailureAt != null && (lastSuccessAt == null || lastFailureAt.isAfter(lastSuccessAt));
        }
    }
}

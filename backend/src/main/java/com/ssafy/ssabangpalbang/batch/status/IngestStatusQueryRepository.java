package com.ssafy.ssabangpalbang.batch.status;

import com.ssafy.ssabangpalbang.batch.ledger.ApartmentPartitionLedgerListener;
import com.ssafy.ssabangpalbang.batch.run.IngestJobNames;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 적재 수집 상태 조회(S15P31F104-163). 업무 원장·실거래·결손과, 최근 실행 정보만 Batch 메타({@code BATCH_*})에서 읽는다.
 *
 * <p>원장 시각은 {@code TIMESTAMPTZ}다. Batch 메타 시각은 {@code TIMESTAMP}(시간대 없음)이고 Spring Batch가 JVM 기본
 * 시간대로 기록하므로 같은 시간대로 해석한다(배치를 실행하는 인스턴스는 하나다, docs/BATCH_INGEST.md 12.1).
 */
@Repository
@RequiredArgsConstructor
public class IngestStatusQueryRepository {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private final JdbcTemplate jdbcTemplate;

    /** 해제되지 않은 실거래의 최신 계약일. */
    public Optional<LocalDate> findLatestDealDate() {
        LocalDate date = jdbcTemplate.queryForObject(
                "SELECT MAX(deal_date) FROM apartment_transaction WHERE is_canceled = false",
                LocalDate.class
        );
        return Optional.ofNullable(date);
    }

    /** {@code DONE} 실거래 원장의 최소·최대 계약월. 없으면 두 값 모두 null. */
    public CoveredRange findCoveredRange() {
        return jdbcTemplate.queryForObject(
                "SELECT MIN(deal_ym), MAX(deal_ym) FROM transaction_ingest_task WHERE status = 'DONE'",
                (rs, rowNum) -> new CoveredRange(rs.getString(1), rs.getString(2))
        );
    }

    /** 지역·계약월별 {@code DONE} 원장의 마지막 종료 시각. {@code lawdCode}가 null이면 전체. */
    public List<IngestStatusResponse.LawdMonthSuccess> findLastSuccessByLawdMonth(String lawdCode) {
        String select = """
                SELECT lawd_code, deal_ym, MAX(finished_at) AS finished_at
                FROM transaction_ingest_task
                WHERE status = 'DONE'
                """;
        String groupBy = " GROUP BY lawd_code, deal_ym ORDER BY lawd_code, deal_ym";
        if (lawdCode == null) {
            return jdbcTemplate.query(select + groupBy, (rs, rowNum) -> lawdMonthSuccess(rs));
        }
        return jdbcTemplate.query(select + " AND lawd_code = ?" + groupBy, (rs, rowNum) -> lawdMonthSuccess(rs), lawdCode);
    }

    /**
     * 적재 Job 실행에 쓰인 가장 큰 runKey. runKey({@code yyyyMMdd_NNN})는 문자열 순서가 생성 순서다. 실행 등록 순서로 고르면
     * 어제 runKey를 오늘 재시작했을 때 오늘 실행 결과가 가려져 runKey 기준으로 고른다(163 m7).
     */
    public Optional<String> findLatestRunKey() {
        List<String> runKeys = jdbcTemplate.queryForList("""
                SELECT MAX(p.PARAMETER_VALUE)
                FROM BATCH_JOB_EXECUTION e
                JOIN BATCH_JOB_INSTANCE i ON i.JOB_INSTANCE_ID = e.JOB_INSTANCE_ID
                JOIN BATCH_JOB_EXECUTION_PARAMS p ON p.JOB_EXECUTION_ID = e.JOB_EXECUTION_ID
                WHERE i.JOB_NAME IN (?, ?)
                  AND p.PARAMETER_NAME = ?
                  AND p.IDENTIFYING = 'Y'
                HAVING MAX(p.PARAMETER_VALUE) IS NOT NULL
                """, String.class,
                IngestJobNames.APARTMENT_SYNC, IngestJobNames.TRANSACTION_SYNC,
                ApartmentPartitionLedgerListener.RUN_KEY_PARAMETER);
        return runKeys.stream().findFirst();
    }

    /** 그 runKey의 적재 Job 실행(id 오름차순). */
    public List<RunExecution> findRunExecutions(String runKey) {
        return jdbcTemplate.query("""
                SELECT i.JOB_NAME, e.JOB_EXECUTION_ID, e.STATUS,
                       COALESCE(e.START_TIME, e.CREATE_TIME) AS STARTED_AT, e.END_TIME
                FROM BATCH_JOB_EXECUTION e
                JOIN BATCH_JOB_INSTANCE i ON i.JOB_INSTANCE_ID = e.JOB_INSTANCE_ID
                JOIN BATCH_JOB_EXECUTION_PARAMS p ON p.JOB_EXECUTION_ID = e.JOB_EXECUTION_ID
                WHERE i.JOB_NAME IN (?, ?)
                  AND p.PARAMETER_NAME = ?
                  AND p.PARAMETER_VALUE = ?
                  AND p.IDENTIFYING = 'Y'
                ORDER BY e.JOB_EXECUTION_ID
                """, (rs, rowNum) -> new RunExecution(
                        rs.getString("JOB_NAME"),
                        rs.getLong("JOB_EXECUTION_ID"),
                        rs.getString("STATUS"),
                        batchTime(rs.getObject("STARTED_AT", LocalDateTime.class)),
                        batchTime(rs.getObject("END_TIME", LocalDateTime.class))
                ),
                IngestJobNames.APARTMENT_SYNC, IngestJobNames.TRANSACTION_SYNC,
                ApartmentPartitionLedgerListener.RUN_KEY_PARAMETER, runKey);
    }

    /** 그 runKey의 {@code FAILED} 원장 수(아파트 + 실거래). */
    public int countFailedTasks(String runKey) {
        Integer count = jdbcTemplate.queryForObject("""
                SELECT (SELECT COUNT(*) FROM apartment_ingest_task WHERE run_key = ? AND status = 'FAILED')
                     + (SELECT COUNT(*) FROM transaction_ingest_task WHERE run_key = ? AND status = 'FAILED')
                """, Integer.class, runKey, runKey);
        return count == null ? 0 : count;
    }

    /** {@code PENDING} 결손 수(사유 코드 오름차순). */
    public Map<String, Long> countPendingGapsByReason() {
        Map<String, Long> counts = new LinkedHashMap<>();
        jdbcTemplate.query("""
                SELECT reason_code, COUNT(*) AS gap_count
                FROM ingest_gap
                WHERE status = 'PENDING'
                GROUP BY reason_code
                ORDER BY reason_code
                """, rs -> {
            counts.put(rs.getString("reason_code"), rs.getLong("gap_count"));
        });
        return counts;
    }

    private static IngestStatusResponse.LawdMonthSuccess lawdMonthSuccess(ResultSet rs) throws SQLException {
        OffsetDateTime finishedAt = rs.getObject("finished_at", OffsetDateTime.class);
        return new IngestStatusResponse.LawdMonthSuccess(
                rs.getString("lawd_code"),
                rs.getString("deal_ym"),
                finishedAt == null ? null : finishedAt.atZoneSameInstant(SEOUL).toOffsetDateTime()
        );
    }

    private static OffsetDateTime batchTime(LocalDateTime value) {
        return value == null ? null
                : value.atZone(ZoneId.systemDefault()).withZoneSameInstant(SEOUL).toOffsetDateTime();
    }

    public record CoveredRange(String fromYm, String toYm) {
    }

    /**
     * @param startedAt 시작 시각(시작 전이면 생성 시각)
     * @param endedAt   종료 시각. 실행 중이면 null
     */
    public record RunExecution(
            String jobName,
            long jobExecutionId,
            String status,
            OffsetDateTime startedAt,
            OffsetDateTime endedAt
    ) {
    }
}

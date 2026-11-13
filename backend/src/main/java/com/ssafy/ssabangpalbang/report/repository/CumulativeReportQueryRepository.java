package com.ssafy.ssabangpalbang.report.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * AI-011(S15P31F104-49) 같은 단지 누적 리포트의 원본 리포트를 읽는다.
 *
 * <p>리포트 상세(source_valid·상태 검사)와 같은 열람 기준을 쓴다: 생성 완료(DONE·COMPLETED·완료 시각 있음),
 * 스터디 삭제·취소 아님, 스터디·단지·임장 세션 일치. 열람 기준이 바뀌면 {@code ReportDetailQueryRepository}와 함께 고친다.
 * 늦게 다시 만든 옛 리포트가 최근 방문을 밀어내지 않도록 방문일(임장 시작) 기준 최근 {@value #RECENT_REPORT_LIMIT}개를 고른다.</p>
 */
@Repository
@RequiredArgsConstructor
public class CumulativeReportQueryRepository {

    public static final int RECENT_REPORT_LIMIT = 10;

    static final String SQL = """
            SELECT r.id AS report_id,
                   (fs.started_at AT TIME ZONE 'Asia/Seoul')::date AS visited_on,
                   r.completed_at,
                   CAST(r.result_json AS TEXT) AS result_json,
                   r.generation_json ->> 'mode' AS generation_mode
            FROM report r
            JOIN study s ON s.id = r.study_id
            JOIN field_session fs ON fs.id = r.field_session_id
            WHERE r.apartment_id = :apartmentId
              AND r.status = 'DONE'
              AND r.progress_stage = 'COMPLETED'
              AND r.completed_at IS NOT NULL
              AND r.result_json IS NOT NULL
              AND s.apartment_id = r.apartment_id
              AND fs.study_id = r.study_id
              AND s.deleted_at IS NULL
              AND s.canceled_at IS NULL
              AND s.status <> 'CANCELED'
            ORDER BY fs.started_at DESC, r.id DESC
            LIMIT :limit
            """;

    /** 다시 만들거나 처음 만드는 중이라 아직 누적본에 들어가지 않은 같은 단지 리포트(BE-014 갱신 중 표시). */
    static final String REFRESHING_SQL = """
            SELECT COUNT(*)
            FROM report r
            JOIN study s ON s.id = r.study_id
            JOIN field_session fs ON fs.id = r.field_session_id
            WHERE r.apartment_id = :apartmentId
              AND r.status IN ('PENDING', 'IN_PROGRESS')
              AND s.apartment_id = r.apartment_id
              AND fs.study_id = r.study_id
              AND s.deleted_at IS NULL
              AND s.canceled_at IS NULL
              AND s.status <> 'CANCELED'
            """;

    private final JdbcClient jdbcClient;

    public List<SourceRow> findRecentSources(Long apartmentId) {
        return jdbcClient.sql(SQL)
                .param("apartmentId", apartmentId)
                .param("limit", RECENT_REPORT_LIMIT)
                .query((rs, rowNum) -> new SourceRow(
                        rs.getLong("report_id"),
                        rs.getObject("visited_on", LocalDate.class),
                        toInstant(rs.getTimestamp("completed_at")),
                        rs.getString("result_json"),
                        rs.getString("generation_mode")
                ))
                .list();
    }

    public int countRefreshingSources(Long apartmentId) {
        Long count = jdbcClient.sql(REFRESHING_SQL)
                .param("apartmentId", apartmentId)
                .query(Long.class)
                .single();
        return count == null ? 0 : (int) Math.min(count, Integer.MAX_VALUE);
    }

    private static Instant toInstant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }

    /** @param completedAt 리포트 결과는 생성 완료 때만 바뀌고 그때마다 새로 찍히므로 원본 버전으로 쓴다(BE-014). */
    /**
     * @param generationMode {@code report.generation_json ->> 'mode'}(LLM / STATIC). 옛 리포트는 null
     */
    public record SourceRow(long reportId, LocalDate visitedOn, Instant completedAt, String resultJson,
                            String generationMode) {

        /** 생성 방식 기록이 없는 행(옛 리포트·테스트용). */
        public SourceRow(long reportId, LocalDate visitedOn, Instant completedAt, String resultJson) {
            this(reportId, visitedOn, completedAt, resultJson, null);
        }
    }
}

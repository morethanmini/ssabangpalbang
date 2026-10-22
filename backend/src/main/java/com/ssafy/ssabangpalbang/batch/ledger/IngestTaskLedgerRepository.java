package com.ssafy.ssabangpalbang.batch.ledger;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * 작업 원장({@code apartment_ingest_task}, {@code transaction_ingest_task}) JDBC 접근.
 * 상태 전이는 {@code PENDING → RUNNING → DONE | FAILED}.
 * 카운터는 마지막 실행 기준이라 시작할 때 0으로 되돌리고, Chunk 커밋과 같은 트랜잭션에서 누적한다.
 */
@Repository
@RequiredArgsConstructor
public class IngestTaskLedgerRepository {

    public static final int ERROR_MESSAGE_MAX_LENGTH = 1000;

    private final JdbcTemplate jdbcTemplate;

    public void createApartmentTaskIfAbsent(String runKey, String lawdCode) {
        jdbcTemplate.update("""
                INSERT INTO apartment_ingest_task (run_key, lawd_code, status)
                VALUES (?, ?, 'PENDING')
                ON CONFLICT (run_key, lawd_code) DO NOTHING
                """, runKey, lawdCode);
    }

    /**
     * 원장을 RUNNING으로 바꾸고 id를 돌려준다. PENDING이 아닌 행(이전 실행이 있던 행)이면 retry_count를 올린다.
     */
    public long startApartmentTask(String runKey, String lawdCode, Long jobExecutionId) {
        createApartmentTaskIfAbsent(runKey, lawdCode);
        Long id = jdbcTemplate.queryForObject("""
                UPDATE apartment_ingest_task
                SET status = 'RUNNING',
                    job_execution_id = ?,
                    fetched_count = 0,
                    inserted_count = 0,
                    updated_count = 0,
                    gap_count = 0,
                    retry_count = retry_count + CASE WHEN status = 'PENDING' THEN 0 ELSE 1 END,
                    started_at = now(),
                    finished_at = NULL,
                    last_error_code = NULL,
                    last_error_message = NULL,
                    updated_at = now()
                WHERE run_key = ? AND lawd_code = ?
                RETURNING id
                """, Long.class, jobExecutionId, runKey, lawdCode);
        if (id == null) {
            throw new IllegalStateException("작업 원장을 시작하지 못했습니다.");
        }
        return id;
    }

    public void addApartmentCounts(long taskId, int fetched, int inserted, int updated, int gap) {
        jdbcTemplate.update("""
                UPDATE apartment_ingest_task
                SET fetched_count = fetched_count + ?,
                    inserted_count = inserted_count + ?,
                    updated_count = updated_count + ?,
                    gap_count = gap_count + ?,
                    updated_at = now()
                WHERE id = ?
                """, fetched, inserted, updated, gap, taskId);
    }

    public Optional<ApartmentTaskCounts> finishApartmentTask(
            String runKey,
            String lawdCode,
            boolean success,
            String errorCode,
            String errorMessage
    ) {
        List<ApartmentTaskCounts> rows = jdbcTemplate.query("""
                        UPDATE apartment_ingest_task
                        SET status = ?,
                            finished_at = now(),
                            last_error_code = ?,
                            last_error_message = ?,
                            updated_at = now()
                        WHERE run_key = ? AND lawd_code = ?
                        RETURNING id, fetched_count, inserted_count, updated_count, gap_count
                        """,
                (resultSet, rowNumber) -> new ApartmentTaskCounts(
                        resultSet.getLong("id"),
                        resultSet.getInt("fetched_count"),
                        resultSet.getInt("inserted_count"),
                        resultSet.getInt("updated_count"),
                        resultSet.getInt("gap_count")
                ),
                success ? "DONE" : "FAILED",
                success ? null : errorCode,
                success ? null : truncate(errorMessage),
                runKey,
                lawdCode
        );
        return rows.stream().findFirst();
    }

    static String truncate(String message) {
        if (message == null || message.length() <= ERROR_MESSAGE_MAX_LENGTH) {
            return message;
        }
        return message.substring(0, ERROR_MESSAGE_MAX_LENGTH);
    }

    public record ApartmentTaskCounts(long id, int fetched, int inserted, int updated, int gap) {
    }
}

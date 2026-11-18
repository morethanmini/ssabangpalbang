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

    public void createTransactionTaskIfAbsent(String runKey, String lawdCode, String dealYm) {
        jdbcTemplate.update("""
                INSERT INTO transaction_ingest_task (run_key, lawd_code, deal_ym, status)
                VALUES (?, ?, ?, 'PENDING')
                ON CONFLICT (run_key, lawd_code, deal_ym) DO NOTHING
                """, runKey, lawdCode, dealYm);
    }

    /**
     * 실거래 원장을 RUNNING으로 바꾸고 id를 돌려준다. 카운터·page_count는 0으로 되돌린다(마지막 실행 기준).
     * PENDING이 아닌 행(이전 실행이 있던 행)이면 retry_count를 올린다.
     */
    public long startTransactionTask(String runKey, String lawdCode, String dealYm, Long jobExecutionId) {
        createTransactionTaskIfAbsent(runKey, lawdCode, dealYm);
        Long id = jdbcTemplate.queryForObject("""
                UPDATE transaction_ingest_task
                SET status = 'RUNNING',
                    job_execution_id = ?,
                    fetched_count = 0,
                    matched_count = 0,
                    inserted_count = 0,
                    updated_count = 0,
                    gap_count = 0,
                    excluded_count = 0,
                    page_count = 0,
                    retry_count = retry_count + CASE WHEN status = 'PENDING' THEN 0 ELSE 1 END,
                    started_at = now(),
                    finished_at = NULL,
                    last_error_code = NULL,
                    last_error_message = NULL,
                    updated_at = now()
                WHERE run_key = ? AND lawd_code = ? AND deal_ym = ?
                RETURNING id
                """, Long.class, jobExecutionId, runKey, lawdCode, dealYm);
        if (id == null) {
            throw new IllegalStateException("실거래 작업 원장을 시작하지 못했습니다.");
        }
        return id;
    }

    /** Chunk 커밋과 같은 트랜잭션에서 호출한다. 제외 건수는 0이다. */
    public void addTransactionCounts(long taskId, int fetched, int matched, int inserted, int updated, int gap) {
        addTransactionCounts(taskId, fetched, matched, inserted, updated, gap, 0);
    }

    /**
     * Chunk 커밋과 같은 트랜잭션에서 호출한다. {@code fetched = matched + gap + excluded}(S15P31F104-207).
     *
     * @param excluded 제외 규칙으로 저장·결손 없이 센 거래 수
     */
    public void addTransactionCounts(
            long taskId,
            int fetched,
            int matched,
            int inserted,
            int updated,
            int gap,
            int excluded
    ) {
        jdbcTemplate.update("""
                UPDATE transaction_ingest_task
                SET fetched_count = fetched_count + ?,
                    matched_count = matched_count + ?,
                    inserted_count = inserted_count + ?,
                    updated_count = updated_count + ?,
                    gap_count = gap_count + ?,
                    excluded_count = excluded_count + ?,
                    updated_at = now()
                WHERE id = ?
                """, fetched, matched, inserted, updated, gap, excluded, taskId);
    }

    /**
     * @param pageCount 호출한 API 페이지 수. null이면(조회 전 실패 등) 기존 값을 유지한다
     */
    public Optional<TransactionTaskCounts> finishTransactionTask(
            String runKey,
            String lawdCode,
            String dealYm,
            boolean success,
            Integer pageCount,
            String errorCode,
            String errorMessage
    ) {
        List<TransactionTaskCounts> rows = jdbcTemplate.query("""
                        UPDATE transaction_ingest_task
                        SET status = ?,
                            page_count = COALESCE(CAST(? AS INTEGER), page_count),
                            finished_at = now(),
                            last_error_code = ?,
                            last_error_message = ?,
                            updated_at = now()
                        WHERE run_key = ? AND lawd_code = ? AND deal_ym = ?
                        RETURNING id, fetched_count, matched_count, inserted_count, updated_count,
                                  gap_count, page_count, excluded_count
                        """,
                (resultSet, rowNumber) -> new TransactionTaskCounts(
                        resultSet.getLong("id"),
                        resultSet.getInt("fetched_count"),
                        resultSet.getInt("matched_count"),
                        resultSet.getInt("inserted_count"),
                        resultSet.getInt("updated_count"),
                        resultSet.getInt("gap_count"),
                        resultSet.getInt("page_count"),
                        resultSet.getInt("excluded_count")
                ),
                success ? "DONE" : "FAILED",
                pageCount,
                success ? null : errorCode,
                success ? null : truncate(errorMessage),
                runKey,
                lawdCode,
                dealYm
        );
        return rows.stream().findFirst();
    }

    /**
     * runKey의 {@code RUNNING} 원장(아파트·실거래 모두)을 {@code FAILED}로 바꾼다. 서버 중단으로 남은 행을 기동 시
     * 정리할 때 쓴다(S15P31F104-162). 카운터·{@code retry_count}는 그대로 두고, 재시작하면 리스너 규칙대로
     * {@code retry_count+1}, 카운터 0부터 다시 센다. {@code DONE}·{@code FAILED}·{@code PENDING} 행은 바꾸지 않는다.
     *
     * @return 바꾼 행 수(두 원장 합)
     */
    public int failRunningTasks(String runKey, String errorCode, String errorMessage) {
        String message = truncate(errorMessage);
        int apartment = jdbcTemplate.update("""
                UPDATE apartment_ingest_task
                SET status = 'FAILED',
                    finished_at = now(),
                    last_error_code = ?,
                    last_error_message = ?,
                    updated_at = now()
                WHERE run_key = ? AND status = 'RUNNING'
                """, errorCode, message, runKey);
        int transaction = jdbcTemplate.update("""
                UPDATE transaction_ingest_task
                SET status = 'FAILED',
                    finished_at = now(),
                    last_error_code = ?,
                    last_error_message = ?,
                    updated_at = now()
                WHERE run_key = ? AND status = 'RUNNING'
                """, errorCode, message, runKey);
        return apartment + transaction;
    }

    static String truncate(String message) {
        if (message == null || message.length() <= ERROR_MESSAGE_MAX_LENGTH) {
            return message;
        }
        return message.substring(0, ERROR_MESSAGE_MAX_LENGTH);
    }

    public record ApartmentTaskCounts(long id, int fetched, int inserted, int updated, int gap) {
    }

    /** @param excluded 제외 규칙으로 센 거래 수(S15P31F104-207). {@code fetched = matched + gap + excluded} */
    public record TransactionTaskCounts(
            long id,
            int fetched,
            int matched,
            int inserted,
            int updated,
            int gap,
            int pageCount,
            int excluded
    ) {

        public TransactionTaskCounts(long id, int fetched, int matched, int inserted, int updated, int gap, int pageCount) {
            this(id, fetched, matched, inserted, updated, gap, pageCount, 0);
        }
    }
}

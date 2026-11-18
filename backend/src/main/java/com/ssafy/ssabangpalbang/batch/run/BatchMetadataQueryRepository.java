package com.ssafy.ssabangpalbang.batch.run;

import com.ssafy.ssabangpalbang.batch.ledger.ApartmentPartitionLedgerListener;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * Spring Batch 메타({@code BATCH_*}, V39, 기본 접두사) 조회.
 *
 * <p>{@code transactionSyncJob}은 identifying 파라미터가 {@code runKey}·{@code fromYm}·{@code toYm}이라 runKey만으로는
 * {@code JobExplorer.getJobInstance(jobName, parameters)}를 쓸 수 없다. 실행 파라미터 테이블에서 runKey로 찾는다.
 */
@Repository
@RequiredArgsConstructor
public class BatchMetadataQueryRepository {

    private final JdbcTemplate jdbcTemplate;

    /** identifying 파라미터 {@code runKey}가 같은 JobInstance id(오름차순). */
    public List<Long> findJobInstanceIdsByRunKey(String jobName, String runKey) {
        return jdbcTemplate.queryForList("""
                SELECT DISTINCT i.JOB_INSTANCE_ID
                FROM BATCH_JOB_INSTANCE i
                JOIN BATCH_JOB_EXECUTION e ON e.JOB_INSTANCE_ID = i.JOB_INSTANCE_ID
                JOIN BATCH_JOB_EXECUTION_PARAMS p ON p.JOB_EXECUTION_ID = e.JOB_EXECUTION_ID
                WHERE i.JOB_NAME = ?
                  AND p.PARAMETER_NAME = ?
                  AND p.PARAMETER_VALUE = ?
                  AND p.IDENTIFYING = 'Y'
                ORDER BY i.JOB_INSTANCE_ID
                """, Long.class, jobName, ApartmentPartitionLedgerListener.RUN_KEY_PARAMETER, runKey);
    }
}

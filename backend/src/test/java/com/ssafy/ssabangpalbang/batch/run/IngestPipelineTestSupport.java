package com.ssafy.ssabangpalbang.batch.run;

import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Duration;
import java.util.List;

/**
 * 163 파이프라인·runKey·상태 테스트 공용 도구. Batch 메타를 지워 runKey 번호가 테스트마다 001부터 시작하게 한다.
 */
final class IngestPipelineTestSupport {

    private static final Duration AWAIT_TIMEOUT = Duration.ofSeconds(60);

    private IngestPipelineTestSupport() {
    }

    /** 지정한 Job 이름의 Batch 메타(실행·Step·컨텍스트·파라미터·인스턴스)를 지운다. */
    static void deleteBatchMetadata(JdbcTemplate jdbcTemplate, List<String> jobNames) {
        for (String jobName : jobNames) {
            String executionIds = """
                    SELECT e.JOB_EXECUTION_ID FROM BATCH_JOB_EXECUTION e
                    JOIN BATCH_JOB_INSTANCE i ON i.JOB_INSTANCE_ID = e.JOB_INSTANCE_ID
                    WHERE i.JOB_NAME = ?
                    """;
            String stepIds = "SELECT STEP_EXECUTION_ID FROM BATCH_STEP_EXECUTION WHERE JOB_EXECUTION_ID IN ("
                    + executionIds + ")";
            jdbcTemplate.update("DELETE FROM BATCH_STEP_EXECUTION_CONTEXT WHERE STEP_EXECUTION_ID IN (" + stepIds + ")",
                    jobName);
            jdbcTemplate.update("DELETE FROM BATCH_STEP_EXECUTION WHERE JOB_EXECUTION_ID IN (" + executionIds + ")",
                    jobName);
            jdbcTemplate.update("DELETE FROM BATCH_JOB_EXECUTION_CONTEXT WHERE JOB_EXECUTION_ID IN (" + executionIds + ")",
                    jobName);
            jdbcTemplate.update("DELETE FROM BATCH_JOB_EXECUTION_PARAMS WHERE JOB_EXECUTION_ID IN (" + executionIds + ")",
                    jobName);
            jdbcTemplate.update("""
                    DELETE FROM BATCH_JOB_EXECUTION WHERE JOB_INSTANCE_ID IN (
                        SELECT JOB_INSTANCE_ID FROM BATCH_JOB_INSTANCE WHERE JOB_NAME = ?
                    )
                    """, jobName);
            jdbcTemplate.update("DELETE FROM BATCH_JOB_INSTANCE WHERE JOB_NAME = ?", jobName);
        }
    }

    /** 파이프라인(두 Job 사이 대기 포함)이 끝날 때까지 기다린다. */
    static void awaitPipelineIdle(IngestJobRunner jobRunner) throws InterruptedException {
        long deadline = System.nanoTime() + AWAIT_TIMEOUT.toNanos();
        while (jobRunner.isPipelineActive()) {
            if (System.nanoTime() > deadline) {
                throw new AssertionError("파이프라인이 제한 시간 안에 끝나지 않았습니다.");
            }
            Thread.sleep(50);
        }
    }

    /** 그 Job·runKey의 JobExecution id(오름차순). */
    static List<Long> executionIds(JdbcTemplate jdbcTemplate, String jobName, String runKey) {
        return jdbcTemplate.queryForList("""
                SELECT DISTINCT e.JOB_EXECUTION_ID
                FROM BATCH_JOB_EXECUTION e
                JOIN BATCH_JOB_INSTANCE i ON i.JOB_INSTANCE_ID = e.JOB_INSTANCE_ID
                JOIN BATCH_JOB_EXECUTION_PARAMS p ON p.JOB_EXECUTION_ID = e.JOB_EXECUTION_ID
                WHERE i.JOB_NAME = ? AND p.PARAMETER_NAME = 'runKey' AND p.PARAMETER_VALUE = ?
                ORDER BY e.JOB_EXECUTION_ID
                """, Long.class, jobName, runKey);
    }

    /** 그 Job 이름의 전체 실행 수. */
    static int executionCount(JdbcTemplate jdbcTemplate, String jobName) {
        Integer count = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM BATCH_JOB_EXECUTION e
                JOIN BATCH_JOB_INSTANCE i ON i.JOB_INSTANCE_ID = e.JOB_INSTANCE_ID
                WHERE i.JOB_NAME = ?
                """, Integer.class, jobName);
        return count == null ? 0 : count;
    }
}

package com.ssafy.ssabangpalbang.batch.transaction;

import com.ssafy.ssabangpalbang.batch.BatchIngestProperties;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.JobParametersInvalidException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * S15P31F104-160: Job이 등록되지만 기동만으로는 실행되지 않고, 설정 기본값과 파라미터 검증이 스펙과 같은지 확인한다.
 */
@SpringBootTest
@ActiveProfiles("test")
class TransactionSyncJobStartupTest {

    @Autowired
    @Qualifier(TransactionSyncJobConfig.JOB_NAME)
    private Job transactionSyncJob;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private BatchIngestProperties properties;

    @Test
    void 기동만으로는_Job을_실행하지_않는다() {
        assertThat(transactionSyncJob.getName()).isEqualTo("transactionSyncJob");
        Integer executions = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM batch_job_execution",
                Integer.class
        );
        assertThat(executions).isZero();
    }

    @Test
    void 설정_기본값은_chunk_1000_재시도_3회_최대_240개월이다() {
        BatchIngestProperties.Transaction transaction = properties.getTransaction();
        assertThat(transaction.getChunkSize()).isEqualTo(1000);
        assertThat(transaction.getRetryLimit()).isEqualTo(3);
        assertThat(transaction.getRetryBackoffMs()).isEqualTo(1000);
        assertThat(transaction.getMaxMonths()).isEqualTo(240);
    }

    @Test
    void fromYm이_toYm보다_늦으면_Job_파라미터_검증에서_거부한다() {
        assertThatThrownBy(() -> transactionSyncJob.getJobParametersValidator().validate(
                new JobParametersBuilder()
                        .addString("runKey", "20261020_001")
                        .addString("fromYm", "202610")
                        .addString("toYm", "202601")
                        .toJobParameters()
        )).isInstanceOf(JobParametersInvalidException.class);
    }
}

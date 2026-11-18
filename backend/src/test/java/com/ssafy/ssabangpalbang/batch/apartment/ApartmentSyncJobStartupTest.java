package com.ssafy.ssabangpalbang.batch.apartment;

import com.ssafy.ssabangpalbang.batch.BatchIngestProperties;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobParameters;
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
 * S15P31F104-158: Job이 등록되지만 기동만으로는 실행되지 않고, 설정 기본값이 스펙과 같은지 확인한다.
 */
@SpringBootTest
@ActiveProfiles("test")
class ApartmentSyncJobStartupTest {

    @Autowired
    @Qualifier(ApartmentSyncJobConfig.JOB_NAME)
    private Job apartmentSyncJob;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private BatchIngestProperties properties;

    @Test
    void 기동만으로는_Job을_실행하지_않는다() {
        assertThat(apartmentSyncJob.getName()).isEqualTo("apartmentSyncJob");
        Integer executions = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM batch_job_execution",
                Integer.class
        );
        assertThat(executions).isZero();
    }

    @Test
    void 설정_기본값은_서울_25개_구_chunk_1000_재시도_3회다() {
        assertThat(properties.getLawdCodes())
                .hasSize(25)
                .doesNotHaveDuplicates()
                .allMatch(code -> code.matches("11\\d{3}"))
                .contains("11680", "11650");
        assertThat(properties.getApartment().getChunkSize()).isEqualTo(1000);
        assertThat(properties.getApartment().getRetryLimit()).isEqualTo(3);
    }

    @Test
    void runKey가_없거나_형식이_다르면_Job_파라미터_검증에서_거부한다() {
        assertThatThrownBy(() -> apartmentSyncJob.getJobParametersValidator().validate(new JobParameters()))
                .isInstanceOf(JobParametersInvalidException.class);
        assertThatThrownBy(() -> apartmentSyncJob.getJobParametersValidator().validate(
                new JobParametersBuilder().addString("runKey", "2026-10-20").toJobParameters()
        )).isInstanceOf(JobParametersInvalidException.class);
    }
}

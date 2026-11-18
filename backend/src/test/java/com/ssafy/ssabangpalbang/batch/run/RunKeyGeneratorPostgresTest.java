package com.ssafy.ssabangpalbang.batch.run;

import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.ExitStatus;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * S15P31F104-163 runKey 생성을 실제 PostgreSQL(Flyway V39까지)에서 검증한다. 두 원장과 Batch 메타
 * ({@code BATCH_JOB_EXECUTION_PARAMS})에서 그날 최대 번호 + 1을 고른다. Batch 메타 행은 적재 Job이 아닌 이름으로
 * {@link JobRepository}에 직접 만들어 다른 검사와 섞이지 않게 한다.
 */
@Tag("postgres")
@SpringBootTest(properties = {
        "spring.kafka.listener.auto-startup=false",
        "management.health.redis.enabled=false",
        "spring.batch.jdbc.initialize-schema=never"
})
@ActiveProfiles("test")
@Testcontainers
class RunKeyGeneratorPostgresTest {

    private static final LocalDate OCT_22 = LocalDate.of(2026, 10, 22);
    private static final String PROBE_JOB = "runKeyGeneratorProbeJob";

    @Container
    static final PostgreSQLContainer<?> POSTGRES = Be033PostgresContainerFactory.create();

    @DynamicPropertySource
    static void registerDynamicProperties(DynamicPropertyRegistry registry) {
        IngestRunTestSupport.registerPostgres(registry, POSTGRES);
    }

    @Autowired
    private RunKeyGenerator runKeyGenerator;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private JobRepository jobRepository;

    @AfterEach
    void cleanup() {
        IngestRunTestSupport.cleanup(jdbcTemplate);
        IngestPipelineTestSupport.deleteBatchMetadata(jdbcTemplate, List.of(PROBE_JOB));
    }

    @Test
    void 그날_runKey가_없으면_001이다() {
        assertThat(runKeyGenerator.next(OCT_22)).isEqualTo("20261022_001");
    }

    @Test
    void 두_원장_중_큰_번호_다음을_고른다() {
        apartmentTask("20261022_001");
        transactionTask("20261022_003");

        assertThat(runKeyGenerator.next(OCT_22)).isEqualTo("20261022_004");
    }

    @Test
    void 원장이_없어도_Batch_메타의_runKey를_센다() throws Exception {
        transactionTask("20261022_002");
        probeExecution("20261022_007");

        assertThat(runKeyGenerator.next(OCT_22)).isEqualTo("20261022_008");
    }

    @Test
    void 다른_날짜와_형식이_다른_값은_세지_않는다() throws Exception {
        apartmentTask("20261021_050");
        transactionTask("20261023_060");
        probeExecution("20261022_abc");
        probeExecution("20261022X070");

        assertThat(runKeyGenerator.next(OCT_22)).isEqualTo("20261022_001");
    }

    @Test
    void 그날_999번을_쓰면_더_만들지_않는다() {
        apartmentTask("20261022_999");

        assertThatThrownBy(() -> runKeyGenerator.next(OCT_22))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("999");
    }

    @Test
    void 날짜는_Asia_Seoul_기준이다() {
        // 2026-10-21T15:30Z = 2026-10-22 00:30 KST
        Clock clock = Clock.fixed(Instant.parse("2026-10-21T15:30:00Z"), ZoneOffset.UTC);
        RunKeyGenerator generator = new RunKeyGenerator(jdbcTemplate, clock);
        transactionTask("20261022_001");

        assertThat(generator.next()).isEqualTo("20261022_002");
    }

    private void apartmentTask(String runKey) {
        jdbcTemplate.update(
                "INSERT INTO apartment_ingest_task (run_key, lawd_code, status) VALUES (?, '11680', 'DONE')", runKey);
    }

    private void transactionTask(String runKey) {
        jdbcTemplate.update("""
                INSERT INTO transaction_ingest_task (run_key, lawd_code, deal_ym, status)
                VALUES (?, '11680', '202609', 'DONE')
                """, runKey);
    }

    /** 적재 Job이 아닌 이름으로 Batch 메타에 runKey 파라미터만 남긴다(실행하지 않고 COMPLETED로 닫는다). */
    private void probeExecution(String runKey) throws Exception {
        JobExecution execution = jobRepository.createJobExecution(PROBE_JOB, new JobParametersBuilder()
                .addString("runKey", runKey)
                .toJobParameters());
        execution.setStatus(BatchStatus.COMPLETED);
        execution.setExitStatus(ExitStatus.COMPLETED);
        execution.setStartTime(LocalDateTime.now());
        execution.setEndTime(LocalDateTime.now());
        jobRepository.update(execution);
    }
}

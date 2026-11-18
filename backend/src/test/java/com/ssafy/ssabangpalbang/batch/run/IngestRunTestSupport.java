package com.ssafy.ssabangpalbang.batch.run;

import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptTradeItem;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.explore.JobExplorer;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.containers.PostgreSQLContainer;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * 162 재시작 테스트 공용 도구. 거래 값은 모두 가짜다(실제 공공데이터 API 응답이 아니다).
 * 매칭 대상 아파트: {@code T162-%04d}, 주소 {@code 서울특별시 강남구 백육십이로 N}.
 */
final class IngestRunTestSupport {

    static final String GANGNAM = "11680";
    static final String SEOCHO = "11650";
    static final String PREFIX = "T162-";
    private static final Duration AWAIT_TIMEOUT = Duration.ofSeconds(60);

    private IngestRunTestSupport() {
    }

    static void registerPostgres(DynamicPropertyRegistry registry, PostgreSQLContainer<?> postgres) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.flyway.locations", () -> "classpath:db/migration");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.data.redis.host", () -> "127.0.0.1");
        registry.add("spring.data.redis.port", () -> 6379);
        registry.add("spring.kafka.bootstrap-servers", () -> "127.0.0.1:9092");
    }

    static List<Long> seedApartments(JdbcTemplate jdbcTemplate, int count) {
        List<Long> ids = new ArrayList<>();
        for (int number = 1; number <= count; number++) {
            ids.add(jdbcTemplate.queryForObject("""
                    INSERT INTO apartment (
                        complex_code, name, address, district_code, dong_name, legal_dong_code, longitude, latitude
                    ) VALUES (?, ?, ?, '11680', '역삼동', '1168010100', 127.03, 37.50)
                    RETURNING id
                    """, Long.class,
                    PREFIX + "%04d".formatted(number), "백육십이단지" + number, "서울특별시 강남구 백육십이로 " + number
            ));
        }
        return ids;
    }

    static void cleanup(JdbcTemplate jdbcTemplate) {
        jdbcTemplate.update("DELETE FROM ingest_gap");
        jdbcTemplate.update("DELETE FROM transaction_ingest_task");
        jdbcTemplate.update("DELETE FROM apartment_ingest_task");
        jdbcTemplate.update("DELETE FROM apartment_match_rule");
        jdbcTemplate.update("DELETE FROM apartment_transaction WHERE apt_seq LIKE 'T162-%'");
        jdbcTemplate.update("DELETE FROM apartment WHERE complex_code LIKE 'T162-%'");
    }

    /** 아파트 {@code number}(1부터)에 매칭되는 강남구 거래. */
    static AptTradeItem matchedTrade(int number, String dealMonth, int floor) {
        return trade(PREFIX + number, "백육십이단지" + number, dealMonth, "백육십이로", "%05d".formatted(number), floor);
    }

    /** K-apt 미등록 가정(매칭 실패) 강남구 거래. */
    static AptTradeItem unmatchedTrade(int number, String dealMonth) {
        return trade(PREFIX + "U" + number, "미등록" + number + "호", dealMonth, "없는길", "%05d".formatted(number), 12);
    }

    /** {@code count}건: i번째는 아파트 {@code i % 231 + 1}, 층 {@code i / 231 + 1}(dedup_key가 모두 다르다). */
    static List<AptTradeItem> matchedTrades(int count, String dealMonth) {
        List<AptTradeItem> trades = new ArrayList<>();
        for (int index = 0; index < count; index++) {
            trades.add(matchedTrade(index % 231 + 1, dealMonth, index / 231 + 1));
        }
        return trades;
    }

    private static AptTradeItem trade(
            String aptSeq,
            String aptName,
            String dealMonth,
            String roadName,
            String roadMainNumber,
            int floor
    ) {
        return new AptTradeItem(
                aptName, aptSeq, "2026", dealMonth, "15", "285,000", "84.9612", Integer.toString(floor),
                null, roadName, roadMainNumber, "00000", GANGNAM, "10100", "101", null, "역삼동"
        );
    }

    /** 비동기로 시작한 실행이 끝날 때까지 기다린다. */
    static JobExecution awaitFinished(JobExplorer jobExplorer, long jobExecutionId) throws InterruptedException {
        long deadline = System.nanoTime() + AWAIT_TIMEOUT.toNanos();
        while (true) {
            JobExecution execution = jobExplorer.getJobExecution(jobExecutionId);
            if (execution != null && !execution.isRunning()) {
                return execution;
            }
            if (System.nanoTime() > deadline) {
                throw new AssertionError("Job 실행이 제한 시간 안에 끝나지 않았습니다: " + jobExecutionId);
            }
            Thread.sleep(50);
        }
    }

    static int executionCount(JdbcTemplate jdbcTemplate, String jobName, String runKey) {
        return jdbcTemplate.queryForObject("""
                SELECT COUNT(DISTINCT e.job_execution_id)
                FROM batch_job_execution e
                JOIN batch_job_instance i ON i.job_instance_id = e.job_instance_id
                JOIN batch_job_execution_params p ON p.job_execution_id = e.job_execution_id
                WHERE i.job_name = ? AND p.parameter_name = 'runKey' AND p.parameter_value = ?
                """, Integer.class, jobName, runKey);
    }
}

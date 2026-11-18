package com.ssafy.ssabangpalbang.aiexecution;

import com.ssafy.ssabangpalbang.aiexecution.AiExecutionAdminQueryService.Filter;
import com.ssafy.ssabangpalbang.aiexecution.dto.AiExecutionAdminResponses.Detail;
import com.ssafy.ssabangpalbang.aiexecution.dto.AiExecutionAdminResponses.RunPage;
import com.ssafy.ssabangpalbang.aiexecution.dto.AiExecutionAdminResponses.Summary;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.images.builder.ImageFromDockerfile;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * ADMIN-002 B1 — 관리자 AI 실행 조회를 실제 PostgreSQL에서 검증한다. 기록 기반(A0) 테이블에 직접 행을 넣는다.
 * 시나리오: A(리포트 성공·AI 채택·3초), B(체크리스트 실패·폴백·재시도·1초), C(체크리스트 진행 중·방금),
 * D(리포트 진행 중·3시간 전 갱신 = INCOMPLETE).
 */
@Tag("postgres")
@DataJpaTest
@Import({AiExecutionAdminQueryService.class, AiExecutionQueryService.class, AiExecutionConfiguration.class})
@ActiveProfiles("test")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class AiExecutionAdminQueryPostgresTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = buildContainer();

    private static PostgreSQLContainer<?> buildContainer() {
        ImageFromDockerfile image = new ImageFromDockerfile(
                "ssabangpalbang-postgres-test", false)
                .withDockerfile(Path.of("..", "infra", "postgres", "Dockerfile"));
        return new PostgreSQLContainer<>(
                DockerImageName.parse(image.get()).asCompatibleSubstituteFor("postgres"))
                .withDatabaseName("ssabangpalbang_test")
                .withUsername("test")
                .withPassword("test");
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.flyway.locations", () -> "classpath:db/migration");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
    }

    private static final Filter ALL = new Filter(null, null, null, null, null, null);

    @Autowired
    AiExecutionAdminQueryService service;
    @Autowired
    JdbcClient jdbc;

    long runA;
    long runB;
    long runC;
    long runD;

    @BeforeEach
    void seed() {
        clean();
        runA = run("a", "REPORT", "SUCCEEDED", "NONE", true, true, null, 1,
                "2026-10-26T10:00:00+09:00", "2026-10-26T10:00:01+09:00", "2026-10-26T10:00:04+09:00",
                "2026-10-26T10:00:04+09:00", 901L);
        attempt(runA, 1, "SUCCEEDED", "m1", 100L, 50L, "0.5");
        runB = run("b", "CHECKLIST", "FAILED", "HARDCODED", true, false, "AI_TIMEOUT", 2,
                "2026-10-26T11:00:00+09:00", "2026-10-26T11:00:00+09:00", "2026-10-26T11:00:01+09:00",
                "2026-10-26T11:00:01+09:00", null);
        attempt(runB, 1, "FAILED", "m1", null, null, null);
        attempt(runB, 2, "FAILED", null, null, null, null);
        runC = run("c", "CHECKLIST", "IN_PROGRESS", null, null, null, null, 1,
                "2026-10-26T12:00:00+09:00", "2026-10-26T12:00:00+09:00", null, null, null);
        runD = run("d", "REPORT", "IN_PROGRESS", null, null, null, null, 1,
                "2026-10-26T09:00:00+09:00", "2026-10-26T09:00:00+09:00", null,
                OffsetDateTime.now().minusHours(3).toString(), 902L);
        // C는 방금 갱신된 열린 실행이다.
        jdbc.sql("UPDATE ai_execution_run SET updated_at = now() WHERE id = :id").param("id", runC).update();
    }

    @AfterEach
    void clean() {
        jdbc.sql("DELETE FROM ai_execution_event").update();
        jdbc.sql("DELETE FROM ai_execution_attempt").update();
        jdbc.sql("DELETE FROM ai_execution_run").update();
    }

    private long run(String key, String feature, String status, String tier, Boolean aiCalled,
                     Boolean adopted, String reason, int attempts, String requested, String started,
                     String finished, String updated, Long reportId) {
        return jdbc.sql("""
                INSERT INTO ai_execution_run (run_key, feature_type, trigger_type, study_id, field_session_id,
                    member_id, report_id, status, ai_called, result_adopted, fallback_tier, first_reason_code,
                    final_reason_code, attempt_count, requested_at, started_at, finished_at, updated_at)
                VALUES (:key, :feature, 'USER_REQUEST', 1, 2, 77, :reportId, :status, :aiCalled, :adopted,
                    :tier, :reason, :reason, :attempts, CAST(:requested AS timestamptz),
                    CAST(:started AS timestamptz), CAST(:finished AS timestamptz),
                    COALESCE(CAST(:updated AS timestamptz), now()))
                RETURNING id""")
                .param("key", key).param("feature", feature).param("status", status).param("tier", tier)
                .param("aiCalled", aiCalled).param("adopted", adopted).param("reason", reason)
                .param("attempts", attempts).param("requested", requested).param("started", started)
                .param("finished", finished).param("updated", updated).param("reportId", reportId)
                .query(Long.class).single();
    }

    private void attempt(long runId, int no, String status, String model, Long in, Long out, String cost) {
        jdbc.sql("""
                INSERT INTO ai_execution_attempt (run_id, attempt_no, attempt_kind, status, model_name,
                    input_tokens, output_tokens, cost_amount)
                VALUES (:run, :no, :kind, :status, :model, :in, :out, CAST(:cost AS numeric))""")
                .param("run", runId).param("no", no).param("kind", no == 1 ? "FIRST" : "RETRY")
                .param("status", status).param("model", model).param("in", in).param("out", out)
                .param("cost", cost).update();
    }

    @Test
    void 목록은_최신순이며_커서로_이어_조회한다() {
        RunPage first = service.list(ALL, null, 3);
        assertThat(first.content()).extracting(r -> r.runId()).containsExactly(runD, runC, runB);
        assertThat(first.hasNext()).isTrue();
        assertThat(first.nextCursor()).isEqualTo(runB);

        RunPage second = service.list(ALL, first.nextCursor(), 3);
        assertThat(second.content()).extracting(r -> r.runId()).containsExactly(runA);
        assertThat(second.hasNext()).isFalse();
        assertThat(second.nextCursor()).isNull();
    }

    @Test
    void 필터는_기능_상태_폴백_기간_recordState로_좁힌다() {
        assertThat(service.list(new Filter("REPORT", null, null, null, null, null), null, null).content())
                .extracting(r -> r.runId()).containsExactly(runD, runA);
        assertThat(service.list(new Filter(null, "FAILED", null, null, null, null), null, null).content())
                .extracting(r -> r.runId()).containsExactly(runB);
        assertThat(service.list(new Filter(null, null, null, "HARDCODED", null, null), null, null).content())
                .extracting(r -> r.runId()).containsExactly(runB);
        assertThat(service.list(new Filter(null, null, "INCOMPLETE", null, null, null), null, null).content())
                .extracting(r -> r.runId()).containsExactly(runD);
        assertThat(service.list(new Filter(null, null, "IN_PROGRESS", null, null, null), null, null).content())
                .extracting(r -> r.runId()).containsExactly(runC);
        assertThat(service.list(new Filter(null, null, "COMPLETE", null, null, null), null, null).content())
                .extracting(r -> r.runId()).containsExactly(runB, runA);
        OffsetDateTime from = OffsetDateTime.parse("2026-10-26T10:30:00+09:00");
        OffsetDateTime to = OffsetDateTime.parse("2026-10-26T11:30:00+09:00");
        assertThat(service.list(new Filter(null, null, null, null, from, to), null, null).content())
                .extracting(r -> r.runId()).containsExactly(runB);
    }

    @Test
    void 항목은_지연_시간을_계산하고_회원_ID를_담지_않는다() {
        var a = service.list(new Filter("REPORT", "SUCCEEDED", null, null, null, null), null, null)
                .content().get(0);
        assertThat(a.durationMs()).isEqualTo(3000L);
        assertThat(a.aiCalled()).isTrue();
        assertThat(a.resultAdopted()).isTrue();
        var d = service.list(new Filter(null, null, "INCOMPLETE", null, null, null), null, null).content().get(0);
        assertThat(d.durationMs()).isNull();
        assertThat(d.finishedAt()).isNull();
        assertThat(java.util.Arrays.stream(a.getClass().getRecordComponents()).map(c -> c.getName()))
                .doesNotContain("memberId");
    }

    @Test
    void 기존_결과를_재사용한_실행은_요약에서_unknown이_아니라_REUSED로_센다() {
        // AiExecutionWriter가 기존 결과 재사용 때 남기는 모양: 시도 0회, 채택 false, 폴백 단계·AI 호출 기록 없음.
        long reused = run("e", "CHECKLIST", "SUCCEEDED", null, null, false, null, 0,
                "2026-10-26T13:00:00+09:00", null, "2026-10-26T13:00:00+09:00",
                "2026-10-26T13:00:00+09:00", null);
        jdbc.sql("UPDATE ai_execution_run SET reuse_type = 'EXISTING_RESULT' WHERE id = :id")
                .param("id", reused).update();
        // 동시 생성 결과를 받은 실행은 스스로 생성했으므로 자기 폴백 단계로 센다(REUSED 아님).
        long concurrent = run("f", "CHECKLIST", "SUCCEEDED", "CATALOG", true, false, null, 1,
                "2026-10-26T13:10:00+09:00", "2026-10-26T13:10:00+09:00", "2026-10-26T13:10:02+09:00",
                "2026-10-26T13:10:02+09:00", null);
        jdbc.sql("UPDATE ai_execution_run SET reuse_type = 'CONCURRENT_RESULT' WHERE id = :id")
                .param("id", concurrent).update();

        Summary s = service.summary(ALL);

        assertThat(s.byFallbackTier()).containsEntry("REUSED", 1L).containsEntry("UNKNOWN", 2L)
                .containsEntry("NONE", 1L).containsEntry("HARDCODED", 1L).containsEntry("CATALOG", 1L);
        // REUSED는 요약 집계 키일 뿐 목록 필터 값이 아니다.
        assertThatThrownBy(() -> service.list(new Filter(null, null, null, "REUSED", null, null), null, null))
                .isInstanceOf(BusinessException.class);
        assertThat(service.list(new Filter(null, "SUCCEEDED", null, null, null, null), null, null).content())
                .filteredOn(r -> r.runId() == reused)
                .singleElement()
                .satisfies(r -> {
                    assertThat(r.reuseType()).isEqualTo("EXISTING_RESULT");
                    assertThat(r.fallbackTier()).isNull();
                });
    }

    @Test
    void 요약은_건수_채택_재시도_지연_원인_모델_사용량을_집계한다() {
        Summary s = service.summary(ALL);

        assertThat(s.totalRuns()).isEqualTo(4);
        assertThat(s.byFeature()).containsEntry("REPORT", 2L).containsEntry("CHECKLIST", 2L);
        assertThat(s.byStatus()).containsEntry("SUCCEEDED", 1L).containsEntry("FAILED", 1L)
                .containsEntry("IN_PROGRESS", 2L);
        assertThat(s.byRecordState()).containsEntry("COMPLETE", 2L).containsEntry("IN_PROGRESS", 1L)
                .containsEntry("INCOMPLETE", 1L);
        assertThat(s.byFallbackTier()).containsEntry("NONE", 1L).containsEntry("HARDCODED", 1L)
                .containsEntry("UNKNOWN", 2L);
        assertThat(s.aiCalledRuns()).isEqualTo(2);
        assertThat(s.resultAdoptedRuns()).isEqualTo(1);
        assertThat(s.retriedRuns()).isEqualTo(1);
        // 완료된 두 실행만 지연에 쓴다: 3000ms, 1000ms → 평균 2000, p95 2900.
        assertThat(s.latency().measuredRuns()).isEqualTo(2);
        assertThat(s.latency().avgMs()).isEqualTo(2000L);
        assertThat(s.latency().p95Ms()).isEqualTo(2900L);
        assertThat(s.topReasonCodes()).extracting(r -> r.reasonCode()).containsExactly("AI_TIMEOUT");
        assertThat(s.attemptsByModel()).extracting(m -> m.modelName() + ":" + m.attempts())
                .containsExactly("m1:2", "unknown:1");
        // 토큰·비용은 측정된 시도 1건뿐이다.
        assertThat(s.usage().tokenMeasuredAttempts()).isEqualTo(1);
        assertThat(s.usage().inputTokens()).isEqualTo(100L);
        assertThat(s.usage().outputTokens()).isEqualTo(50L);
        assertThat(s.usage().costMeasuredAttempts()).isEqualTo(1);
        assertThat(s.usage().costAmount()).isEqualByComparingTo(new BigDecimal("0.5"));
    }

    @Test
    void 요약은_필터가_걸리면_해당_실행만_센다() {
        Summary s = service.summary(new Filter("CHECKLIST", null, null, null, null, null));

        assertThat(s.totalRuns()).isEqualTo(2);
        assertThat(s.byFeature()).containsOnlyKeys("CHECKLIST");
        // 체크리스트 시도에는 토큰·비용이 측정된 것이 없다: 0이 아니라 null이다.
        assertThat(s.usage().tokenMeasuredAttempts()).isZero();
        assertThat(s.usage().inputTokens()).isNull();
        assertThat(s.usage().costMeasuredAttempts()).isZero();
        assertThat(s.usage().costAmount()).isNull();
        assertThat(s.latency().measuredRuns()).isEqualTo(1);
    }

    @Test
    void 데이터가_없으면_요약은_0건이고_측정값은_null이다() {
        clean();

        Summary s = service.summary(ALL);

        assertThat(s.totalRuns()).isZero();
        assertThat(s.byStatus()).isEmpty();
        assertThat(s.latency().measuredRuns()).isZero();
        assertThat(s.latency().avgMs()).isNull();
        assertThat(s.latency().p95Ms()).isNull();
        assertThat(s.usage().inputTokens()).isNull();
        assertThat(s.usage().costAmount()).isNull();
        assertThat(service.list(ALL, null, null).content()).isEmpty();
    }

    @Test
    void 상세는_타임라인을_돌려주고_없는_실행은_404용_예외다() {
        Detail detail = service.get(runB);

        assertThat(detail.run().runId()).isEqualTo(runB);
        assertThat(detail.run().fallbackTier()).isEqualTo("HARDCODED");
        assertThat(detail.attempts()).hasSize(2);
        assertThatThrownBy(() -> service.get(runB + 1000)).isInstanceOf(BusinessException.class);
    }

    @Test
    void 잘못된_필터와_범위는_거절한다() {
        OffsetDateTime later = OffsetDateTime.parse("2026-10-27T00:00:00+09:00");
        OffsetDateTime earlier = OffsetDateTime.parse("2026-10-26T00:00:00+09:00");
        List<Runnable> bad = List.of(
                () -> service.list(new Filter("BOGUS", null, null, null, null, null), null, null),
                () -> service.list(new Filter(null, "BOGUS", null, null, null, null), null, null),
                () -> service.list(new Filter(null, null, "BOGUS", null, null, null), null, null),
                () -> service.list(new Filter(null, null, null, "BOGUS", null, null), null, null),
                () -> service.list(new Filter(null, null, null, null, later, earlier), null, null),
                () -> service.list(ALL, null, 0),
                () -> service.list(ALL, null, 101),
                () -> service.list(ALL, 0L, null),
                () -> service.summary(new Filter("BOGUS", null, null, null, null, null)));
        for (Runnable call : bad) {
            assertThatThrownBy(call::run).isInstanceOf(BusinessException.class);
        }
    }

    @Test
    void 필터_값에_SQL_조각이_들어와도_허용_목록에서_거절된다() {
        assertThatThrownBy(() -> service.list(
                new Filter("REPORT' OR '1'='1", null, null, null, null, null), null, null))
                .isInstanceOf(BusinessException.class);
        assertThat(service.summary(ALL).totalRuns()).isEqualTo(4);
    }
}

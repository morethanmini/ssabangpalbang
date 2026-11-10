package com.ssafy.ssabangpalbang.aiexecution;

import com.ssafy.ssabangpalbang.fieldvisit.service.ChecklistFallbackReason;
import com.ssafy.ssabangpalbang.fieldvisit.service.GeneratedChecklistContent;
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

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("postgres")
@DataJpaTest
@Import({AiExecutionWriter.class, AiExecutionQueryService.class, AiExecutionConfiguration.class,
        AiGenerationDisplayService.class})
@ActiveProfiles("test")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class AiExecutionWriterPostgresTest {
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

    @Autowired AiExecutionWriter writer;
    @Autowired AiExecutionQueryService query;
    @Autowired AiGenerationDisplayService display;
    @Autowired JdbcClient jdbc;

    @BeforeEach
    void clearHistory() {
        jdbc.sql("TRUNCATE ai_execution_event, ai_execution_attempt, ai_execution_run RESTART IDENTITY")
                .update();
    }

    @AfterEach
    void dropTrigger() {
        jdbc.sql("DROP TRIGGER IF EXISTS reject_ai_execution_writer_test ON ai_execution_event")
                .update();
    }

    @Test
    void checklistDuplicateAndRetryAreDifferentFromDelivery() {
        var first = begin("same", false);
        assertThat(first.attemptNo()).isEqualTo(1);
        var duplicate = begin("same", false);
        assertThat(duplicate.attemptNo()).isZero();
        assertThat(query.getTimeline(first.runId()).orElseThrow().attempts()).hasSize(1);
        writer.failChecklist(first);
        var retry = begin("same", false);
        assertThat(retry.attemptNo()).isEqualTo(2);
        writer.finishChecklist(retry, timeoutToHardcoded(), true, false, 25);
        var timeline = query.getTimeline(first.runId()).orElseThrow();
        assertThat(timeline.attempts()).extracting(AiExecutionQueryService.Attempt::attemptKind)
                .containsExactly("FIRST", "RETRY");
        assertThat(timeline.run().status()).isEqualTo("SUCCEEDED");
        assertThat(timeline.run().firstReasonCode()).isEqualTo("AI_TIMEOUT");
        assertThat(timeline.run().finalReasonCode())
                .isEqualTo("CATALOG_INSUFFICIENT_CANDIDATES");
        assertThat(timeline.run().fallbackTier()).isEqualTo("HARDCODED");
        assertThat(timeline.events()).extracting(AiExecutionQueryService.Event::eventType)
                .contains("FAILED", "DUPLICATE_IN_FLIGHT", "FALLBACK_STEP", "DURATION");
        assertThat(timeline.run().recordState())
                .isEqualTo(AiExecutionQueryService.RecordState.COMPLETE);
    }

    @Test
    void reuseOfExistingChecklistOnlyClassifiesTheRunThisRequestCreated() {
        var reused = begin("new-run", true);
        var created = query.getTimeline(reused.runId()).orElseThrow().run();
        assertThat(created.status()).isEqualTo("SUCCEEDED");
        assertThat(created.reuseType()).isEqualTo("EXISTING_RESULT");
        assertThat(created.resultAdopted()).isFalse();

        var generated = begin("generated", false);
        writer.finishChecklist(generated, GeneratedChecklistContent.ai(null), true, false, 10);
        var replay = begin("generated", true);
        assertThat(replay.attemptNo()).isZero();
        var afterReplay = query.getTimeline(generated.runId()).orElseThrow();
        assertThat(afterReplay.run().reuseType()).isNull();
        assertThat(afterReplay.run().resultAdopted()).isTrue();
        assertThat(eventTypes(afterReplay)).containsOnlyOnce("REUSED_EXISTING_RESULT");

        var inFlight = begin("in-flight", false);
        begin("in-flight", true);
        var stillRunning = query.getTimeline(inFlight.runId()).orElseThrow();
        assertThat(stillRunning.run().status()).isEqualTo("IN_PROGRESS");
        assertThat(stillRunning.run().reuseType()).isNull();
        assertThat(eventTypes(stillRunning)).containsOnlyOnce("REUSED_EXISTING_RESULT");
    }

    @Test
    void everyInFlightDuplicateKeepsItsOwnResultEvents() {
        var owner = begin("dup", false);
        var second = begin("dup", false);
        var third = begin("dup", false);
        assertThat(second.deliveryId()).isNotEqualTo(third.deliveryId());
        writer.finishChecklist(second, timeoutToHardcoded(), false, true, 5);
        writer.finishChecklist(third, timeoutToHardcoded(), false, true, 6);
        writer.finishChecklist(owner, GeneratedChecklistContent.ai(null), true, false, 7);

        var timeline = query.getTimeline(owner.runId()).orElseThrow();
        assertThat(timeline.attempts()).hasSize(1);
        assertThat(timeline.events().stream()
                .filter(e -> e.attemptNo() == null && e.eventType().equals("CONCURRENT_RESULT")))
                .hasSize(2)
                .allMatch(e -> Boolean.TRUE.equals(e.aiCalled()));
        assertThat(timeline.events().stream()
                .filter(e -> e.attemptNo() == null && e.eventType().equals("FALLBACK_STEP")))
                .hasSize(4);
        assertThat(timeline.events().stream()
                .filter(e -> e.attemptNo() == null && e.eventType().equals("DUPLICATE_IN_FLIGHT")))
                .hasSize(2);
        assertThat(timeline.run().reuseType()).isNull();
        assertThat(timeline.run().resultAdopted()).isTrue();
    }

    @Test
    void lateResultOfAStaleAttemptNeverOverwritesTheNewerAttempt() {
        var attempt1 = begin("stale", false);
        makeStale(attempt1.runId());
        var attempt2 = begin("stale", false);
        assertThat(attempt2.attemptNo()).isEqualTo(2);

        writer.finishChecklist(attempt1, timeoutToHardcoded(), true, false, 100);
        var whileRunning = query.getTimeline(attempt1.runId()).orElseThrow();
        assertThat(whileRunning.run().status()).isEqualTo("IN_PROGRESS");
        assertThat(whileRunning.run().attemptCount()).isEqualTo(2);
        assertThat(whileRunning.run().fallbackTier()).isNull();
        assertThat(eventTypes(whileRunning)).containsOnlyOnce("STALE_ATTEMPT_RESULT");
        assertThat(whileRunning.attempts().get(0).errorCode()).isEqualTo("STALE_RETRY");

        writer.finishChecklist(attempt2, GeneratedChecklistContent.ai(null), true, false, 20);
        var finished = query.getTimeline(attempt1.runId()).orElseThrow();
        assertThat(finished.run().status()).isEqualTo("SUCCEEDED");
        assertThat(finished.run().fallbackTier()).isEqualTo("NONE");
        assertThat(finished.events().stream()
                .filter(e -> e.eventType().equals("CHECKLIST_RESULT")))
                .singleElement().extracting(AiExecutionQueryService.Event::attemptNo)
                .isEqualTo(2);
    }

    @Test
    void lateFailureOfAStaleAttemptAfterTheNewerAttemptSucceededKeepsTheSuccess() {
        var attempt1 = begin("stale-fail", false);
        makeStale(attempt1.runId());
        var attempt2 = begin("stale-fail", false);
        writer.finishChecklist(attempt2, GeneratedChecklistContent.ai(null), true, false, 20);

        writer.failChecklist(attempt1);

        var timeline = query.getTimeline(attempt1.runId()).orElseThrow();
        assertThat(timeline.run().status()).isEqualTo("SUCCEEDED");
        assertThat(eventTypes(timeline)).containsOnlyOnce("STALE_ATTEMPT_FAILED")
                .doesNotContain("FAILED");
    }

    @Test
    void checklistFinishRecordsRunAttemptAndEventsAtomically() {
        var start = begin("atomic", false);
        jdbc.sql("""
                CREATE OR REPLACE FUNCTION reject_ai_execution_writer_test()
                RETURNS trigger LANGUAGE plpgsql AS $$
                BEGIN
                    RAISE EXCEPTION 'forced test write failure';
                END;
                $$
                """).update();
        jdbc.sql("""
                CREATE TRIGGER reject_ai_execution_writer_test BEFORE INSERT ON ai_execution_event
                FOR EACH ROW WHEN (NEW.event_type = 'CHECKLIST_RESULT')
                EXECUTE FUNCTION reject_ai_execution_writer_test()
                """).update();

        assertThatThrownBy(() -> writer.finishChecklist(start, GeneratedChecklistContent.ai(null),
                true, false, 10)).isInstanceOf(RuntimeException.class);

        var timeline = query.getTimeline(start.runId()).orElseThrow();
        assertThat(timeline.run().status()).isEqualTo("IN_PROGRESS");
        assertThat(timeline.attempts().get(0).status()).isEqualTo("IN_PROGRESS");
        assertThat(eventTypes(timeline)).containsExactly("ATTEMPT_STARTED");
    }

    @Test
    void openRunPastTheStaleWindowIsReportedAsIncomplete() {
        var start = begin("record-state", false);
        assertThat(query.getTimeline(start.runId()).orElseThrow().run().recordState())
                .isEqualTo(AiExecutionQueryService.RecordState.IN_PROGRESS);
        makeStale(start.runId());
        assertThat(query.getTimeline(start.runId()).orElseThrow().run().recordState())
                .isEqualTo(AiExecutionQueryService.RecordState.INCOMPLETE);
    }

    @Test
    void reportFailureRetryAndDuplicateProgressPreserveOldRun() {
        writer.acquireReport(1L, 2L, 9L, 1, false);
        assertThatThrownBy(() -> jdbc.sql("""
                INSERT INTO ai_execution_run (run_key, feature_type, trigger_type,
                    study_id, field_session_id, report_id, status)
                VALUES ('REPORT:9:manual', 'REPORT', 'UNKNOWN', 1, 2, 9, 'PENDING')
                """).update()).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.sql("""
                INSERT INTO ai_execution_run (run_key, feature_type, trigger_type,
                    study_id, field_session_id, report_id, status)
                VALUES ('REPORT:10:manual', 'REPORT', 'SYSTEM', 1, 2, 10, 'PENDING')
                """).update()).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        writer.reportProgress(9L, 1, "NORMALIZATION");
        writer.reportProgress(9L, 1, "NORMALIZATION");
        writer.acquireReport(1L, 2L, 9L, 2, true);
        writer.failReport(9L, 2, "REPORT_GENERATION", "AI_TIMEOUT", true);
        writer.acquireReport(1L, 2L, 9L, 3, false);
        writer.completeReport(9L, 3, 2, 1);
        writer.completeReport(9L, 3, 2, 1);
        long oldId = jdbc.sql("SELECT id FROM ai_execution_run WHERE run_key='REPORT:9:1'")
                .query(Long.class).single();
        long newId = jdbc.sql("SELECT id FROM ai_execution_run WHERE run_key='REPORT:9:2'")
                .query(Long.class).single();
        var oldRun = query.getTimeline(oldId).orElseThrow();
        var newRun = query.getTimeline(newId).orElseThrow();
        assertThat(oldRun.run().triggerType()).isEqualTo("UNKNOWN");
        assertThat(oldRun.run().status()).isEqualTo("FAILED");
        assertThat(oldRun.attempts()).hasSize(2);
        assertThat(oldRun.attempts().get(0).status()).isEqualTo("FAILED");
        assertThat(oldRun.attempts().get(0).errorCode()).isEqualTo("LEASE_EXPIRED");
        assertThat(oldRun.attempts().get(1).attemptKind()).isEqualTo("LEASE_RECLAIM");
        assertThat(oldRun.attempts().get(1).errorCode()).isEqualTo("AI_TIMEOUT");
        assertThat(oldRun.events().stream().filter(e -> e.eventType().equals("PROGRESS")))
                .hasSize(1);
        assertThat(newRun.run().status()).isEqualTo("SUCCEEDED");
        assertThat(newRun.attempts()).hasSize(1);
        assertThat(newRun.events().stream().filter(e -> e.eventType().equals("COMPLETED")))
                .hasSize(1);
    }

    @Test
    void reportResultForAnAttemptThatIsNoLongerRunningOnlyAddsAnEvent() {
        writer.acquireReport(1L, 2L, 11L, 1, false);
        jdbc.sql("UPDATE ai_execution_attempt SET status='FAILED'").update();

        writer.completeReport(11L, 1, 1, 0);

        long runId = jdbc.sql("SELECT id FROM ai_execution_run WHERE report_id=11")
                .query(Long.class).single();
        var timeline = query.getTimeline(runId).orElseThrow();
        assertThat(timeline.run().status()).isEqualTo("IN_PROGRESS");
        assertThat(eventTypes(timeline)).containsExactly("ACQUIRED", "COMPLETED");
    }

    @Test
    void resultOfAProcessingAttemptWhoseAcquireWasNotRecordedNeverClosesTheOlderAttempt() {
        writer.acquireReport(1L, 2L, 12L, 1, false);
        // The acquire record for processing attempt 2 (lease reclaim) was lost.

        writer.reportProgress(12L, 2, "NORMALIZATION");
        writer.completeReport(12L, 2, 1, 0);

        long runId = jdbc.sql("SELECT id FROM ai_execution_run WHERE report_id=12")
                .query(Long.class).single();
        var timeline = query.getTimeline(runId).orElseThrow();
        assertThat(timeline.run().status()).isEqualTo("IN_PROGRESS");
        assertThat(timeline.attempts()).singleElement()
                .extracting(AiExecutionQueryService.Attempt::status).isEqualTo("IN_PROGRESS");
        assertThat(timeline.events().stream()
                .filter(e -> List.of("PROGRESS", "COMPLETED").contains(e.eventType())))
                .hasSize(2).allMatch(e -> e.attemptNo() == null);
    }

    @Test
    void reportProgressKeepsTheRunFreshForRecordState() {
        writer.acquireReport(1L, 2L, 13L, 1, false);
        long runId = jdbc.sql("SELECT id FROM ai_execution_run WHERE report_id=13")
                .query(Long.class).single();
        jdbc.sql("UPDATE ai_execution_run SET updated_at = now() - INTERVAL '2 hours' WHERE id = :id")
                .param("id", runId).update();
        assertThat(query.getTimeline(runId).orElseThrow().run().recordState())
                .isEqualTo(AiExecutionQueryService.RecordState.INCOMPLETE);

        writer.reportProgress(13L, 1, "STT_VALIDATION");

        assertThat(query.getTimeline(runId).orElseThrow().run().recordState())
                .isEqualTo(AiExecutionQueryService.RecordState.IN_PROGRESS);
    }

    @Test
    void concurrentSameChecklistAttemptCreatesOnlyOneProcessingAttempt() throws Exception {
        var pool = Executors.newFixedThreadPool(2);
        var ready = new CountDownLatch(2);
        var go = new CountDownLatch(1);
        try {
            var task = (java.util.concurrent.Callable<AiExecutionWriter.ChecklistStart>) () -> {
                ready.countDown();
                go.await(5, TimeUnit.SECONDS);
                return begin("concurrent", false);
            };
            var first = pool.submit(task);
            var second = pool.submit(task);
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            go.countDown();
            var a = first.get(10, TimeUnit.SECONDS);
            var b = second.get(10, TimeUnit.SECONDS);
            assertThat(List.of(a.attemptNo(), b.attemptNo())).containsExactlyInAnyOrder(0, 1);
            assertThat(query.getTimeline(a.runId()).orElseThrow().attempts()).hasSize(1);
        } finally {
            go.countDown();
            pool.shutdownNow();
        }
    }

    @Test
    void reportCompletionRecordsHowTheResultWasMadeForTheDisplayState() {
        writer.acquireReport(1L, 2L, 21L, 1, false);
        writer.completeReport(21L, 1, 2, 0, "LLM");
        writer.acquireReport(1L, 2L, 22L, 1, false);
        writer.completeReport(22L, 1, 0, 2, "STATIC");
        writer.acquireReport(1L, 2L, 23L, 1, false);
        writer.completeReport(23L, 1, 2, 0, null);

        var llm = query.findLatestReportRun(21L).orElseThrow();
        assertThat(llm.aiCalled()).isTrue();
        assertThat(llm.resultAdopted()).isTrue();
        assertThat(llm.fallbackTier()).isEqualTo("NONE");
        assertThat(AiGenerationDisplay.of(llm).state())
                .isEqualTo(AiGenerationDisplayState.AI_GENERATED);
        var fixed = query.findLatestReportRun(22L).orElseThrow();
        assertThat(fixed.aiCalled()).isFalse();
        assertThat(fixed.resultAdopted()).isTrue();
        assertThat(fixed.fallbackTier()).isEqualTo("DETERMINISTIC");
        assertThat(AiGenerationDisplay.of(fixed))
                .isEqualTo(new AiGenerationDisplay.Result(
                        AiGenerationDisplayState.DEFAULT_FORM, AiCallDisclosure.NOT_CALLED));
        var oldWorker = query.findLatestReportRun(23L).orElseThrow();
        assertThat(oldWorker.status()).isEqualTo("SUCCEEDED");
        assertThat(oldWorker.fallbackTier()).isNull();
        assertThat(AiGenerationDisplay.of(oldWorker).state())
                .isEqualTo(AiGenerationDisplayState.UNKNOWN);
    }

    @Test
    void latestReportRunIsTheRetryRunAndALateResultDoesNotTouchIt() {
        writer.acquireReport(1L, 2L, 24L, 1, false);
        writer.failReport(24L, 1, "REPORT_GENERATION", "AI_TIMEOUT", true);
        writer.acquireReport(1L, 2L, 24L, 2, false);
        writer.completeReport(24L, 1, 1, 0, "LLM");

        var latest = query.findLatestReportRun(24L).orElseThrow();
        assertThat(latest.runKey()).isEqualTo("REPORT:24:2");
        assertThat(latest.status()).isEqualTo("IN_PROGRESS");
        assertThat(latest.aiCalled()).isNull();
        assertThat(query.findLatestReportRun(999L)).isEmpty();
    }

    @Test
    void checklistResultRunIsTheAdoptedRunNotAReuseOrALostConcurrentResult() {
        var produced = begin("produced", false);
        writer.finishChecklist(produced, GeneratedChecklistContent.ai(null), true, false, 10);
        begin("reuse", true);
        var lost = begin("lost", false);
        writer.finishChecklist(lost, timeoutToHardcoded(), false, true, 10);

        var result = query.findChecklistResultRun(2L, 3L).orElseThrow();
        assertThat(result.id()).isEqualTo(produced.runId());
        assertThat(AiGenerationDisplay.of(result).state())
                .isEqualTo(AiGenerationDisplayState.AI_GENERATED);
        assertThat(query.findChecklistResultRun(2L, 4L)).isEmpty();
        // A newer EXISTING_RESULT reuse run exists, yet the response shows how the checklist was
        // made, never REUSED.
        assertThat(display.forChecklist(2L, 3L, false))
                .isEqualTo(new com.ssafy.ssabangpalbang.aiexecution.dto.AiGenerationResponse(
                        AiGenerationDisplayState.AI_GENERATED, AiCallDisclosure.CALLED));
    }

    private AiExecutionWriter.ChecklistStart begin(String attemptId, boolean existing) {
        return writer.beginChecklist(1L, 2L, 3L, attemptId, true, existing,
                UUID.randomUUID().toString());
    }

    private void makeStale(long runId) {
        jdbc.sql("""
                UPDATE ai_execution_run SET started_at = now() - INTERVAL '10 minutes',
                    updated_at = now() - INTERVAL '10 minutes' WHERE id = :id
                """).param("id", runId).update();
    }

    private static List<String> eventTypes(AiExecutionQueryService.Timeline timeline) {
        return timeline.events().stream().map(AiExecutionQueryService.Event::eventType).toList();
    }

    private static GeneratedChecklistContent timeoutToHardcoded() {
        return GeneratedChecklistContent.fallback(null,
                ChecklistFallbackReason.CATALOG_INSUFFICIENT_CANDIDATES, true,
                "HARDCODED", List.of(
                        new GeneratedChecklistContent.FallbackStep("CATALOG",
                                ChecklistFallbackReason.AI_TIMEOUT),
                        new GeneratedChecklistContent.FallbackStep("HARDCODED",
                                ChecklistFallbackReason.CATALOG_INSUFFICIENT_CANDIDATES)));
    }
}

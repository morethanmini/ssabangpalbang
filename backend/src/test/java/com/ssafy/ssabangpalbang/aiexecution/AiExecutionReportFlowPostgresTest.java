package com.ssafy.ssabangpalbang.aiexecution;

import com.ssafy.ssabangpalbang.fieldvisit.dto.ChecklistResponseCode;
import com.ssafy.ssabangpalbang.fieldvisit.integration.ReportRequestPort;
import com.ssafy.ssabangpalbang.fieldvisit.service.ChecklistAiOrchestrator;
import com.ssafy.ssabangpalbang.fieldvisit.service.ChecklistPersonalizationReader;
import com.ssafy.ssabangpalbang.fieldvisit.service.ChecklistService;
import com.ssafy.ssabangpalbang.fieldvisit.integration.ReportRequestedEvent;
import com.ssafy.ssabangpalbang.fieldvisit.stt.integration.SttAudioDeletionPort;
import com.ssafy.ssabangpalbang.fieldvisit.stt.integration.SttDispatchPort;
import com.ssafy.ssabangpalbang.media.service.GatewayMediaAccessUrlProvider;
import com.ssafy.ssabangpalbang.report.dto.request.ReportAcquireRequest;
import com.ssafy.ssabangpalbang.report.dto.request.ReportCompleteRequest;
import com.ssafy.ssabangpalbang.report.dto.request.ReportEvidenceResultRequest;
import com.ssafy.ssabangpalbang.report.dto.request.ReportFailRequest;
import com.ssafy.ssabangpalbang.report.dto.request.ReportGenerationResultRequest;
import com.ssafy.ssabangpalbang.report.dto.request.ReportWorkerErrorCode;
import com.ssafy.ssabangpalbang.report.dto.request.ReportWorkerProgressStage;
import com.ssafy.ssabangpalbang.report.dto.response.ReportAcquireResponse;
import com.ssafy.ssabangpalbang.report.dto.response.ReportAcquireStatus;
import com.ssafy.ssabangpalbang.report.service.ReportAcquireService;
import com.ssafy.ssabangpalbang.report.service.ReportCompleteService;
import com.ssafy.ssabangpalbang.report.service.ReportFailService;
import com.ssafy.ssabangpalbang.report.service.ReportRetryService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.images.builder.ImageFromDockerfile;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.nio.file.Path;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * Report records in the real report services and the real JpaTransactionManager: they commit
 * and roll back with the report transaction, and a failing record statement (forced with a
 * trigger) rolls back only to its savepoint.
 */
@Tag("postgres")
@SpringBootTest(properties = {
        "spring.kafka.listener.auto-startup=false",
        "management.health.redis.enabled=false",
        "ssabangpalbang.report.internal.token=postgres-test-token",
        "ssabangpalbang.report.internal.lease-duration=30m"
})
@ActiveProfiles("test")
@Testcontainers
class AiExecutionReportFlowPostgresTest {

    private static final OffsetDateTime RECORDED_AT = OffsetDateTime.of(
            2026, 8, 2, 12, 30, 0, 0, ZoneOffset.ofHours(9));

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
        registry.add("spring.data.redis.host", () -> "127.0.0.1");
        registry.add("spring.data.redis.port", () -> 6379);
        registry.add("spring.kafka.bootstrap-servers", () -> "127.0.0.1:9092");
    }

    @Autowired ReportAcquireService acquireService;
    @Autowired ReportCompleteService completeService;
    @Autowired ReportFailService failService;
    @Autowired ReportRetryService retryService;
    @Autowired AiExecutionQueryService queryService;
    @Autowired AiGenerationDisplayService displayService;
    @Autowired ChecklistService checklistService;
    @Autowired ApplicationEventPublisher eventPublisher;
    @Autowired TransactionTemplate transactionTemplate;
    @Autowired JdbcTemplate jdbc;

    @MockitoBean ReportRequestPort reportRequestPort;
    @MockitoBean SttDispatchPort sttDispatchPort;
    @MockitoBean SttAudioDeletionPort sttAudioDeletionPort;
    @MockitoBean GatewayMediaAccessUrlProvider mediaAccessUrlProvider;
    @MockitoBean ChecklistAiOrchestrator checklistAiOrchestrator;
    @MockitoBean ChecklistPersonalizationReader checklistPersonalizationReader;

    private Long apartmentId;
    private Long memberId;
    private Long studyId;
    private Long sessionId;
    private Long checklistItemId;
    private Long fieldRecordId;

    @BeforeEach
    void setUp() {
        cleanup();
        clearInvocations(reportRequestPort);
    }

    @AfterEach
    void tearDown() {
        dropRejectTrigger("ai_execution_event");
        dropRejectTrigger("ai_execution_attempt");
        dropRejectTrigger("ai_execution_run");
        dropRejectTrigger("post");
        cleanup();
    }

    @Test
    void 정상_획득과_완료는_리포트와_같은_트랜잭션에_한_번만_기록된다() {
        seed("IN_PROGRESS");
        ReportAcquireResponse acquired = acquire();
        ReportCompleteRequest request = completeRequest(acquired);

        completeService.complete(acquired.reportId(), request);
        completeService.complete(acquired.reportId(), request);

        Long runId = onlyRunId(acquired.reportId());
        assertThat(runState(runId)).isEqualTo("UNKNOWN/SUCCEEDED/1");
        assertThat(attemptStates(runId)).containsExactly("1/FIRST/SUCCEEDED");
        assertThat(eventTypes(runId)).containsExactly("ACQUIRED", "COMPLETED");
        assertThat(jdbc.queryForObject("""
                SELECT detail_json::text FROM ai_execution_event
                WHERE run_id = ? AND event_type = 'COMPLETED'
                """, String.class, runId))
                .contains("\"sufficient_categories\": 0", "\"insufficient_categories\": 1");
        assertThat(AiExecutionConsistencyChecker.run(jdbc)).isEmpty();
    }

    @Test
    void 모델로_만든_완료는_실행_기록과_리포트에_생성_방식이_남고_AI로_생성됨으로_보인다() {
        seed("IN_PROGRESS");
        ReportAcquireResponse acquired = acquire();
        ReportCompleteRequest base = completeRequest(acquired);

        completeService.complete(acquired.reportId(), withGeneration(base,
                new ReportCompleteRequest.Generation("LLM", "test-provider", "test-model",
                        null, "report-v1")));

        Long runId = onlyRunId(acquired.reportId());
        assertThat(jdbc.queryForObject("""
                SELECT ai_called || '/' || result_adopted || '/' || fallback_tier
                FROM ai_execution_run WHERE id = ?
                """, String.class, runId)).isEqualTo("true/true/NONE");
        assertThat(queryService.findReportGenerationMode(acquired.reportId())).contains("LLM");
        assertThat(displayService.forReport(acquired.reportId(), "DONE"))
                .isEqualTo(new com.ssafy.ssabangpalbang.aiexecution.dto.AiGenerationResponse(
                        AiGenerationDisplayState.AI_GENERATED, AiCallDisclosure.CALLED));
    }

    @Test
    void 근거가_없어_고정_결과로_만든_완료는_기본_양식이고_AI를_부르지_않았다() {
        seed("IN_PROGRESS");
        ReportAcquireResponse acquired = acquire();
        ReportCompleteRequest base = completeRequest(acquired);

        completeService.complete(acquired.reportId(), withGeneration(base,
                new ReportCompleteRequest.Generation("STATIC", null, null, null, null)));

        Long runId = onlyRunId(acquired.reportId());
        assertThat(jdbc.queryForObject("""
                SELECT ai_called || '/' || result_adopted || '/' || fallback_tier
                FROM ai_execution_run WHERE id = ?
                """, String.class, runId)).isEqualTo("false/true/DETERMINISTIC");
        assertThat(queryService.findReportGenerationMode(acquired.reportId())).contains("STATIC");
        assertThat(displayService.forReport(acquired.reportId(), "DONE"))
                .isEqualTo(new com.ssafy.ssabangpalbang.aiexecution.dto.AiGenerationResponse(
                        AiGenerationDisplayState.DEFAULT_FORM, AiCallDisclosure.NOT_CALLED));
    }

    @Test
    void 생성_방식이_없는_완료는_실행_기록을_비워_두고_이력_확인_불가로_보인다() {
        seed("IN_PROGRESS");
        ReportAcquireResponse acquired = acquire();

        completeService.complete(acquired.reportId(), completeRequest(acquired));

        Long runId = onlyRunId(acquired.reportId());
        assertThat(jdbc.queryForObject(
                "SELECT fallback_tier FROM ai_execution_run WHERE id = ?", String.class, runId))
                .isNull();
        assertThat(queryService.findReportGenerationMode(acquired.reportId())).isEmpty();
        assertThat(displayService.forReport(acquired.reportId(), "DONE").state())
                .isEqualTo(AiGenerationDisplayState.UNKNOWN);
    }

    @Test
    void 완료_기록_SQL이_실패해도_리포트_완료는_커밋되고_점검_SQL이_불일치를_찾는다() {
        seed("IN_PROGRESS");
        ReportAcquireResponse acquired = acquire();
        createRejectTrigger("ai_execution_event", "NEW.event_type = 'COMPLETED'");

        completeService.complete(acquired.reportId(), completeRequest(acquired));

        // Unflushed JPA changes, earlier JDBC writes and later listeners all survive the
        // savepoint rollback of the failed record.
        assertThat(reportStatus(acquired.reportId())).isEqualTo("DONE");
        assertThat(count("SELECT COUNT(*) FROM report_evidence WHERE report_id = ?",
                acquired.reportId())).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM post WHERE report_id = ? AND is_auto_report",
                acquired.reportId())).isEqualTo(1);
        Long runId = onlyRunId(acquired.reportId());
        assertThat(runState(runId)).isEqualTo("UNKNOWN/IN_PROGRESS/1");
        assertThat(attemptStates(runId)).containsExactly("1/FIRST/IN_PROGRESS");
        assertThat(eventTypes(runId)).containsExactly("ACQUIRED");
        assertThat(AiExecutionConsistencyChecker.run(jdbc))
                .extracting(AiExecutionConsistencyChecker.Violation::invariant)
                .containsExactly("I2");
    }

    @Test
    void 획득_기록_SQL이_실패해도_처리권_획득은_커밋되고_점검_SQL이_누락을_찾는다() {
        seed("IN_PROGRESS");
        createRejectTrigger("ai_execution_attempt", "TRUE");

        ReportAcquireResponse acquired = acquire();

        assertThat(acquired.status()).isEqualTo(ReportAcquireStatus.ACQUIRED);
        assertThat(reportStatus(acquired.reportId())).isEqualTo("IN_PROGRESS");
        assertThat(count("SELECT COUNT(*) FROM ai_execution_run WHERE report_id = ?",
                acquired.reportId())).isZero();
        assertThat(AiExecutionConsistencyChecker.run(jdbc))
                .extracting(AiExecutionConsistencyChecker.Violation::invariant)
                .containsExactly("I1");
    }

    @Test
    void 리포트_트랜잭션이_롤백되면_완료_기록도_함께_롤백된다() {
        seed("IN_PROGRESS");
        ReportAcquireResponse acquired = acquire();
        createRejectTrigger("post", "NEW.is_auto_report");

        assertThatThrownBy(() -> completeService.complete(
                acquired.reportId(), completeRequest(acquired)))
                .isInstanceOf(RuntimeException.class);

        assertThat(reportStatus(acquired.reportId())).isEqualTo("IN_PROGRESS");
        Long runId = onlyRunId(acquired.reportId());
        assertThat(runState(runId)).isEqualTo("UNKNOWN/IN_PROGRESS/1");
        assertThat(attemptStates(runId)).containsExactly("1/FIRST/IN_PROGRESS");
        assertThat(eventTypes(runId)).containsExactly("ACQUIRED");
    }

    @Test
    void 실패_후_재시도는_요청_트랜잭션에서_새_Run을_열고_이전_Run을_보존한다() {
        seed("COMPLETED");
        ReportAcquireResponse first = acquire();
        String tokenHash = jdbc.queryForObject(
                "SELECT processing_token_hash FROM report WHERE id = ?", String.class,
                first.reportId());
        failService.fail(first.reportId(), failRequest(first));

        retryService.retry(memberId, first.reportId());

        List<Long> runs = runIds(first.reportId());
        assertThat(runs).hasSize(2);
        assertThat(runState(runs.get(0))).isEqualTo("UNKNOWN/FAILED/1");
        assertThat(attemptStates(runs.get(0))).containsExactly("1/FIRST/FAILED");
        assertThat(jdbc.queryForObject("""
                SELECT stage || '/' || reason_code FROM ai_execution_event
                WHERE run_id = ? AND event_type = 'FAILED'
                """, String.class, runs.get(0))).isEqualTo("NORMALIZATION/NORMALIZATION_FAILED");
        assertThat(runState(runs.get(1))).isEqualTo("USER_RETRY/PENDING/0");
        assertThat(tokenHash).hasSize(64);
        assertThat(historyDump()).doesNotContain(
                first.processingToken(), tokenHash, "리포트 입력 정규화에 실패했습니다.");
        verify(reportRequestPort, times(1)).request(any());

        ReportAcquireResponse second = acquire();

        assertThat(second.processingAttempt()).isEqualTo(first.processingAttempt() + 1);
        assertThat(runState(runs.get(1))).isEqualTo("USER_RETRY/IN_PROGRESS/1");
        assertThat(attemptStates(runs.get(1))).containsExactly("1/FIRST/IN_PROGRESS");
        assertThat(AiExecutionConsistencyChecker.run(jdbc)).isEmpty();
    }

    @Test
    void 요청_기록은_요청_트랜잭션과_함께_롤백되거나_커밋된다() {
        seed("IN_PROGRESS");
        Long reportId = insertPendingReport();

        transactionTemplate.executeWithoutResult(status -> {
            publishRequested();
            status.setRollbackOnly();
        });
        assertThat(runIds(reportId)).isEmpty();

        transactionTemplate.executeWithoutResult(status -> publishRequested());

        assertThat(runIds(reportId)).hasSize(1);
        assertThat(runState(runIds(reportId).get(0))).isEqualTo("USER_REQUEST/PENDING/0");
        verify(reportRequestPort, times(1)).request(any());
    }

    @Test
    void 요청_기록_SQL이_실패해도_요청은_커밋되고_획득이_UNKNOWN_Run을_연다() {
        seed("IN_PROGRESS");
        Long reportId = insertPendingReport();
        createRejectTrigger("ai_execution_run", "TRUE");

        transactionTemplate.executeWithoutResult(status -> publishRequested());

        verify(reportRequestPort, times(1)).request(any());
        assertThat(runIds(reportId)).isEmpty();
        dropRejectTrigger("ai_execution_run");

        ReportAcquireResponse acquired = acquire();

        assertThat(acquired.reportId()).isEqualTo(reportId);
        assertThat(runState(onlyRunId(reportId))).isEqualTo("UNKNOWN/IN_PROGRESS/1");
        assertThat(AiExecutionConsistencyChecker.run(jdbc)).isEmpty();
    }

    // ADMIN-002 편집 보호(2026-11-02 결정 A+C): AI 재실행은 AI 소유 결과만 갱신하고
    // 사용자가 만든 체크리스트·체크 답변·현장 기록은 바꾸지 않는다.

    @Test
    void 리포트_실패_재요청_재선점_완료_재전송은_사용자_체크_답변과_현장_기록을_바꾸지_않는다() {
        seed("COMPLETED");
        List<String> before = userDataSnapshot();
        assertThat(before).hasSize(4);

        ReportAcquireResponse first = acquire();
        failService.fail(first.reportId(), failRequest(first));
        retryService.retry(memberId, first.reportId());
        ReportAcquireResponse second = acquire();
        jdbc.update("""
                UPDATE report SET processing_lease_expires_at = now() - INTERVAL '1 minute'
                WHERE id = ?
                """, second.reportId());
        ReportAcquireResponse reclaimed = acquire();
        ReportCompleteRequest request = completeRequest(reclaimed);
        completeService.complete(reclaimed.reportId(), request);
        completeService.complete(reclaimed.reportId(), request);

        assertThat(reportStatus(reclaimed.reportId())).isEqualTo("DONE");
        assertThat(userDataSnapshot()).isEqualTo(before);
        // 요청(Run)과 시도(Attempt)를 구분해 기록한다: 첫 요청 1건 + 사용자 재요청 1건,
        // 재요청 Run 안에서 리스 재선점은 새 시도로 남는다.
        List<Long> runs = runIds(reclaimed.reportId());
        assertThat(runs).hasSize(2);
        assertThat(runState(runs.get(0))).isEqualTo("UNKNOWN/FAILED/1");
        assertThat(runState(runs.get(1))).isEqualTo("USER_RETRY/SUCCEEDED/2");
        assertThat(attemptStates(runs.get(1)))
                .containsExactly("1/FIRST/FAILED", "2/LEASE_RECLAIM/SUCCEEDED");
        assertThat(AiExecutionConsistencyChecker.run(jdbc)).isEmpty();
    }

    @Test
    void 체크리스트_재요청은_기존_결과를_돌려주고_사용자_답변과_기록을_바꾸지_않으며_AI를_부르지_않는다() {
        seed("IN_PROGRESS");
        reopenFieldVisit();
        List<String> before = userDataSnapshot();

        String clientAttemptId = "retry-" + UUID.randomUUID();
        ChecklistService.GenerateResult first = checklistService.generate(studyId, memberId, null);
        ChecklistService.GenerateResult retried = checklistService.generate(
                studyId, memberId, clientAttemptId);
        ChecklistService.GenerateResult resent = checklistService.generate(
                studyId, memberId, clientAttemptId);

        assertThat(List.of(first, retried, resent)).extracting(ChecklistService.GenerateResult::responseCode)
                .containsOnly(ChecklistResponseCode.CHECKLIST_ALREADY_EXISTS);
        assertThat(userDataSnapshot()).isEqualTo(before);
        verifyNoInteractions(checklistAiOrchestrator, checklistPersonalizationReader);
        // 요청과 시도를 구분해 기록한다: 다른 시도 ID의 요청 2건은 Run 2건, 같은 시도 ID 재전송은
        // 같은 Run에 합쳐진다. 기존 결과 재사용이라 AI 시도는 0회다.
        assertThat(jdbc.queryForList("""
                SELECT trigger_type || '/' || COALESCE(reuse_type, '-') || '/'
                    || COALESCE(ai_called::text, 'null') || '/' || status || '/' || attempt_count
                FROM ai_execution_run WHERE feature_type = 'CHECKLIST' ORDER BY id
                """, String.class))
                .containsExactly("USER_REQUEST/EXISTING_RESULT/null/SUCCEEDED/0",
                        "USER_REQUEST/EXISTING_RESULT/null/SUCCEEDED/0");
        assertThat(count("SELECT count(*) FROM ai_execution_attempt a JOIN ai_execution_run r "
                + "ON r.id = a.run_id WHERE r.feature_type = 'CHECKLIST'")).isZero();
    }

    /** 사용자가 만든 행 전체(모든 열). AI 재실행 전후로 같아야 한다. */
    private List<String> userDataSnapshot() {
        return jdbc.queryForList("""
                SELECT 'checklist:' || row_to_json(c)::text FROM checklist c WHERE c.session_id = ?
                UNION ALL
                SELECT 'item:' || row_to_json(i)::text FROM checklist_item i
                    JOIN checklist c ON c.id = i.checklist_id WHERE c.session_id = ?
                UNION ALL
                SELECT 'answer:' || row_to_json(a)::text FROM checklist_answer a
                    JOIN checklist_item i ON i.id = a.checklist_item_id
                    JOIN checklist c ON c.id = i.checklist_id WHERE c.session_id = ?
                UNION ALL
                SELECT 'record:' || row_to_json(r)::text FROM field_record r WHERE r.session_id = ?
                ORDER BY 1
                """, String.class, sessionId, sessionId, sessionId, sessionId);
    }

    /** seed()는 종료된 임장을 만든다. 체크리스트 생성 요청은 진행 중인 임장에서만 받는다. */
    private void reopenFieldVisit() {
        jdbc.update("""
                UPDATE field_session
                SET status = 'IN_PROGRESS', ended_at = NULL, ended_by_id = NULL, end_reason = NULL
                WHERE id = ?
                """, sessionId);
        jdbc.update("""
                UPDATE field_participant
                SET status = 'IN_PROGRESS', ended_at = NULL, end_reason = NULL
                WHERE session_id = ?
                """, sessionId);
    }

    private ReportAcquireResponse acquire() {
        return acquireService.acquire(new ReportAcquireRequest(
                studyId, sessionId, apartmentId, RECORDED_AT));
    }

    private void publishRequested() {
        eventPublisher.publishEvent(new ReportRequestedEvent(
                studyId, sessionId, apartmentId, Instant.now()));
    }

    private Long insertPendingReport() {
        return jdbc.queryForObject("""
                INSERT INTO report (study_id, apartment_id, field_session_id, status)
                VALUES (?, ?, ?, 'PENDING') RETURNING id
                """, Long.class, studyId, apartmentId, sessionId);
    }

    private ReportFailRequest failRequest(ReportAcquireResponse acquired) {
        return new ReportFailRequest(acquired.processingToken(), acquired.processingAttempt(),
                ReportWorkerProgressStage.NORMALIZATION,
                ReportWorkerErrorCode.NORMALIZATION_FAILED,
                "리포트 입력 정규화에 실패했습니다.", true);
    }

    private ReportCompleteRequest completeRequest(ReportAcquireResponse acquired) {
        ReportGenerationResultRequest generationResult = new ReportGenerationResultRequest(
                "교통 리포트", "교통 접근성이 좋습니다.",
                new ReportGenerationResultRequest.Metrics(1, 1, 100.0, 1),
                List.of(new ReportGenerationResultRequest.Feature(
                        1, "교통", "교통 접근성이 좋습니다.", 1, List.of("P1"))),
                List.of(), List.of(), List.of(),
                List.of(new ReportGenerationResultRequest.Category(
                        "TRANSPORT", "교통 기록을 분석했습니다.", 0, 0, false, List.of())));
        ReportEvidenceResultRequest evidenceResult = new ReportEvidenceResultRequest(List.of(
                new ReportEvidenceResultRequest.Claim(
                        "feature.transport",
                        ReportEvidenceResultRequest.ClaimType.FEATURE_POSITIVE,
                        null, "교통",
                        ReportGenerationResultRequest.OpinionType.POSITIVE,
                        List.of("P1"),
                        List.of(new ReportEvidenceResultRequest.Evidence(
                                ReportEvidenceResultRequest.SourceType.TEXT,
                                fieldRecordId, "P1", checklistItemId, "TRANSPORT",
                                RECORDED_AT,
                                ReportEvidenceResultRequest.EvidenceRole.SUPPORT)),
                        1)));
        return new ReportCompleteRequest(acquired.processingToken(),
                acquired.processingAttempt(), generationResult, evidenceResult);
    }

    private static ReportCompleteRequest withGeneration(ReportCompleteRequest base,
            ReportCompleteRequest.Generation generation) {
        return new ReportCompleteRequest(base.processingToken(), base.processingAttempt(),
                base.generationResult(), base.evidenceResult(), generation);
    }

    private void createRejectTrigger(String table, String condition) {
        jdbc.execute("""
                CREATE OR REPLACE FUNCTION reject_ai_execution_test_write()
                RETURNS trigger LANGUAGE plpgsql AS $$
                BEGIN
                    RAISE EXCEPTION 'forced test write failure';
                END;
                $$
                """);
        jdbc.execute("CREATE TRIGGER reject_ai_execution_test_" + table
                + " BEFORE INSERT ON " + table + " FOR EACH ROW WHEN (" + condition
                + ") EXECUTE FUNCTION reject_ai_execution_test_write()");
    }

    private void dropRejectTrigger(String table) {
        jdbc.execute("DROP TRIGGER IF EXISTS reject_ai_execution_test_" + table + " ON " + table);
    }

    /** Every history row as text, to prove tokens, their hashes and messages are never stored. */
    private String historyDump() {
        return jdbc.queryForObject("""
                SELECT COALESCE((SELECT string_agg(r::text, '|') FROM ai_execution_run r), '')
                    || COALESCE((SELECT string_agg(a::text, '|') FROM ai_execution_attempt a), '')
                    || COALESCE((SELECT string_agg(e::text, '|') FROM ai_execution_event e), '')
                """, String.class);
    }

    private String reportStatus(Long reportId) {
        return jdbc.queryForObject("SELECT status FROM report WHERE id = ?",
                String.class, reportId);
    }

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    private List<Long> runIds(Long reportId) {
        return jdbc.queryForList("""
                SELECT id FROM ai_execution_run
                WHERE feature_type = 'REPORT' AND report_id = ? ORDER BY id
                """, Long.class, reportId);
    }

    private Long onlyRunId(Long reportId) {
        List<Long> runs = runIds(reportId);
        assertThat(runs).hasSize(1);
        return runs.get(0);
    }

    private String runState(Long runId) {
        return jdbc.queryForObject("""
                SELECT trigger_type || '/' || status || '/' || attempt_count
                FROM ai_execution_run WHERE id = ?
                """, String.class, runId);
    }

    private List<String> attemptStates(Long runId) {
        return jdbc.queryForList("""
                SELECT attempt_no || '/' || attempt_kind || '/' || status
                FROM ai_execution_attempt WHERE run_id = ? ORDER BY attempt_no
                """, String.class, runId);
    }

    private List<String> eventTypes(Long runId) {
        return jdbc.queryForList("""
                SELECT event_type FROM ai_execution_event WHERE run_id = ? ORDER BY id
                """, String.class, runId);
    }

    private void seed(String studyStatus) {
        apartmentId = jdbc.queryForObject("""
                INSERT INTO apartment (complex_code, name, longitude, latitude)
                VALUES (?, 'ADMIN002-FLOW', 127.0, 37.5)
                RETURNING id
                """, Long.class, "ADMIN002-" + UUID.randomUUID());
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        memberId = jdbc.queryForObject("""
                INSERT INTO member (
                    email, nickname, age_group_public_agreed,
                    service_notification_agreed, ad_notification_agreed
                ) VALUES (?, ?, false, true, false)
                RETURNING id
                """, Long.class, "admin002-flow-" + suffix + "@test.local", "a002" + suffix);
        studyId = jdbc.queryForObject("""
                INSERT INTO study (apartment_id, leader_id, goal, capacity, title, status)
                VALUES (?, ?, 'admin002-flow-goal', 5, 'admin002-flow', ?)
                RETURNING id
                """, Long.class, apartmentId, memberId, studyStatus);
        jdbc.update("""
                INSERT INTO study_member (study_id, member_id, role, status)
                VALUES (?, ?, 'LEADER', 'ACTIVE')
                """, studyId, memberId);
        sessionId = jdbc.queryForObject("""
                INSERT INTO field_session (
                    study_id, status, started_at, ended_at, ended_by_id, end_reason
                ) VALUES (?, 'ENDED', ? - INTERVAL '1 hour', ?, ?, 'ALL_COMPLETED')
                RETURNING id
                """, Long.class, studyId, RECORDED_AT, RECORDED_AT, memberId);
        jdbc.update("""
                INSERT INTO field_participant (
                    session_id, member_id, status, started_at, ended_at, end_reason
                ) VALUES (?, ?, 'ENDED', ? - INTERVAL '1 hour', ?, 'SELF_FINISH')
                """, sessionId, memberId, RECORDED_AT, RECORDED_AT);
        Long checklistId = jdbc.queryForObject("""
                INSERT INTO checklist (session_id, member_id, is_fallback)
                VALUES (?, ?, false)
                RETURNING id
                """, Long.class, sessionId, memberId);
        // The checklist above was not generated through the service, so it has no run;
        // keep it out of I5 by dating it before the history tables existed.
        jdbc.update("UPDATE checklist SET generated_at = TIMESTAMPTZ '2000-01-01' WHERE id = ?",
                checklistId);
        checklistItemId = jdbc.queryForObject("""
                INSERT INTO checklist_item (checklist_id, category, title, display_order)
                VALUES (?, 'TRANSPORT', '대중교통 접근성을 확인했나요?', 1)
                RETURNING id
                """, Long.class, checklistId);
        jdbc.update("""
                INSERT INTO checklist_answer (checklist_item_id, is_completed, completed_at)
                VALUES (?, true, ?)
                """, checklistItemId, RECORDED_AT);
        fieldRecordId = jdbc.queryForObject("""
                INSERT INTO field_record (
                    session_id, checklist_item_id, author_id, source_type,
                    text_content, client_request_id, created_at, updated_at
                ) VALUES (?, ?, ?, 'TEXT', '역이 가깝습니다.', ?, ?, ?)
                RETURNING id
                """, Long.class, sessionId, checklistItemId, memberId,
                UUID.randomUUID().toString(), RECORDED_AT, RECORDED_AT);
    }

    private void cleanup() {
        jdbc.update("TRUNCATE ai_execution_event, ai_execution_attempt, ai_execution_run");
        jdbc.update("""
                DELETE FROM notification
                WHERE recipient_id IN (
                    SELECT id FROM member WHERE email LIKE 'admin002-flow-%@test.local')
                   OR actor_id IN (
                    SELECT id FROM member WHERE email LIKE 'admin002-flow-%@test.local')
                """);
        jdbc.update("DELETE FROM post");
        jdbc.update("DELETE FROM report_evidence");
        jdbc.update("DELETE FROM report");
        jdbc.update("DELETE FROM field_record");
        jdbc.update("DELETE FROM checklist_generation_progress");
        jdbc.update("DELETE FROM checklist_answer");
        jdbc.update("DELETE FROM checklist_item");
        jdbc.update("DELETE FROM checklist");
        jdbc.update("DELETE FROM field_participant");
        jdbc.update("DELETE FROM field_session");
        jdbc.update("DELETE FROM study_member");
        jdbc.update("DELETE FROM study WHERE title = 'admin002-flow'");
        jdbc.update("DELETE FROM apartment WHERE name = 'ADMIN002-FLOW'");
        jdbc.update("DELETE FROM member WHERE email LIKE 'admin002-flow-%@test.local'");
    }
}

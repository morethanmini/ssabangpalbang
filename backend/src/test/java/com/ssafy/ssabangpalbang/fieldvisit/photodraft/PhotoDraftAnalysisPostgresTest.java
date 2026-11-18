package com.ssafy.ssabangpalbang.fieldvisit.photodraft;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJobStage;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.integration.PhotoJobDispatchPort;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.integration.kafka.PhotoJobResultMessage;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.service.PhotoJobResultHandler;
import com.ssafy.ssabangpalbang.fieldvisit.stt.integration.SttAudioDeletionPort;
import com.ssafy.ssabangpalbang.fieldvisit.stt.integration.SttDispatchPort;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.media.service.GatewayMediaAccessUrlProvider;
import com.ssafy.ssabangpalbang.media.service.MediaAccessUrl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.images.builder.ImageFromDockerfile;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.nio.file.Path;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * BE-076(S15P31F104-236) 2단계: 사진 초안 AI 분석(관찰 → 항목 추천)을 실제 PostgreSQL(Flyway 전체, V89 포함)에서 검증한다.
 * 워커 결과는 결과 처리기를 직접 불러 흉내 낸다. 값은 모두 지어낸 것이다.
 */
@Tag("postgres")
@SpringBootTest(properties = {
        "spring.kafka.listener.auto-startup=false",
        "management.health.redis.enabled=false",
        "ssabangpalbang.fieldvisit.photo-job.enabled=true",
        "ssabangpalbang.fieldvisit.photo-job.request-topic=photo-analysis-test.request",
        "ssabangpalbang.fieldvisit.photo-job.result-topic=photo-analysis-test.result",
        "ssabangpalbang.fieldvisit.photo-job.result-dlt-topic=photo-analysis-test.result.dlt",
        "ssabangpalbang.fieldvisit.photo-job.consumer-group=photo-analysis-test",
        "ssabangpalbang.fieldvisit.photo-job.outbox-poll-interval=1h",
        "ssabangpalbang.fieldvisit.photo-job.watchdog-interval=1h",
        "ssabangpalbang.fieldvisit.photo-draft-analysis.enabled=true",
        "ssabangpalbang.fieldvisit.photo-draft-analysis.catalog-suggestion-enabled=true",
        "ssabangpalbang.deidentification.enabled=true",
        "ssabangpalbang.deidentification.token=" + PhotoDraftAnalysisPostgresTest.WORKER_TOKEN
})
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Testcontainers
class PhotoDraftAnalysisPostgresTest {

    static final String WORKER_TOKEN = "test-worker-token-0123456789abcdef";

    private static final OffsetDateTime DONE = OffsetDateTime.parse("2026-10-30T20:00:05+09:00");
    private static final PhotoJobResultMessage.Meta META = new PhotoJobResultMessage.Meta("test-model", "v1");

    @Container
    static final PostgreSQLContainer<?> POSTGRES = buildContainer();

    private static PostgreSQLContainer<?> buildContainer() {
        ImageFromDockerfile image = new ImageFromDockerfile(
                "ssabangpalbang-postgres-test", false
        ).withDockerfile(Path.of("..", "infra", "postgres", "Dockerfile"));
        String imageId = image.get();
        return new PostgreSQLContainer<>(
                DockerImageName.parse(imageId).asCompatibleSubstituteFor("postgres")
        )
                .withDatabaseName("ssabangpalbang_test")
                .withUsername("test")
                .withPassword("test");
    }

    @DynamicPropertySource
    static void registerDynamicProperties(DynamicPropertyRegistry registry) {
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

    @MockitoBean
    private GatewayMediaAccessUrlProvider mediaAccessUrlProvider;

    @MockitoBean
    private SttDispatchPort sttDispatchPort;

    @MockitoBean
    private SttAudioDeletionPort sttAudioDeletionPort;

    @MockitoBean
    private PhotoJobDispatchPort photoJobDispatchPort;

    @Autowired
    private PhotoDraftService photoDraftService;

    @Autowired
    private PhotoDraftApplyService photoDraftApplyService;

    @Autowired
    private PhotoJobResultHandler resultHandler;

    @Autowired
    private PhotoObservationTaskService observationTasks;

    @Autowired
    private com.ssafy.ssabangpalbang.fieldvisit.service.ChecklistItemAddService checklistItemAddService;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    private Long studyId;
    private Long memberId;
    private Long sessionId;
    private Long itemA;
    private Long itemB;
    private Long otherMembersItem;
    private Long myChecklistId;
    private Long photoFileId;

    @BeforeEach
    void setUp() {
        cleanup();
        seed();
        when(mediaAccessUrlProvider.issue(anyLong()))
                .thenReturn(new MediaAccessUrl("https://storage.test/signed", Instant.parse("2026-10-30T12:00:00Z")));
    }

    @Test
    void 접수하면_분석_중이고_관찰_작업은_Kafka로_보내지_않고_GPU_워커가_맡을_때까지_기다린다() {
        PhotoDraftResponse created = create();

        assertThat(created.status()).isEqualTo("ANALYZING");
        assertThat(created.analysis().state()).isEqualTo("RUNNING");
        assertThat(count("SELECT count(*) FROM photo_job WHERE draft_id = ? AND stage = 'OBSERVATION' "
                + "AND field_record_id IS NULL AND status = 'PENDING' AND last_dispatched_at IS NOT NULL",
                created.draftId())).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM photo_job_outbox")).isZero();
    }

    @Test
    void 워커는_토큰이_있어야_관찰_작업을_맡고_맡은_작업은_다른_워커에게_가지_않는다() throws Exception {
        Long draftId = create().draftId();
        String body = "{\"workerId\":\"gpu-1\"}";

        mockMvc.perform(post("/internal/v1/deidentification/observation-tasks/claim")
                        .contentType("application/json").content(body))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/internal/v1/deidentification/observation-tasks/claim")
                        .header("Authorization", "Bearer " + WORKER_TOKEN)
                        .contentType("application/json").content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.draftId").value(draftId))
                .andExpect(jsonPath("$.data.attemptNo").value(1))
                .andExpect(jsonPath("$.data.photoVersion").value("file-" + photoFileId))
                .andExpect(jsonPath("$.data.downloadUrl").value("https://storage.test/signed"));

        assertThat(jdbcTemplate.queryForObject("SELECT status FROM photo_job WHERE draft_id = ?",
                String.class, draftId)).isEqualTo("PROCESSING");
        mockMvc.perform(post("/internal/v1/deidentification/observation-tasks/claim")
                        .header("Authorization", "Bearer " + WORKER_TOKEN)
                        .contentType("application/json").content(body))
                .andExpect(status().isNoContent());
    }

    @Test
    void 워커가_돌려준_관찰문으로_항목_추천을_넣고_지난_attempt는_거부한다() {
        Long draftId = create().draftId();
        String jobId = observationTasks.claim().orElseThrow().jobId();
        var result = new PhotoJobResultMessage.Observation(PhotoJobResultMessage.AnalysisState.SUCCEEDED,
                List.of(new PhotoJobResultMessage.ObservationItem("obs-1", "물 고임")), META);

        assertThatThrownBy(() -> observationTasks.complete(jobId, 9, result))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.DEID_LEASE_INVALID);
        observationTasks.complete(jobId, 1, result);
        observationTasks.complete(jobId, 1, result);

        assertThat(count("SELECT count(*) FROM field_photo_draft_observation WHERE draft_id = ?", draftId))
                .isEqualTo(1);
        assertThat(count("SELECT count(*) FROM photo_job_outbox o JOIN photo_job j ON j.id = o.photo_job_id "
                + "WHERE j.draft_id = ? AND j.stage = 'ITEM_SUGGESTION'", draftId)).isEqualTo(1);
    }

    @Test
    void 워커_실패와_받을_수_없는_사진은_초안을_READY_FAILED로_끝낸다() {
        Long reported = create().draftId();
        String jobId = observationTasks.claim().orElseThrow().jobId();
        observationTasks.fail(jobId, 1, "VLM_TIMEOUT", "timeout", true);
        assertThat(get(reported).analysis().failCode()).isEqualTo("VLM_TIMEOUT");

        Long other = jdbcTemplate.queryForObject("""
                INSERT INTO file_meta (owner_id, study_id, file_usage, original_name, s3_key, content_type,
                                       size_bytes, upload_status)
                VALUES (?, ?, 'FIELD_PHOTO', 'p.jpg', ?, 'image/jpeg', 10, 'COMPLETED')
                RETURNING id
                """, Long.class, memberId, studyId, "field/" + UUID.randomUUID() + ".jpg");
        Long unavailable = photoDraftService.create(studyId, memberId,
                new PhotoDraftCreateRequest(UUID.randomUUID().toString(), other)).body().draftId();
        jdbcTemplate.update("UPDATE file_meta SET deleted_at = now() WHERE id = ?", other);

        assertThat(observationTasks.claim()).isEmpty();
        assertThat(get(unavailable).status()).isEqualTo("READY");
        assertThat(get(unavailable).analysis().failCode()).isEqualTo("PHOTO_NOT_FOUND");
    }

    @Test
    void 관찰문을_저장하고_내_항목만_후보로_보내며_검증한_추천만_저장해_READY가_된다() throws Exception {
        Long draftId = create().draftId();

        observe(draftId, PhotoJobResultMessage.AnalysisState.SUCCEEDED, List.of(
                new PhotoJobResultMessage.ObservationItem("obs-1", "배수구 주변에 물이 고여 있음"),
                new PhotoJobResultMessage.ObservationItem("obs-2", "외벽 일부 칠이 벗겨짐"),
                new PhotoJobResultMessage.ObservationItem("obs-1", "중복 관찰")
        ));

        assertThat(get(draftId).status()).isEqualTo("ANALYZING");
        assertThat(jdbcTemplate.queryForList(
                "SELECT observation_id FROM field_photo_draft_observation WHERE draft_id = ? ORDER BY display_order",
                String.class, draftId)).containsExactly("obs-1", "obs-2");
        JsonNode payload = latestPayload(draftId, "ITEM_SUGGESTION");
        assertThat(payload.get("observations")).hasSize(2);
        List<Long> candidateIds = objectMapper.convertValue(
                payload.get("candidates").findValues("checklistItemId"), objectMapper.getTypeFactory()
                        .constructCollectionType(List.class, Long.class));
        assertThat(candidateIds).contains(itemA, itemB).doesNotContain(otherMembersItem);

        suggest(draftId, PhotoJobResultMessage.AnalysisState.SUCCEEDED, List.of(
                suggestion("obs-1", itemA, "배수구 물 고임", "LOW"),
                suggestion("obs-1", otherMembersItem, "남의 항목", "LOW"),
                suggestion("obs-9", itemB, "없는 관찰", "MEDIUM"),
                suggestion("obs-2", itemA, "같은 항목 중복", "HIGH")
        ));

        PhotoDraftResponse ready = get(draftId);
        assertThat(ready.status()).isEqualTo("READY");
        assertThat(ready.analysis().state()).isEqualTo("SUCCEEDED");
        assertThat(ready.suggestionVersion()).hasSize(64);
        assertThat(ready.suggestions()).singleElement()
                .satisfies(s -> {
                    assertThat(s.checklistItemId()).isEqualTo(itemA);
                    assertThat(s.observationId()).isEqualTo("obs-1");
                    assertThat(s.uncertainty()).isEqualTo("LOW");
                });
        assertThat(jdbcTemplate.queryForObject(
                "SELECT model_version FROM photo_job WHERE draft_id = ? AND stage = 'ITEM_SUGGESTION'",
                String.class, draftId)).isEqualTo("test-model");

        // AI는 제안만 한다: 사용자가 적용해야 기록이 생기고, 쓴 관찰 ID가 출처로 남는다.
        assertThat(count("SELECT count(*) FROM field_record WHERE source_photo_draft_id = ?", draftId)).isZero();
        photoDraftApplyService.apply(studyId, memberId, draftId, new PhotoDraftApplyRequest(
                UUID.randomUUID().toString(), ready.suggestionVersion(),
                List.of(new PhotoDraftApplyRequest.Entry(itemA, "배수구 물 고임", "obs-1", true))
        ));
        assertThat(count("SELECT count(*) FROM field_record WHERE source_photo_draft_id = ? "
                + "AND source_observation_id = 'obs-1'", draftId)).isEqualTo(2);
    }

    @Test
    void 관찰문이_없으면_추천_없이_READY이고_대체_결과는_FALLBACK으로_보인다() {
        Long draftId = create().draftId();

        observe(draftId, PhotoJobResultMessage.AnalysisState.FALLBACK, List.of());

        PhotoDraftResponse ready = get(draftId);
        assertThat(ready.status()).isEqualTo("READY");
        assertThat(ready.analysis().state()).isEqualTo("FALLBACK");
        assertThat(ready.suggestions()).isEmpty();
        assertThat(ready.suggestionVersion()).isNull();
        assertThat(count("SELECT count(*) FROM photo_job WHERE draft_id = ? AND stage = 'ITEM_SUGGESTION'",
                draftId)).isZero();
    }

    @Test
    void 맞는_항목이_없으면_SUCCEEDED와_빈_목록이다() {
        Long draftId = create().draftId();
        observe(draftId, PhotoJobResultMessage.AnalysisState.SUCCEEDED,
                List.of(new PhotoJobResultMessage.ObservationItem("obs-1", "하늘이 맑음")));

        suggest(draftId, PhotoJobResultMessage.AnalysisState.SUCCEEDED, List.of());

        PhotoDraftResponse ready = get(draftId);
        assertThat(ready.status()).isEqualTo("READY");
        assertThat(ready.analysis().state()).isEqualTo("SUCCEEDED");
        assertThat(ready.suggestions()).isEmpty();
    }

    @Test
    void 분석이_실패하면_기본_항목_없이_READY와_FAILED이고_직접_골라_적용할_수_있다() {
        Long draftId = create().draftId();
        String jobId = jobId(draftId, "OBSERVATION");

        resultHandler.handleFailure(jobId, 1, PhotoJobStage.OBSERVATION, "VLM_TIMEOUT", "timeout", true, DONE);

        PhotoDraftResponse failed = get(draftId);
        assertThat(failed.status()).isEqualTo("READY");
        assertThat(failed.analysis().state()).isEqualTo("FAILED");
        assertThat(failed.analysis().failCode()).isEqualTo("VLM_TIMEOUT");
        assertThat(failed.suggestions()).isEmpty();
        photoDraftApplyService.apply(studyId, memberId, draftId, new PhotoDraftApplyRequest(
                UUID.randomUUID().toString(), null,
                List.of(new PhotoDraftApplyRequest.Entry(itemB, "직접 쓴 관찰", null, false))
        ));
        assertThat(get(draftId).status()).isEqualTo("APPLIED");
    }

    @Test
    void 분석_중에_취소하면_작업이_취소되고_늦게_온_결과는_반영하지_않는다() {
        Long draftId = create().draftId();
        String jobId = jobId(draftId, "OBSERVATION");

        photoDraftService.cancel(studyId, memberId, draftId);
        PhotoJobResultHandler.Outcome outcome = resultHandler.handleObservationCompleted(jobId, 1,
                new PhotoJobResultMessage.Observation(PhotoJobResultMessage.AnalysisState.SUCCEEDED,
                        List.of(new PhotoJobResultMessage.ObservationItem("obs-1", "늦은 관찰")), META), DONE);

        assertThat(outcome).isEqualTo(PhotoJobResultHandler.Outcome.IGNORED_DUPLICATE);
        assertThat(get(draftId).status()).isEqualTo("CANCELED");
        assertThat(jdbcTemplate.queryForObject("SELECT status FROM photo_job WHERE job_id = ?", String.class, jobId))
                .isEqualTo("CANCELED");
        assertThat(count("SELECT count(*) FROM field_photo_draft_observation WHERE draft_id = ?", draftId)).isZero();
    }

    @Test
    void 분석_중에_직접_적용하면_남은_작업을_멈추고_늦은_추천은_반영하지_않는다() {
        Long draftId = create().draftId();
        observe(draftId, PhotoJobResultMessage.AnalysisState.SUCCEEDED,
                List.of(new PhotoJobResultMessage.ObservationItem("obs-1", "물 고임")));
        String suggestionJob = jobId(draftId, "ITEM_SUGGESTION");

        photoDraftApplyService.apply(studyId, memberId, draftId, new PhotoDraftApplyRequest(
                UUID.randomUUID().toString(), null,
                List.of(new PhotoDraftApplyRequest.Entry(itemA, "직접", null, false))
        ));
        resultHandler.handleSuggestionCompleted(suggestionJob, 1, new PhotoJobResultMessage.Suggestion(
                PhotoJobResultMessage.AnalysisState.SUCCEEDED,
                List.of(suggestion("obs-1", itemA, "늦은 추천", "LOW")), META), DONE);

        assertThat(get(draftId).status()).isEqualTo("APPLIED");
        assertThat(count("SELECT count(*) FROM field_photo_draft_suggestion WHERE draft_id = ?", draftId)).isZero();
        assertThat(jdbcTemplate.queryForObject("SELECT status FROM photo_job WHERE job_id = ?",
                String.class, suggestionJob)).isEqualTo("CANCELED");
    }

    @Test
    void 전체_목록_추천이_켜지면_v3로_사진으로_기록할_수_있고_내_체크리스트에_없는_목록_항목만_후보로_보낸다() throws Exception {
        Long draftId = create().draftId();
        observe(draftId, PhotoJobResultMessage.AnalysisState.SUCCEEDED,
                List.of(new PhotoJobResultMessage.ObservationItem("obs-1", "역 출구가 가까움")));

        JsonNode payload = latestPayload(draftId, "ITEM_SUGGESTION");
        assertThat(payload.get("schemaVersion").asInt()).isEqualTo(3);
        List<String> codes = payload.get("catalogCandidates").findValuesAsText("itemCode");
        // v3 목록 300개 중 사진 기록 가능 226개, 그중 내 체크리스트 제목(TRN_003) 1개를 뺀다.
        // TRN_002 '승강장까지 추가 이동 시간'은 사진으로 답할 수 없어(evidenceTypes에 PHOTO 없음) 빠진다.
        assertThat(codes).hasSize(225).contains("TRN_006").doesNotContain("TRN_003", "TRN_002");
        assertThat(payload.get("catalogCandidates").get(0).fieldNames()).toIterable()
                .containsExactly("itemCode", "category", "question");
    }

    @Test
    void 내_체크리스트_후보가_없어도_목록_후보가_있으면_추천_작업을_보낸다() throws Exception {
        jdbcTemplate.update("DELETE FROM checklist_item WHERE checklist_id = ?", myChecklistId);
        Long draftId = create().draftId();
        observe(draftId, PhotoJobResultMessage.AnalysisState.SUCCEEDED,
                List.of(new PhotoJobResultMessage.ObservationItem("obs-1", "역 출구가 가까움")));

        JsonNode payload = latestPayload(draftId, "ITEM_SUGGESTION");
        assertThat(payload.get("candidates")).isEmpty();
        assertThat(payload.get("catalogCandidates")).hasSize(226);
    }

    @Test
    void 목록_추천은_HIGH와_후보_밖_1차에_쓴_관찰문을_버리고_3개까지만_저장하며_1차는_관찰문을_여러_항목에_붙인다() {
        Long draftId = create().draftId();
        observe(draftId, PhotoJobResultMessage.AnalysisState.SUCCEEDED, List.of(
                new PhotoJobResultMessage.ObservationItem("obs-1", "곰팡이"),
                new PhotoJobResultMessage.ObservationItem("obs-2", "역 출구"),
                new PhotoJobResultMessage.ObservationItem("obs-3", "승강장"),
                new PhotoJobResultMessage.ObservationItem("obs-4", "혼잡"),
                new PhotoJobResultMessage.ObservationItem("obs-5", "버스"),
                new PhotoJobResultMessage.ObservationItem("obs-6", "자전거")
        ));

        suggest(draftId, PhotoJobResultMessage.AnalysisState.SUCCEEDED, List.of(
                checklistSuggestion("obs-1", itemA, "LOW"),
                checklistSuggestion("obs-1", itemB, "MEDIUM"),
                catalogSuggestion("obs-1", "TRN_006", "LOW"),      // 1차에 쓴 관찰문
                catalogSuggestion("obs-2", "TRN_003", "LOW"),      // 내 체크리스트 제목
                catalogSuggestion("obs-2", "TRN_002", "LOW"),      // 사진으로 기록할 수 없는 항목
                catalogSuggestion("obs-2", "TRN_006", "MEDIUM"),
                catalogSuggestion("obs-2", "TRN_007", "LOW"),      // 같은 관찰문 두 번째
                catalogSuggestion("obs-3", "TRN_007", "HIGH"),
                catalogSuggestion("obs-3", "NOPE_999", "LOW"),
                catalogSuggestion("obs-4", "TRN_007", "LOW"),
                catalogSuggestion("obs-5", "TRN_009", "LOW"),
                catalogSuggestion("obs-6", "TRN_010", "LOW"),      // 3개 넘음
                new PhotoJobResultMessage.SuggestionItem("obs-6", itemA, "둘 다", "r", "LOW", false, "TRN_014")
        ));

        PhotoDraftResponse ready = get(draftId);
        assertThat(ready.suggestions()).extracting(PhotoDraftResponse.Suggestion::observationId)
                .containsExactly("obs-1", "obs-1", "obs-2", "obs-4", "obs-5");
        assertThat(ready.suggestions()).filteredOn(s -> !s.inChecklist())
                .extracting(PhotoDraftResponse.Suggestion::itemCode)
                .containsExactly("TRN_006", "TRN_007", "TRN_009");
        PhotoDraftResponse.Suggestion catalog = ready.suggestions().get(2);
        assertThat(catalog.checklistItemId()).isNull();
        assertThat(catalog.itemCategory()).isEqualTo("교통 접근");
        assertThat(catalog.itemTitle()).isEqualTo("정류장 접근 안전성");

        // 앱 흐름: 목록 항목을 추가해 받은 ID로 그 관찰 ID와 함께 적용한다.
        Long added = checklistItemAddService.add(studyId, memberId, "TRN_006").body().checklistItemId();
        photoDraftApplyService.apply(studyId, memberId, draftId, new PhotoDraftApplyRequest(
                UUID.randomUUID().toString(), ready.suggestionVersion(),
                List.of(new PhotoDraftApplyRequest.Entry(added, "정류장 가는 길이 좁다", "obs-2", true))
        ));
        assertThat(count("SELECT count(*) FROM field_record WHERE source_photo_draft_id = ? "
                + "AND checklist_item_id = ? AND source_observation_id = 'obs-2'", draftId, added)).isEqualTo(2);
    }

    private static PhotoJobResultMessage.SuggestionItem checklistSuggestion(
            String observationId, Long itemId, String uncertainty
    ) {
        return new PhotoJobResultMessage.SuggestionItem(observationId, itemId, "관찰", "관련", uncertainty, true, null);
    }

    private static PhotoJobResultMessage.SuggestionItem catalogSuggestion(
            String observationId, String itemCode, String uncertainty
    ) {
        return new PhotoJobResultMessage.SuggestionItem(observationId, null, "관찰", "관련", uncertainty, false, itemCode);
    }

    private PhotoDraftResponse create() {
        return photoDraftService.create(studyId, memberId,
                new PhotoDraftCreateRequest(UUID.randomUUID().toString(), photoFileId)).body();
    }

    private PhotoDraftResponse get(Long draftId) {
        return photoDraftService.get(studyId, memberId, draftId);
    }

    private void observe(
            Long draftId,
            PhotoJobResultMessage.AnalysisState state,
            List<PhotoJobResultMessage.ObservationItem> observations
    ) {
        assertThat(resultHandler.handleObservationCompleted(jobId(draftId, "OBSERVATION"), 1,
                new PhotoJobResultMessage.Observation(state, observations, META), DONE))
                .isEqualTo(PhotoJobResultHandler.Outcome.APPLIED);
    }

    private void suggest(
            Long draftId,
            PhotoJobResultMessage.AnalysisState state,
            List<PhotoJobResultMessage.SuggestionItem> suggestions
    ) {
        assertThat(resultHandler.handleSuggestionCompleted(jobId(draftId, "ITEM_SUGGESTION"), 1,
                new PhotoJobResultMessage.Suggestion(state, suggestions, META), DONE))
                .isEqualTo(PhotoJobResultHandler.Outcome.APPLIED);
    }

    private static PhotoJobResultMessage.SuggestionItem suggestion(
            String observationId, Long itemId, String text, String uncertainty
    ) {
        return new PhotoJobResultMessage.SuggestionItem(observationId, itemId, text, "관련 항목", uncertainty);
    }

    private String jobId(Long draftId, String stage) {
        return jdbcTemplate.queryForObject("SELECT job_id FROM photo_job WHERE draft_id = ? AND stage = ?",
                String.class, draftId, stage);
    }

    private JsonNode latestPayload(Long draftId, String stage) throws Exception {
        String payload = jdbcTemplate.queryForObject("""
                SELECT o.request_payload FROM photo_job_outbox o JOIN photo_job j ON j.id = o.photo_job_id
                WHERE j.draft_id = ? AND j.stage = ? ORDER BY o.id DESC LIMIT 1
                """, String.class, draftId, stage);
        return objectMapper.readTree(payload);
    }

    private long count(String sql, Object... args) {
        Long value = jdbcTemplate.queryForObject(sql, Long.class, args);
        return value == null ? 0 : value;
    }

    private void seed() {
        Long apartmentId = jdbcTemplate.queryForObject("""
                INSERT INTO apartment (complex_code, name, longitude, latitude)
                VALUES (?, 'BE076A', 127.0, 37.5) RETURNING id
                """, Long.class, "BE076A-" + UUID.randomUUID());
        memberId = insertMember("be076a-me");
        Long otherMemberId = insertMember("be076a-other");
        studyId = jdbcTemplate.queryForObject("""
                INSERT INTO study (apartment_id, leader_id, goal, capacity, title, status)
                VALUES (?, ?, 'goal', 5, 'be076a', 'IN_PROGRESS') RETURNING id
                """, Long.class, apartmentId, memberId);
        jdbcTemplate.update("""
                INSERT INTO study_member (study_id, member_id, status)
                VALUES (?, ?, 'ACTIVE'), (?, ?, 'ACTIVE')
                """, studyId, memberId, studyId, otherMemberId);
        sessionId = jdbcTemplate.queryForObject("""
                INSERT INTO field_session (study_id, status) VALUES (?, 'IN_PROGRESS') RETURNING id
                """, Long.class, studyId);
        jdbcTemplate.update("""
                INSERT INTO field_participant (session_id, member_id, status)
                VALUES (?, ?, 'IN_PROGRESS'), (?, ?, 'IN_PROGRESS')
                """, sessionId, memberId, sessionId, otherMemberId);
        Long checklistId = insertChecklist(memberId);
        myChecklistId = checklistId;
        itemA = insertItem(checklistId, "배수", 1);
        itemB = insertItem(checklistId, "외벽", 2);
        // 전체 목록 TRN_003(사진 기록 가능)과 같은 제목: 목록 후보에서 빠져야 한다.
        insertItem(checklistId, "역 접근 편의", 3);
        otherMembersItem = insertItem(insertChecklist(otherMemberId), "남의 항목", 1);
        photoFileId = jdbcTemplate.queryForObject("""
                INSERT INTO file_meta (owner_id, study_id, file_usage, original_name, s3_key, content_type,
                                       size_bytes, upload_status)
                VALUES (?, ?, 'FIELD_PHOTO', 'p.jpg', ?, 'image/jpeg', 10, 'COMPLETED')
                RETURNING id
                """, Long.class, memberId, studyId, "field/" + UUID.randomUUID() + ".jpg");
    }

    private Long insertChecklist(Long member) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO checklist (session_id, member_id, is_fallback) VALUES (?, ?, false) RETURNING id
                """, Long.class, sessionId, member);
    }

    private Long insertItem(Long checklistId, String title, int order) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO checklist_item (checklist_id, category, title, display_order)
                VALUES (?, '단지 외부', ?, ?) RETURNING id
                """, Long.class, checklistId, title, order);
    }

    private Long insertMember(String prefix) {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        return jdbcTemplate.queryForObject("""
                INSERT INTO member (email, nickname, age_group_public_agreed, service_notification_agreed,
                                    ad_notification_agreed)
                VALUES (?, ?, false, true, false) RETURNING id
                """, Long.class, prefix + "-" + suffix + "@test.local", prefix + suffix);
    }

    private void cleanup() {
        for (String table : List.of("photo_job_outbox", "photo_job", "field_record", "field_photo_draft_suggestion",
                "field_photo_draft_observation", "field_photo_draft", "checklist_answer", "checklist_item",
                "checklist", "field_participant", "field_session", "report", "file_meta", "study_member")) {
            jdbcTemplate.update("DELETE FROM " + table);
        }
        jdbcTemplate.update("DELETE FROM study WHERE title = 'be076a'");
        jdbcTemplate.update("DELETE FROM apartment WHERE name = 'BE076A'");
        jdbcTemplate.update("DELETE FROM member WHERE email LIKE 'be076a-%@test.local'");
    }
}

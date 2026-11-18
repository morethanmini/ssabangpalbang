package com.ssafy.ssabangpalbang.fieldvisit.photodraft;

import com.ssafy.ssabangpalbang.fieldvisit.dto.request.FieldRecordUpdateRequest;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.integration.PhotoJobDispatchPort;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.service.PhotoJobService;
import com.ssafy.ssabangpalbang.fieldvisit.service.FieldRecordService;
import com.ssafy.ssabangpalbang.fieldvisit.stt.integration.SttAudioDeletionPort;
import com.ssafy.ssabangpalbang.fieldvisit.stt.integration.SttDispatchPort;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.media.service.GatewayMediaAccessUrlProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.images.builder.ImageFromDockerfile;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.nio.file.Path;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * BE-076(S15P31F104-236) 사진 초안 접수·적용을 실제 PostgreSQL(Flyway 전체)에서 검증한다. 값은 모두 지어낸 것이다.
 */
@Tag("postgres")
@SpringBootTest(properties = {
        "spring.kafka.listener.auto-startup=false",
        "management.health.redis.enabled=false",
        "ssabangpalbang.fieldvisit.photo-job.enabled=true",
        "ssabangpalbang.fieldvisit.photo-job.request-topic=photo-draft-test.request",
        "ssabangpalbang.fieldvisit.photo-job.result-topic=photo-draft-test.result",
        "ssabangpalbang.fieldvisit.photo-job.result-dlt-topic=photo-draft-test.result.dlt",
        "ssabangpalbang.fieldvisit.photo-job.consumer-group=photo-draft-test",
        // 발행은 가짜 포트로 대신하고, 이 테스트는 작업 행만 본다.
        "ssabangpalbang.fieldvisit.photo-job.outbox-poll-interval=1h",
        "ssabangpalbang.fieldvisit.photo-job.watchdog-interval=1h"
})
@ActiveProfiles("test")
@Testcontainers
class PhotoDraftPostgresTest {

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
    private PhotoJobService photoJobService;

    @Autowired
    private FieldRecordService fieldRecordService;

    @Autowired
    private PhotoDraftService photoDraftService;

    @Autowired
    private PhotoDraftApplyService photoDraftApplyService;

    @Autowired
    private PhotoDraftExpiryScheduler photoDraftExpiryScheduler;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private Long studyId;
    private Long memberId;
    private Long otherMemberId;
    private Long sessionId;
    private Long itemA;
    private Long itemB;
    private Long itemUntouched;
    private Long otherMembersItem;
    private Long photoFileId;

    @BeforeEach
    void setUp() {
        cleanup();
        seed();
    }

    @Test
    void 두_항목에_적용하면_사진_연결과_관찰문과_완료가_함께_반영되고_고르지_않은_항목은_그대로다() {
        jdbcTemplate.update("""
                INSERT INTO field_record (session_id, checklist_item_id, author_id, source_type, text_content,
                                          client_request_id)
                VALUES (?, ?, ?, 'TEXT', '기존 메모', ?)
                """, sessionId, itemA, memberId, UUID.randomUUID().toString());
        Long draftId = createDraft();

        PhotoDraftApplyService.ApplyResult result = apply(draftId, UUID.randomUUID().toString(), List.of(
                entry(itemA, "주차장 입구에 물이 고여 있음", true),
                entry(itemB, "벽에 금이 보임", false)
        ));

        assertThat(result.replayed()).isFalse();
        assertThat(result.body().status()).isEqualTo("APPLIED");
        assertThat(result.body().records()).hasSize(2)
                .allSatisfy(item -> {
                    assertThat(item.photoRecordId()).isNotNull();
                    assertThat(item.textRecordId()).isNotNull();
                });
        assertThat(count("SELECT COUNT(*) FROM field_record WHERE source_photo_draft_id = ? AND source_type = 'PHOTO' "
                + "AND photo_file_id = ?", draftId, photoFileId)).isEqualTo(2);
        assertThat(count("SELECT COUNT(*) FROM field_record WHERE source_photo_draft_id = ? AND source_type = 'TEXT'",
                draftId)).isEqualTo(2);
        assertThat(count("SELECT COUNT(*) FROM field_record WHERE text_content = '기존 메모'")).isEqualTo(1);
        assertThat(completed(itemA)).isTrue();
        assertThat(count("SELECT COUNT(*) FROM checklist_answer WHERE checklist_item_id = ?", itemB)).isZero();
        assertThat(count("SELECT COUNT(*) FROM field_record WHERE checklist_item_id = ?", itemUntouched)).isZero();
        assertThat(photoDraftService.get(studyId, memberId, draftId).appliedRecords()).hasSize(2);
    }

    @Test
    void 같은_키_재전송은_처음_결과를_주고_다른_내용이나_새_키는_막으며_기록을_더_만들지_않는다() {
        Long draftId = createDraft();
        String key = UUID.randomUUID().toString();
        List<PhotoDraftApplyRequest.Entry> entries = List.of(entry(itemA, "관찰", true));
        PhotoDraftApplyService.ApplyResult first = apply(draftId, key, entries);

        PhotoDraftApplyService.ApplyResult replay = apply(draftId, key, entries);

        assertThat(replay.replayed()).isTrue();
        assertThat(replay.body().records()).isEqualTo(first.body().records());
        assertError(() -> apply(draftId, key, List.of(entry(itemA, "다른 관찰", true))),
                ErrorCode.FIELD_PHOTO_DRAFT_APPLY_CONFLICT);
        assertError(() -> apply(draftId, UUID.randomUUID().toString(), entries),
                ErrorCode.FIELD_PHOTO_DRAFT_ALREADY_APPLIED);
        assertThat(count("SELECT COUNT(*) FROM field_record WHERE source_photo_draft_id = ?", draftId)).isEqualTo(2);
    }

    @Test
    void 다른_초안에_쓴_적용_키는_다시_쓸_수_없다() {
        String key = UUID.randomUUID().toString();
        apply(createDraft(), key, List.of(entry(itemA, "관찰", true)));
        Long other = photoDraftService.create(studyId, memberId,
                new PhotoDraftCreateRequest(UUID.randomUUID().toString(), insertPhoto(memberId))).body().draftId();

        assertError(() -> apply(other, key, List.of(entry(itemB, "관찰", true))),
                ErrorCode.FIELD_PHOTO_DRAFT_APPLY_CONFLICT);
    }

    @Test
    void 완료를_고르지_않아도_이미_완료된_항목은_완료로_남고_추천을_안_쓰면_관찰_ID가_없다() {
        jdbcTemplate.update("INSERT INTO checklist_answer (checklist_item_id, is_completed, completed_at) "
                + "VALUES (?, true, now())", itemA);
        Long draftId = createDraft();

        PhotoDraftApplyService.ApplyResult result = apply(draftId, UUID.randomUUID().toString(),
                List.of(entry(itemA, "관찰", false)));

        assertThat(result.body().records().get(0).completed()).isTrue();
        assertThat(completed(itemA)).isTrue();
        assertThat(count("SELECT COUNT(*) FROM field_record WHERE source_photo_draft_id = ? "
                + "AND source_observation_id IS NULL", draftId)).isEqualTo(2);
    }

    @Test
    void 같은_사진을_새_키로_다시_접수하면_기존_초안을_돌려주고_취소_뒤에는_새로_만든다() {
        Long first = createDraft();

        PhotoDraftService.CreateResult again = photoDraftService.create(studyId, memberId,
                new PhotoDraftCreateRequest(UUID.randomUUID().toString(), photoFileId));
        assertThat(again.created()).isFalse();
        assertThat(again.body().draftId()).isEqualTo(first);

        photoDraftService.cancel(studyId, memberId, first);
        PhotoDraftService.CreateResult fresh = photoDraftService.create(studyId, memberId,
                new PhotoDraftCreateRequest(UUID.randomUUID().toString(), photoFileId));
        assertThat(fresh.created()).isTrue();
        assertThat(fresh.body().draftId()).isNotEqualTo(first);
    }

    @Test
    void 항목_하나라도_틀리면_아무것도_바꾸지_않는다() {
        Long draftId = createDraft();

        assertError(() -> apply(draftId, UUID.randomUUID().toString(), List.of(
                entry(itemA, "관찰", true),
                entry(otherMembersItem, "남의 항목", true)
        )), ErrorCode.CHECKLIST_ITEM_ACCESS_DENIED);
        assertError(() -> apply(draftId, UUID.randomUUID().toString(), List.of(
                entry(itemA, "관찰", true),
                entry(itemA, "같은 항목", true)
        )), ErrorCode.CHECKLIST_ITEM_DUPLICATED);
        assertError(() -> apply(draftId, UUID.randomUUID().toString(), List.of(
                entry(itemA, "관찰", true),
                entry(itemB, "   ", true)
        )), ErrorCode.FIELD_RECORD_PAYLOAD_INVALID);

        assertThat(count("SELECT COUNT(*) FROM field_record")).isZero();
        assertThat(count("SELECT COUNT(*) FROM checklist_answer")).isZero();
        assertThat(jdbcTemplate.queryForObject("SELECT status FROM field_photo_draft WHERE id = ?", String.class, draftId))
                .isEqualTo("READY");
    }

    @Test
    void 이미_완료된_항목은_처음_완료_시각을_유지한다() {
        jdbcTemplate.update("""
                INSERT INTO checklist_answer (checklist_item_id, is_completed, completed_at)
                VALUES (?, true, TIMESTAMPTZ '2026-10-20 10:00:00+09')
                """, itemA);
        Long draftId = createDraft();

        apply(draftId, UUID.randomUUID().toString(), List.of(entry(itemA, "관찰", true)));

        Timestamp completedAt = jdbcTemplate.queryForObject(
                "SELECT completed_at FROM checklist_answer WHERE checklist_item_id = ?", Timestamp.class, itemA);
        assertThat(completedAt.toInstant()).isEqualTo(java.time.Instant.parse("2026-10-20T01:00:00Z"));
    }

    @Test
    void 추천을_쓴_항목은_지금_추천_버전과_같아야_한다() {
        Long draftId = createDraft();
        PhotoDraftApplyRequest.Entry withObservation =
                new PhotoDraftApplyRequest.Entry(itemA, "관찰", "obs-1", true);

        assertError(() -> photoDraftApplyService.apply(studyId, memberId, draftId,
                        new PhotoDraftApplyRequest(UUID.randomUUID().toString(), null, List.of(withObservation))),
                ErrorCode.FIELD_PHOTO_DRAFT_STALE);

        jdbcTemplate.update("UPDATE field_photo_draft SET suggestion_version = 'v-now', analysis_state = 'SUCCEEDED' "
                + "WHERE id = ?", draftId);
        jdbcTemplate.update("""
                INSERT INTO field_photo_draft_suggestion (draft_id, observation_id, checklist_item_id, observation_text,
                                                          reason, uncertainty, display_order)
                VALUES (?, 'obs-1', ?, '추천 관찰', '이유', 'LOW', 1)
                """, draftId, itemA);
        assertError(() -> photoDraftApplyService.apply(studyId, memberId, draftId,
                        new PhotoDraftApplyRequest(UUID.randomUUID().toString(), "v-old", List.of(withObservation))),
                ErrorCode.FIELD_PHOTO_DRAFT_STALE);

        PhotoDraftApplyService.ApplyResult ok = photoDraftApplyService.apply(studyId, memberId, draftId,
                new PhotoDraftApplyRequest(UUID.randomUUID().toString(), "v-now", List.of(withObservation)));

        assertThat(ok.body().records()).hasSize(1);
        assertThat(count("SELECT COUNT(*) FROM field_record WHERE source_observation_id = 'obs-1'")).isEqualTo(2);
        assertThat(photoDraftService.get(studyId, memberId, draftId).suggestions()).hasSize(1);
    }

    @Test
    void 리포트_입력은_적용한_기록에만_사진_관찰_출처를_붙이고_수정_여부를_원문과_비교한다() throws Exception {
        jdbcTemplate.update("""
                INSERT INTO field_record (session_id, checklist_item_id, author_id, source_type, text_content,
                                          client_request_id)
                VALUES (?, ?, ?, 'TEXT', '직접 쓴 메모', ?)
                """, sessionId, itemA, memberId, UUID.randomUUID().toString());
        Long draftId = createDraft();
        jdbcTemplate.update("UPDATE field_photo_draft SET suggestion_version = 'v-now', analysis_state = 'SUCCEEDED' "
                + "WHERE id = ?", draftId);
        jdbcTemplate.update("""
                INSERT INTO field_photo_draft_observation (draft_id, observation_id, observation_text, display_order)
                VALUES (?, 'obs-1', '주차장 입구에 물이 고여 있음', 1)
                """, draftId);
        jdbcTemplate.update("""
                INSERT INTO field_photo_draft_suggestion (draft_id, observation_id, checklist_item_id, observation_text,
                                                          reason, uncertainty, display_order)
                VALUES (?, 'obs-1', ?, '주차장 입구에 물이 고여 있음', '이유', 'LOW', 1),
                       (?, 'obs-1', ?, '주차장 입구에 물이 고여 있음', '이유', 'LOW', 2)
                """, draftId, itemA, draftId, itemB);

        photoDraftApplyService.apply(studyId, memberId, draftId, new PhotoDraftApplyRequest(
                UUID.randomUUID().toString(), "v-now", List.of(
                        new PhotoDraftApplyRequest.Entry(itemA, "주차장 입구에 물이 고여 있음", "obs-1", false),
                        new PhotoDraftApplyRequest.Entry(itemB, "입구 바닥에 물웅덩이, 배수 확인 필요", "obs-1", false),
                        new PhotoDraftApplyRequest.Entry(itemUntouched, "직접 고른 항목", null, false))));

        List<java.util.Map<String, Object>> rows = new org.springframework.jdbc.core.namedparam
                .NamedParameterJdbcTemplate(jdbcTemplate)
                .queryForList(reportFieldRecordsSql(), java.util.Map.of("sessionId", sessionId));

        java.util.Map<String, Object> memo = rows.stream()
                .filter(row -> "직접 쓴 메모".equals(row.get("text_content"))).findFirst().orElseThrow();
        assertThat(memo.get("source_photo_draft_id")).isNull();

        List<java.util.Map<String, Object>> applied = rows.stream()
                .filter(row -> row.get("source_photo_draft_id") instanceof Number id && id.longValue() == draftId)
                .toList();
        // 항목 3개 × (PHOTO + TEXT)
        assertThat(applied).hasSize(6).allSatisfy(row -> {
            assertThat(row.get("photo_draft_suggestion_version")).isEqualTo("v-now");
            assertThat(((Number) row.get("photo_draft_photo_file_id")).longValue()).isEqualTo(photoFileId);
        });
        assertThat(applied.stream().filter(row -> "obs-1".equals(row.get("source_observation_id")))).hasSize(4)
                .allSatisfy(row -> assertThat(row.get("photo_draft_observation_text"))
                        .isEqualTo("주차장 입구에 물이 고여 있음"));
        assertThat(applied.stream().filter(row -> row.get("source_observation_id") == null)).hasSize(2)
                .allSatisfy(row -> assertThat(row.get("photo_draft_observation_text")).isNull());
    }

    /** AI-006 인수 조건: 추천 3개 중 2개만 적용하면 그 2개만 리포트 입력에 들어가고, 취소·미적용 초안은 빠진다. */
    @Test
    void 추천_3개_중_2개만_적용하면_리포트_입력에는_그_2개만_있고_취소하거나_적용하지_않은_초안은_없다() throws Exception {
        Long draftId = createDraft();
        jdbcTemplate.update("UPDATE field_photo_draft SET suggestion_version = 'v-now', analysis_state = 'SUCCEEDED' "
                + "WHERE id = ?", draftId);
        jdbcTemplate.update("""
                INSERT INTO field_photo_draft_observation (draft_id, observation_id, observation_text, display_order)
                VALUES (?, 'obs-1', '주차장 입구에 물이 고여 있음', 1),
                       (?, 'obs-2', '외벽 도장이 벗겨져 있음', 2),
                       (?, 'obs-3', '놀이터 바닥재가 들떠 있음', 3)
                """, draftId, draftId, draftId);
        jdbcTemplate.update("""
                INSERT INTO field_photo_draft_suggestion (draft_id, observation_id, checklist_item_id, observation_text,
                                                          reason, uncertainty, display_order)
                VALUES (?, 'obs-1', ?, '주차장 입구에 물이 고여 있음', '이유', 'LOW', 1),
                       (?, 'obs-2', ?, '외벽 도장이 벗겨져 있음', '이유', 'LOW', 2),
                       (?, 'obs-3', ?, '놀이터 바닥재가 들떠 있음', '이유', 'MEDIUM', 3)
                """, draftId, itemA, draftId, itemB, draftId, itemUntouched);

        // 취소한 초안: 추천이 있어도 기록이 되지 않는다.
        Long canceledDraftId = photoDraftService.create(studyId, memberId,
                new PhotoDraftCreateRequest(UUID.randomUUID().toString(), insertPhoto(memberId))).body().draftId();
        jdbcTemplate.update("""
                INSERT INTO field_photo_draft_observation (draft_id, observation_id, observation_text, display_order)
                VALUES (?, 'obs-c', '취소한 초안의 관찰', 1)
                """, canceledDraftId);
        photoDraftService.cancel(studyId, memberId, canceledDraftId);

        // 분석이 대체 결과로 끝났고 사용자가 적용하지 않은 초안: 미확인 기본값이라 기록이 되지 않는다.
        Long fallbackDraftId = photoDraftService.create(studyId, memberId,
                new PhotoDraftCreateRequest(UUID.randomUUID().toString(), insertPhoto(memberId))).body().draftId();
        jdbcTemplate.update("UPDATE field_photo_draft SET analysis_state = 'FALLBACK' WHERE id = ?", fallbackDraftId);

        // 세 추천 중 두 개만 적용한다. 두 번째는 사용자가 문장을 고쳤다.
        photoDraftApplyService.apply(studyId, memberId, draftId, new PhotoDraftApplyRequest(
                UUID.randomUUID().toString(), "v-now", List.of(
                        new PhotoDraftApplyRequest.Entry(itemA, "주차장 입구에 물이 고여 있음", "obs-1", false),
                        new PhotoDraftApplyRequest.Entry(itemB, "외벽 도장이 넓게 벗겨져 보수 필요", "obs-2", false))));

        List<java.util.Map<String, Object>> rows = new org.springframework.jdbc.core.namedparam
                .NamedParameterJdbcTemplate(jdbcTemplate)
                .queryForList(reportFieldRecordsSql(), java.util.Map.of("sessionId", sessionId));

        // 리포트 입력의 사진 출처는 전부 적용한 초안에서만 온다(취소·미적용 초안 없음).
        assertThat(rows).isNotEmpty().allSatisfy(row ->
                assertThat(((Number) row.get("source_photo_draft_id")).longValue()).isEqualTo(draftId));
        // 고른 항목 2개 × (PHOTO + TEXT). 고르지 않은 세 번째 추천 항목에는 기록이 없다.
        assertThat(rows).hasSize(4);
        assertThat(rows).noneMatch(row -> ((Number) row.get("checklist_item_id")).longValue() == itemUntouched);
        assertThat(rows).noneMatch(row -> "obs-3".equals(row.get("source_observation_id")));

        List<java.util.Map<String, Object>> texts = rows.stream()
                .filter(row -> "TEXT".equals(row.get("source_type"))).toList();
        assertThat(texts).hasSize(2);
        java.util.Map<String, Object> first = texts.stream()
                .filter(row -> ((Number) row.get("checklist_item_id")).longValue() == itemA).findFirst().orElseThrow();
        java.util.Map<String, Object> edited = texts.stream()
                .filter(row -> ((Number) row.get("checklist_item_id")).longValue() == itemB).findFirst().orElseThrow();
        // 사용자가 확정한 최종 문장이 근거이고, AI 원문은 수정 여부 비교용으로만 따라온다.
        assertThat(first.get("source_observation_id")).isEqualTo("obs-1");
        assertThat(first.get("text_content")).isEqualTo(first.get("photo_draft_observation_text"));
        assertThat(edited.get("source_observation_id")).isEqualTo("obs-2");
        assertThat(edited.get("text_content")).isEqualTo("외벽 도장이 넓게 벗겨져 보수 필요");
        assertThat(edited.get("photo_draft_observation_text")).isEqualTo("외벽 도장이 벗겨져 있음");
        // 출처 역추적: 기록 → 초안 → 사진·추천 버전.
        assertThat(texts).allSatisfy(row -> {
            assertThat(row.get("photo_draft_suggestion_version")).isEqualTo("v-now");
            assertThat(((Number) row.get("photo_draft_photo_file_id")).longValue()).isEqualTo(photoFileId);
        });
    }

    @Test
    void 접수는_같은_키_같은_사진이면_기존_초안이고_다른_사진이면_막는다() {
        String key = UUID.randomUUID().toString();
        PhotoDraftService.CreateResult first = photoDraftService.create(studyId, memberId,
                new PhotoDraftCreateRequest(key, photoFileId));
        PhotoDraftService.CreateResult again = photoDraftService.create(studyId, memberId,
                new PhotoDraftCreateRequest(key, photoFileId));

        assertThat(first.created()).isTrue();
        assertThat(first.body().status()).isEqualTo("READY");
        assertThat(first.body().analysis().state()).isEqualTo("NOT_RUN");
        assertThat(again.created()).isFalse();
        assertThat(again.body().draftId()).isEqualTo(first.body().draftId());
        Long otherPhoto = insertPhoto(memberId);
        assertError(() -> photoDraftService.create(studyId, memberId, new PhotoDraftCreateRequest(key, otherPhoto)),
                ErrorCode.FIELD_RECORD_IDEMPOTENCY_KEY_REUSED);
    }

    @Test
    void 남의_초안은_보이지_않고_남의_사진으로는_초안을_만들_수_없다() {
        Long draftId = createDraft();

        assertError(() -> photoDraftService.get(studyId, otherMemberId, draftId), ErrorCode.FIELD_PHOTO_DRAFT_NOT_FOUND);
        assertError(() -> apply(otherMemberId, draftId, UUID.randomUUID().toString(), List.of(entry(otherMembersItem,
                "관찰", true))), ErrorCode.FIELD_PHOTO_DRAFT_NOT_FOUND);
        assertError(() -> photoDraftService.create(studyId, otherMemberId,
                        new PhotoDraftCreateRequest(UUID.randomUUID().toString(), photoFileId)),
                ErrorCode.FIELD_RECORD_PHOTO_INVALID);
    }

    @Test
    void 취소한_초안은_적용할_수_없고_적용한_초안은_취소할_수_없으며_삭제된_사진은_적용하지_않는다() {
        Long canceled = createDraft();
        assertThat(photoDraftService.cancel(studyId, memberId, canceled).status()).isEqualTo("CANCELED");
        assertThat(photoDraftService.cancel(studyId, memberId, canceled).status()).isEqualTo("CANCELED");
        assertError(() -> apply(canceled, UUID.randomUUID().toString(), List.of(entry(itemA, "관찰", true))),
                ErrorCode.FIELD_PHOTO_DRAFT_CANCELED);

        Long applied = createDraft();
        apply(applied, UUID.randomUUID().toString(), List.of(entry(itemA, "관찰", true)));
        assertError(() -> photoDraftService.cancel(studyId, memberId, applied),
                ErrorCode.FIELD_PHOTO_DRAFT_ALREADY_APPLIED);

        Long otherPhoto = insertPhoto(memberId);
        Long deletedPhotoDraft = photoDraftService.create(studyId, memberId,
                new PhotoDraftCreateRequest(UUID.randomUUID().toString(), otherPhoto)).body().draftId();
        jdbcTemplate.update("UPDATE file_meta SET deleted_at = now() WHERE id = ?", otherPhoto);
        assertError(() -> apply(deletedPhotoDraft, UUID.randomUUID().toString(), List.of(entry(itemB, "관찰", true))),
                ErrorCode.FIELD_RECORD_PHOTO_INVALID);
    }

    @Test
    void 임장이_끝나면_적용할_수_없다() {
        Long draftId = createDraft();
        jdbcTemplate.update("UPDATE field_participant SET status = 'ENDED' WHERE member_id = ?", memberId);

        assertError(() -> apply(draftId, UUID.randomUUID().toString(), List.of(entry(itemA, "관찰", true))),
                ErrorCode.FIELD_PARTICIPANT_ALREADY_ENDED);
        assertThat(count("SELECT COUNT(*) FROM field_record")).isZero();
    }

    @Test
    void 참여가_끝나고_7일이_지난_방치_초안만_취소하고_적용한_초안과_7일_안의_초안은_둔다() {
        Long abandoned = createDraft();
        Long applied = photoDraftService.create(studyId, memberId,
                new PhotoDraftCreateRequest(UUID.randomUUID().toString(), insertPhoto(memberId))).body().draftId();
        apply(applied, UUID.randomUUID().toString(), List.of(entry(itemA, "관찰", true)));
        Long recent = photoDraftService.create(studyId, otherMemberId,
                new PhotoDraftCreateRequest(UUID.randomUUID().toString(), insertPhoto(otherMemberId))).body().draftId();
        jdbcTemplate.update("""
                UPDATE field_participant SET status = 'ENDED', ended_at = now() - make_interval(days => ?)
                WHERE member_id = ?
                """, 8, memberId);
        jdbcTemplate.update("""
                UPDATE field_participant SET status = 'ENDED', ended_at = now() - make_interval(days => ?)
                WHERE member_id = ?
                """, 6, otherMemberId);

        photoDraftExpiryScheduler.cancelAbandonedDrafts();
        photoDraftExpiryScheduler.cancelAbandonedDrafts();

        assertThat(draftStatus(abandoned)).isEqualTo("CANCELED");
        assertThat(draftStatus(applied)).isEqualTo("APPLIED");
        assertThat(draftStatus(recent)).isEqualTo("READY");
        assertThat(count("SELECT COUNT(*) FROM field_photo_draft WHERE id = ? AND canceled_at IS NOT NULL", abandoned))
                .isEqualTo(1);
    }

    private String draftStatus(Long draftId) {
        return jdbcTemplate.queryForObject("SELECT status FROM field_photo_draft WHERE id = ?", String.class, draftId);
    }

    @Test
    void 같은_초안을_동시에_적용해도_한_번만_반영된다() throws Exception {
        Long draftId = createDraft();
        int threads = 4;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Boolean>> futures = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            Callable<Boolean> task = () -> {
                start.await();
                try {
                    apply(draftId, UUID.randomUUID().toString(), List.of(entry(itemA, "관찰", true)));
                    return true;
                } catch (BusinessException exception) {
                    return false;
                }
            };
            futures.add(pool.submit(task));
        }
        start.countDown();
        int succeeded = 0;
        for (Future<Boolean> future : futures) {
            if (future.get()) {
                succeeded++;
            }
        }
        pool.shutdown();

        assertThat(succeeded).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM field_record WHERE source_photo_draft_id = ?", draftId)).isEqualTo(2);
    }

    @Test
    void 같은_사진을_세_항목에_적용해도_품질_점검은_한_번이고_세_기록이_같은_작업을_본다() {
        Long draftId = createDraft();

        PhotoDraftApplyService.ApplyResult result = apply(draftId, UUID.randomUUID().toString(), List.of(
                entry(itemA, "관찰 1", true), entry(itemB, "관찰 2", true), entry(itemUntouched, "관찰 3", false)
        ));

        assertThat(count("SELECT COUNT(*) FROM photo_job WHERE photo_file_id = ?", photoFileId)).isEqualTo(1);
        List<String> jobIds = result.body().records().stream()
                .map(item -> photoJobService.get(studyId, memberId, item.photoRecordId()).jobId())
                .distinct()
                .toList();
        assertThat(jobIds).hasSize(1);
    }

    @Test
    void 작업을_가진_기록을_지우면_같은_사진의_다른_기록이_이어받고_모두_지우면_취소된다() {
        Long draftId = createDraft();
        PhotoDraftApplyService.ApplyResult result = apply(draftId, UUID.randomUUID().toString(), List.of(
                entry(itemA, "관찰 1", false), entry(itemB, "관찰 2", false)
        ));
        Long first = result.body().records().get(0).photoRecordId();
        Long second = result.body().records().get(1).photoRecordId();
        Long owner = jdbcTemplate.queryForObject("SELECT field_record_id FROM photo_job WHERE photo_file_id = ?",
                Long.class, photoFileId);
        Long other = owner.equals(first) ? second : first;

        fieldRecordService.delete(studyId, memberId, owner);

        assertThat(jdbcTemplate.queryForObject("SELECT field_record_id FROM photo_job WHERE photo_file_id = ?",
                Long.class, photoFileId)).isEqualTo(other);
        assertThat(jdbcTemplate.queryForObject("SELECT status FROM photo_job WHERE photo_file_id = ?",
                String.class, photoFileId)).isNotEqualTo("CANCELED");
        assertThat(photoJobService.get(studyId, memberId, other).jobId()).isNotNull();

        fieldRecordService.delete(studyId, memberId, other);

        assertThat(jdbcTemplate.queryForObject("SELECT status FROM photo_job WHERE photo_file_id = ?",
                String.class, photoFileId)).isEqualTo("CANCELED");
    }

    @Test
    void 작업을_가진_기록의_사진을_바꾸면_예전_사진_작업은_다른_기록에_남고_새_사진은_따로_점검한다() {
        Long draftId = createDraft();
        PhotoDraftApplyService.ApplyResult result = apply(draftId, UUID.randomUUID().toString(), List.of(
                entry(itemA, "관찰 1", false), entry(itemB, "관찰 2", false)
        ));
        Long owner = jdbcTemplate.queryForObject("SELECT field_record_id FROM photo_job WHERE photo_file_id = ?",
                Long.class, photoFileId);
        Long other = result.body().records().stream()
                .map(PhotoDraftApplyResponse.AppliedItem::photoRecordId)
                .filter(id -> !id.equals(owner))
                .findFirst()
                .orElseThrow();
        Long newPhoto = insertPhoto(memberId);

        fieldRecordService.update(studyId, memberId, owner, new FieldRecordUpdateRequest(null, null, newPhoto));

        assertThat(jdbcTemplate.queryForObject("SELECT field_record_id FROM photo_job WHERE photo_file_id = ?",
                Long.class, photoFileId)).isEqualTo(other);
        assertThat(jdbcTemplate.queryForObject("SELECT field_record_id FROM photo_job WHERE photo_file_id = ?",
                Long.class, newPhoto)).isEqualTo(owner);
    }

    @Test
    void 사진을_바꿨다_되돌린_기록을_지워도_작업이_겹치지_않고_다른_기록의_작업은_남는다() {
        Long draftId = createDraft();
        PhotoDraftApplyService.ApplyResult result = apply(draftId, UUID.randomUUID().toString(), List.of(
                entry(itemA, "관찰 1", false), entry(itemB, "관찰 2", false)
        ));
        Long owner = jdbcTemplate.queryForObject("SELECT field_record_id FROM photo_job WHERE photo_file_id = ?",
                Long.class, photoFileId);
        Long other = result.body().records().stream()
                .map(PhotoDraftApplyResponse.AppliedItem::photoRecordId)
                .filter(id -> !id.equals(owner))
                .findFirst()
                .orElseThrow();
        Long newPhoto = insertPhoto(memberId);

        fieldRecordService.update(studyId, memberId, owner, new FieldRecordUpdateRequest(null, null, newPhoto));
        fieldRecordService.update(studyId, memberId, owner, new FieldRecordUpdateRequest(null, null, photoFileId));
        fieldRecordService.delete(studyId, memberId, owner);

        assertThat(jdbcTemplate.queryForObject(
                "SELECT status FROM photo_job WHERE field_record_id = ? AND stage = 'QUALITY_CHECK'",
                String.class, other)).isNotEqualTo("CANCELED");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT status FROM photo_job WHERE field_record_id = ? AND stage = 'QUALITY_CHECK'",
                String.class, owner)).isEqualTo("CANCELED");
    }

    @Test
    void 작업이_없는_기록을_지워도_작업은_남고_어느_기록에서_취소해도_같은_작업이_취소되며_응답은_조회한_기록이다() {
        Long draftId = createDraft();
        PhotoDraftApplyService.ApplyResult result = apply(draftId, UUID.randomUUID().toString(), List.of(
                entry(itemA, "관찰 1", false), entry(itemB, "관찰 2", false), entry(itemUntouched, "관찰 3", false)
        ));
        Long owner = jdbcTemplate.queryForObject("SELECT field_record_id FROM photo_job WHERE photo_file_id = ?",
                Long.class, photoFileId);
        List<Long> others = result.body().records().stream()
                .map(PhotoDraftApplyResponse.AppliedItem::photoRecordId)
                .filter(id -> !id.equals(owner))
                .toList();

        fieldRecordService.delete(studyId, memberId, others.get(0));

        assertThat(jdbcTemplate.queryForObject("SELECT field_record_id FROM photo_job WHERE photo_file_id = ?",
                Long.class, photoFileId)).isEqualTo(owner);
        var canceled = photoJobService.cancel(studyId, memberId, others.get(1));
        assertThat(canceled.response().recordId()).isEqualTo(others.get(1));
        assertThat(photoJobService.get(studyId, memberId, owner).status().name()).isEqualTo("CANCELED");
    }

    /** 리포트 입력 SQL(AI-006)은 report 패키지 전용이라 실제 Postgres 검증을 위해 읽어 온다. */
    private static String reportFieldRecordsSql() throws ReflectiveOperationException {
        java.lang.reflect.Field field = com.ssafy.ssabangpalbang.report.repository.ReportInputQueryRepository.class
                .getDeclaredField("FIELD_RECORDS_SQL");
        field.setAccessible(true);
        return (String) field.get(null);
    }

    private Long createDraft() {
        return photoDraftService.create(studyId, memberId,
                new PhotoDraftCreateRequest(UUID.randomUUID().toString(), photoFileId)).body().draftId();
    }

    private PhotoDraftApplyService.ApplyResult apply(Long draftId, String key, List<PhotoDraftApplyRequest.Entry> entries) {
        return apply(memberId, draftId, key, entries);
    }

    private PhotoDraftApplyService.ApplyResult apply(
            Long member,
            Long draftId,
            String key,
            List<PhotoDraftApplyRequest.Entry> entries
    ) {
        return photoDraftApplyService.apply(studyId, member, draftId, new PhotoDraftApplyRequest(key, null, entries));
    }

    private static PhotoDraftApplyRequest.Entry entry(Long itemId, String text, boolean complete) {
        return new PhotoDraftApplyRequest.Entry(itemId, text, null, complete);
    }

    private static void assertError(org.assertj.core.api.ThrowableAssert.ThrowingCallable call, ErrorCode expected) {
        assertThatThrownBy(call)
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(expected);
    }

    private boolean completed(Long itemId) {
        return Boolean.TRUE.equals(jdbcTemplate.queryForObject(
                "SELECT is_completed FROM checklist_answer WHERE checklist_item_id = ?", Boolean.class, itemId));
    }

    private long count(String sql, Object... args) {
        Long value = jdbcTemplate.queryForObject(sql, Long.class, args);
        return value == null ? 0 : value;
    }

    private void seed() {
        Long apartmentId = jdbcTemplate.queryForObject("""
                INSERT INTO apartment (complex_code, name, longitude, latitude)
                VALUES (?, 'BE076', 127.0, 37.5) RETURNING id
                """, Long.class, "BE076-" + UUID.randomUUID());
        memberId = insertMember("be076-me");
        otherMemberId = insertMember("be076-other");
        studyId = jdbcTemplate.queryForObject("""
                INSERT INTO study (apartment_id, leader_id, goal, capacity, title, status)
                VALUES (?, ?, 'goal', 5, 'be076', 'IN_PROGRESS') RETURNING id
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
        Long otherChecklistId = insertChecklist(otherMemberId);
        itemA = insertItem(checklistId, "배수", 1);
        itemB = insertItem(checklistId, "외벽", 2);
        itemUntouched = insertItem(checklistId, "놀이터", 3);
        otherMembersItem = insertItem(otherChecklistId, "남의 항목", 1);
        photoFileId = insertPhoto(memberId);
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

    private Long insertPhoto(Long owner) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO file_meta (owner_id, study_id, file_usage, original_name, s3_key, content_type,
                                       size_bytes, upload_status)
                VALUES (?, ?, 'FIELD_PHOTO', 'p.jpg', ?, 'image/jpeg', 10, 'COMPLETED')
                RETURNING id
                """, Long.class, owner, studyId, "field/" + UUID.randomUUID() + ".jpg");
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
                "field_photo_draft_observation",
                "field_photo_draft", "checklist_answer", "checklist_item", "checklist", "field_participant",
                "field_session", "report", "file_meta", "study_member")) {
            jdbcTemplate.update("DELETE FROM " + table);
        }
        jdbcTemplate.update("DELETE FROM study WHERE title = 'be076'");
        jdbcTemplate.update("DELETE FROM apartment WHERE name = 'BE076'");
        jdbcTemplate.update("DELETE FROM member WHERE email LIKE 'be076-%@test.local'");
    }
}

package com.ssafy.ssabangpalbang.tts;

import com.ssafy.ssabangpalbang.tts.service.TtsScripts;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.auth.token.JwtTokenProvider;
import com.ssafy.ssabangpalbang.auth.token.RefreshTokenStore;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.media.domain.FileUsage;
import com.ssafy.ssabangpalbang.media.dto.request.MediaPrepareRequest;
import com.ssafy.ssabangpalbang.media.gateway.MediaGatewayClient;
import com.ssafy.ssabangpalbang.media.service.MediaMutationService;
import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
import com.ssafy.ssabangpalbang.study.service.port.StudyNotificationPort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** AI-019 팔방이 음성: 앱 요청 → GPU 워커가 맡고 올리고 완료 → 앱이 재생 주소를 받는다. 게이트웨이만 가짜. */
@Tag("postgres")
@SpringBootTest(properties = {
        "spring.kafka.listener.auto-startup=false",
        "management.health.redis.enabled=false",
        "ssabangpalbang.tts.enabled=true",
        "ssabangpalbang.tts.max-attempts=2",
        "ssabangpalbang.deidentification.enabled=true",
        "ssabangpalbang.deidentification.token=" + TtsPostgresTest.TOKEN,
        "ssabangpalbang.media.gateway.enabled=true",
        "ssabangpalbang.media.gateway.base-url=https://gateway.example",
        "ssabangpalbang.media.gateway.internal-token=gateway-token"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Testcontainers
class TtsPostgresTest {

    static final String TOKEN = "tts-test-token-0123456789abcdefghijklmnop";
    private static final String TASKS = "/internal/v1/deidentification/tts-tasks";
    private static final String WORKER = "{\"workerId\":\"gpu-1\"}";

    @Container
    static final PostgreSQLContainer<?> POSTGRES = Be033PostgresContainerFactory.create();

    @DynamicPropertySource
    static void registerDynamicProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.data.redis.host", () -> "127.0.0.1");
        registry.add("spring.kafka.bootstrap-servers", () -> "127.0.0.1:9092");
    }

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final AtomicInteger uploadSeq = new AtomicInteger();

    @Autowired MockMvc mockMvc;
    @Autowired JdbcTemplate jdbcTemplate;
    @Autowired JwtTokenProvider jwtTokenProvider;
    @Autowired MediaMutationService mediaMutationService;

    @MockitoBean MediaGatewayClient gatewayClient;
    @MockitoBean RefreshTokenStore refreshTokenStore;
    @MockitoBean StringRedisTemplate stringRedisTemplate;
    @MockitoBean StudyNotificationPort studyNotificationPort;

    private Long memberId;
    private Long outsiderId;
    private Long reportId;
    private Long studyId;
    private Long sessionId;
    private Long photoFileId;

    @BeforeEach
    void setUp() {
        cleanup();
        seed();
        when(gatewayClient.createUploadUrl(eq(FileUsage.TTS_AUDIO), anyString(), anyLong()))
                .thenAnswer(invocation -> new MediaGatewayClient.UploadUrlResponse(
                        FileUsage.TTS_AUDIO, "tts-audio/pending/" + uploadSeq.incrementAndGet() + ".wav",
                        "https://signed.example/put", "PUT", Map.of("Content-Type", invocation.getArgument(1)),
                        invocation.getArgument(2), Instant.now().plusSeconds(300)));
        when(gatewayClient.verify(eq(FileUsage.TTS_AUDIO), anyString(), anyString(), anyLong()))
                .thenAnswer(invocation -> new MediaGatewayClient.VerifyResponse(
                        true, FileUsage.TTS_AUDIO,
                        invocation.getArgument(1, String.class).replace("pending/", ""),
                        invocation.getArgument(2), invocation.getArgument(3), "\"tts-etag\""));
        when(gatewayClient.createDownloadUrl(eq(FileUsage.TTS_AUDIO), anyString()))
                .thenAnswer(invocation -> new MediaGatewayClient.DownloadUrlResponse(
                        FileUsage.TTS_AUDIO, invocation.getArgument(1), "https://signed.example/get",
                        Instant.now().plusSeconds(300)));
    }

    @Test
    void 마무리_요약은_내_기록으로_만들고_직접_추가한_항목_제목은_읽지_않는다() throws Exception {
        JsonNode speech = data(wrapUp(memberId).andExpect(status().isOk()));

        assertThat(speech.path("state").asText()).isEqualTo("PREPARING");
        assertThat(speech.path("text").asText())
                .contains("체크리스트 세 개 중 한 개를 확인했어요", "사진 한 장을 남겼어요")
                .doesNotContain("'관리비'", "우리집 비밀");
        wrapUp(memberId).andExpect(status().isOk());
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM tts_job", Integer.class)).isOne();

        wrapUp(outsiderId).andExpect(status().isNotFound());
    }

    @Test
    void 워커가_맡고_올리고_완료하면_앱이_재생_주소를_받는다() throws Exception {
        wrapUp(memberId);
        mockMvc.perform(post(TASKS + "/claim").contentType("application/json").content(WORKER))
                .andExpect(status().isUnauthorized());

        JsonNode claim = data(worker("/claim", WORKER).andExpect(status().isOk()));
        long taskId = claim.path("taskId").asLong();
        String lease = claim.path("leaseToken").asText();
        assertThat(claim.path("voice").asText()).isEqualTo("PLAYFUL");
        assertThat(claim.path("attemptNo").asInt()).isEqualTo(1);
        assertThat(claim.path("text").asText()).startsWith("오늘의 임장을 성공적으로 마쳤어요!");
        worker("/claim", WORKER).andExpect(status().isNoContent());

        worker("/" + taskId + "/upload", "{\"leaseToken\":\"wrong\",\"contentType\":\"audio/wav\",\"sizeBytes\":2048}")
                .andExpect(status().isConflict());
        JsonNode upload = data(worker("/" + taskId + "/upload",
                "{\"leaseToken\":\"" + lease + "\",\"contentType\":\"audio/wav\",\"sizeBytes\":2048}")
                .andExpect(status().isOk()));
        assertThat(upload.path("uploadUrl").asText()).isEqualTo("https://signed.example/put");
        long fileId = upload.path("uploadFileId").asLong();
        String complete = "{\"leaseToken\":\"" + lease + "\",\"uploadFileId\":" + fileId + ",\"model\":\"palbangi-v1\"}";
        worker("/" + taskId + "/complete", complete).andExpect(status().isOk());
        worker("/" + taskId + "/complete", complete).andExpect(status().isOk());

        JsonNode ready = data(wrapUp(memberId).andExpect(status().isOk()));
        assertThat(ready.path("state").asText()).isEqualTo("READY");
        assertThat(ready.path("audioUrl").asText()).isEqualTo("https://signed.example/get");
        assertThat(jdbcTemplate.queryForObject("SELECT study_id FROM file_meta WHERE id = ?", Long.class, fileId))
                .isNull();
    }

    @Test
    void 재시도할_수_있는_실패는_다시_맡고_횟수를_다_쓰면_FAILED() throws Exception {
        wrapUp(memberId);
        for (int attempt = 1; attempt <= 2; attempt++) {
            JsonNode claim = data(worker("/claim", WORKER).andExpect(status().isOk()));
            assertThat(claim.path("attemptNo").asInt()).isEqualTo(attempt);
            worker("/" + claim.path("taskId").asLong() + "/fail",
                    "{\"leaseToken\":\"" + claim.path("leaseToken").asText()
                            + "\",\"failCode\":\"SYNTHESIS_ERROR\",\"retryable\":true}")
                    .andExpect(status().isOk());
        }
        worker("/claim", WORKER).andExpect(status().isNoContent());
        assertThat(data(wrapUp(memberId)).path("state").asText()).isEqualTo("FAILED");
    }

    @Test
    void 사진_분석이_성공했는데_추천이_없으면_추천_없음을_말하고_실패면_말하지_않는다() throws Exception {
        Long succeeded = draft("SUCCEEDED");
        jdbcTemplate.update("""
                INSERT INTO field_photo_draft_observation (draft_id, observation_id, observation_text, display_order)
                VALUES (?, 'obs-1', '하늘이 보입니다.', 0)
                """, succeeded);
        JsonNode speech = data(photo(succeeded).andExpect(status().isOk()));
        assertThat(speech.path("state").asText()).isEqualTo("PREPARING");
        assertThat(speech.path("text").asText()).isEqualTo(TtsScripts.NO_SUGGESTION);
        assertThat(jdbcTemplate.queryForObject("SELECT voice FROM tts_job", String.class)).isEqualTo("CALM");

        // 관찰문이 0개면(어둡거나 흐린 사진) 다시 찍으라고 말한다.
        assertThat(data(photo(draft("SUCCEEDED")).andExpect(status().isOk())).path("text").asText())
                .isEqualTo(TtsScripts.UNREADABLE_PHOTO);

        JsonNode silent = data(photo(draft("FAILED")).andExpect(status().isOk()));
        assertThat(silent.path("state").asText()).isEqualTo("NONE");
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM tts_job", Integer.class)).isEqualTo(2);
    }

    @Test
    void 회원은_팔방이_음성_파일을_직접_올릴_수_없다() {
        assertThatThrownBy(() -> mediaMutationService.prepare(memberId,
                new MediaPrepareRequest(FileUsage.TTS_AUDIO, "a.wav", "audio/wav", 1024L, null)))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.MEDIA_FILE_USAGE_INVALID);
    }

    private ResultActions wrapUp(Long member) throws Exception {
        return mockMvc.perform(post("/api/v1/reports/" + reportId + "/speech/wrap-up")
                .header("Authorization", "Bearer " + jwtTokenProvider.issue(member).accessToken()));
    }

    private ResultActions photo(Long draftId) throws Exception {
        return mockMvc.perform(post("/api/v1/studies/" + studyId + "/field-visit/photo-drafts/" + draftId + "/speech")
                .header("Authorization", "Bearer " + jwtTokenProvider.issue(memberId).accessToken()));
    }

    private Long draft(String analysisState) {
        String key = analysisState + "-" + System.nanoTime();
        Long fileId = jdbcTemplate.queryForObject("""
                INSERT INTO file_meta (owner_id, study_id, file_usage, s3_key, content_type, size_bytes, upload_status)
                VALUES (?, ?, 'FIELD_PHOTO', ?, 'image/jpeg', 4096, 'COMPLETED') RETURNING id
                """, Long.class, memberId, studyId, "field-photo/ai019/" + key + ".jpg");
        return jdbcTemplate.queryForObject("""
                INSERT INTO field_photo_draft (session_id, member_id, photo_file_id, client_request_id,
                    status, analysis_state)
                VALUES (?, ?, ?, ?, 'READY', ?) RETURNING id
                """, Long.class, sessionId, memberId, fileId, "ai019-draft-" + key, analysisState);
    }

    private ResultActions worker(String path, String body) throws Exception {
        return mockMvc.perform(post(TASKS + path).header("Authorization", "Bearer " + TOKEN)
                .contentType("application/json").content(body));
    }

    private JsonNode data(ResultActions result) throws Exception {
        return objectMapper.readTree(result.andReturn().getResponse().getContentAsString()).path("data");
    }

    private void seed() {
        memberId = member("ai019-tts@test.local");
        outsiderId = member("ai019-outsider@test.local");
        Long apartmentId = jdbcTemplate.queryForObject("""
                INSERT INTO apartment (complex_code, name, longitude, latitude)
                VALUES ('AI019-TTS', 'AI019-TTS', 127.0, 37.5) RETURNING id
                """, Long.class);
        studyId = jdbcTemplate.queryForObject("""
                INSERT INTO study (apartment_id, leader_id, goal, capacity, title, status)
                VALUES (?, ?, 'AI019', 2, 'ai019-tts', 'IN_PROGRESS') RETURNING id
                """, Long.class, apartmentId, memberId);
        jdbcTemplate.update(
                "INSERT INTO study_member (study_id, member_id, role, status) VALUES (?, ?, 'LEADER', 'ACTIVE')",
                studyId, memberId);
        sessionId = jdbcTemplate.queryForObject(
                "INSERT INTO field_session (study_id, status) VALUES (?, 'ENDED') RETURNING id",
                Long.class, studyId);
        Long checklistId = jdbcTemplate.queryForObject(
                "INSERT INTO checklist (session_id, member_id) VALUES (?, ?) RETURNING id",
                Long.class, sessionId, memberId);
        Long parking = item(checklistId, "주차장", 1, "DEFAULT_TEMPLATE");
        item(checklistId, "관리비", 2, "AI_SELECTED");
        item(checklistId, "우리집 비밀", 3, "USER_ADDED");
        photoFileId = jdbcTemplate.queryForObject("""
                INSERT INTO file_meta (owner_id, study_id, file_usage, s3_key, content_type, size_bytes, upload_status)
                VALUES (?, ?, 'FIELD_PHOTO', 'field-photo/ai019/a.jpg', 'image/jpeg', 4096, 'COMPLETED') RETURNING id
                """, Long.class, memberId, studyId);
        jdbcTemplate.update("""
                INSERT INTO field_record (session_id, checklist_item_id, author_id, source_type,
                    photo_file_id, client_request_id, request_fingerprint)
                VALUES (?, ?, ?, 'PHOTO', ?, 'ai019-photo-1', 'fp')
                """, sessionId, parking, memberId, photoFileId);
        reportId = jdbcTemplate.queryForObject("""
                INSERT INTO report (study_id, apartment_id, field_session_id, status)
                VALUES (?, ?, ?, 'PENDING') RETURNING id
                """, Long.class, studyId, apartmentId, sessionId);
    }

    private Long member(String email) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO member (email, nickname, age_group_public_agreed,
                    service_notification_agreed, ad_notification_agreed)
                VALUES (?, ?, false, true, false) RETURNING id
                """, Long.class, email, email.substring(0, email.indexOf('@')));
    }

    private Long item(Long checklistId, String title, int order, String source) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO checklist_item (checklist_id, category, title, display_order, item_source)
                VALUES (?, 'AI019', ?, ?, ?) RETURNING id
                """, Long.class, checklistId, title, order, source);
    }

    private void cleanup() {
        jdbcTemplate.update("DELETE FROM tts_job");
        jdbcTemplate.update("DELETE FROM field_photo_draft_observation WHERE draft_id IN (SELECT id FROM field_photo_draft WHERE client_request_id LIKE 'ai019-%')");
        jdbcTemplate.update("DELETE FROM field_photo_draft WHERE client_request_id LIKE 'ai019-%'");
        jdbcTemplate.update("DELETE FROM report WHERE study_id IN (SELECT id FROM study WHERE title = 'ai019-tts')");
        jdbcTemplate.update("DELETE FROM field_record WHERE client_request_id LIKE 'ai019-%'");
        jdbcTemplate.update("DELETE FROM checklist_item WHERE category = 'AI019'");
        jdbcTemplate.update("""
                DELETE FROM checklist WHERE session_id IN (SELECT fs.id FROM field_session fs
                    JOIN study s ON s.id = fs.study_id WHERE s.title = 'ai019-tts')
                """);
        jdbcTemplate.update("""
                DELETE FROM field_session WHERE study_id IN (SELECT id FROM study WHERE title = 'ai019-tts')
                """);
        jdbcTemplate.update("""
                DELETE FROM file_meta WHERE owner_id IN (SELECT id FROM member WHERE email LIKE 'ai019-%')
                """);
        jdbcTemplate.update("DELETE FROM study_member WHERE study_id IN (SELECT id FROM study WHERE title = 'ai019-tts')");
        jdbcTemplate.update("DELETE FROM study WHERE title = 'ai019-tts'");
        jdbcTemplate.update("DELETE FROM apartment WHERE complex_code = 'AI019-TTS'");
        jdbcTemplate.update("DELETE FROM member WHERE email LIKE 'ai019-%'");
    }
}

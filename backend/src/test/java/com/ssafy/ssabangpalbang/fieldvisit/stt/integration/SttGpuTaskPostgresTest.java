package com.ssafy.ssabangpalbang.fieldvisit.stt.integration;

import com.ssafy.ssabangpalbang.auth.token.RefreshTokenStore;
import com.ssafy.ssabangpalbang.fieldvisit.stt.integration.gpu.GpuQueueSttDispatchAdapter;
import com.ssafy.ssabangpalbang.fieldvisit.stt.service.SttDispatchOutboxProcessor;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.media.service.GatewayMediaAccessUrlProvider;
import com.ssafy.ssabangpalbang.media.service.MediaAccessUrl;
import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
import com.ssafy.ssabangpalbang.study.service.port.StudyNotificationPort;
import org.junit.jupiter.api.AfterEach;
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
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** AI-015 GPU 워커 모드: 아웃박스가 큐에 올리고, 워커가 맡고, 결과가 Kafka 결과와 같은 경로로 저장된다. */
@Tag("postgres")
@SpringBootTest(properties = {
        "spring.kafka.listener.auto-startup=false",
        "management.health.redis.enabled=false",
        "ssabangpalbang.fieldvisit.stt.kafka.enabled=false",
        "ssabangpalbang.fieldvisit.stt.gpu-worker.enabled=true",
        "ssabangpalbang.fieldvisit.stt.reliability.enabled=true",
        "ssabangpalbang.fieldvisit.stt.reliability.outbox-poll-interval=1h",
        "ssabangpalbang.fieldvisit.stt.reliability.watchdog-interval=1h",
        "ssabangpalbang.deidentification.enabled=true",
        "ssabangpalbang.deidentification.token=" + SttGpuTaskPostgresTest.WORKER_TOKEN
})
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Testcontainers
class SttGpuTaskPostgresTest {

    static final String WORKER_TOKEN = "test-worker-token-0123456789abcdef";
    private static final String STT_ID = "ai015-gpu-stt";
    private static final String CLAIM = "/internal/v1/deidentification/stt-tasks/claim";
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

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private SttDispatchOutboxProcessor outboxProcessor;

    @Autowired
    private SttDispatchPort dispatchPort;

    @MockitoBean
    private SttAudioDeletionPort sttAudioDeletionPort;

    @MockitoBean
    private GatewayMediaAccessUrlProvider mediaAccessUrlProvider;

    @MockitoBean
    private RefreshTokenStore refreshTokenStore;

    @MockitoBean
    private StudyNotificationPort studyNotificationPort;

    private Long outboxId;

    @BeforeEach
    void setUp() {
        cleanup();
        seed();
        when(mediaAccessUrlProvider.issue(anyLong()))
                .thenReturn(new MediaAccessUrl("https://storage.test/audio", Instant.parse("2026-11-09T12:00:00Z")));
    }

    @AfterEach
    void tearDown() {
        cleanup();
    }

    @Test
    void 아웃박스는_Kafka_대신_GPU_큐에_올리고_워커가_토큰으로_한_번만_맡는다() throws Exception {
        assertThat(dispatchPort).isInstanceOf(GpuQueueSttDispatchAdapter.class);
        mockMvc.perform(post(CLAIM).header("Authorization", "Bearer " + WORKER_TOKEN)
                        .contentType("application/json").content(WORKER))
                .andExpect(status().isNoContent());

        outboxProcessor.process(outboxId);
        assertThat(jdbcTemplate.queryForObject("SELECT status FROM stt_dispatch_outbox WHERE id = ?",
                String.class, outboxId)).isEqualTo("PUBLISHED");

        mockMvc.perform(post(CLAIM).contentType("application/json").content(WORKER))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post(CLAIM).header("Authorization", "Bearer " + WORKER_TOKEN)
                        .contentType("application/json").content(WORKER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sttId").value(STT_ID))
                .andExpect(jsonPath("$.data.attemptNo").value(1))
                .andExpect(jsonPath("$.data.contentType").value("audio/webm"))
                .andExpect(jsonPath("$.data.language").value("ko-KR"))
                .andExpect(jsonPath("$.data.downloadUrl").value("https://storage.test/audio"));
        assertThat(jobStatus()).isEqualTo("PROCESSING");

        mockMvc.perform(post(CLAIM).header("Authorization", "Bearer " + WORKER_TOKEN)
                        .contentType("application/json").content(WORKER))
                .andExpect(status().isNoContent());
    }

    @Test
    void 완료하면_기록과_구간을_저장하고_지난_attempt와_잘못된_구간은_거부한다() throws Exception {
        outboxProcessor.process(outboxId);
        mockMvc.perform(post(CLAIM).header("Authorization", "Bearer " + WORKER_TOKEN)
                .contentType("application/json").content(WORKER)).andExpect(status().isOk());

        mockMvc.perform(complete(1, "[{\"startMs\":500,\"endMs\":900,\"text\":\"뒤\"},"
                        + "{\"startMs\":0,\"endMs\":400,\"text\":\"앞\"}]"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(complete(2, "[]"))
                .andExpect(status().isConflict());
        assertThat(jobStatus()).isEqualTo("PROCESSING");

        String segments = "[{\"startMs\":0,\"endMs\":1200,\"text\":\"엘리베이터가 깨끗해요\"},"
                + "{\"startMs\":1200,\"endMs\":2500,\"text\":\"주차장은 좁아요\"}]";
        mockMvc.perform(complete(1, segments)).andExpect(status().isOk());
        mockMvc.perform(complete(1, segments)).andExpect(status().isOk());

        assertThat(jobStatus()).isEqualTo("DONE");
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM field_record WHERE client_request_id = 'STT:' || ?",
                Long.class, STT_ID)).isEqualTo(1L);
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM stt_audio_cleanup_job WHERE object_key = ?",
                Long.class, "ai015/gpu.webm")).isEqualTo(1L);
    }

    @Test
    void 녹음을_받을_수_없으면_재시도_불가로_끝내고_워커_실패는_재시도_가능으로_남긴다() throws Exception {
        outboxProcessor.process(outboxId);
        when(mediaAccessUrlProvider.issue(anyLong())).thenThrow(new BusinessException(ErrorCode.MEDIA_FILE_NOT_FOUND));
        mockMvc.perform(post(CLAIM).header("Authorization", "Bearer " + WORKER_TOKEN)
                .contentType("application/json").content(WORKER)).andExpect(status().isNoContent());
        assertThat(jobStatus()).isEqualTo("FAILED");
        assertThat(jdbcTemplate.queryForObject("SELECT retryable FROM stt_job WHERE stt_id = ?",
                Boolean.class, STT_ID)).isFalse();

        cleanup();
        seed();
        doReturn(new MediaAccessUrl("https://storage.test/audio", Instant.parse("2026-11-09T12:00:00Z")))
                .when(mediaAccessUrlProvider).issue(anyLong());
        outboxProcessor.process(outboxId);
        mockMvc.perform(post(CLAIM).header("Authorization", "Bearer " + WORKER_TOKEN)
                .contentType("application/json").content(WORKER)).andExpect(status().isOk());
        mockMvc.perform(post("/internal/v1/deidentification/stt-tasks/" + STT_ID + "/fail")
                        .header("Authorization", "Bearer " + WORKER_TOKEN)
                        .contentType("application/json")
                        .content("{\"attemptNo\":1,\"failCode\":\"MODEL_ERROR\",\"failReason\":\"CUDA OOM\",\"retryable\":true}"))
                .andExpect(status().isOk());
        assertThat(jobStatus()).isEqualTo("FAILED");
        assertThat(jdbcTemplate.queryForObject("SELECT retryable FROM stt_job WHERE stt_id = ?",
                Boolean.class, STT_ID)).isTrue();
    }

    private org.springframework.test.web.servlet.RequestBuilder complete(int attemptNo, String segments) {
        return post("/internal/v1/deidentification/stt-tasks/" + STT_ID + "/complete")
                .header("Authorization", "Bearer " + WORKER_TOKEN)
                .contentType("application/json")
                .content("{\"attemptNo\":" + attemptNo + ",\"textContent\":\"엘리베이터가 깨끗해요 주차장은 좁아요\","
                        + "\"segments\":" + segments + ",\"model\":\"test-whisper\"}");
    }

    private String jobStatus() {
        return jdbcTemplate.queryForObject("SELECT status FROM stt_job WHERE stt_id = ?", String.class, STT_ID);
    }

    private void seed() {
        Long memberId = jdbcTemplate.queryForObject("""
                INSERT INTO member (
                    email, nickname, age_group_public_agreed,
                    service_notification_agreed, ad_notification_agreed
                ) VALUES ('ai015-stt@test.local', 'ai015-stt', false, true, false)
                RETURNING id
                """, Long.class);
        Long apartmentId = jdbcTemplate.queryForObject("""
                INSERT INTO apartment (complex_code, name, longitude, latitude)
                VALUES ('AI015-STT', 'AI015-STT', 127.0, 37.5) RETURNING id
                """, Long.class);
        Long studyId = jdbcTemplate.queryForObject("""
                INSERT INTO study (apartment_id, leader_id, goal, capacity, title, status)
                VALUES (?, ?, 'AI015 STT', 2, 'ai015-stt', 'IN_PROGRESS') RETURNING id
                """, Long.class, apartmentId, memberId);
        Long sessionId = jdbcTemplate.queryForObject("""
                INSERT INTO field_session (study_id, status)
                VALUES (?, 'IN_PROGRESS') RETURNING id
                """, Long.class, studyId);
        Long checklistId = jdbcTemplate.queryForObject("""
                INSERT INTO checklist (session_id, member_id)
                VALUES (?, ?) RETURNING id
                """, Long.class, sessionId, memberId);
        Long itemId = jdbcTemplate.queryForObject("""
                INSERT INTO checklist_item (checklist_id, category, title, display_order)
                VALUES (?, 'AI015', 'GPU STT', 1) RETURNING id
                """, Long.class, checklistId);
        Long fileId = jdbcTemplate.queryForObject("""
                INSERT INTO file_meta (
                    owner_id, study_id, file_usage, s3_key, content_type,
                    upload_status
                ) VALUES (?, ?, 'STT_AUDIO', 'ai015/gpu.webm',
                          'audio/webm', 'COMPLETED') RETURNING id
                """, Long.class, memberId, studyId);
        Long jobId = jdbcTemplate.queryForObject("""
                INSERT INTO stt_job (
                    stt_id, member_id, study_id, session_id, audio_file_id,
                    checklist_item_id, initial_client_request_id, status,
                    requested_at, version
                ) VALUES (?, ?, ?, ?, ?, ?, ?, 'PENDING', now(), 0)
                RETURNING id
                """, Long.class, STT_ID, memberId, studyId, sessionId, fileId,
                itemId, UUID.randomUUID());
        jdbcTemplate.update("""
                INSERT INTO stt_job_attempt (
                    stt_job_id, member_id, client_request_id, attempt_no,
                    request_type, status, requested_at
                ) VALUES (?, ?, ?, 1, 'INITIAL', 'PENDING', now())
                """, jobId, memberId, UUID.randomUUID());
        outboxId = jdbcTemplate.queryForObject("""
                INSERT INTO stt_dispatch_outbox (
                    stt_job_id, stt_id, attempt_no, audio_file_id, object_key,
                    content_type, language, status, next_attempt_at, created_at, updated_at
                ) VALUES (?, ?, 1, ?, 'ai015/gpu.webm', 'audio/webm', 'ko-KR', 'PENDING',
                          now(), now(), now())
                RETURNING id
                """, Long.class, jobId, STT_ID, fileId);
    }

    private void cleanup() {
        jdbcTemplate.update("DELETE FROM stt_audio_cleanup_job WHERE object_key LIKE 'ai015/%'");
        jdbcTemplate.update("DELETE FROM stt_dispatch_outbox WHERE stt_id = ?", STT_ID);
        jdbcTemplate.update("DELETE FROM stt_job_attempt WHERE stt_job_id IN "
                + "(SELECT id FROM stt_job WHERE stt_id = ?)", STT_ID);
        jdbcTemplate.update("DELETE FROM stt_job WHERE stt_id = ?", STT_ID);
        jdbcTemplate.update("DELETE FROM field_record WHERE client_request_id = 'STT:' || ?", STT_ID);
        jdbcTemplate.update("DELETE FROM checklist_item WHERE category = 'AI015'");
        jdbcTemplate.update("DELETE FROM checklist WHERE session_id IN "
                + "(SELECT id FROM field_session WHERE study_id IN "
                + "(SELECT id FROM study WHERE title = 'ai015-stt'))");
        jdbcTemplate.update("DELETE FROM field_session WHERE study_id IN "
                + "(SELECT id FROM study WHERE title = 'ai015-stt')");
        jdbcTemplate.update("DELETE FROM file_meta WHERE s3_key LIKE 'ai015/%'");
        jdbcTemplate.update("DELETE FROM study WHERE title = 'ai015-stt'");
        jdbcTemplate.update("DELETE FROM apartment WHERE complex_code = 'AI015-STT'");
        jdbcTemplate.update("DELETE FROM member WHERE email = 'ai015-stt@test.local'");
    }
}

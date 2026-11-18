package com.ssafy.ssabangpalbang.media.deidentification;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.auth.token.RefreshTokenStore;
import com.ssafy.ssabangpalbang.media.domain.FileDerivativeKind;
import com.ssafy.ssabangpalbang.media.domain.FileUsage;
import com.ssafy.ssabangpalbang.media.gateway.MediaGatewayClient;
import com.ssafy.ssabangpalbang.media.service.FileDerivativeService;
import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
import com.ssafy.ssabangpalbang.study.service.port.StudyNotificationPort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * GPU 비식별화 처리기의 폴링 흐름을 실제 PostgreSQL·보안 체인으로 확인한다.
 * 미디어 게이트웨이(S3 서명 URL)만 가짜로 둔다.
 */
@Tag("postgres")
@SpringBootTest(properties = {
        "spring.kafka.listener.auto-startup=false",
        "management.health.redis.enabled=false",
        "ssabangpalbang.deidentification.enabled=true",
        "ssabangpalbang.deidentification.token=" + DeidentificationTaskPostgresTest.TOKEN,
        "ssabangpalbang.deidentification.max-attempts=2",
        "ssabangpalbang.media.gateway.enabled=true",
        "ssabangpalbang.media.gateway.base-url=https://gateway.example",
        "ssabangpalbang.media.gateway.internal-token=gateway-token"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Testcontainers
class DeidentificationTaskPostgresTest {

    static final String TOKEN = "deid-test-token-0123456789abcdefghijklmnop";
    private static final String BASE = "/internal/v1/deidentification/tasks";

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
    @Autowired FileDerivativeService derivativeService;

    @MockitoBean MediaGatewayClient gatewayClient;
    @MockitoBean RefreshTokenStore refreshTokenStore;
    @MockitoBean StringRedisTemplate stringRedisTemplate;
    @MockitoBean StudyNotificationPort studyNotificationPort;

    private Long photoFileId;

    @BeforeEach
    void setUp() {
        jdbcTemplate.update("DELETE FROM file_derivative");
        jdbcTemplate.update("DELETE FROM field_record");
        jdbcTemplate.update("DELETE FROM checklist_item");
        jdbcTemplate.update("DELETE FROM checklist");
        jdbcTemplate.update("DELETE FROM field_session");
        jdbcTemplate.update("DELETE FROM file_meta");
        jdbcTemplate.update("DELETE FROM study");
        jdbcTemplate.update("DELETE FROM apartment WHERE complex_code = 'AI002-DEID'");
        jdbcTemplate.update("DELETE FROM member WHERE email = 'ai002@test.local'");
        photoFileId = seedPhotoRecord();

        when(gatewayClient.createDownloadUrl(eq(FileUsage.FIELD_PHOTO), anyString()))
                .thenAnswer(invocation -> new MediaGatewayClient.DownloadUrlResponse(
                        FileUsage.FIELD_PHOTO,
                        invocation.getArgument(1),
                        "https://signed.example/get",
                        Instant.now().plusSeconds(300)
                ));
        when(gatewayClient.createUploadUrl(eq(FileUsage.FIELD_PHOTO), anyString(), anyLong()))
                .thenAnswer(invocation -> new MediaGatewayClient.UploadUrlResponse(
                        FileUsage.FIELD_PHOTO,
                        "pending/deid/" + uploadSeq.incrementAndGet() + ".jpg",
                        "https://signed.example/put",
                        "PUT",
                        Map.of("Content-Type", invocation.getArgument(1)),
                        invocation.getArgument(2),
                        Instant.now().plusSeconds(300)
                ));
        when(gatewayClient.verify(eq(FileUsage.FIELD_PHOTO), anyString(), anyString(), anyLong()))
                .thenAnswer(invocation -> new MediaGatewayClient.VerifyResponse(
                        true,
                        FileUsage.FIELD_PHOTO,
                        "field-photo/deid/" + invocation.getArgument(1, String.class)
                                .replace("pending/deid/", ""),
                        invocation.getArgument(2),
                        invocation.getArgument(3),
                        "\"copy-etag\""
                ));
    }

    @Test
    void 토큰이_없거나_틀리면_401이다() throws Exception {
        mockMvc.perform(post(BASE + "/claim")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"workerId\":\"gpu-1\"}"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post(BASE + "/claim")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer wrong-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"workerId\":\"gpu-1\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void 맡기_업로드_완료까지_흐르고_가린_사본이_공개_사본으로_연결된다() throws Exception {
        JsonNode task = claim();
        assertThat(task.path("sourceFileId").asLong()).isEqualTo(photoFileId);
        assertThat(task.path("downloadUrl").asText()).isEqualTo("https://signed.example/get");
        assertThat(task.path("attempt").asInt()).isEqualTo(1);
        long taskId = task.path("taskId").asLong();
        String lease = task.path("leaseToken").asText();

        // 이미 맡긴 작업은 다른 처리기에게 다시 주지 않는다.
        mockMvc.perform(claimRequest("gpu-2")).andExpect(status().isNoContent());

        JsonNode upload = data(mockMvc.perform(post(BASE + "/" + taskId + "/upload")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"leaseToken":"%s","contentType":"image/jpeg","sizeBytes":2048}
                                """.formatted(lease)))
                .andExpect(status().isOk())
                .andReturn());
        long uploadFileId = upload.path("uploadFileId").asLong();
        assertThat(upload.path("uploadUrl").asText()).isEqualTo("https://signed.example/put");

        JsonNode done = data(complete(taskId, lease, uploadFileId, false));
        assertThat(done.path("status").asText()).isEqualTo("READY");
        assertThat(done.path("derivativeFileId").asLong()).isEqualTo(uploadFileId);

        Map<String, Object> row = jdbcTemplate.queryForMap(
                "SELECT status, lease_token, pipeline_version, detections::text AS detections "
                        + "FROM file_derivative WHERE id = ?",
                taskId
        );
        assertThat(row.get("status")).isEqualTo("READY");
        assertThat(row.get("lease_token")).isNull();
        assertThat(row.get("pipeline_version")).isEqualTo("deid-v1");
        assertThat((String) row.get("detections")).contains("\"faces\"").contains("0.93")
                .contains("\"detector\": \"yunet\"").contains("\"releasable\": true")
                .doesNotContain("null");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT upload_status FROM file_meta WHERE id = ?", String.class, uploadFileId
        )).isEqualTo("COMPLETED");
        assertThat(derivativeService.findPublicAccessUrl(
                photoFileId, FileDerivativeKind.PUBLIC_REDACTED
        )).isPresent();

        // 같은 결과 재전송은 멱등, 할 일이 더 없으면 204.
        complete(taskId, lease, uploadFileId, false);
        mockMvc.perform(claimRequest("gpu-1")).andExpect(status().isNoContent());
    }

    @Test
    void 불확실하면_검토_필요로_두고_공개하지_않는다() throws Exception {
        JsonNode task = claim();
        long taskId = task.path("taskId").asLong();
        String lease = task.path("leaseToken").asText();
        long uploadFileId = upload(taskId, lease);

        JsonNode done = data(complete(taskId, lease, uploadFileId, true));

        assertThat(done.path("status").asText()).isEqualTo("REVIEW_REQUIRED");
        assertThat(derivativeService.findPublicAccessUrl(
                photoFileId, FileDerivativeKind.PUBLIC_REDACTED
        )).isEmpty();
    }

    @Test
    void 임대가_끝나면_다시_맡기고_시도_한도를_넘으면_실패로_끝낸다() throws Exception {
        JsonNode first = claim();
        long taskId = first.path("taskId").asLong();
        expireLease(taskId);

        JsonNode second = claim();
        assertThat(second.path("taskId").asLong()).isEqualTo(taskId);
        assertThat(second.path("attempt").asInt()).isEqualTo(2);

        // 이전 임대 토큰으로는 더 이상 결과를 낼 수 없다.
        mockMvc.perform(post(BASE + "/" + taskId + "/upload")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"leaseToken":"%s","contentType":"image/jpeg","sizeBytes":2048}
                                """.formatted(first.path("leaseToken").asText())))
                .andExpect(status().isConflict());

        expireLease(taskId);
        mockMvc.perform(claimRequest("gpu-1")).andExpect(status().isNoContent());
        assertThat(jdbcTemplate.queryForObject(
                "SELECT status FROM file_derivative WHERE id = ?", String.class, taskId
        )).isEqualTo("FAILED");
    }

    @Test
    void 재시도_가능한_실패는_다시_맡을_수_있다() throws Exception {
        JsonNode task = claim();
        long taskId = task.path("taskId").asLong();

        mockMvc.perform(post(BASE + "/" + taskId + "/fail")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"leaseToken":"%s","failCode":"GPU_OOM","retryable":true}
                                """.formatted(task.path("leaseToken").asText())))
                .andExpect(status().isOk());

        JsonNode again = claim();
        assertThat(again.path("taskId").asLong()).isEqualTo(taskId);
        assertThat(again.path("attempt").asInt()).isEqualTo(2);
    }

    @Test
    void 처리기_두_대가_동시에_맡아도_같은_사진을_받지_않는다() throws Exception {
        Long secondPhoto = seedExtraPhoto();
        java.util.concurrent.ExecutorService pool =
                java.util.concurrent.Executors.newFixedThreadPool(2);
        java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
        try {
            java.util.concurrent.Callable<Long> claimSource = () -> {
                start.await();
                return data(mockMvc.perform(claimRequest("gpu-x"))
                        .andExpect(status().isOk())
                        .andReturn()).path("sourceFileId").asLong();
            };
            var a = pool.submit(claimSource);
            var b = pool.submit(claimSource);
            start.countDown();

            assertThat(java.util.Set.of(
                    a.get(30, java.util.concurrent.TimeUnit.SECONDS),
                    b.get(30, java.util.concurrent.TimeUnit.SECONDS)
            )).containsExactlyInAnyOrder(photoFileId, secondPhoto);
        } finally {
            pool.shutdownNow();
        }
    }

    private Long seedExtraPhoto() {
        Long memberId = jdbcTemplate.queryForObject(
                "SELECT id FROM member WHERE email = 'ai002@test.local'", Long.class);
        Long studyId = jdbcTemplate.queryForObject(
                "SELECT id FROM study WHERE title = 'ai002-deid'", Long.class);
        Long sessionId = jdbcTemplate.queryForObject(
                "SELECT id FROM field_session WHERE study_id = ?", Long.class, studyId);
        Long itemId = jdbcTemplate.queryForObject(
                "SELECT id FROM checklist_item WHERE category = 'AI002'", Long.class);
        Long fileId = jdbcTemplate.queryForObject("""
                INSERT INTO file_meta (owner_id, study_id, file_usage, s3_key, content_type,
                    size_bytes, upload_status, content_etag)
                VALUES (?, ?, 'FIELD_PHOTO', 'field-photo/ai002/second.jpg', 'image/jpeg',
                    4096, 'COMPLETED', '"second-etag"') RETURNING id
                """, Long.class, memberId, studyId);
        jdbcTemplate.update("""
                INSERT INTO field_record (session_id, checklist_item_id, author_id, source_type,
                    photo_file_id, client_request_id, request_fingerprint)
                VALUES (?, ?, ?, 'PHOTO', ?, 'ai002-photo-2', 'fp')
                """, sessionId, itemId, memberId, fileId);
        return fileId;
    }

    @Test
    void 다른_처리기가_다시_맡은_뒤에는_이전_처리기의_완료를_거절한다() throws Exception {
        JsonNode first = claim();
        long taskId = first.path("taskId").asLong();
        String oldLease = first.path("leaseToken").asText();
        long staleUpload = upload(taskId, oldLease);
        expireLease(taskId);
        claim();

        mockMvc.perform(post(BASE + "/" + taskId + "/complete")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(completeBody(oldLease, staleUpload, false)))
                .andExpect(status().isConflict());
    }

    @Test
    void 아무도_다시_맡지_않았다면_임대가_조금_지나도_완료를_받는다() throws Exception {
        JsonNode task = claim();
        long taskId = task.path("taskId").asLong();
        String lease = task.path("leaseToken").asText();
        long uploadFileId = upload(taskId, lease);
        expireLease(taskId);

        assertThat(data(complete(taskId, lease, uploadFileId, false)).path("status").asText())
                .isEqualTo("READY");
    }

    @Test
    void 발급하지_않은_업로드_파일로는_완료할_수_없다() throws Exception {
        JsonNode task = claim();
        long taskId = task.path("taskId").asLong();
        String lease = task.path("leaseToken").asText();
        upload(taskId, lease);

        mockMvc.perform(post(BASE + "/" + taskId + "/complete")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(completeBody(lease, photoFileId, false)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void 가린_사본을_기록_사진으로_다시_써도_작업_받기가_막히지_않는다() throws Exception {
        JsonNode task = claim();
        long taskId = task.path("taskId").asLong();
        String lease = task.path("leaseToken").asText();
        long uploadFileId = upload(taskId, lease);
        complete(taskId, lease, uploadFileId, false);
        attachAsRecordPhoto(uploadFileId);

        mockMvc.perform(claimRequest("gpu-1")).andExpect(status().isNoContent());
    }

    @Test
    void 원본이_지워진_대기_작업은_실패로_정리하고_막히지_않는다() throws Exception {
        long taskId = claim().path("taskId").asLong();
        expireLease(taskId);
        jdbcTemplate.update(
                "UPDATE file_meta SET upload_status = 'DELETED', deleted_at = now() WHERE id = ?",
                photoFileId
        );

        mockMvc.perform(claimRequest("gpu-1")).andExpect(status().isNoContent());
        assertThat(jdbcTemplate.queryForObject(
                "SELECT failure_code FROM file_derivative WHERE id = ?", String.class, taskId
        )).isEqualTo(DeidentificationTaskService.SOURCE_UNAVAILABLE);
    }

    private void attachAsRecordPhoto(long fileId) {
        Long sessionId = jdbcTemplate.queryForObject(
                "SELECT session_id FROM field_record WHERE photo_file_id = ?", Long.class, photoFileId);
        Long itemId = jdbcTemplate.queryForObject(
                "SELECT checklist_item_id FROM field_record WHERE photo_file_id = ?", Long.class, photoFileId);
        Long memberId = jdbcTemplate.queryForObject(
                "SELECT author_id FROM field_record WHERE photo_file_id = ?", Long.class, photoFileId);
        jdbcTemplate.update("""
                INSERT INTO field_record (session_id, checklist_item_id, author_id, source_type,
                    photo_file_id, client_request_id, request_fingerprint)
                VALUES (?, ?, ?, 'PHOTO', ?, 'ai002-photo-copy', 'fp')
                """, sessionId, itemId, memberId, fileId);
    }

    private String completeBody(String lease, long uploadFileId, boolean review) {
        return """
                {"leaseToken":"%s","uploadFileId":%d,"reviewRequired":%s,
                 "pipelineVersion":"deid-v1",
                 "faces":[{"box":[410,2614,75,99],"score":0.93}],
                 "plates":[],"reviewReasons":%s}
                """.formatted(
                lease,
                uploadFileId,
                review,
                review ? "[\"LOW_CONFIDENCE_FACE\"]" : "[]"
        );
    }

    private JsonNode claim() throws Exception {
        return data(mockMvc.perform(claimRequest("gpu-1"))
                .andExpect(status().isOk())
                .andReturn());
    }

    private org.springframework.test.web.servlet.RequestBuilder claimRequest(String worker) {
        return post(BASE + "/claim")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"workerId\":\"" + worker + "\"}");
    }

    private long upload(long taskId, String lease) throws Exception {
        return data(mockMvc.perform(post(BASE + "/" + taskId + "/upload")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"leaseToken":"%s","contentType":"image/jpeg","sizeBytes":2048}
                                """.formatted(lease)))
                .andExpect(status().isOk())
                .andReturn()).path("uploadFileId").asLong();
    }

    private MvcResult complete(long taskId, String lease, long uploadFileId, boolean review)
            throws Exception {
        return mockMvc.perform(post(BASE + "/" + taskId + "/complete")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"leaseToken":"%s","uploadFileId":%d,"reviewRequired":%s,
                                 "pipelineVersion":"deid-v1",
                                 "faces":[{"box":[410,2614,75,99],"score":0.93,
                                           "detector":"yunet","releasable":true,"releaseCheck":"none"}],
                                 "plates":[{"box":[1200,3010,220,60],"score":0.88}],"reviewReasons":%s}
                                """.formatted(
                                lease,
                                uploadFileId,
                                review,
                                review ? "[\"LOW_CONFIDENCE_FACE\"]" : "[]"
                        )))
                .andExpect(status().isOk())
                .andReturn();
    }

    private JsonNode data(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString()).path("data");
    }

    private void expireLease(long taskId) {
        jdbcTemplate.update(
                "UPDATE file_derivative SET lease_expires_at = now() - interval '1 second' "
                        + "WHERE id = ?",
                taskId
        );
    }

    private Long seedPhotoRecord() {
        Long memberId = jdbcTemplate.queryForObject("""
                INSERT INTO member (email, nickname, age_group_public_agreed,
                    service_notification_agreed, ad_notification_agreed)
                VALUES ('ai002@test.local', 'ai002', false, true, false) RETURNING id
                """, Long.class);
        Long apartmentId = jdbcTemplate.queryForObject("""
                INSERT INTO apartment (complex_code, name, longitude, latitude)
                VALUES ('AI002-DEID', 'AI002', 127.0, 37.5) RETURNING id
                """, Long.class);
        Long studyId = jdbcTemplate.queryForObject("""
                INSERT INTO study (apartment_id, leader_id, goal, capacity, title, status)
                VALUES (?, ?, 'AI002', 2, 'ai002-deid', 'IN_PROGRESS') RETURNING id
                """, Long.class, apartmentId, memberId);
        Long sessionId = jdbcTemplate.queryForObject("""
                INSERT INTO field_session (study_id, status) VALUES (?, 'IN_PROGRESS') RETURNING id
                """, Long.class, studyId);
        Long checklistId = jdbcTemplate.queryForObject("""
                INSERT INTO checklist (session_id, member_id) VALUES (?, ?) RETURNING id
                """, Long.class, sessionId, memberId);
        Long itemId = jdbcTemplate.queryForObject("""
                INSERT INTO checklist_item (checklist_id, category, title, display_order)
                VALUES (?, 'AI002', '비식별화', 1) RETURNING id
                """, Long.class, checklistId);
        Long fileId = jdbcTemplate.queryForObject("""
                INSERT INTO file_meta (owner_id, study_id, file_usage, s3_key, content_type,
                    size_bytes, upload_status, content_etag)
                VALUES (?, ?, 'FIELD_PHOTO', 'field-photo/ai002/source.jpg', 'image/jpeg',
                    4096, 'COMPLETED', '"source-etag"') RETURNING id
                """, Long.class, memberId, studyId);
        jdbcTemplate.update("""
                INSERT INTO field_record (session_id, checklist_item_id, author_id, source_type,
                    photo_file_id, client_request_id, request_fingerprint)
                VALUES (?, ?, ?, 'PHOTO', ?, 'ai002-photo-1', 'fp')
                """, sessionId, itemId, memberId, fileId);
        return fileId;
    }
}

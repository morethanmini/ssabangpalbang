package com.ssafy.ssabangpalbang.fieldvisit.photojob.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.auth.token.RefreshTokenStore;
import com.ssafy.ssabangpalbang.fieldvisit.domain.FieldRecord;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoQualityDecision;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.response.PhotoJobResponseCode;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.service.PhotoJobService;
import com.ssafy.ssabangpalbang.fieldvisit.service.FieldRecordWriter;
import com.ssafy.ssabangpalbang.media.service.GatewayMediaAccessUrlProvider;
import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
import com.ssafy.ssabangpalbang.study.service.port.StudyNotificationPort;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.KafkaTestUtils;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 사진 작업 큐 전체 흐름을 실제 PostgreSQL(V1→최신 Flyway, ddl validate)과
 * 내장 Kafka로 검증한다: 기록 생성 → 요청 발행 → 결과 수신 → 사용자 선택·재시도.
 */
@Tag("postgres")
@SpringBootTest(properties = {
        "spring.kafka.listener.auto-startup=true",
        "spring.kafka.consumer.auto-offset-reset=earliest",
        "management.health.redis.enabled=false",
        "ssabangpalbang.fieldvisit.photo-job.enabled=true",
        "ssabangpalbang.fieldvisit.photo-job.request-topic=" + PhotoJobPostgresKafkaE2eTest.REQUEST_TOPIC,
        "ssabangpalbang.fieldvisit.photo-job.result-topic=" + PhotoJobPostgresKafkaE2eTest.RESULT_TOPIC,
        "ssabangpalbang.fieldvisit.photo-job.result-dlt-topic=" + PhotoJobPostgresKafkaE2eTest.RESULT_DLT_TOPIC,
        "ssabangpalbang.fieldvisit.photo-job.consumer-group=photo-job-e2e",
        "ssabangpalbang.fieldvisit.photo-job.result-retry-backoff=10ms",
        "ssabangpalbang.fieldvisit.photo-job.result-max-retries=1",
        "ssabangpalbang.fieldvisit.photo-job.outbox-poll-interval=200ms",
        "ssabangpalbang.fieldvisit.photo-job.watchdog-interval=1h"
})
@ActiveProfiles("test")
@Testcontainers
@EmbeddedKafka(
        partitions = 1,
        topics = {
                PhotoJobPostgresKafkaE2eTest.REQUEST_TOPIC,
                PhotoJobPostgresKafkaE2eTest.RESULT_TOPIC,
                PhotoJobPostgresKafkaE2eTest.RESULT_DLT_TOPIC
        },
        bootstrapServersProperty = "spring.kafka.bootstrap-servers"
)
class PhotoJobPostgresKafkaE2eTest {

    static final String REQUEST_TOPIC = "field-visit.photo-job.request.v1";
    static final String RESULT_TOPIC = "field-visit.photo-job.result.v1";
    static final String RESULT_DLT_TOPIC = "field-visit.photo-job.result.dlt.v1";
    private static final String TAG = "be015-photo";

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
    }

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired
    private FieldRecordWriter fieldRecordWriter;

    @Autowired
    private PhotoJobService photoJobService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private EmbeddedKafkaBroker embeddedKafka;

    @MockitoBean
    private GatewayMediaAccessUrlProvider mediaAccessUrlProvider;

    @MockitoBean
    private RefreshTokenStore refreshTokenStore;

    @MockitoBean
    private StudyNotificationPort studyNotificationPort;

    private Consumer<String, String> requestConsumer;
    private Seed seed;

    @BeforeEach
    void setUp() {
        cleanup();
        seed = seed();
        Map<String, Object> props = KafkaTestUtils.consumerProps(
                "photo-job-e2e-worker-" + UUID.randomUUID(),
                "true",
                embeddedKafka
        );
        requestConsumer = new DefaultKafkaConsumerFactory<>(
                props,
                new StringDeserializer(),
                new StringDeserializer()
        ).createConsumer();
        embeddedKafka.consumeFromAnEmbeddedTopic(requestConsumer, REQUEST_TOPIC);
    }

    @AfterEach
    void tearDown() {
        requestConsumer.close();
        cleanup();
    }

    @Test
    void 사진_기록_생성부터_재촬영_권장과_그대로_사용_선택까지_흐른다() throws Exception {
        Long recordId = createPhotoRecord();
        String jobId = jobId(recordId);

        JsonNode request = awaitRequest(jobId, 1);
        assertThat(request.path("schemaVersion").asInt()).isEqualTo(1);
        assertThat(request.path("stage").asText()).isEqualTo("QUALITY_CHECK");
        assertThat(request.path("photoFileId").asLong()).isEqualTo(seed.fileId());
        assertThat(request.path("objectKey").asText()).isEqualTo(TAG + "/photo.jpg");
        assertThat(request.path("contentType").asText()).isEqualTo("image/jpeg");

        sendResult(jobId, """
                {"schemaVersion":1,"jobId":"%s","attemptNo":1,"stage":"QUALITY_CHECK",
                 "status":"PROCESSING","startedAt":"2026-10-22T20:00:00+09:00"}
                """.formatted(jobId));
        awaitStatus(jobId, "PROCESSING");

        String completed = """
                {"schemaVersion":1,"jobId":"%s","attemptNo":1,"stage":"QUALITY_CHECK",
                 "status":"COMPLETED","completedAt":"2026-10-22T20:00:02+09:00",
                 "quality":{"verdict":"RETAKE_RECOMMENDED","issues":["BLURRY"],
                            "captionPolicy":"UNCERTAIN_ONLY",
                            "criteriaVersion":"photo-quality-v1"}}
                """.formatted(jobId);
        sendResult(jobId, completed);
        awaitStatus(jobId, "REVIEW_REQUIRED");
        assertThat(column(jobId, "quality_issues")).isEqualTo("BLURRY");
        assertThat(column(jobId, "caption_policy")).isEqualTo("UNCERTAIN_ONLY");

        // 같은 결과가 다시 와도 상태는 그대로다.
        sendResult(jobId, completed);

        PhotoJobService.Result decided = photoJobService.decide(
                seed.studyId(),
                seed.memberId(),
                recordId,
                PhotoQualityDecision.USE_AS_IS
        );
        assertThat(decided.responseCode())
                .isEqualTo(PhotoJobResponseCode.FIELD_PHOTO_JOB_DECISION_SAVED);
        assertThat(column(jobId, "status")).isEqualTo("COMPLETED");
        assertThat(column(jobId, "user_decision")).isEqualTo("USE_AS_IS");

        PhotoJobService.Result again = photoJobService.decide(
                seed.studyId(),
                seed.memberId(),
                recordId,
                PhotoQualityDecision.USE_AS_IS
        );
        assertThat(again.responseCode())
                .isEqualTo(PhotoJobResponseCode.FIELD_PHOTO_JOB_DECISION_ALREADY_SAVED);
    }

    @Test
    void 실패를_재시도하면_새_attempt가_발행되고_이전_attempt의_늦은_결과는_무시된다()
            throws Exception {
        Long recordId = createPhotoRecord();
        String jobId = jobId(recordId);
        awaitRequest(jobId, 1);

        sendResult(jobId, """
                {"schemaVersion":1,"jobId":"%s","attemptNo":1,"stage":"QUALITY_CHECK",
                 "status":"FAILED","failCode":"PHOTO_DOWNLOAD_FAILED",
                 "failReason":"gateway timeout","retryable":true,
                 "failedAt":"2026-10-22T20:01:00+09:00"}
                """.formatted(jobId));
        awaitStatus(jobId, "FAILED");

        PhotoJobService.Result retried = photoJobService.retry(
                seed.studyId(),
                seed.memberId(),
                recordId
        );
        assertThat(retried.response().attemptNo()).isEqualTo(2);
        awaitRequest(jobId, 2);

        sendResult(jobId, """
                {"schemaVersion":1,"jobId":"%s","attemptNo":1,"stage":"QUALITY_CHECK",
                 "status":"COMPLETED","completedAt":"2026-10-22T20:01:05+09:00",
                 "quality":{"verdict":"OK","issues":[],"captionPolicy":"NORMAL",
                            "criteriaVersion":"photo-quality-v1"}}
                """.formatted(jobId));
        sendResult(jobId, """
                {"schemaVersion":1,"jobId":"%s","attemptNo":2,"stage":"QUALITY_CHECK",
                 "status":"COMPLETED","completedAt":"2026-10-22T20:01:09+09:00",
                 "quality":{"verdict":"OK","issues":[],"captionPolicy":"NORMAL",
                            "criteriaVersion":"photo-quality-v1"}}
                """.formatted(jobId));
        awaitStatus(jobId, "COMPLETED");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT attempt_no FROM photo_job WHERE job_id = ?",
                Integer.class,
                jobId
        )).isEqualTo(2);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT completed_at FROM photo_job WHERE job_id = ?",
                java.time.OffsetDateTime.class,
                jobId
        ).toInstant()).isEqualTo(Instant.parse("2026-10-22T11:01:09Z"));
    }

    @Test
    void 계약을_어긴_결과는_결과_DLT로_보내고_작업은_바뀌지_않는다() throws Exception {
        Long recordId = createPhotoRecord();
        String jobId = jobId(recordId);
        awaitRequest(jobId, 1);

        Map<String, Object> props = KafkaTestUtils.consumerProps(
                "photo-job-e2e-dlt-" + UUID.randomUUID(),
                "true",
                embeddedKafka
        );
        try (Consumer<String, String> dltConsumer = new DefaultKafkaConsumerFactory<>(
                props,
                new StringDeserializer(),
                new StringDeserializer()
        ).createConsumer()) {
            embeddedKafka.consumeFromAnEmbeddedTopic(dltConsumer, RESULT_DLT_TOPIC);

            // OK인데 issues가 있으면 계약 위반이다.
            sendResult(jobId, """
                    {"schemaVersion":1,"jobId":"%s","attemptNo":1,"stage":"QUALITY_CHECK",
                     "status":"COMPLETED","completedAt":"2026-10-22T20:02:00+09:00",
                     "quality":{"verdict":"OK","issues":["BLURRY"],
                                "captionPolicy":"NORMAL",
                                "criteriaVersion":"photo-quality-v1"}}
                    """.formatted(jobId));

            ConsumerRecord<String, String> dead = KafkaTestUtils.getSingleRecord(
                    dltConsumer,
                    RESULT_DLT_TOPIC,
                    Duration.ofSeconds(30)
            );
            assertThat(dead.key()).isEqualTo(jobId);
        }
        assertThat(column(jobId, "status")).isEqualTo("PENDING");
    }

    private Long createPhotoRecord() {
        FieldRecord record = FieldRecord.createPhoto(
                seed.sessionId(),
                seed.itemId(),
                seed.memberId(),
                seed.fileId(),
                UUID.randomUUID().toString(),
                "fp-" + TAG,
                Instant.now()
        );
        return fieldRecordWriter.saveAndFlush(record).getId();
    }

    private String jobId(Long recordId) {
        return jdbcTemplate.queryForObject(
                "SELECT job_id FROM photo_job WHERE field_record_id = ?",
                String.class,
                recordId
        );
    }

    private JsonNode awaitRequest(String jobId, int attemptNo) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (System.nanoTime() < deadline) {
            for (ConsumerRecord<String, String> record : KafkaTestUtils.getRecords(
                    requestConsumer,
                    Duration.ofMillis(500)
            )) {
                JsonNode payload = objectMapper.readTree(record.value());
                if (jobId.equals(record.key())
                        && payload.path("attemptNo").asInt() == attemptNo) {
                    return payload;
                }
            }
        }
        throw new AssertionError("photo job request was not published: " + jobId);
    }

    private void sendResult(String jobId, String payload) throws Exception {
        kafkaTemplate.send(RESULT_TOPIC, jobId, payload).get(10, TimeUnit.SECONDS);
    }

    private void awaitStatus(String jobId, String expected) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        String actual;
        do {
            actual = column(jobId, "status");
            if (expected.equals(actual)) {
                return;
            }
            Thread.sleep(100);
        } while (System.nanoTime() < deadline);
        assertThat(actual).isEqualTo(expected);
    }

    private String column(String jobId, String column) {
        return jdbcTemplate.queryForObject(
                "SELECT " + column + " FROM photo_job WHERE job_id = ?",
                String.class,
                jobId
        );
    }

    private Seed seed() {
        Long memberId = jdbcTemplate.queryForObject("""
                INSERT INTO member (
                    email, nickname, age_group_public_agreed,
                    service_notification_agreed, ad_notification_agreed
                ) VALUES (?, ?, false, true, false)
                RETURNING id
                """, Long.class, TAG + "@test.local", TAG);
        Long apartmentId = jdbcTemplate.queryForObject("""
                INSERT INTO apartment (complex_code, name, longitude, latitude)
                VALUES (?, ?, 127.0, 37.5) RETURNING id
                """, Long.class, TAG, TAG);
        Long studyId = jdbcTemplate.queryForObject("""
                INSERT INTO study (apartment_id, leader_id, goal, capacity, title, status)
                VALUES (?, ?, 'BE015', 2, ?, 'IN_PROGRESS') RETURNING id
                """, Long.class, apartmentId, memberId, TAG);
        jdbcTemplate.update(
                "INSERT INTO study_member (study_id, member_id, role) VALUES (?, ?, 'LEADER')",
                studyId,
                memberId
        );
        Long sessionId = jdbcTemplate.queryForObject("""
                INSERT INTO field_session (study_id, status)
                VALUES (?, 'IN_PROGRESS') RETURNING id
                """, Long.class, studyId);
        jdbcTemplate.update(
                "INSERT INTO field_participant (session_id, member_id) VALUES (?, ?)",
                sessionId,
                memberId
        );
        Long checklistId = jdbcTemplate.queryForObject("""
                INSERT INTO checklist (session_id, member_id)
                VALUES (?, ?) RETURNING id
                """, Long.class, sessionId, memberId);
        Long itemId = jdbcTemplate.queryForObject("""
                INSERT INTO checklist_item (checklist_id, category, title, display_order)
                VALUES (?, 'BE015', '사진 품질', 1) RETURNING id
                """, Long.class, checklistId);
        Long fileId = jdbcTemplate.queryForObject("""
                INSERT INTO file_meta (
                    owner_id, study_id, file_usage, s3_key, content_type,
                    size_bytes, upload_status
                ) VALUES (?, ?, 'FIELD_PHOTO', ?, 'image/jpeg', 100, 'COMPLETED')
                RETURNING id
                """, Long.class, memberId, studyId, TAG + "/photo.jpg");
        return new Seed(memberId, studyId, sessionId, itemId, fileId);
    }

    private void cleanup() {
        String studyIds = "(SELECT id FROM study WHERE title = '" + TAG + "')";
        String sessionIds = "(SELECT id FROM field_session WHERE study_id IN " + studyIds + ")";
        jdbcTemplate.update("DELETE FROM photo_job_outbox WHERE photo_job_id IN "
                + "(SELECT id FROM photo_job WHERE study_id IN " + studyIds + ")");
        jdbcTemplate.update("DELETE FROM photo_job WHERE study_id IN " + studyIds);
        jdbcTemplate.update("DELETE FROM field_record WHERE session_id IN " + sessionIds);
        jdbcTemplate.update("DELETE FROM checklist_item WHERE category = 'BE015'");
        jdbcTemplate.update("DELETE FROM checklist WHERE session_id IN " + sessionIds);
        jdbcTemplate.update("DELETE FROM field_participant WHERE session_id IN " + sessionIds);
        jdbcTemplate.update("DELETE FROM field_session WHERE study_id IN " + studyIds);
        jdbcTemplate.update("DELETE FROM file_meta WHERE s3_key LIKE '" + TAG + "/%'");
        jdbcTemplate.update("DELETE FROM study_member WHERE study_id IN " + studyIds);
        jdbcTemplate.update("DELETE FROM study WHERE title = '" + TAG + "'");
        jdbcTemplate.update("DELETE FROM apartment WHERE complex_code = '" + TAG + "'");
        jdbcTemplate.update("DELETE FROM member WHERE email = '" + TAG + "@test.local'");
    }

    private record Seed(Long memberId, Long studyId, Long sessionId, Long itemId, Long fileId) {
    }
}

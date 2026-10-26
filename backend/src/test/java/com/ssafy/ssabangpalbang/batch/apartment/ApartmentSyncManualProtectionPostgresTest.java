package com.ssafy.ssabangpalbang.batch.apartment;

import com.ssafy.ssabangpalbang.apartment.admin.AdminApartmentService;
import com.ssafy.ssabangpalbang.apartment.admin.dto.request.ApartmentConvertRequest;
import com.ssafy.ssabangpalbang.apartment.dataload.client.AptBasisInfoClient;
import com.ssafy.ssabangpalbang.apartment.dataload.client.AptListClient;
import com.ssafy.ssabangpalbang.apartment.dataload.client.KakaoGeocodingClient;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptBasisInfo;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptListItem;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.Coordinate;
import com.ssafy.ssabangpalbang.batch.gap.ApartmentGapReason;
import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * S15P31F104-223 ApartmentSyncJob 수동 단지 보호를 실제 PostgreSQL(Flyway V69까지)에서 검증한다: 수동 행·참조 불변, 새
 * kaptCode가 수동 단지와 같아 보이면 INSERT 대신 {@code MANUAL_DUPLICATE_SUSPECTED} 보류, 전환 뒤 같은 행 갱신, 별개 확정 뒤
 * 새 행 INSERT. 외부 API 클라이언트는 mock이고 값은 모두 가짜다.
 */
@Tag("postgres")
@SpringBootTest(properties = {
        "spring.kafka.listener.auto-startup=false",
        "management.health.redis.enabled=false",
        "spring.batch.jdbc.initialize-schema=never",
        "batch.ingest.lawd-codes=11680",
        "dataload.request-delay-ms=0",
        "batch.ingest.apartment.retry-backoff-ms=0"
})
@ActiveProfiles("test")
@Testcontainers
class ApartmentSyncManualProtectionPostgresTest {

    private static final AtomicInteger RUN_SEQUENCE = new AtomicInteger();
    private static final String GANGNAM = "11680";
    private static final String YEOKSAM = "1168010100";
    private static final String MANUAL_ROAD = "서울특별시 강남구 이백이십삼로 7";
    private static final String HELD_CODE = "J223-0002";
    // 괄호 참고항목만 다른 같은 도로명 주소(도로명 키·정규화 주소가 같다)
    private static final String HELD_ROAD = MANUAL_ROAD + " (역삼동)";

    @Container
    static final PostgreSQLContainer<?> POSTGRES = Be033PostgresContainerFactory.create();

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

    @Autowired
    private JobLauncher jobLauncher;

    @Autowired
    @Qualifier(ApartmentSyncJobConfig.JOB_NAME)
    private Job apartmentSyncJob;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private AdminApartmentService adminApartmentService;

    @MockitoBean
    private AptListClient listClient;

    @MockitoBean
    private AptBasisInfoClient basisInfoClient;

    @MockitoBean
    private KakaoGeocodingClient geocodingClient;

    private long manualId;
    private String manualCode;

    @BeforeEach
    void setUp() {
        when(geocodingClient.find(anyString())).thenReturn(Optional.of(new Coordinate(127.03, 37.50)));
        manualCode = "MANUAL-" + UUID.randomUUID();
        manualId = jdbcTemplate.queryForObject("""
                INSERT INTO apartment (
                    complex_code, name, address, district_code, district_name, dong_name, legal_dong_code,
                    longitude, latitude, source, source_note, created_by, updated_by
                ) VALUES (?, '이백이십삼수동단지', ?, '11680', '강남구', '역삼동', ?, 127.01, 37.49,
                          'MANUAL', '구청 자료 확인', 5, 5)
                RETURNING id
                """, Long.class, manualCode, MANUAL_ROAD, YEOKSAM);
        long memberId = jdbcTemplate.queryForObject(
                "INSERT INTO member (email, nickname) VALUES ('t223s-sync@test.local', 't223s-sync') RETURNING id",
                Long.class
        );
        jdbcTemplate.update("INSERT INTO apartment_favorite (member_id, apartment_id) VALUES (?, ?)", memberId, manualId);
        jdbcTemplate.update(
                "INSERT INTO study (apartment_id, leader_id, goal, capacity) VALUES (?, ?, '목표', 4)", manualId, memberId
        );
        jdbcTemplate.update("""
                INSERT INTO apartment_transaction (apartment_id, deal_date, dedup_key, apt_seq)
                VALUES (?, DATE '2026-09-01', 'J223-SEQ|2026-09-01|84.00|3|', 'J223-SEQ')
                """, manualId);
    }

    @AfterEach
    void cleanup() {
        String fixtures = "SELECT id FROM apartment WHERE complex_code LIKE 'J223-%' OR complex_code LIKE 'MANUAL-%'";
        jdbcTemplate.update("DELETE FROM apartment_kapt_link_decision");
        jdbcTemplate.update("DELETE FROM ingest_gap");
        jdbcTemplate.update("DELETE FROM apartment_ingest_task");
        jdbcTemplate.update("DELETE FROM apartment_favorite WHERE apartment_id IN (" + fixtures + ")");
        jdbcTemplate.update("DELETE FROM study WHERE apartment_id IN (" + fixtures + ")");
        jdbcTemplate.update("DELETE FROM apartment_transaction WHERE apartment_id IN (" + fixtures + ")");
        jdbcTemplate.update("DELETE FROM apartment WHERE complex_code LIKE 'J223-%' OR complex_code LIKE 'MANUAL-%'");
        jdbcTemplate.update("DELETE FROM member WHERE email LIKE 't223s-%'");
    }

    @Test
    void 동기화는_수동_단지_행과_참조를_바꾸지_않는다() throws Exception {
        Map<String, Object> before = apartmentRow(manualId);
        givenList(new AptListItem("J223-0001", "다른케이앱트단지", YEOKSAM, "강남구", "역삼동"));
        givenBasic("J223-0001", "서울특별시 강남구 다른로 1");

        JobExecution execution = run();

        assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(apartmentRow(manualId)).isEqualTo(before);
        assertReferencesUnchanged();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT source FROM apartment WHERE complex_code = 'J223-0001'", String.class
        )).isEqualTo("KAPT");
    }

    @Test
    void 새_kaptCode가_수동_단지와_도로명_키가_같으면_INSERT하지_않고_보류_결손_1건을_남긴다() throws Exception {
        holdNewKaptCode();
        clearInvocations(geocodingClient);

        JobExecution execution = run();

        assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(apartmentCount(HELD_CODE)).isZero();
        Map<String, Object> gap = jdbcTemplate.queryForMap("""
                SELECT reason_code, reason_detail, task_type, payload ->> 'kaptName' AS kapt_name
                FROM ingest_gap
                WHERE data_type = 'APARTMENT' AND gap_key = ? AND status = 'PENDING'
                """, HELD_CODE);
        assertThat(gap).containsEntry("reason_code", "MANUAL_DUPLICATE_SUSPECTED")
                .containsEntry("task_type", "APARTMENT_INGEST")
                .containsEntry("kapt_name", "케이앱트정식이름");
        assertThat(ApartmentGapReason.candidateApartmentIds((String) gap.get("reason_detail")))
                .containsExactly(manualId);
        assertThat(task(execution)).containsEntry("fetched_count", 1)
                .containsEntry("inserted_count", 0)
                .containsEntry("gap_count", 1);
        verify(geocodingClient, never()).find(anyString());
        assertThat(apartmentRow(manualId)).containsEntry("complex_code", manualCode).containsEntry("source", "MANUAL");
    }

    @Test
    void 전환하면_다음_동기화가_같은_id의_행을_K_apt_값으로_갱신하고_참조는_그대로다() throws Exception {
        holdNewKaptCode();
        run();

        adminApartmentService.convert(manualId, new ApartmentConvertRequest(HELD_CODE, "같은 단지"), 9L);
        Map<String, Object> converted = apartmentRow(manualId);
        assertThat(converted).containsEntry("complex_code", HELD_CODE)
                .containsEntry("source", "KAPT")
                .containsEntry("updated_by", 9L);
        assertThat(jdbcTemplate.queryForMap(
                "SELECT status, resolved_by FROM ingest_gap WHERE gap_key = ?", HELD_CODE
        )).containsEntry("status", "RESOLVED").containsEntry("resolved_by", "ADMIN:9");

        JobExecution second = run();

        assertThat(second.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        Map<String, Object> synced = apartmentRow(manualId);
        assertThat(synced).containsEntry("complex_code", HELD_CODE)
                .containsEntry("name", "케이앱트정식이름")
                .containsEntry("household_count", 1297)
                .containsEntry("completion_year_month", "2005-03")
                .containsEntry("source", "KAPT");
        assertThat(task(second)).containsEntry("inserted_count", 0)
                .containsEntry("updated_count", 1)
                .containsEntry("gap_count", 0);
        assertThat(apartmentCount(HELD_CODE)).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM ingest_gap WHERE gap_key = ? AND status = 'PENDING'", Integer.class, HELD_CODE
        )).isZero();
        assertReferencesUnchanged();
    }

    @Test
    void 별개_확정하면_다음_동기화가_새_행으로_저장하고_수동_단지는_그대로다() throws Exception {
        holdNewKaptCode();
        run();
        Map<String, Object> manualBefore = apartmentRow(manualId);

        adminApartmentService.confirmDistinct(HELD_CODE, null, 9L);
        clearInvocations(geocodingClient);
        JobExecution second = run();

        assertThat(second.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(apartmentCount(HELD_CODE)).isEqualTo(1);
        long insertedId = jdbcTemplate.queryForObject(
                "SELECT id FROM apartment WHERE complex_code = ?", Long.class, HELD_CODE
        );
        assertThat(insertedId).isNotEqualTo(manualId);
        assertThat(task(second)).containsEntry("inserted_count", 1).containsEntry("gap_count", 0);
        assertThat(apartmentRow(manualId)).isEqualTo(manualBefore);
        assertReferencesUnchanged();
        verify(geocodingClient).find(HELD_ROAD);
    }

    private void holdNewKaptCode() {
        givenList(new AptListItem(HELD_CODE, "케이앱트정식이름", YEOKSAM, "강남구", "역삼동"));
        givenBasic(HELD_CODE, HELD_ROAD);
    }

    private void assertReferencesUnchanged() {
        assertThat(count("apartment_favorite")).isEqualTo(1);
        assertThat(count("study")).isEqualTo(1);
        assertThat(count("apartment_transaction")).isEqualTo(1);
    }

    private JobExecution run() throws Exception {
        String runKey = "20261022_%03d".formatted(RUN_SEQUENCE.incrementAndGet());
        return jobLauncher.run(
                apartmentSyncJob,
                new JobParametersBuilder().addString("runKey", runKey).toJobParameters()
        );
    }

    private void givenList(AptListItem... items) {
        when(listClient.findBySigunguCode(GANGNAM)).thenReturn(List.of(items));
    }

    private void givenBasic(String kaptCode, String doroJuso) {
        when(basisInfoClient.getBasic(kaptCode)).thenReturn(Optional.of(new AptBasisInfo(
                doroJuso, "서울특별시 강남구 역삼동 223", "1297", "20050301"
        )));
    }

    private Map<String, Object> task(JobExecution execution) {
        return jdbcTemplate.queryForMap(
                "SELECT * FROM apartment_ingest_task WHERE run_key = ? AND lawd_code = ?",
                execution.getJobParameters().getString("runKey"), GANGNAM
        );
    }

    private Map<String, Object> apartmentRow(long id) {
        return jdbcTemplate.queryForMap("SELECT * FROM apartment WHERE id = ?", id);
    }

    private int apartmentCount(String complexCode) {
        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM apartment WHERE complex_code = ?", Integer.class, complexCode
        );
    }

    private int count(String table) {
        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM " + table + " WHERE apartment_id = ?", Integer.class, manualId
        );
    }
}

package com.ssafy.ssabangpalbang.batch.apartment;

import com.ssafy.ssabangpalbang.apartment.dataload.client.AptBasisInfoClient;
import com.ssafy.ssabangpalbang.apartment.dataload.client.AptBasisInfoClientFixtures;
import com.ssafy.ssabangpalbang.apartment.dataload.client.AptListClient;
import com.ssafy.ssabangpalbang.apartment.dataload.client.ExternalApiException;
import com.ssafy.ssabangpalbang.apartment.dataload.client.ExternalApiException.ErrorCode;
import com.ssafy.ssabangpalbang.apartment.dataload.client.KakaoGeocodingClient;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptBasisInfo;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptListItem;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.Coordinate;
import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * S15P31F104-158 ApartmentSyncJob 인수 조건을 실제 PostgreSQL(Flyway V39까지)에서 검증한다.
 * 외부 API 클라이언트는 mock이다(실제 공공데이터·카카오 API를 호출하지 않는다).
 */
@Tag("postgres")
@SpringBootTest(properties = {
        "spring.kafka.listener.auto-startup=false",
        "management.health.redis.enabled=false",
        "spring.batch.jdbc.initialize-schema=never",
        "batch.ingest.lawd-codes=11680,11650",
        "dataload.request-delay-ms=0",
        "batch.ingest.apartment.retry-backoff-ms=0"
})
@ActiveProfiles("test")
@Testcontainers
class ApartmentSyncJobPostgresTest {

    private static final AtomicInteger RUN_SEQUENCE = new AtomicInteger();
    private static final String GANGNAM = "11680";
    private static final String SEOCHO = "11650";
    private static final String LEAKY_URL_MESSAGE = "I/O error on GET request for "
            + "\"https://apis.data.go.kr/1613000/AptListService4/getSigunguAptList4"
            + "?serviceKey=TEST-SECRET-KEY&sigunguCode=11680\": Read timed out";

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

    @MockitoBean
    private AptListClient listClient;

    @MockitoBean
    private AptBasisInfoClient basisInfoClient;

    @MockitoBean
    private KakaoGeocodingClient geocodingClient;

    @BeforeEach
    void defaultExternalResponses() {
        when(basisInfoClient.getBasic(anyString())).thenAnswer(invocation -> Optional.of(basic(
                invocation.getArgument(0), "1297"
        )));
        when(geocodingClient.find(anyString())).thenReturn(Optional.of(new Coordinate(127.03, 37.50)));
    }

    @AfterEach
    void cleanup() {
        jdbcTemplate.update("DELETE FROM ingest_gap");
        jdbcTemplate.update("DELETE FROM apartment_ingest_task");
        jdbcTemplate.update("DELETE FROM apartment WHERE complex_code LIKE 'J158-%'");
    }

    @Test
    void 빈_DB에_목록_3건이면_3행을_INSERT하고_원장은_DONE이다() throws Exception {
        givenList(GANGNAM, items(3));

        JobExecution execution = run();

        assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(apartmentCount()).isEqualTo(3);
        Map<String, Object> task = task(runKeyOf(execution), GANGNAM);
        assertThat(task).containsEntry("status", "DONE")
                .containsEntry("fetched_count", 3)
                .containsEntry("inserted_count", 3)
                .containsEntry("updated_count", 0)
                .containsEntry("gap_count", 0)
                .containsEntry("job_execution_id", execution.getId());
        assertThat(task.get("started_at")).isNotNull();
        assertThat(task.get("finished_at")).isNotNull();
        assertThat(task(runKeyOf(execution), SEOCHO)).containsEntry("status", "DONE")
                .containsEntry("fetched_count", 0);
    }

    @Test
    void 같은_입력을_새_runKey로_재실행하면_변경이_없고_카카오를_호출하지_않는다() throws Exception {
        givenList(GANGNAM, items(3));
        run();
        List<Map<String, Object>> before = apartmentRows();
        clearInvocations(geocodingClient);

        JobExecution second = run();

        assertThat(second.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(task(runKeyOf(second), GANGNAM)).containsEntry("fetched_count", 3)
                .containsEntry("inserted_count", 0)
                .containsEntry("updated_count", 0)
                .containsEntry("gap_count", 0);
        assertThat(apartmentRows()).isEqualTo(before);
        verify(geocodingClient, never()).find(anyString());
    }

    @Test
    void 새_응답의_세대수가_0이면_기존_세대수를_유지한다() throws Exception {
        givenList(GANGNAM, items(1));
        run();
        when(basisInfoClient.getBasic(anyString())).thenAnswer(invocation -> Optional.of(basic(
                invocation.getArgument(0), "0"
        )));

        JobExecution second = run();

        assertThat(jdbcTemplate.queryForObject(
                "SELECT household_count FROM apartment WHERE complex_code = 'J158-0001'", Integer.class
        )).isEqualTo(1297);
        assertThat(task(runKeyOf(second), GANGNAM)).containsEntry("updated_count", 0);
    }

    @Test
    void 신규_단지_좌표_실패는_결손으로_남고_반복되면_last_seen_at을_갱신하며_성공하면_해결된다() throws Exception {
        givenList(GANGNAM, items(1));
        when(geocodingClient.find(anyString())).thenReturn(Optional.empty());

        JobExecution first = run();

        assertThat(first.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(apartmentCount()).isZero();
        assertThat(task(runKeyOf(first), GANGNAM)).containsEntry("status", "DONE")
                .containsEntry("fetched_count", 1)
                .containsEntry("gap_count", 1);
        Map<String, Object> gap = pendingGap("J158-0001");
        assertThat(gap).containsEntry("reason_code", "GEOCODING_FAILED")
                .containsEntry("task_type", "APARTMENT_INGEST");

        JobExecution second = run();

        assertThat(second.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(gapCount("J158-0001", "PENDING")).isEqualTo(1);
        Map<String, Object> seenAgain = pendingGap("J158-0001");
        assertThat((Timestamp) seenAgain.get("last_seen_at")).isAfter((Timestamp) gap.get("last_seen_at"));
        assertThat(seenAgain.get("task_id")).isEqualTo(task(runKeyOf(second), GANGNAM).get("id"));

        when(geocodingClient.find(anyString())).thenReturn(Optional.of(new Coordinate(127.03, 37.50)));
        JobExecution third = run();

        assertThat(third.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(apartmentCount()).isEqualTo(1);
        assertThat(task(runKeyOf(third), GANGNAM)).containsEntry("inserted_count", 1)
                .containsEntry("gap_count", 0);
        Map<String, Object> resolved = jdbcTemplate.queryForMap(
                "SELECT status, resolved_by, resolved_at FROM ingest_gap WHERE gap_key = 'J158-0001'"
        );
        assertThat(resolved).containsEntry("status", "RESOLVED").containsEntry("resolved_by", "BATCH");
        assertThat(resolved.get("resolved_at")).isNotNull();
    }

    @Test
    void 기본정보가_없으면_BASIC_INFO_NOT_FOUND_결손이고_작업은_계속한다() throws Exception {
        givenList(GANGNAM, items(2));
        when(basisInfoClient.getBasic("J158-0001")).thenReturn(Optional.empty());

        JobExecution execution = run();

        assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(apartmentCount()).isEqualTo(1);
        assertThat(pendingGap("J158-0001")).containsEntry("reason_code", "BASIC_INFO_NOT_FOUND");
        assertThat(task(runKeyOf(execution), GANGNAM)).containsEntry("fetched_count", 2)
                .containsEntry("inserted_count", 1)
                .containsEntry("gap_count", 1);
    }

    @Test
    void 목록_조회_실패_Partition만_FAILED이고_다른_Partition은_DONE이며_키가_남지_않는다() throws Exception {
        when(listClient.findBySigunguCode(GANGNAM)).thenThrow(ExternalApiException.from(
                ErrorCode.LIST_FETCH_FAILED, "단지목록 API", new ResourceAccessException(LEAKY_URL_MESSAGE)
        ));
        givenList(SEOCHO, List.of(new AptListItem("J158-9001", "서초단지", "1165010100", "서초구", "서초동")));

        JobExecution execution = run();

        assertThat(execution.getStatus()).isEqualTo(BatchStatus.FAILED);
        verify(listClient, times(3)).findBySigunguCode(GANGNAM);
        Map<String, Object> failed = task(runKeyOf(execution), GANGNAM);
        assertThat(failed).containsEntry("status", "FAILED")
                .containsEntry("last_error_code", "LIST_FETCH_FAILED");
        assertThat((String) failed.get("last_error_message"))
                .isNotBlank()
                .doesNotContain("serviceKey")
                .doesNotContain("TEST-SECRET-KEY");
        assertThat(task(runKeyOf(execution), SEOCHO)).containsEntry("status", "DONE")
                .containsEntry("inserted_count", 1);
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM ingest_gap", Integer.class)).isZero();
        assertThat(jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM batch_step_execution
                WHERE exit_message LIKE '%serviceKey%' OR exit_message LIKE '%TEST-SECRET-KEY%'
                """, Integer.class)).isZero();
    }

    @Test
    void 단지_처리_중_외부_API가_계속_실패하면_커밋된_Chunk는_남기고_Partition은_FAILED다() throws Exception {
        givenList(GANGNAM, items(1001));
        when(basisInfoClient.getBasic("J158-1001")).thenThrow(new ExternalApiException(
                ErrorCode.EXTERNAL_API_FAILED, 504, true, "단지정보 API 호출 실패(status=504)"
        ));

        JobExecution execution = run();

        assertThat(execution.getStatus()).isEqualTo(BatchStatus.FAILED);
        verify(basisInfoClient, times(3)).getBasic(eq("J158-1001"));
        assertThat(apartmentCount()).isEqualTo(1000);
        assertThat(task(runKeyOf(execution), GANGNAM)).containsEntry("status", "FAILED")
                .containsEntry("last_error_code", "EXTERNAL_API_FAILED")
                .containsEntry("fetched_count", 1000)
                .containsEntry("inserted_count", 1000);
    }

    @Test
    void 기본정보가_재시도_후에도_게이트웨이_04_봉투면_Partition은_FAILED이고_BASIC_INFO_NOT_FOUND_결손을_만들지_않는다()
            throws Exception {
        // 리허설 결함 재현: V5가 HTTP 200 + OpenAPI_ServiceResponse(04 HTTP_ERROR)를 계속 준다.
        // 실제 AptBasisInfoClient가 해석하게 하고, 서비스 키는 가짜 값이다.
        RestTemplate restTemplate = new RestTemplate();
        MockRestServiceServer kapt = MockRestServiceServer.bindTo(restTemplate).build();
        kapt.expect(ExpectedCount.manyTimes(), requestTo(containsString("getAphusBassInfoV5")))
                .andRespond(withSuccess(
                        AptBasisInfoClientFixtures.fixture("kapt-gateway-error-04.json"), MediaType.APPLICATION_JSON
                ));
        AptBasisInfoClient realClient = new AptBasisInfoClient(restTemplate, "TEST-SECRET-KEY", 0);
        givenList(GANGNAM, items(2));
        when(basisInfoClient.getBasic(anyString()))
                .thenAnswer(invocation -> realClient.getBasic(invocation.getArgument(0)));

        JobExecution execution = run();

        assertThat(execution.getStatus()).isEqualTo(BatchStatus.FAILED);
        verify(basisInfoClient, times(3)).getBasic(eq("J158-0001"));
        assertThat(realClient.getBasicCallCount()).isEqualTo(3);
        Map<String, Object> failed = task(runKeyOf(execution), GANGNAM);
        assertThat(failed).containsEntry("status", "FAILED")
                .containsEntry("last_error_code", "EXTERNAL_API_FAILED");
        assertThat((String) failed.get("last_error_message"))
                .contains("resultCode=04")
                .doesNotContain("serviceKey")
                .doesNotContain("TEST-SECRET-KEY");
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM ingest_gap", Integer.class)).isZero();
        assertThat(apartmentCount()).isZero();
        assertThat(task(runKeyOf(execution), SEOCHO)).containsEntry("status", "DONE");
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 999, 1000, 1001})
    void 목록_건수와_chunk_경계에_관계없이_모든_항목을_처리한다(int size) throws Exception {
        givenList(GANGNAM, items(size));

        JobExecution execution = run();

        assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        Map<String, Object> task = task(runKeyOf(execution), GANGNAM);
        assertThat(task).containsEntry("status", "DONE")
                .containsEntry("fetched_count", size)
                .containsEntry("inserted_count", size)
                .containsEntry("gap_count", 0);
        assertThat(apartmentCount()).isEqualTo(size);
    }

    @Test
    void 목록에_같은_kaptCode가_두_번_나오면_한_번만_처리한다() throws Exception {
        List<AptListItem> duplicated = new ArrayList<>(items(2));
        duplicated.add(duplicated.get(0));
        givenList(GANGNAM, duplicated);

        JobExecution execution = run();

        assertThat(task(runKeyOf(execution), GANGNAM)).containsEntry("fetched_count", 2)
                .containsEntry("inserted_count", 2);
        verify(basisInfoClient, times(1)).getBasic("J158-0001");
    }

    private JobExecution run() throws Exception {
        String runKey = "20261020_%03d".formatted(RUN_SEQUENCE.incrementAndGet());
        return jobLauncher.run(
                apartmentSyncJob,
                new JobParametersBuilder().addString("runKey", runKey).toJobParameters()
        );
    }

    private String runKeyOf(JobExecution execution) {
        return execution.getJobParameters().getString("runKey");
    }

    private void givenList(String lawdCode, List<AptListItem> items) {
        when(listClient.findBySigunguCode(lawdCode)).thenReturn(items);
    }

    private static List<AptListItem> items(int size) {
        List<AptListItem> items = new ArrayList<>();
        for (int index = 1; index <= size; index++) {
            items.add(new AptListItem(
                    "J158-%04d".formatted(index), "단지" + index, "1168010100", "강남구", "역삼동"
            ));
        }
        return items;
    }

    private static AptBasisInfo basic(String complexCode, String householdCount) {
        // 재스터빙(when(...anyString())) 때 빈 문자열로도 호출되므로 substring을 쓰지 않는다.
        String number = complexCode.replace("J158-", "");
        return new AptBasisInfo(
                "서울특별시 강남구 테스트로 " + number,
                "서울특별시 강남구 역삼동 " + number,
                householdCount,
                "20050301"
        );
    }

    private Map<String, Object> task(String runKey, String lawdCode) {
        return jdbcTemplate.queryForMap(
                "SELECT * FROM apartment_ingest_task WHERE run_key = ? AND lawd_code = ?",
                runKey, lawdCode
        );
    }

    private Map<String, Object> pendingGap(String gapKey) {
        return jdbcTemplate.queryForMap("""
                SELECT reason_code, task_type, task_id, last_seen_at
                FROM ingest_gap
                WHERE data_type = 'APARTMENT' AND gap_key = ? AND status = 'PENDING'
                """, gapKey);
    }

    private int gapCount(String gapKey, String status) {
        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM ingest_gap WHERE gap_key = ? AND status = ?",
                Integer.class, gapKey, status
        );
    }

    private int apartmentCount() {
        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM apartment WHERE complex_code LIKE 'J158-%'", Integer.class
        );
    }

    private List<Map<String, Object>> apartmentRows() {
        return jdbcTemplate.queryForList(
                "SELECT * FROM apartment WHERE complex_code LIKE 'J158-%' ORDER BY complex_code"
        );
    }
}

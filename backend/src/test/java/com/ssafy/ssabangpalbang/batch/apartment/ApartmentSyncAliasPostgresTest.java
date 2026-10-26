package com.ssafy.ssabangpalbang.batch.apartment;

import com.ssafy.ssabangpalbang.apartment.admin.merge.ApartmentMergeService;
import com.ssafy.ssabangpalbang.apartment.admin.merge.dto.request.ApartmentMergeRequest;
import com.ssafy.ssabangpalbang.apartment.dataload.client.AptBasisInfoClient;
import com.ssafy.ssabangpalbang.apartment.dataload.client.AptListClient;
import com.ssafy.ssabangpalbang.apartment.dataload.client.KakaoGeocodingClient;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptBasisInfo;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptDetailInfo;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptListItem;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchSnapshotLoader;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatcher;
import com.ssafy.ssabangpalbang.batch.matching.MatchMethod;
import com.ssafy.ssabangpalbang.batch.matching.MatchResult;
import com.ssafy.ssabangpalbang.batch.matching.TradeMatchInput;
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
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * S15P31F104-238 병합 후 ApartmentSyncJob을 실제 PostgreSQL(Flyway 전체)에서 검증한다: 흡수 단지코드로 새 아파트를 만들지 않고
 * ABSORBED 별칭 값을 갱신하며, PRIMARY 단지코드는 대표 아파트 대표값(이름 등)과 PRIMARY 별칭을 갱신하고, 대표 세대수·주차는 별칭
 * 합계로 다시 맞춘다. 원장 {@code updated}는 값이 바뀐 단지코드만 센다. 병합 후 매칭 스냅샷은 흡수된 단지 도로명으로 대표를 찾는다.
 * 외부 API 클라이언트는 mock이고 값은 모두 가짜다(등촌우성 101동·102동 사례를 본뜸).
 */
@Tag("postgres")
@SpringBootTest(properties = {
        "spring.kafka.listener.auto-startup=false",
        "management.health.redis.enabled=false",
        "spring.batch.jdbc.initialize-schema=never",
        "batch.ingest.lawd-codes=11500",
        "dataload.request-delay-ms=0",
        "batch.ingest.apartment.retry-backoff-ms=0"
})
@ActiveProfiles("test")
@Testcontainers
class ApartmentSyncAliasPostgresTest {

    private static final AtomicInteger RUN_SEQUENCE = new AtomicInteger();
    private static final String GANGSEO = "11500";
    private static final String HWAGOK = "1150010300";
    private static final String PRIMARY_CODE = "J238-0101";
    private static final String ABSORBED_CODE = "J238-0102";
    private static final String PRIMARY_ROAD = "서울특별시 강서구 화곡로68길 115";
    private static final String ABSORBED_ROAD = "서울특별시 강서구 화곡로68길 103";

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
    private ApartmentMergeService mergeService;

    @Autowired
    private ApartmentMatchSnapshotLoader snapshotLoader;

    @MockitoBean
    private AptListClient listClient;

    @MockitoBean
    private AptBasisInfoClient basisInfoClient;

    @MockitoBean
    private KakaoGeocodingClient geocodingClient;

    private long representativeId;
    private long absorbedId;

    @BeforeEach
    void setUp() {
        representativeId = apartment(PRIMARY_CODE, "등촌우성101동", PRIMARY_ROAD, 300, 250);
        absorbedId = apartment(ABSORBED_CODE, "등촌우성102동", ABSORBED_ROAD, 200, null);
        mergeService.merge(new ApartmentMergeRequest(representativeId, List.of(absorbedId)), null);
    }

    @AfterEach
    void cleanup() {
        jdbcTemplate.update("DELETE FROM apartment_merge_history");
        jdbcTemplate.update("DELETE FROM apartment_kapt_alias");
        jdbcTemplate.update("DELETE FROM ingest_gap");
        jdbcTemplate.update("DELETE FROM apartment_ingest_task");
        jdbcTemplate.update("DELETE FROM apartment WHERE complex_code LIKE 'J238-%'");
    }

    @Test
    void 병합_후_동기화는_흡수_단지코드로_행을_만들지_않고_별칭과_대표값_합계를_갱신한다() throws Exception {
        assertThat(apartment(representativeId)).containsEntry("household_count", 500);
        givenList(
                new AptListItem(PRIMARY_CODE, "등촌우성 101동", HWAGOK, "강서구", "화곡동"),
                new AptListItem(ABSORBED_CODE, "등촌우성 102동", HWAGOK, "강서구", "화곡동")
        );
        givenBasic(PRIMARY_CODE, PRIMARY_ROAD, "310");
        givenBasic(ABSORBED_CODE, ABSORBED_ROAD + " (화곡동)", "210");
        when(basisInfoClient.getDetail(ABSORBED_CODE)).thenReturn(Optional.of(new AptDetailInfo("10", "20")));

        JobExecution first = run();

        assertThat(first.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM apartment WHERE complex_code LIKE 'J238-%'", Integer.class
        )).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM apartment WHERE complex_code = ?", Integer.class, ABSORBED_CODE
        )).isZero();
        assertThat(apartment(representativeId)).containsEntry("complex_code", PRIMARY_CODE)
                .containsEntry("name", "등촌우성 101동")
                .containsEntry("address", PRIMARY_ROAD)
                .containsEntry("household_count", 520)
                .containsEntry("parking_space_count", 280);
        assertThat(jdbcTemplate.queryForList("""
                SELECT kapt_code, role, name, address, household_count, parking_space_count
                FROM apartment_kapt_alias
                WHERE apartment_id = ?
                ORDER BY kapt_code
                """, representativeId))
                .extracting("kapt_code", "role", "name", "address", "household_count", "parking_space_count")
                .containsExactly(
                        tuple(PRIMARY_CODE, "PRIMARY", "등촌우성 101동", PRIMARY_ROAD, 310, 250),
                        tuple(ABSORBED_CODE, "ABSORBED", "등촌우성 102동", ABSORBED_ROAD + " (화곡동)", 210, 30)
                );
        assertThat(task(first)).containsEntry("fetched_count", 2)
                .containsEntry("inserted_count", 0)
                .containsEntry("updated_count", 2)
                .containsEntry("gap_count", 0);
        verify(geocodingClient, never()).find(anyString());

        JobExecution second = run();

        assertThat(second.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(task(second)).containsEntry("fetched_count", 2)
                .containsEntry("inserted_count", 0)
                .containsEntry("updated_count", 0)
                .containsEntry("gap_count", 0);
        assertThat(apartment(representativeId)).containsEntry("household_count", 520)
                .containsEntry("parking_space_count", 280);
    }

    @Test
    void 흡수_단지코드의_기본정보가_없으면_결손이고_아파트_행은_생기지_않는다() throws Exception {
        givenList(new AptListItem(ABSORBED_CODE, "등촌우성 102동", HWAGOK, "강서구", "화곡동"));

        JobExecution execution = run();

        assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM apartment WHERE complex_code = ?", Integer.class, ABSORBED_CODE
        )).isZero();
        assertThat(jdbcTemplate.queryForObject("""
                SELECT reason_code FROM ingest_gap
                WHERE data_type = 'APARTMENT' AND gap_key = ? AND status = 'PENDING'
                """, String.class, ABSORBED_CODE)).isEqualTo("BASIC_INFO_NOT_FOUND");
        assertThat(apartment(representativeId)).containsEntry("household_count", 500);
    }

    @Test
    void 병합_후_흡수된_단지_도로명으로_온_거래는_대표에_ROAD_ADDRESS로_매칭된다() {
        ApartmentMatcher matcher = new ApartmentMatcher(snapshotLoader.load());

        MatchResult result = matcher.match(new TradeMatchInput(
                GANGSEO, "10300", "화곡동", "등촌우성", "11500-49", "102", "화곡로68길", "00103", "00000"
        ));

        assertThat(result).isEqualTo(
                new MatchResult.Matched(representativeId, MatchMethod.ROAD_ADDRESS, ApartmentMatcher.MATCHER_VERSION)
        );
    }

    private long apartment(String code, String name, String address, Integer households, Integer parking) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO apartment (
                    complex_code, name, address, district_code, district_name, dong_name, legal_dong_code,
                    longitude, latitude, household_count, completion_year_month, parking_space_count
                ) VALUES (?, ?, ?, '11500', '강서구', '화곡동', ?, 126.85, 37.55, ?, '1999-05', ?)
                RETURNING id
                """, Long.class, code, name, address, HWAGOK, households, parking);
    }

    private JobExecution run() throws Exception {
        String runKey = "20261023_%03d".formatted(RUN_SEQUENCE.incrementAndGet());
        return jobLauncher.run(
                apartmentSyncJob,
                new JobParametersBuilder().addString("runKey", runKey).toJobParameters()
        );
    }

    private void givenList(AptListItem... items) {
        when(listClient.findBySigunguCode(GANGSEO)).thenReturn(List.of(items));
    }

    private void givenBasic(String kaptCode, String doroJuso, String households) {
        when(basisInfoClient.getBasic(kaptCode)).thenReturn(Optional.of(new AptBasisInfo(
                doroJuso, "서울특별시 강서구 화곡동 238", households, "19990501"
        )));
    }

    private Map<String, Object> task(JobExecution execution) {
        return jdbcTemplate.queryForMap(
                "SELECT * FROM apartment_ingest_task WHERE run_key = ? AND lawd_code = ?",
                execution.getJobParameters().getString("runKey"), GANGSEO
        );
    }

    private Map<String, Object> apartment(long id) {
        return jdbcTemplate.queryForMap("SELECT * FROM apartment WHERE id = ?", id);
    }
}

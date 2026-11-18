package com.ssafy.ssabangpalbang.apartment.admin;

import com.ssafy.ssabangpalbang.apartment.admin.domain.ApartmentSource;
import com.ssafy.ssabangpalbang.apartment.admin.domain.DuplicateMatchedBy;
import com.ssafy.ssabangpalbang.apartment.admin.domain.DuplicateVerdict;
import com.ssafy.ssabangpalbang.apartment.admin.domain.KaptLinkDecision;
import com.ssafy.ssabangpalbang.apartment.admin.dto.request.AdminApartmentCreateRequest;
import com.ssafy.ssabangpalbang.apartment.admin.dto.request.AdminApartmentSearchCondition;
import com.ssafy.ssabangpalbang.apartment.admin.dto.request.AdminApartmentUpdateRequest;
import com.ssafy.ssabangpalbang.apartment.admin.dto.request.ApartmentConvertRequest;
import com.ssafy.ssabangpalbang.apartment.admin.dto.request.ApartmentDuplicateCheckRequest;
import com.ssafy.ssabangpalbang.apartment.admin.dto.request.KaptDistinctRequest;
import com.ssafy.ssabangpalbang.apartment.admin.dto.response.AdminApartmentDetailResponse;
import com.ssafy.ssabangpalbang.apartment.admin.dto.response.AdminApartmentListItem;
import com.ssafy.ssabangpalbang.apartment.admin.dto.response.ApartmentDuplicateCheckResponse;
import com.ssafy.ssabangpalbang.apartment.admin.dto.response.ApartmentDuplicateCheckResponse.Candidate;
import com.ssafy.ssabangpalbang.apartment.admin.dto.response.KaptDuplicateItem;
import com.ssafy.ssabangpalbang.apartment.admin.dto.response.KaptLinkDecisionResponse;
import com.ssafy.ssabangpalbang.apartment.admin.dto.response.MatchingImpactWarning;
import com.ssafy.ssabangpalbang.apartment.admin.matchkey.MatchKeySet;
import com.ssafy.ssabangpalbang.apartment.admin.matchkey.MatchKeySet.MatchKeyValue;
import com.ssafy.ssabangpalbang.apartment.dataload.client.KakaoGeocodingClient;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptTradeItem;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.GeocodingCandidate;
import com.ssafy.ssabangpalbang.batch.gap.ApartmentGapReason;
import com.ssafy.ssabangpalbang.batch.gap.IngestGapRepository;
import com.ssafy.ssabangpalbang.batch.run.BatchMetadataQueryRepository;
import com.ssafy.ssabangpalbang.batch.run.IngestJobRunner;
import com.ssafy.ssabangpalbang.batch.run.IngestPipelineExecutor;
import com.ssafy.ssabangpalbang.batch.run.RunKeyGenerator;
import com.ssafy.ssabangpalbang.batch.source.TransactionSourceRecord;
import com.ssafy.ssabangpalbang.batch.transaction.TradeNormalizer;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobInstance;
import org.springframework.batch.core.JobParameters;
import org.springframework.batch.core.explore.JobExplorer;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import javax.sql.DataSource;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * S15P31F104-223 관리자 아파트 서비스를 실제 PostgreSQL(Flyway V69까지)에서 검증한다: 수동 등록(MANUAL-UUID, NULL 선택값,
 * 등록자), 서버측 중복 재확인(개포주공6·7단지, K-apt 적재 실패 거부), 법정동·좌표 검증, MANUAL만 수정, 전환·별개 확정과
 * 충돌, 참조 보존. 2026-10-26 검토 반영: 실재하는 K-apt 행 + 결손 없음 → 전환·별개 확정 409(404보다 먼저), 적재·다른 관리자 변경
 * 실행 중 등록·전환·별개 확정 409, 수정·확인 등록의 매칭 영향 경고. 카카오 클라이언트는 mock이고 값은 모두 가짜다.
 */
@Tag("postgres")
@Testcontainers
class AdminApartmentServicePostgresTest {

    private static final String GAEPO = "1168010300";
    private static final String GAEPO_ROAD = "서울특별시 강남구 개포로 311";
    private static final String UUID_V4_CODE =
            "^MANUAL-[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$";

    @Container
    static final PostgreSQLContainer<?> POSTGRES = Be033PostgresContainerFactory.create();

    private static DriverManagerDataSource dataSource;
    private static JdbcTemplate jdbcTemplate;

    private KakaoGeocodingClient geocodingClient;
    private AdminApartmentService service;

    @BeforeAll
    static void migrate() {
        Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration")
                .load()
                .migrate();
        dataSource = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        dataSource.setDriverClassName("org.postgresql.Driver");
        jdbcTemplate = new JdbcTemplate(dataSource);
    }

    @BeforeEach
    void setUp() {
        geocodingClient = mock(KakaoGeocodingClient.class);
        when(geocodingClient.findCandidates(anyString(), anyInt())).thenReturn(List.of(
                new GeocodingCandidate(GAEPO_ROAD, "서울특별시 강남구 개포동 12", GAEPO, 127.0654, 37.4812)
        ));
        service = service(explorer(Set.of()));
    }

    private AdminApartmentService service(JobExplorer explorer) {
        AdminApartmentRepository repository = new AdminApartmentRepository(jdbcTemplate);
        return new AdminApartmentService(
                repository,
                new ApartmentKaptLinkDecisionRepository(jdbcTemplate),
                new ApartmentDuplicateChecker(repository),
                new AdminGeocodingService(geocodingClient),
                new IngestGapRepository(jdbcTemplate),
                new IngestJobRunner(
                        List.of(),
                        mock(JobRepository.class),
                        explorer,
                        mock(BatchMetadataQueryRepository.class),
                        mock(RunKeyGenerator.class),
                        mock(IngestPipelineExecutor.class)
                ),
                new ManualMatchingImpactCalculator(new MatchingImpactRepository(jdbcTemplate)),
                new DataSourceTransactionManager(dataSource)
        );
    }

    private static JobExplorer explorer(Set<JobExecution> running) {
        JobExplorer explorer = mock(JobExplorer.class);
        when(explorer.findRunningJobExecutions(anyString())).thenReturn(running);
        return explorer;
    }

    @AfterEach
    void cleanup() {
        jdbcTemplate.update("DELETE FROM transaction_source_record");
        jdbcTemplate.update("DELETE FROM apartment_kapt_link_decision");
        jdbcTemplate.update("DELETE FROM ingest_gap");
        String fixtureApartments = "SELECT id FROM apartment WHERE complex_code LIKE 'MANUAL-%' OR complex_code LIKE 'T223-%'";
        jdbcTemplate.update("DELETE FROM apartment_favorite WHERE apartment_id IN (" + fixtureApartments + ")");
        jdbcTemplate.update("DELETE FROM study WHERE apartment_id IN (" + fixtureApartments + ")");
        jdbcTemplate.update("DELETE FROM apartment_transaction WHERE apartment_id IN (" + fixtureApartments + ")");
        jdbcTemplate.update("DELETE FROM apartment_kapt_alias WHERE apartment_id IN (" + fixtureApartments + ")");
        jdbcTemplate.update("DELETE FROM apartment WHERE complex_code LIKE 'MANUAL-%' OR complex_code LIKE 'T223-%'");
        jdbcTemplate.update("DELETE FROM member WHERE email LIKE 't223-%'");
    }

    // ---------------------------------------------------------------------
    // 등록
    // ---------------------------------------------------------------------

    @Test
    void 후보가_없으면_MANUAL_UUID로_등록하고_미입력_선택값은_NULL이며_등록자를_남긴다() {
        AdminApartmentDetailResponse created = service.register(request("이백이십삼신축단지", null, null), 5L);

        assertThat(created.complexCode()).matches(UUID_V4_CODE);
        assertThat(created.source()).isEqualTo(ApartmentSource.MANUAL);
        assertThat(created.createdBy()).isEqualTo(5L);
        assertThat(created.districtCode()).isEqualTo("11680");
        assertThat(created.kaptLinkDecision()).isNull();
        Map<String, Object> row = row(created.id());
        assertThat(row).containsEntry("source", "MANUAL")
                .containsEntry("source_note", "강남구청 공동주택 현황 확인")
                .containsEntry("created_by", 5L)
                .containsEntry("legal_dong_code", GAEPO)
                .containsEntry("household_count", null)
                .containsEntry("completion_year_month", null)
                .containsEntry("parking_space_count", null);
    }

    @Test
    void 비로그인_등록은_created_by가_NULL이다() {
        AdminApartmentDetailResponse created = service.register(request("이백이십삼비로그인단지", null, null), null);

        assertThat(created.createdBy()).isNull();
        assertThat(row(created.id())).containsEntry("created_by", null).containsEntry("updated_by", null);
    }

    @Test
    void 같은_도로명의_개포주공7단지가_있으면_확인_없이는_409이고_확인하면_별개_행으로_등록한다() {
        long seventh = kaptApartment("T223-K7", "개포주공7단지", GAEPO_ROAD);

        BusinessException rejected = businessException(() -> service.register(request("개포주공6단지", null, null), 5L));

        assertThat(rejected.getErrorCode()).isEqualTo(ErrorCode.APARTMENT_DUPLICATE_SUSPECTED);
        assertThat(rejected.getData()).containsEntry("verdict", DuplicateVerdict.DUPLICATE_SUSPECTED);
        @SuppressWarnings("unchecked")
        List<Candidate> candidates = (List<Candidate>) rejected.getData().get("candidates");
        assertThat(candidates).extracting(Candidate::apartmentId, Candidate::matchedBy)
                .containsExactly(tuple(seventh, DuplicateMatchedBy.ROAD_ADDRESS));
        assertThat(manualCount()).isZero();

        AdminApartmentDetailResponse created = service.register(request("개포주공6단지", true, List.of(seventh)), 5L);

        assertThat(created.id()).isNotEqualTo(seventh);
        assertThat(manualCount()).isEqualTo(1);
        assertThat(row(seventh)).containsEntry("name", "개포주공7단지").containsEntry("source", "KAPT");
        assertThat(created.sourceNote()).startsWith("강남구청 공동주택 현황 확인")
                .endsWith("[중복 확인] 별개 단지로 확인한 후보 apartmentId=" + seventh);
    }

    @Test
    void 확인한_후보가_지금_후보를_모두_포함하지_않으면_409다() {
        long seventh = kaptApartment("T223-K7", "개포주공7단지", GAEPO_ROAD);

        BusinessException rejected = businessException(
                () -> service.register(request("개포주공6단지", true, List.of(seventh + 1000)), 5L)
        );

        assertThat(rejected.getErrorCode()).isEqualTo(ErrorCode.APARTMENT_DUPLICATE_SUSPECTED);
        assertThat(manualCount()).isZero();
    }

    @Test
    void K_apt_기본정보_없음_결손과_키가_같으면_중복_확인은_KAPT_LOAD_FAILED이고_확인해도_등록은_409다() {
        long gapId = pendingGap("T223-A1", ApartmentGapReason.BASIC_INFO_NOT_FOUND.name(), """
                {"as2":"강남구","as3":"개포동","bjdCode":"1168010300","kaptCode":"T223-A1","kaptName":"개포주공6단지"}
                """, ApartmentGapReason.BASIC_INFO_NOT_FOUND.detail());

        ApartmentDuplicateCheckResponse checked = service.checkDuplicate(
                new ApartmentDuplicateCheckRequest("개포주공6단지", "서울특별시 강남구 다른로 1", GAEPO)
        );

        assertThat(checked.verdict()).isEqualTo(DuplicateVerdict.KAPT_LOAD_FAILED);
        assertThat(checked.kaptLoadFailures()).singleElement().satisfies(failure -> {
            assertThat(failure.kaptCode()).isEqualTo("T223-A1");
            assertThat(failure.gapId()).isEqualTo(gapId);
            assertThat(failure.reasonCode()).isEqualTo("BASIC_INFO_NOT_FOUND");
        });

        BusinessException rejected = businessException(
                () -> service.register(request("개포주공6단지", true, List.of()), 5L)
        );

        assertThat(rejected.getErrorCode()).isEqualTo(ErrorCode.APARTMENT_KAPT_LOAD_FAILED);
        assertThat(manualCount()).isZero();
    }

    @Test
    void 주소_검색_법정동이_입력과_다르면_400이고_저장하지_않는다() {
        when(geocodingClient.findCandidates(anyString(), anyInt())).thenReturn(List.of(
                new GeocodingCandidate(GAEPO_ROAD, null, "1168010100", 127.0654, 37.4812)
        ));

        BusinessException rejected = businessException(
                () -> service.register(request("이백이십삼불일치단지", null, null), 5L)
        );

        assertThat(rejected.getErrorCode()).isEqualTo(ErrorCode.APARTMENT_LEGAL_DONG_MISMATCH);
        assertThat(manualCount()).isZero();
    }

    @Test
    void 주소_검색_결과가_없으면_입력_좌표로_등록한다() {
        when(geocodingClient.findCandidates(anyString(), anyInt())).thenReturn(List.of());

        AdminApartmentDetailResponse created = service.register(request("이백이십삼미검색단지", null, null), 5L);

        assertThat(created.latitude()).isEqualTo(37.4812);
        assertThat(created.longitude()).isEqualTo(127.0654);
    }

    @Test
    void 좌표가_범위_밖이면_400이고_주소_검색도_하지_않는다() {
        AdminApartmentCreateRequest outOfRange = new AdminApartmentCreateRequest(
                "이백이십삼좌표단지", GAEPO_ROAD, GAEPO, "강남구", "개포동", 40.1, 127.0654,
                null, null, null, "근거", null, null
        );

        BusinessException rejected = businessException(() -> service.register(outOfRange, 5L));

        assertThat(rejected.getErrorCode()).isEqualTo(ErrorCode.APARTMENT_COORDINATE_INVALID);
        assertThat(rejected.getData()).containsEntry("field", "latitude");
        verifyNoInteractions(geocodingClient);
    }

    // ---------------------------------------------------------------------
    // 수정
    // ---------------------------------------------------------------------

    @Test
    void 수동_단지는_수정되고_updated_by가_남는다() {
        AdminApartmentDetailResponse created = service.register(request("이백이십삼수정전", null, null), 5L);

        AdminApartmentDetailResponse updated = service.update(created.id(), new AdminApartmentUpdateRequest(
                "이백이십삼수정후", GAEPO_ROAD, GAEPO, "강남구", "개포동", 37.4800, 127.0600,
                120, "2020-05", null, "현장 확인으로 이름 정정"
        ), 9L);

        assertThat(updated.name()).isEqualTo("이백이십삼수정후");
        assertThat(updated.updatedBy()).isEqualTo(9L);
        assertThat(updated.createdBy()).isEqualTo(5L);
        assertThat(updated.complexCode()).isEqualTo(created.complexCode());
        assertThat(row(created.id())).containsEntry("household_count", 120)
                .containsEntry("completion_year_month", "2020-05")
                .containsEntry("parking_space_count", null)
                .containsEntry("latitude", 37.4800)
                .containsEntry("source_note", "현장 확인으로 이름 정정");
    }

    @Test
    void K_apt_단지_수정은_409이고_값이_바뀌지_않는다() {
        long kapt = kaptApartment("T223-K1", "케이앱트단지", "서울특별시 강남구 개포로 500");
        Map<String, Object> before = row(kapt);

        BusinessException rejected = businessException(() -> service.update(kapt, new AdminApartmentUpdateRequest(
                "바꾼이름", GAEPO_ROAD, GAEPO, "강남구", "개포동", 37.48, 127.06, null, null, null, "근거"
        ), 9L));

        assertThat(rejected.getErrorCode()).isEqualTo(ErrorCode.APARTMENT_SOURCE_READ_ONLY);
        assertThat(row(kapt)).isEqualTo(before);
    }

    // ---------------------------------------------------------------------
    // 전환·별개 확정
    // ---------------------------------------------------------------------

    @Test
    void 전환하면_같은_id가_K_apt_코드와_KAPT_출처가_되고_결손이_해결되며_참조는_그대로다() {
        AdminApartmentDetailResponse manual = service.register(request("이백이십삼전환단지", null, null), 5L);
        long memberId = member("t223-convert@test.local");
        jdbcTemplate.update("INSERT INTO apartment_favorite (member_id, apartment_id) VALUES (?, ?)", memberId, manual.id());
        jdbcTemplate.update("""
                INSERT INTO study (apartment_id, leader_id, goal, capacity) VALUES (?, ?, '목표', 4)
                """, manual.id(), memberId);
        jdbcTemplate.update("""
                INSERT INTO apartment_transaction (apartment_id, deal_date, dedup_key, apt_seq)
                VALUES (?, DATE '2026-09-01', 'T223-SEQ|2026-09-01|84.00|3|', 'T223-SEQ')
                """, manual.id());
        long gapId = manualDuplicateGap("T223-K9", List.of(manual.id()));

        AdminApartmentDetailResponse converted = service.convert(
                manual.id(), new ApartmentConvertRequest("T223-K9", "같은 단지 확인"), 9L
        );

        assertThat(converted.id()).isEqualTo(manual.id());
        assertThat(converted.complexCode()).isEqualTo("T223-K9");
        assertThat(converted.source()).isEqualTo(ApartmentSource.KAPT);
        assertThat(converted.updatedBy()).isEqualTo(9L);
        assertThat(converted.kaptLinkDecision()).isNotNull()
                .extracting(KaptLinkDecisionResponse::decision, KaptLinkDecisionResponse::apartmentId)
                .containsExactly(KaptLinkDecision.CONVERTED, manual.id());
        assertThat(jdbcTemplate.queryForMap("SELECT status, resolved_by FROM ingest_gap WHERE id = ?", gapId))
                .containsEntry("status", "RESOLVED").containsEntry("resolved_by", "ADMIN:9");
        assertThat(count("apartment_favorite", manual.id())).isEqualTo(1);
        assertThat(count("study", manual.id())).isEqualTo(1);
        assertThat(count("apartment_transaction", manual.id())).isEqualTo(1);
    }

    @Test
    void 같은_kaptCode_행이_이미_있으면_전환은_409이고_아무것도_바뀌지_않는다() {
        AdminApartmentDetailResponse manual = service.register(request("이백이십삼충돌단지", null, null), 5L);
        kaptApartment("T223-K8", "이미있는케이앱트", "서울특별시 강남구 개포로 800");
        long gapId = manualDuplicateGap("T223-K8", List.of(manual.id()));

        BusinessException rejected = businessException(
                () -> service.convert(manual.id(), new ApartmentConvertRequest("T223-K8", null), 9L)
        );

        assertThat(rejected.getErrorCode()).isEqualTo(ErrorCode.APARTMENT_KAPT_CODE_CONFLICT);
        assertThat(row(manual.id())).containsEntry("complex_code", manual.complexCode()).containsEntry("source", "MANUAL");
        assertThat(jdbcTemplate.queryForObject("SELECT status FROM ingest_gap WHERE id = ?", String.class, gapId))
                .isEqualTo("PENDING");
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM apartment_kapt_link_decision", Integer.class))
                .isZero();
    }

    @Test
    void 보류_결손이_없는_kaptCode로는_전환할_수_없다() {
        AdminApartmentDetailResponse manual = service.register(request("이백이십삼결손없음", null, null), 5L);

        BusinessException rejected = businessException(
                () -> service.convert(manual.id(), new ApartmentConvertRequest("T223-K5", null), 9L)
        );

        assertThat(rejected.getErrorCode()).isEqualTo(ErrorCode.APARTMENT_KAPT_DUPLICATE_NOT_FOUND);
        assertThat(row(manual.id())).containsEntry("source", "MANUAL");
    }

    @Test
    void K_apt_단지는_전환_대상이_아니다() {
        long kapt = kaptApartment("T223-K3", "케이앱트단지", "서울특별시 강남구 개포로 300");
        manualDuplicateGap("T223-K4", List.of(kapt));

        BusinessException rejected = businessException(
                () -> service.convert(kapt, new ApartmentConvertRequest("T223-K4", null), 9L)
        );

        assertThat(rejected.getErrorCode()).isEqualTo(ErrorCode.APARTMENT_SOURCE_READ_ONLY);
    }

    @Test
    void 별개_확정은_결정을_남기고_결손을_ADMIN_0으로_해결한다() {
        AdminApartmentDetailResponse manual = service.register(request("이백이십삼별개단지", null, null), 5L);
        long gapId = manualDuplicateGap("T223-K6", List.of(manual.id()));

        List<KaptDuplicateItem> pending = service.getKaptDuplicates();

        assertThat(pending).singleElement().satisfies(item -> {
            assertThat(item.gapId()).isEqualTo(gapId);
            assertThat(item.kaptCode()).isEqualTo("T223-K6");
            assertThat(item.kaptName()).isEqualTo("보류단지");
            assertThat(item.address()).isEqualTo("서울특별시 강남구 개포로 600");
            assertThat(item.candidateApartmentIds()).containsExactly(manual.id());
        });

        KaptLinkDecisionResponse decision = service.confirmDistinct(
                "T223-K6", new KaptDistinctRequest("다른 단지"), null
        );

        assertThat(decision.decision()).isEqualTo(KaptLinkDecision.DISTINCT);
        assertThat(decision.apartmentId()).isNull();
        assertThat(decision.decidedBy()).isNull();
        assertThat(decision.note()).isEqualTo("다른 단지");
        assertThat(jdbcTemplate.queryForMap("SELECT status, resolved_by FROM ingest_gap WHERE id = ?", gapId))
                .containsEntry("status", "RESOLVED").containsEntry("resolved_by", "ADMIN:0");
        assertThat(service.getKaptDuplicates()).isEmpty();
        assertThat(row(manual.id())).containsEntry("source", "MANUAL");
    }

    @Test
    void 실재하는_K_apt_행이_있고_보류_결손이_없으면_전환과_별개_확정은_404가_아니라_409다() {
        // 동기화가 이미 그 kaptCode를 저장해 보류 결손이 BATCH로 해결된 실제 상태(2026-10-26 검토 223 M1).
        AdminApartmentDetailResponse manual = service.register(request("이백이십삼실재충돌", null, null), 5L);
        kaptApartment("T223-K10", "이미저장된케이앱트", "서울특별시 강남구 개포로 1000");

        BusinessException convertRejected = businessException(
                () -> service.convert(manual.id(), new ApartmentConvertRequest("T223-K10", null), 9L)
        );
        BusinessException distinctRejected = businessException(
                () -> service.confirmDistinct("T223-K10", new KaptDistinctRequest(null), 9L)
        );

        assertThat(convertRejected.getErrorCode()).isEqualTo(ErrorCode.APARTMENT_KAPT_CODE_CONFLICT);
        assertThat(distinctRejected.getErrorCode()).isEqualTo(ErrorCode.APARTMENT_KAPT_CODE_CONFLICT);
        assertThat(row(manual.id())).containsEntry("complex_code", manual.complexCode()).containsEntry("source", "MANUAL");
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM apartment_kapt_link_decision", Integer.class))
                .isZero();
    }

    @Test
    void 적재나_다른_관리자_변경이_실행_중이면_등록_전환_별개_확정이_409이고_변경이_없다() {
        AdminApartmentDetailResponse manual = service.register(request("이백이십삼실행중단지", null, null), 5L);
        long gapId = manualDuplicateGap("T223-K11", List.of(manual.id()));
        JobExecution running = new JobExecution(new JobInstance(1L, "apartmentSyncJob"), 77L, new JobParameters());
        AdminApartmentService busy = service(explorer(Set.of(running)));

        assertThat(businessException(() -> busy.register(request("이백이십삼실행중신규", null, null), 5L)).getErrorCode())
                .isEqualTo(ErrorCode.ADMIN_APARTMENT_INGEST_RUNNING);
        assertThat(businessException(
                () -> busy.convert(manual.id(), new ApartmentConvertRequest("T223-K11", null), 9L)
        ).getErrorCode()).isEqualTo(ErrorCode.ADMIN_APARTMENT_INGEST_RUNNING);
        assertThat(businessException(
                () -> busy.confirmDistinct("T223-K11", new KaptDistinctRequest(null), 9L)
        ).getErrorCode()).isEqualTo(ErrorCode.ADMIN_APARTMENT_INGEST_RUNNING);

        assertThat(manualCount()).isEqualTo(1);
        assertThat(row(manual.id())).containsEntry("source", "MANUAL");
        assertThat(jdbcTemplate.queryForObject("SELECT status FROM ingest_gap WHERE id = ?", String.class, gapId))
                .isEqualTo("PENDING");
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM apartment_kapt_link_decision", Integer.class))
                .isZero();
    }

    // ---------------------------------------------------------------------
    // 매칭 영향 경고(2026-10-26 결정 D1)
    // ---------------------------------------------------------------------

    @Test
    void 수동_단지_도로명_주소를_바꾸면_도로명으로_붙은_거래_수를_경고하고_키가_그대로면_경고가_없다() {
        AdminApartmentDetailResponse manual = service.register(request("이백이십삼경고단지", null, null), 5L);
        storedTransaction(manual.id(), "T223-W1|2026-09-01|84.00|3|", "ROAD_ADDRESS");
        storedTransaction(manual.id(), "T223-W1|2026-09-02|84.00|4|", "ROAD_ADDRESS");
        storedTransaction(manual.id(), "T223-W1|2026-09-03|84.00|5|", "MANUAL_RULE");

        AdminApartmentDetailResponse sameKeys = service.update(manual.id(), new AdminApartmentUpdateRequest(
                "이백이십삼경고단지", GAEPO_ROAD, GAEPO, "강남구", "개포동", 37.4800, 127.0600,
                300, null, null, "세대수만 정정"
        ), 9L);
        AdminApartmentDetailResponse moved = service.update(manual.id(), new AdminApartmentUpdateRequest(
                "이백이십삼경고단지", "서울특별시 강남구 개포로 312", GAEPO, "강남구", "개포동", 37.4800, 127.0600,
                300, null, null, "도로명 정정"
        ), 9L);

        assertThat(sameKeys.matchingWarning()).isNull();
        assertThat(moved.matchingWarning()).isNotNull().satisfies(warning -> {
            assertThat(warning.code()).isEqualTo(MatchingImpactWarning.MATCHING_MAY_CHANGE);
            assertThat(warning.affectedTransactions()).as("수동 규칙 거래는 규칙이 이기므로 세지 않는다").isEqualTo(2);
            assertThat(warning.fromThisApartment()).isEqualTo(2);
            assertThat(warning.fromOtherApartments()).isZero();
            assertThat(warning.withoutSource()).isEqualTo(2);
        });
        assertThat(row(manual.id())).containsEntry("address", "서울특별시 강남구 개포로 312");
    }

    @Test
    void 같은_도로명_단지를_확인하고_별개_등록하면_그_단지에서_이_단지로_바뀔_수_있는_거래를_경고한다() {
        long seventh = kaptApartment("T223-K7", "개포주공7단지", GAEPO_ROAD);
        // 원문 단지명이 6단지인 거래: 지금은 도로명 후보가 7단지뿐이라 7단지에 붙지만, 6단지를 등록하면 같은 도로명 후보 중 이름이 같은
        // 6단지로 바뀐다. 원문 단지명이 7단지인 거래는 그대로다.
        storedTransactionWithSource(seventh, trade("개포주공6단지", 3));
        storedTransactionWithSource(seventh, trade("개포주공7단지", 4));

        ApartmentDuplicateCheckResponse checked = service.checkDuplicate(
                new ApartmentDuplicateCheckRequest("개포주공6단지", "서울 강남구 개포로 311", GAEPO)
        );
        AdminApartmentDetailResponse created = service.register(request("개포주공6단지", true, List.of(seventh)), 5L);
        AdminApartmentDetailResponse plain = service.register(new AdminApartmentCreateRequest(
                "이백이십삼무관단지", "서울특별시 강남구 개포로 999", GAEPO, "강남구", "개포동", 37.4812, 127.0654,
                null, null, null, "강남구청 공동주택 현황 확인", null, null
        ), 5L);

        assertThat(checked.verdict()).isEqualTo(DuplicateVerdict.DUPLICATE_SUSPECTED);
        assertThat(checked.matchingWarning()).isNotNull()
                .extracting(MatchingImpactWarning::affectedTransactions, MatchingImpactWarning::fromOtherApartments)
                .containsExactly(1, 1);
        assertThat(created.matchingWarning()).isNotNull()
                .extracting(MatchingImpactWarning::affectedTransactions, MatchingImpactWarning::fromThisApartment,
                        MatchingImpactWarning::fromOtherApartments)
                .containsExactly(1, 0, 1);
        assertThat(plain.matchingWarning()).as("후보 없는 등록은 경고를 계산하지 않는다").isNull();
        assertThat(count("apartment_transaction", seventh)).as("경고만 하고 거래는 바꾸지 않는다").isEqualTo(2);
    }

    // ---------------------------------------------------------------------
    // 조회
    // ---------------------------------------------------------------------

    @Test
    void 목록은_출처와_검색어로_거른다() {
        service.register(request("이백이십삼목록단지", null, null), 5L);
        kaptApartment("T223-K2", "이백이십삼목록케이앱트", "서울특별시 강남구 개포로 200");

        var manualOnly = service.search(AdminApartmentSearchCondition.of("이백이십삼목록", null, "MANUAL", 0, 20));
        var both = service.search(AdminApartmentSearchCondition.of("이백이십삼목록", "11680", null, 0, 20));

        assertThat(manualOnly.content()).extracting(AdminApartmentListItem::name).containsExactly("이백이십삼목록단지");
        assertThat(manualOnly.totalElements()).isEqualTo(1);
        assertThat(both.totalElements()).isEqualTo(2);
        assertThat(both.totalPages()).isEqualTo(1);
    }

    @Test
    void 목록은_연결_실거래_수_aptSeq_수_상위_5개_aptSeq를_쿼리_1회로_붙인다() {
        long hanyang = kaptApartment("T223-L1", "이백이십칠연결한양", "서울특별시 강남구 압구정로 401");
        long many = kaptApartment("T223-L2", "이백이십칠연결많음", "서울특별시 강남구 압구정로 402");
        long none = kaptApartment("T223-L3", "이백이십칠연결없음", "서울특별시 강남구 압구정로 403");
        linkedTransactions(hanyang, "T223-380", 4);
        linkedTransactions(hanyang, "T223-211", 1);
        linkedTransactions(hanyang, null, 2);
        // 거래 수: a7 9, a6 8, a5 7, a4 6, a3 4, a2 3, a1 3 → 상위 5개는 거래 수↓, 같으면 aptSeq↑
        int[] counts = {3, 3, 4, 6, 7, 8, 9};
        for (int index = 0; index < counts.length; index++) {
            linkedTransactions(many, "T223-a" + (index + 1), counts[index]);
        }
        AdminApartmentSearchCondition condition = AdminApartmentSearchCondition.of("이백이십칠연결", null, null, 0, 20);

        Map<Long, AdminApartmentListItem> items = service.search(condition).content().stream()
                .collect(Collectors.toMap(AdminApartmentListItem::id, item -> item));

        assertThat(items.get(hanyang)).satisfies(item -> {
            assertThat(item.linkedTransactionCount()).as("apt_seq 없는 옛 행도 센다").isEqualTo(7);
            assertThat(item.linkedAptSeqCount()).isEqualTo(2);
            assertThat(item.linkedAptSeqs()).containsExactly("T223-380", "T223-211");
        });
        assertThat(items.get(many)).satisfies(item -> {
            assertThat(item.linkedTransactionCount()).isEqualTo(40);
            assertThat(item.linkedAptSeqCount()).isEqualTo(7);
            assertThat(item.linkedAptSeqs()).containsExactly("T223-a7", "T223-a6", "T223-a5", "T223-a4", "T223-a3");
        });
        assertThat(items.get(none)).satisfies(item -> {
            assertThat(item.linkedTransactionCount()).isZero();
            assertThat(item.linkedAptSeqCount()).isZero();
            assertThat(item.linkedAptSeqs()).isEmpty();
        });

        AtomicInteger statements = new AtomicInteger();
        AdminApartmentRepository counted = new AdminApartmentRepository(new JdbcTemplate(counting(statements)));
        counted.search(condition);
        counted.count(condition);
        assertThat(statements).as("페이지 1 + 연결 집계 1 + count 1").hasValue(3);
        statements.set(0);
        counted.search(AdminApartmentSearchCondition.of("없는이백이십칠", null, null, 0, 20));
        assertThat(statements).as("페이지가 비면 집계를 생략한다").hasValue(1);
    }

    @Test
    void 상세는_아파트_행과_흡수_별칭의_매칭_기준_값을_준다() {
        long hanyang = kaptApartment("T223-K20", "압구정한양3단지", "서울특별시 강남구 압구정로 401");
        jdbcTemplate.update("""
                INSERT INTO apartment_kapt_alias (kapt_code, apartment_id, role, name, address, legal_dong_code, dong_name)
                VALUES ('T223-K20', ?, 'PRIMARY', '압구정한양3단지', '서울특별시 강남구 압구정로 401', '1168010300', '개포동'),
                       ('T223-K21', ?, 'ABSORBED', '압구정한양4단지', '서울 강남구 압구정로 403', '1168011000', '압구정동')
                """, hanyang, hanyang);

        AdminApartmentDetailResponse detail = service.getDetail(hanyang);

        assertThat(detail.matchKeys().roadAddress()).isEqualTo(new MatchKeyValue(
                "11680|압구정로|401|0", "강남구 압구정로 401", "서울특별시 강남구 압구정로 401"
        ));
        assertThat(detail.matchKeys().legalDong()).isEqualTo(new MatchKeyValue("1168010300", "개포동", "개포동 (1168010300)"));
        assertThat(detail.matchKeys().name()).isEqualTo(new MatchKeyValue("압구정한양3", "압구정한양3", "압구정한양3단지"));
        assertThat(detail.kaptAliases()).hasSize(2);
        assertThat(detail.kaptAliases().get(0).matchKeys()).as("PRIMARY는 아파트 행 값이 쓰인다").isNull();
        MatchKeySet absorbed = detail.kaptAliases().get(1).matchKeys();
        assertThat(absorbed.roadAddress().key()).as("시군구는 대표 아파트 값").isEqualTo("11680|압구정로|403|0");
        assertThat(absorbed.legalDong()).isEqualTo(new MatchKeyValue("1168011000", "압구정동", "압구정동 (1168011000)"));
        assertThat(absorbed.name().key()).isEqualTo("한양4");
    }

    // ---------------------------------------------------------------------
    // 픽스처
    // ---------------------------------------------------------------------

    /** 아파트에 저장 거래 {@code count}건(aptSeq가 null이면 V38 이전 옛 행). */
    private static void linkedTransactions(long apartmentId, String aptSeq, int count) {
        for (int index = 0; index < count; index++) {
            jdbcTemplate.update("""
                    INSERT INTO apartment_transaction (apartment_id, deal_date, dedup_key, apt_seq, apt_dong, match_method)
                    VALUES (?, DATE '2026-09-01', ?, ?, '', 'ROAD_ADDRESS')
                    """, apartmentId, "T227L|" + apartmentId + "|" + aptSeq + "|" + index, aptSeq);
        }
    }

    /** 실행한 SQL 문 수를 세는 DataSource(연결마다 prepareStatement·createStatement 호출 수). */
    private static DataSource counting(AtomicInteger statements) {
        return (DataSource) Proxy.newProxyInstance(
                DataSource.class.getClassLoader(),
                new Class<?>[]{DataSource.class},
                (proxy, method, arguments) -> {
                    Object result = invoke(dataSource, method, arguments);
                    if (!(result instanceof Connection connection)) {
                        return result;
                    }
                    return Proxy.newProxyInstance(
                            Connection.class.getClassLoader(),
                            new Class<?>[]{Connection.class},
                            (connectionProxy, connectionMethod, connectionArguments) -> {
                                String name = connectionMethod.getName();
                                if (name.equals("prepareStatement") || name.equals("createStatement")) {
                                    statements.incrementAndGet();
                                }
                                return invoke(connection, connectionMethod, connectionArguments);
                            }
                    );
                }
        );
    }

    private static Object invoke(Object target, Method method, Object[] arguments) throws Throwable {
        try {
            return method.invoke(target, arguments);
        } catch (InvocationTargetException exception) {
            throw exception.getCause();
        }
    }

    private static AdminApartmentCreateRequest request(String name, Boolean confirmDistinct, List<Long> confirmedIds) {
        return new AdminApartmentCreateRequest(
                name, GAEPO_ROAD, GAEPO, "강남구", "개포동", 37.4812, 127.0654,
                null, null, null, "강남구청 공동주택 현황 확인", confirmDistinct, confirmedIds
        );
    }

    private static long kaptApartment(String complexCode, String name, String address) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO apartment (
                    complex_code, name, address, district_code, district_name, dong_name, legal_dong_code,
                    longitude, latitude, household_count
                ) VALUES (?, ?, ?, '11680', '강남구', '개포동', ?, 127.07, 37.48, 1000)
                RETURNING id
                """, Long.class, complexCode, name, address, GAEPO);
    }

    private static long member(String email) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO member (email, nickname) VALUES (?, ?) RETURNING id
                """, Long.class, email, email.substring(0, email.indexOf('@')));
    }

    private static long pendingGap(String gapKey, String reasonCode, String payloadJson, String reasonDetail) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO ingest_gap (data_type, gap_key, payload, reason_code, reason_detail)
                VALUES ('APARTMENT', ?, CAST(? AS jsonb), ?, ?)
                RETURNING id
                """, Long.class, gapKey, payloadJson, reasonCode, reasonDetail);
    }

    private static long manualDuplicateGap(String kaptCode, List<Long> candidateIds) {
        return pendingGap(
                kaptCode,
                ApartmentGapReason.MANUAL_DUPLICATE_SUSPECTED.name(),
                """
                {"as3":"개포동","bjdCode":"1168010300","doroJuso":"서울특별시 강남구 개포로 600","kaptCode":"%s","kaptName":"보류단지"}
                """.formatted(kaptCode),
                ApartmentGapReason.manualDuplicateDetail(candidateIds)
        );
    }

    private static void storedTransaction(long apartmentId, String dedupKey, String matchMethod) {
        jdbcTemplate.update("""
                INSERT INTO apartment_transaction (apartment_id, deal_date, dedup_key, apt_seq, apt_dong, match_method)
                VALUES (?, DATE '2026-09-01', ?, 'T223-W1', '', ?)
                """, apartmentId, dedupKey, matchMethod);
    }

    /** 개포동 개포로 311 실거래 원문(가짜). {@code floor}로 거래를 구분한다. */
    private static AptTradeItem trade(String aptNm, int floor) {
        return new AptTradeItem(
                aptNm, "T223-W2", "2026", "9", "1", "250,000", "84.96", Integer.toString(floor), null,
                "개포로", "00311", "00000", "11680", "10300", "", null, "개포동", "12", "1983"
        );
    }

    /** 저장 거래(도로명 매칭) + 원문 1행. dedup_key·payload는 160·207과 같은 형식이다. */
    private static void storedTransactionWithSource(long apartmentId, AptTradeItem item) {
        TradeNormalizer.Normalized normalized = (TradeNormalizer.Normalized) TradeNormalizer.normalize(item);
        jdbcTemplate.update("""
                INSERT INTO apartment_transaction (
                    apartment_id, deal_date, dedup_key, apt_seq, apt_dong, match_method, matcher_version
                ) VALUES (?, DATE '2026-09-01', ?, ?, '', 'ROAD_ADDRESS', 'match-v2')
                """, apartmentId, normalized.dedupKey(), item.aptSeq());
        TransactionSourceRecord record = TransactionSourceRecord.of(
                TradeNormalizer.payload(item), normalized.dedupKey(), normalized.dedupKey()
        );
        jdbcTemplate.update("""
                INSERT INTO transaction_source_record (
                    content_hash, dedup_key, gap_key, lawd_code, deal_ym, payload, first_seen_run_key, last_seen_run_key
                ) VALUES (?, ?, ?, '11680', '202609', CAST(? AS jsonb), '20261026_001', '20261026_001')
                """, record.contentHash(), record.dedupKey(), record.gapKey(), record.payloadJson());
    }

    private static Map<String, Object> row(long id) {
        return jdbcTemplate.queryForMap("SELECT * FROM apartment WHERE id = ?", id);
    }

    private static int manualCount() {
        return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM apartment WHERE source = 'MANUAL'", Integer.class);
    }

    private static int count(String table, long apartmentId) {
        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM " + table + " WHERE apartment_id = ?", Integer.class, apartmentId
        );
    }

    private static BusinessException businessException(ThrowingCallable call) {
        Throwable thrown = catchThrowable(call);
        assertThat(thrown).isInstanceOf(BusinessException.class);
        return (BusinessException) thrown;
    }
}

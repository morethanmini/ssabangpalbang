package com.ssafy.ssabangpalbang.apartment.admin.merge;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.apartment.admin.AdminApartmentRepository;
import com.ssafy.ssabangpalbang.apartment.admin.domain.KaptAliasRole;
import com.ssafy.ssabangpalbang.apartment.admin.dto.response.KaptAliasItem;
import com.ssafy.ssabangpalbang.apartment.admin.merge.dto.request.ApartmentMergeRequest;
import com.ssafy.ssabangpalbang.apartment.admin.merge.dto.response.ApartmentMergeCandidate;
import com.ssafy.ssabangpalbang.apartment.admin.merge.dto.response.ApartmentMergeCandidate.LinkedApartment;
import com.ssafy.ssabangpalbang.apartment.admin.merge.dto.response.ApartmentMergeHistoryItem;
import com.ssafy.ssabangpalbang.apartment.admin.merge.dto.response.ApartmentMergePreviewResponse;
import com.ssafy.ssabangpalbang.apartment.admin.merge.dto.response.ApartmentMergeResponse;
import com.ssafy.ssabangpalbang.apartment.admin.merge.dto.response.MergeWarning;
import com.ssafy.ssabangpalbang.batch.run.BatchMetadataQueryRepository;
import com.ssafy.ssabangpalbang.batch.run.IngestJobNames;
import com.ssafy.ssabangpalbang.batch.run.IngestJobRunner;
import com.ssafy.ssabangpalbang.batch.run.IngestPipelineExecutor;
import com.ssafy.ssabangpalbang.batch.run.RunKeyGenerator;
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
import org.springframework.batch.core.BatchStatus;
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

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.Assertions.entry;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * S15P31F104-238 병합 서비스를 실제 PostgreSQL(Flyway 전체)에서 검증한다: 스펙 AC 수치(실거래 34·스터디 1·리포트 2 이전, 찜 2 이전·1
 * 삭제, 이미지 1 삭제, 별칭 2행, 세대수 500, 이력 1행), 찜·이미지 이전, MANUAL 흡수 400(2026-10-26 D1), 다른 구·K-apt→수동·임대 400, 이전 중 예외
 * 롤백, 동시 요청 1회 반영, 적재 실행 중 409, 세대수 NULL 규칙, 이전 병합 대표 흡수, 후보 추천(임대 제외). 적재 Job 실행 여부는
 * {@link JobExplorer} mock으로 정하고 실제 {@link IngestJobRunner#runExclusive} 잠금을 쓴다. 값은 모두 가짜다.
 */
@Tag("postgres")
@Testcontainers
class ApartmentMergeServicePostgresTest {

    private static final String GANGSEO = "11500";
    private static final String HWAGOK = "1150010300";
    private static final String SONGPA = "11710";
    private static final String OGEUM = "1171010700";
    private static final AtomicInteger SEQUENCE = new AtomicInteger();

    @Container
    static final PostgreSQLContainer<?> POSTGRES = Be033PostgresContainerFactory.create();

    private static DriverManagerDataSource dataSource;
    private static JdbcTemplate jdbcTemplate;

    private JobExplorer jobExplorer;
    private ApartmentMergeService service;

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
        jobExplorer = mock(JobExplorer.class);
        when(jobExplorer.findRunningJobExecutions(anyString())).thenReturn(Set.of());
        service = service(new ApartmentReferenceMover(jdbcTemplate), runner(jobExplorer));
    }

    @AfterEach
    void cleanup() {
        String fixtures = "SELECT id FROM apartment WHERE complex_code LIKE 'T238-%' OR complex_code LIKE 'MANUAL-%'";
        jdbcTemplate.update("DELETE FROM apartment_merge_history");
        jdbcTemplate.update("DELETE FROM transaction_relink_history");
        jdbcTemplate.update("DELETE FROM apartment_kapt_alias");
        jdbcTemplate.update("DELETE FROM apartment_kapt_link_decision");
        jdbcTemplate.update("DELETE FROM apartment_match_rule");
        jdbcTemplate.update("DELETE FROM apartment_rag_document WHERE apartment_id IN (" + fixtures + ")");
        jdbcTemplate.update("DELETE FROM chatbot_conversation WHERE apartment_id IN (" + fixtures + ")");
        jdbcTemplate.update("DELETE FROM post WHERE apartment_id IN (" + fixtures + ")");
        jdbcTemplate.update("DELETE FROM report WHERE apartment_id IN (" + fixtures + ")");
        jdbcTemplate.update("DELETE FROM field_session WHERE study_id IN (SELECT id FROM study WHERE apartment_id IN ("
                + fixtures + "))");
        jdbcTemplate.update("DELETE FROM study WHERE apartment_id IN (" + fixtures + ")");
        jdbcTemplate.update("DELETE FROM apartment_image WHERE apartment_id IN (" + fixtures + ")");
        jdbcTemplate.update("DELETE FROM apartment_favorite WHERE apartment_id IN (" + fixtures + ")");
        jdbcTemplate.update("DELETE FROM apartment_transaction WHERE apartment_id IN (" + fixtures + ")");
        jdbcTemplate.update("DELETE FROM apartment WHERE complex_code LIKE 'T238-%' OR complex_code LIKE 'MANUAL-%'");
        jdbcTemplate.update("DELETE FROM member WHERE email LIKE 't238-%'");
    }

    // ---------------------------------------------------------------------
    // 정상 병합(스펙 AC)
    // ---------------------------------------------------------------------

    @Test
    void 동별_분할_단지를_병합하면_AC_수치대로_참조가_옮겨지고_흡수_행이_지워진다() {
        SplitComplex complex = givenSplitComplex();

        ApartmentMergeResponse response = service.merge(request(complex.representative(), complex.absorbed()), 9L);

        long representative = complex.representative();
        long absorbed = complex.absorbed();
        assertThat(response.representativeId()).isEqualTo(representative);
        assertThat(response.moves()).containsExactly(
                entry("apartment_transaction", 34),
                entry("study", 1),
                entry("report", 2),
                entry("post", 1),
                entry("chatbot_conversation", 1),
                entry("apartment_rag_document", 1),
                entry("apartment_match_rule", 2),
                entry("apartment_kapt_link_decision", 1),
                entry("property_listing", 0),
                entry("apartment_review", 0),
                entry("residence_application", 0),
                entry("apartment_review_pending", 0),
                entry("apartment_visit_certification_override", 0),
                entry("apartment_favorite", 2),
                entry("apartment_image", 0),
                entry("apartment_kapt_alias", 0)
        );
        assertThat(response.deletions()).containsExactly(entry("apartment_favorite", 1), entry("apartment_image", 1));

        assertThat(apartmentExists(absorbed)).isFalse();
        assertThat(referenceCount("apartment_transaction", representative)).isEqualTo(34);
        assertThat(referenceCount("study", representative)).isEqualTo(3); // 대표의 리포트용 스터디 2 + 이전 1
        assertThat(referenceCount("report", representative)).isEqualTo(2);
        assertThat(referenceCount("apartment_favorite", representative)).isEqualTo(3); // 회원 3명, 회원당 1행
        assertThat(referenceCount("apartment_image", representative)).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT object_key FROM apartment_image WHERE apartment_id = ?", String.class, representative
        )).isEqualTo(complex.representativeImageKey());
        for (String table : ApartmentReferenceMover.PLAIN_TABLES) {
            assertThat(referenceCount(table, absorbed)).as(table).isZero();
        }

        Map<String, Object> merged = apartment(representative);
        assertThat(merged).containsEntry("complex_code", "T238-0101")
                .containsEntry("name", "등촌우성101동")
                .containsEntry("address", "서울특별시 강서구 화곡로68길 82")
                .containsEntry("household_count", 500)
                .containsEntry("parking_space_count", 250);
        assertThat(aliases(representative)).extracting("kapt_code", "role", "name", "household_count")
                .containsExactly(
                        tuple("T238-0101", "PRIMARY", "등촌우성101동", 300),
                        tuple("T238-0102", "ABSORBED", "등촌우성102동", 200)
                );
        assertThat(new AdminApartmentRepository(jdbcTemplate).findKaptAliases(representative))
                .extracting(KaptAliasItem::kaptCode, KaptAliasItem::role)
                .containsExactly(tuple("T238-0101", KaptAliasRole.PRIMARY), tuple("T238-0102", KaptAliasRole.ABSORBED));

        List<ApartmentMergeHistoryItem> history = service.getHistory(representative);
        assertThat(history).hasSize(1);
        ApartmentMergeHistoryItem item = history.get(0);
        assertThat(item.id()).isEqualTo(response.mergeHistoryId());
        assertThat(item.absorbedIds()).containsExactly(absorbed);
        assertThat(item.mergedBy()).isEqualTo(9L);
        assertThat(item.moves()).isEqualTo(response.moves());
        assertThat(item.deletions()).isEqualTo(response.deletions());
        assertThat(item.absorbedSnapshot()).singleElement().satisfies(snapshot -> {
            assertThat(snapshot.id()).isEqualTo(absorbed);
            assertThat(snapshot.complexCode()).isEqualTo("T238-0102");
            assertThat(snapshot.name()).isEqualTo("등촌우성102동");
            assertThat(snapshot.householdCount()).isEqualTo(200);
            assertThat(snapshot.latitude()).isNotNull();
        });
        assertThat(service.getHistory(absorbed)).extracting(ApartmentMergeHistoryItem::id)
                .containsExactly(response.mergeHistoryId());
    }

    @Test
    void 미리보기는_실행과_같은_건수와_합계를_돌려주고_데이터를_바꾸지_않는다() {
        SplitComplex complex = givenSplitComplex();
        Map<String, Integer> before = referenceSnapshot(complex.representative(), complex.absorbed());

        ApartmentMergePreviewResponse preview = service.preview(request(complex.representative(), complex.absorbed()));

        assertThat(preview.moves()).containsEntry("apartment_transaction", 34)
                .containsEntry("study", 1)
                .containsEntry("report", 2)
                .containsEntry("apartment_favorite", 2)
                .containsEntry("apartment_image", 0);
        assertThat(preview.deletions()).containsExactly(entry("apartment_favorite", 1), entry("apartment_image", 1));
        assertThat(preview.mergedHouseholdCount()).isEqualTo(500);
        assertThat(preview.mergedParkingSpaceCount()).isEqualTo(250);
        assertThat(preview.warnings()).extracting(MergeWarning::code)
                .containsExactly(MergeWarning.DELETED_MATCH_RULE_MOVED);
        assertThat(referenceSnapshot(complex.representative(), complex.absorbed())).isEqualTo(before);
        assertThat(aliasCount()).isZero();
        assertThat(historyCount()).isZero();

        ApartmentMergeResponse merged = service.merge(request(complex.representative(), complex.absorbed()), null);

        assertThat(merged.moves()).isEqualTo(preview.moves());
        assertThat(merged.deletions()).isEqualTo(preview.deletions());
    }

    @Test
    void 흡수_쪽에만_찜과_이미지가_있으면_대표로_옮긴다() {
        long representative = kapt("T238-0201", "이전대표단지", GANGSEO, HWAGOK, 100, null);
        long absorbed = kapt("T238-0202", "이전흡수단지", GANGSEO, HWAGOK, 50, null);
        long member = member();
        favorite(member, absorbed);
        String imageKey = image(absorbed);

        ApartmentMergeResponse response = service.merge(request(representative, absorbed), null);

        assertThat(response.moves()).containsEntry("apartment_favorite", 1).containsEntry("apartment_image", 1);
        assertThat(response.deletions()).containsExactly(entry("apartment_favorite", 0), entry("apartment_image", 0));
        assertThat(jdbcTemplate.queryForObject(
                "SELECT apartment_id FROM apartment_favorite WHERE member_id = ?", Long.class, member
        )).isEqualTo(representative);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT object_key FROM apartment_image WHERE apartment_id = ?", String.class, representative
        )).isEqualTo(imageKey);
    }

    @Test
    void 수동_단지는_흡수할_수_없어_미리보기와_실행이_400이고_변경이_없다() {
        // 2026-10-26 결정 D1: 수동 단지를 흡수하면 매칭 키가 사라져 다음 수집이 거래를 떼어낸다. 223 삭제·이관으로 정리한다.
        long representative = kapt("T238-0301", "케이앱트대표", GANGSEO, HWAGOK, 300, 120);
        long manual = manual("수동흡수단지", GANGSEO, HWAGOK, 40);
        long leader = member();
        study(manual, leader);
        transaction(manual, "T238-MANUAL-1", "11500-77");

        BusinessException previewRejected = businessException(() -> service.preview(request(representative, manual)));

        assertThat(previewRejected.getErrorCode()).isEqualTo(ErrorCode.APARTMENT_MERGE_MANUAL_NOT_ALLOWED);
        assertThat(previewRejected.getData()).containsEntry("manualApartmentIds", List.of(manual));
        assertRejectedWithoutChange(
                () -> service.merge(request(representative, manual), null),
                ErrorCode.APARTMENT_MERGE_MANUAL_NOT_ALLOWED, representative, manual
        );
        assertThat(apartmentExists(manual)).isTrue();
        assertThat(referenceCount("study", manual)).isEqualTo(1);
    }

    @Test
    void 수동_대표에_수동_단지를_흡수해도_400이다() {
        long manualRepresentative = manual("수동대표", GANGSEO, HWAGOK, 10);
        long manualAbsorbed = manual("수동흡수", GANGSEO, HWAGOK, 20);

        assertRejectedWithoutChange(
                () -> service.merge(request(manualRepresentative, manualAbsorbed), null),
                ErrorCode.APARTMENT_MERGE_MANUAL_NOT_ALLOWED, manualRepresentative, manualAbsorbed
        );
    }

    @Test
    void 흡수_아파트를_목표로_한_미완료_재연결이_있으면_미리보기가_경고한다() {
        SplitComplex complex = givenSplitComplex();
        relinkHistory("PARTIAL", "{\"type\":\"RULE_APPLY\",\"apartmentId\":" + complex.absorbed() + "}");
        relinkHistory("SUCCEEDED", "{\"type\":\"RULE_APPLY\",\"apartmentId\":" + complex.absorbed() + "}");
        relinkHistory("FAILED", "{\"type\":\"RULE_APPLY\",\"apartmentId\":" + complex.representative() + "}");

        ApartmentMergePreviewResponse preview = service.preview(request(complex.representative(), complex.absorbed()));

        assertThat(preview.warnings()).extracting(MergeWarning::code).contains(MergeWarning.UNFINISHED_RELINK);
        assertThat(preview.warnings()).filteredOn(warning -> warning.code().equals(MergeWarning.UNFINISHED_RELINK))
                .singleElement()
                .satisfies(warning -> assertThat(warning.message()).contains("1건"));
    }

    @Test
    void 세대수는_값이_있는_별칭만_더하고_모두_없으면_NULL이다() {
        long representative = kapt("T238-0401", "세대수없는대표", GANGSEO, HWAGOK, null, null);
        long absorbed = kapt("T238-0402", "세대수있는흡수", GANGSEO, HWAGOK, 200, null);

        service.merge(request(representative, absorbed), null);

        assertThat(apartment(representative)).containsEntry("household_count", 200)
                .containsEntry("parking_space_count", null);
    }

    @Test
    void 이전_병합의_대표를_흡수하면_그_별칭을_모두_ABSORBED로_옮기고_세_단지코드를_합한다() {
        long first = kapt("T238-0501", "연쇄101동", GANGSEO, HWAGOK, 100, 10);
        long second = kapt("T238-0502", "연쇄102동", GANGSEO, HWAGOK, 200, 20);
        long third = kapt("T238-0503", "연쇄103동", GANGSEO, HWAGOK, 300, null);
        service.merge(request(first, second), null);

        ApartmentMergeResponse response = service.merge(request(third, first), null);

        assertThat(response.moves()).containsEntry("apartment_kapt_alias", 2);
        assertThat(apartmentExists(first)).isFalse();
        assertThat(aliases(third)).extracting("kapt_code", "role")
                .containsExactly(
                        tuple("T238-0503", "PRIMARY"),
                        tuple("T238-0501", "ABSORBED"),
                        tuple("T238-0502", "ABSORBED")
                );
        assertThat(apartment(third)).containsEntry("household_count", 600).containsEntry("parking_space_count", 30);
        assertThat(service.getHistory(first)).hasSize(2);
    }

    // ---------------------------------------------------------------------
    // 거절(400·404·409) — 변경 없음
    // ---------------------------------------------------------------------

    @Test
    void 다른_시군구면_400이고_변경이_없다() {
        long representative = kapt("T238-0601", "강서단지", GANGSEO, HWAGOK, 100, null);
        long other = kapt("T238-0602", "송파단지", SONGPA, OGEUM, 100, null);

        assertRejectedWithoutChange(
                () -> service.merge(request(representative, other), null),
                ErrorCode.APARTMENT_MERGE_DISTRICT_MISMATCH, representative, other
        );
        assertThat(businessException(() -> service.preview(request(representative, other))).getErrorCode())
                .isEqualTo(ErrorCode.APARTMENT_MERGE_DISTRICT_MISMATCH);
    }

    @Test
    void 수동_대표에_K_apt_단지를_흡수하면_400이고_변경이_없다() {
        long manual = manual("수동대표단지", GANGSEO, HWAGOK, 10);
        long kapt = kapt("T238-0701", "케이앱트흡수", GANGSEO, HWAGOK, 100, null);

        assertRejectedWithoutChange(
                () -> service.merge(request(manual, kapt), null),
                ErrorCode.APARTMENT_MERGE_KAPT_INTO_MANUAL, manual, kapt
        );
    }

    @Test
    void 이름에_임대가_들어간_단지는_대표든_흡수든_400이고_변경이_없다() {
        long sale = kapt("T238-0801", "오금현대백조", SONGPA, OGEUM, 300, null);
        long rental = kapt("T238-0802", "오금현대백조(임대)", SONGPA, OGEUM, 100, null);

        assertRejectedWithoutChange(
                () -> service.merge(request(sale, rental), null),
                ErrorCode.APARTMENT_MERGE_RENTAL_NOT_ALLOWED, sale, rental
        );
        assertRejectedWithoutChange(
                () -> service.merge(request(rental, sale), null),
                ErrorCode.APARTMENT_MERGE_RENTAL_NOT_ALLOWED, sale, rental
        );
    }

    @Test
    void 없는_아파트면_404다() {
        long representative = kapt("T238-0901", "있는단지", GANGSEO, HWAGOK, 100, null);

        BusinessException exception = businessException(
                () -> service.merge(request(representative, Long.MAX_VALUE), null)
        );

        assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.APARTMENT_NOT_FOUND);
        assertThat(exception.getData()).containsEntry("missingApartmentIds", List.of(Long.MAX_VALUE));
        assertThat(historyCount()).isZero();
    }

    @Test
    void 적재_Job이_실행_중이면_409이고_변경이_없으며_미리보기는_경고한다() {
        SplitComplex complex = givenSplitComplex();
        JobExecution running = new JobExecution(new JobInstance(77L, IngestJobNames.APARTMENT_SYNC), 77L,
                new JobParameters());
        running.setStatus(BatchStatus.STARTED);
        when(jobExplorer.findRunningJobExecutions(IngestJobNames.APARTMENT_SYNC)).thenReturn(Set.of(running));

        assertThat(service.preview(request(complex.representative(), complex.absorbed())).warnings())
                .extracting(MergeWarning::code)
                .contains(MergeWarning.INGEST_RUNNING);
        assertRejectedWithoutChange(
                () -> service.merge(request(complex.representative(), complex.absorbed()), null),
                ErrorCode.APARTMENT_MERGE_INGEST_RUNNING, complex.representative(), complex.absorbed()
        );
    }

    @Test
    void 참조_이전_도중_예외가_나면_아파트_참조_별칭_이력이_모두_병합_전과_같다() {
        SplitComplex complex = givenSplitComplex();
        Map<String, Integer> before = referenceSnapshot(complex.representative(), complex.absorbed());
        Map<String, Object> representativeBefore = apartment(complex.representative());
        Map<String, Object> absorbedBefore = apartment(complex.absorbed());
        ApartmentReferenceMover failingMover = new ApartmentReferenceMover(jdbcTemplate) {
            @Override
            public MoveCounts move(long representativeId, List<Long> absorbedIds) {
                super.move(representativeId, absorbedIds);
                throw new IllegalStateException("이전 도중 주입한 오류");
            }
        };
        ApartmentMergeService failing = service(failingMover, runner(jobExplorer));

        Throwable thrown = catchThrowable(
                () -> failing.merge(request(complex.representative(), complex.absorbed()), null)
        );

        assertThat(thrown).isInstanceOf(IllegalStateException.class).hasMessage("이전 도중 주입한 오류");
        assertThat(referenceSnapshot(complex.representative(), complex.absorbed())).isEqualTo(before);
        assertThat(apartment(complex.representative())).isEqualTo(representativeBefore);
        assertThat(apartment(complex.absorbed())).isEqualTo(absorbedBefore);
        assertThat(aliasCount()).isZero();
        assertThat(historyCount()).isZero();
    }

    @Test
    void 같은_병합을_다른_인스턴스에서_동시에_요청하면_한_번만_반영되고_나머지는_404다() throws Exception {
        long representative = kapt("T238-1001", "동시대표", GANGSEO, HWAGOK, 100, null);
        long absorbed = kapt("T238-1002", "동시흡수", GANGSEO, HWAGOK, 50, null);
        for (int index = 0; index < 5; index++) {
            transaction(absorbed, "T238-CONCURRENT-" + index, "11500-99");
        }
        // 인스턴스마다 JVM 잠금이 따로라 행 잠금(FOR UPDATE)만으로 직렬화되는지 본다.
        ApartmentMergeService other = service(new ApartmentReferenceMover(jdbcTemplate), runner(jobExplorer));
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            List<Future<Object>> futures = new ArrayList<>();
            for (ApartmentMergeService target : List.of(service, other)) {
                Callable<Object> call = () -> {
                    start.await();
                    try {
                        return target.merge(request(representative, absorbed), null);
                    } catch (BusinessException exception) {
                        return exception;
                    }
                };
                futures.add(executor.submit(call));
            }
            start.countDown();
            List<Object> results = new ArrayList<>();
            for (Future<Object> future : futures) {
                results.add(future.get(30, TimeUnit.SECONDS));
            }

            assertThat(results).filteredOn(ApartmentMergeResponse.class::isInstance).hasSize(1);
            assertThat(results).filteredOn(BusinessException.class::isInstance)
                    .singleElement()
                    .satisfies(result -> assertThat(((BusinessException) result).getErrorCode())
                            .isEqualTo(ErrorCode.APARTMENT_NOT_FOUND));
        } finally {
            executor.shutdownNow();
        }
        assertThat(historyCount()).isEqualTo(1);
        assertThat(apartmentExists(absorbed)).isFalse();
        assertThat(referenceCount("apartment_transaction", representative)).isEqualTo(5);
        assertThat(aliases(representative)).hasSize(2);
        assertThat(apartment(representative)).containsEntry("household_count", 150);
    }

    // ---------------------------------------------------------------------
    // 후보 추천
    // ---------------------------------------------------------------------

    @Test
    void 같은_aptSeq가_같은_구_아파트_둘에_연결되면_후보이고_임대_쌍은_제외한다() {
        long dong101 = kapt("T238-1101", "등촌우성101동", GANGSEO, HWAGOK, 300, null);
        long dong102 = kapt("T238-1102", "등촌우성102동", GANGSEO, HWAGOK, 200, null);
        long sale = kapt("T238-1103", "오금현대백조", SONGPA, OGEUM, 300, null);
        long rental = kapt("T238-1104", "오금현대백조(임대)", SONGPA, OGEUM, 100, null);
        long single = kapt("T238-1105", "단독단지", GANGSEO, HWAGOK, 100, null);
        for (int index = 0; index < 3; index++) {
            transaction(dong101, "T238-C101-" + index, "11500-49");
        }
        transaction(dong102, "T238-C102-0", "11500-49");
        transaction(sale, "T238-C103-0", "11710-131");
        transaction(rental, "T238-C104-0", "11710-131");
        transaction(single, "T238-C105-0", "11500-50");
        // 수동 단지는 후보에서 뺀다(2026-10-26 D1): 단독단지와 같은 aptSeq에 연결돼도 후보가 아니다.
        long manualSplit = manual("수동분할단지", GANGSEO, HWAGOK, 10);
        transaction(manualSplit, "T238-C106-0", "11500-50");
        Map<String, Integer> before = referenceSnapshot(dong101, dong102);

        List<ApartmentMergeCandidate> all = service.findCandidates(null);

        assertThat(all).singleElement().satisfies(candidate -> {
            assertThat(candidate.aptSeq()).isEqualTo("11500-49");
            assertThat(candidate.apartments())
                    .extracting(LinkedApartment::id, LinkedApartment::name, LinkedApartment::transactionCount)
                    .containsExactly(tuple(dong101, "등촌우성101동", 3L), tuple(dong102, "등촌우성102동", 1L));
        });
        assertThat(service.findCandidates(SONGPA)).isEmpty();
        assertThat(service.findCandidates(GANGSEO)).extracting(ApartmentMergeCandidate::aptSeq)
                .containsExactly("11500-49");
        assertThat(referenceSnapshot(dong101, dong102)).isEqualTo(before);
    }

    @Test
    void 후보_시군구_코드가_5자리_숫자가_아니면_400이다() {
        assertThat(businessException(() -> service.findCandidates("1150")).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_INPUT_VALUE);
    }

    // ---------------------------------------------------------------------
    // 픽스처
    // ---------------------------------------------------------------------

    /**
     * 대표(101동, 세대 300·주차 250)와 흡수(102동, 세대 200): 흡수에 실거래 34·찜 3(1명은 대표도 찜)·스터디 1·리포트 2·이미지
     * 1(대표도 이미지)·게시글 1·챗봇 대화 1·RAG 문서 1·수동 규칙 2(1건은 지운 규칙)·연결 결정 1.
     */
    private SplitComplex givenSplitComplex() {
        long representative = kapt("T238-0101", "등촌우성101동", "서울특별시 강서구 화곡로68길 82", GANGSEO, HWAGOK, 300, 250);
        long absorbed = kapt("T238-0102", "등촌우성102동", "서울특별시 강서구 화곡로68길 103", GANGSEO, HWAGOK, 200, null);
        for (int index = 0; index < 34; index++) {
            transaction(absorbed, "T238-AC-" + index, "11500-49");
        }
        long both = member();
        favorite(both, representative);
        favorite(both, absorbed);
        favorite(member(), absorbed);
        favorite(member(), absorbed);
        long leader = member();
        study(absorbed, leader);
        report(absorbed, study(representative, leader));
        report(absorbed, study(representative, leader));
        String representativeImageKey = image(representative);
        image(absorbed);
        jdbcTemplate.update("""
                INSERT INTO post (board_type, author_id, title, content, apartment_id)
                VALUES ('FREE', ?, '글', '본문', ?)
                """, leader, absorbed);
        jdbcTemplate.update("INSERT INTO chatbot_conversation (member_id, apartment_id) VALUES (?, ?)", leader, absorbed);
        jdbcTemplate.update("""
                INSERT INTO apartment_rag_document (apartment_id, source_type, source_id, content, reindex_key)
                VALUES (?, 'APARTMENT', ?, '단지 설명', ?)
                """, absorbed, absorbed, "T238-RAG-" + absorbed);
        jdbcTemplate.update("INSERT INTO apartment_match_rule (apt_seq, apt_dong, apartment_id) VALUES ('11500-49', '', ?)",
                absorbed);
        jdbcTemplate.update("""
                INSERT INTO apartment_match_rule (apt_seq, apt_dong, apartment_id, deleted_at)
                VALUES ('11500-48', '', ?, now())
                """, absorbed);
        jdbcTemplate.update("""
                INSERT INTO apartment_kapt_link_decision (kapt_code, decision, apartment_id, decided_by)
                VALUES ('T238-DECISION', 'CONVERTED', ?, 9)
                """, absorbed);
        return new SplitComplex(representative, absorbed, representativeImageKey);
    }

    private long kapt(String code, String name, String districtCode, String legalDongCode, Integer households,
                      Integer parking) {
        return kapt(code, name, "서울특별시 테스트로 " + SEQUENCE.incrementAndGet(), districtCode, legalDongCode,
                households, parking);
    }

    private long kapt(String code, String name, String address, String districtCode, String legalDongCode,
                      Integer households, Integer parking) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO apartment (
                    complex_code, name, address, district_code, district_name, dong_name, legal_dong_code,
                    longitude, latitude, household_count, completion_year_month, parking_space_count
                ) VALUES (?, ?, ?, ?, '테스트구', '테스트동', ?, 126.85, 37.55, ?, '1999-05', ?)
                RETURNING id
                """, Long.class, code, name, address, districtCode, legalDongCode, households, parking);
    }

    private long manual(String name, String districtCode, String legalDongCode, Integer households) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO apartment (
                    complex_code, name, address, district_code, district_name, dong_name, legal_dong_code,
                    longitude, latitude, household_count, source, source_note
                ) VALUES (?, ?, '서울특별시 수동로 1', ?, '테스트구', '테스트동', ?, 126.85, 37.55, ?, 'MANUAL', '구청 자료')
                RETURNING id
                """, Long.class, "MANUAL-" + UUID.randomUUID(), name, districtCode, legalDongCode, households);
    }

    private long member() {
        int sequence = SEQUENCE.incrementAndGet();
        return jdbcTemplate.queryForObject(
                "INSERT INTO member (email, nickname) VALUES (?, ?) RETURNING id", Long.class,
                "t238-" + sequence + "@test.local", "t238-" + sequence
        );
    }

    private void favorite(long memberId, long apartmentId) {
        jdbcTemplate.update("INSERT INTO apartment_favorite (member_id, apartment_id) VALUES (?, ?)", memberId, apartmentId);
    }

    private long study(long apartmentId, long leaderId) {
        return jdbcTemplate.queryForObject(
                "INSERT INTO study (apartment_id, leader_id, goal, capacity) VALUES (?, ?, '목표', 4) RETURNING id",
                Long.class, apartmentId, leaderId
        );
    }

    private void report(long apartmentId, long studyId) {
        long sessionId = jdbcTemplate.queryForObject(
                "INSERT INTO field_session (study_id, status) VALUES (?, 'ENDED') RETURNING id", Long.class, studyId
        );
        jdbcTemplate.update(
                "INSERT INTO report (study_id, apartment_id, field_session_id, status) VALUES (?, ?, ?, 'DONE')",
                studyId, apartmentId, sessionId
        );
    }

    private String image(long apartmentId) {
        String key = "apartment-images/t238/" + apartmentId + ".webp";
        jdbcTemplate.update("""
                INSERT INTO apartment_image (
                    apartment_id, object_key, sha256, source_slug, source_csv, match_method, match_confidence
                ) VALUES (?, ?, ?, 't238', 't238.csv', 'test', 'HIGH')
                """, apartmentId, key, "a".repeat(64));
        return key;
    }

    /** 226 재연결 이력 1행(상태·목표만 의미 있음). */
    private void relinkHistory(String status, String targetJson) {
        jdbcTemplate.update("""
                INSERT INTO transaction_relink_history (
                    operation, apt_seq, apt_dong, scope, target, reason, status, requested_by, finished_at,
                    rule_changed, transactions_done, recovery_done
                ) VALUES ('RULE_APPLY', '11500-49', '', '{}'::jsonb, CAST(? AS jsonb), '테스트', ?, 'ADMIN:9',
                          CASE WHEN ? = 'RUNNING' THEN NULL ELSE now() END, TRUE, TRUE, TRUE)
                """, targetJson, status, status);
    }

    private void transaction(long apartmentId, String dedupKey, String aptSeq) {
        jdbcTemplate.update("""
                INSERT INTO apartment_transaction (apartment_id, deal_date, dedup_key, apt_seq)
                VALUES (?, DATE '2026-09-01', ?, ?)
                """, apartmentId, dedupKey, aptSeq);
    }

    // ---------------------------------------------------------------------
    // 조회·검증 도구
    // ---------------------------------------------------------------------

    private void assertRejectedWithoutChange(ThrowingCallable call, ErrorCode expected, long first, long second) {
        Map<String, Integer> before = referenceSnapshot(first, second);
        Map<String, Object> firstBefore = apartment(first);
        Map<String, Object> secondBefore = apartment(second);

        assertThat(businessException(call).getErrorCode()).isEqualTo(expected);
        assertThat(referenceSnapshot(first, second)).isEqualTo(before);
        assertThat(apartment(first)).isEqualTo(firstBefore);
        assertThat(apartment(second)).isEqualTo(secondBefore);
        assertThat(aliasCount()).isZero();
        assertThat(historyCount()).isZero();
    }

    /** 두 아파트의 테이블별 참조 행 수(이전기 대상 전 테이블). */
    private Map<String, Integer> referenceSnapshot(long first, long second) {
        Map<String, Integer> snapshot = new LinkedHashMap<>();
        List<String> tables = new ArrayList<>(ApartmentReferenceMover.PLAIN_TABLES);
        tables.addAll(List.of("apartment_favorite", "apartment_image", "apartment_kapt_alias"));
        for (String table : tables) {
            snapshot.put(table + "@" + first, referenceCount(table, first));
            snapshot.put(table + "@" + second, referenceCount(table, second));
        }
        return snapshot;
    }

    private int referenceCount(String table, long apartmentId) {
        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM " + table + " WHERE apartment_id = ?", Integer.class, apartmentId
        );
    }

    private Map<String, Object> apartment(long id) {
        return jdbcTemplate.queryForMap("SELECT * FROM apartment WHERE id = ?", id);
    }

    private boolean apartmentExists(long id) {
        return Boolean.TRUE.equals(jdbcTemplate.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM apartment WHERE id = ?)", Boolean.class, id
        ));
    }

    private List<Map<String, Object>> aliases(long apartmentId) {
        return jdbcTemplate.queryForList("""
                SELECT kapt_code, role, name, household_count
                FROM apartment_kapt_alias
                WHERE apartment_id = ?
                ORDER BY CASE role WHEN 'PRIMARY' THEN 0 ELSE 1 END, kapt_code
                """, apartmentId);
    }

    private int aliasCount() {
        return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM apartment_kapt_alias", Integer.class);
    }

    private int historyCount() {
        return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM apartment_merge_history", Integer.class);
    }

    private static ApartmentMergeRequest request(long representativeId, long... absorbedIds) {
        List<Long> absorbed = new ArrayList<>();
        for (long id : absorbedIds) {
            absorbed.add(id);
        }
        return new ApartmentMergeRequest(representativeId, absorbed);
    }

    private static BusinessException businessException(ThrowingCallable call) {
        Throwable thrown = catchThrowable(call);
        assertThat(thrown).isInstanceOf(BusinessException.class);
        return (BusinessException) thrown;
    }

    private static ApartmentMergeService service(ApartmentReferenceMover mover, IngestJobRunner runner) {
        return new ApartmentMergeService(
                new ApartmentMergeRepository(jdbcTemplate),
                new ApartmentKaptAliasRepository(jdbcTemplate),
                mover,
                runner,
                new DataSourceTransactionManager(dataSource),
                new ObjectMapper().findAndRegisterModules()
        );
    }

    private static IngestJobRunner runner(JobExplorer explorer) {
        return new IngestJobRunner(
                List.of(),
                mock(JobRepository.class),
                explorer,
                mock(BatchMetadataQueryRepository.class),
                mock(RunKeyGenerator.class),
                mock(IngestPipelineExecutor.class)
        );
    }

    private record SplitComplex(long representative, long absorbed, String representativeImageKey) {
    }
}

package com.ssafy.ssabangpalbang.apartment.admin.transaction;

import com.ssafy.ssabangpalbang.apartment.admin.matchkey.MatchKeyCompare;
import com.ssafy.ssabangpalbang.apartment.admin.matchkey.MatchKeySet.MatchKeyValue;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.CandidateWarning;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.TransactionGapGroupItem;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.TransactionGapGroupItem.LegalDong;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.TransactionGapItem;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.TransactionSourceResponse;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptTradeItem;
import com.ssafy.ssabangpalbang.batch.source.TransactionSourceRecord;
import com.ssafy.ssabangpalbang.batch.source.TransactionSourceRepository;
import com.ssafy.ssabangpalbang.batch.transaction.TradeNormalizer;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.global.response.PageResponse;
import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;
import java.util.Map;

import static com.ssafy.ssabangpalbang.apartment.admin.transaction.AdminTransactionPostgresFixtures.trade;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.Assertions.entry;

/**
 * S15P31F104-207 결손 묶음·목록·원문 조회를 실제 PostgreSQL(Flyway 전체)에서 검증한다. aptSeq {@code T207Q-X} PENDING 결손 12건
 * (101동 7, 102동 5, 2026-08·09 각 6건, 1건은 후보 2개 AMBIGUOUS_MATCH), 살아 있는 동 규칙 1개, 저장 거래 2건. 후보 경고
 * (2026-10-26 결정 D5)는 개포자이르네 원문 ↔ 개포자이아파트 후보로 검증한다. 값은 모두 가짜다.
 */
@Tag("postgres")
@Testcontainers
class AdminTransactionGapQueryPostgresTest {

    private static final String PREFIX = "T207Q-";
    private static final String X = "T207Q-X";
    private static final String W = "T207Q-W";

    @Container
    static final PostgreSQLContainer<?> POSTGRES = Be033PostgresContainerFactory.create();

    private static AdminTransactionPostgresFixtures fixtures;
    private static JdbcTemplate jdbcTemplate;

    private AdminTransactionGapQueryService service;
    private long apartmentA;
    private long apartmentB;
    private long ambiguousGap;

    @BeforeAll
    static void migrate() {
        Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration")
                .load()
                .migrate();
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()
        );
        dataSource.setDriverClassName("org.postgresql.Driver");
        fixtures = new AdminTransactionPostgresFixtures(dataSource);
        jdbcTemplate = fixtures.jdbc();
    }

    @BeforeEach
    void setUp() {
        service = fixtures.queryService();
        apartmentA = fixtures.apartment(PREFIX + "A", "조회단지에이");
        apartmentB = fixtures.apartment(PREFIX + "B", "조회단지비");
        for (int floor = 1; floor <= 7; floor++) {
            AptTradeItem item = trade(X, "101", floor <= 4 ? 8 : 9, floor);
            if (floor == 1) {
                ambiguousGap = fixtures.pendingGap(item, "AMBIGUOUS_MATCH",
                        "candidateApartmentIds=" + apartmentA + "," + apartmentB
                                + " stage=ROAD_ADDRESS, candidates=2, keys=[rule=T207Q-X|101, road=11680|없는길|1|0]");
            } else {
                fixtures.pendingGap(item);
            }
        }
        for (int floor = 1; floor <= 5; floor++) {
            fixtures.pendingGap(trade(X, "102", floor <= 2 ? 8 : 9, floor));
        }
        fixtures.pendingGap(trade(W, "", 9, 1));
        fixtures.pendingGap(trade(W, "", 9, 2));
        // aptSeq가 없는 결손(RAW 키)은 묶음에 들어가지 않는다
        jdbcTemplate.update("""
                INSERT INTO ingest_gap (data_type, task_type, gap_key, payload, reason_code)
                VALUES ('TRANSACTION', 'TRANSACTION_INGEST', 'RAW:t207q', '{"dealYear":"2026"}'::jsonb, 'INVALID_FIELD')
                """);
        jdbcTemplate.update("""
                INSERT INTO apartment_match_rule (apt_seq, apt_dong, apartment_id, created_by) VALUES (?, '103', ?, 9)
                """, X, apartmentA);
        fixtures.storedTransaction(X, "103", 1, apartmentA);
        fixtures.storedTransaction(X, "103", 2, apartmentA);
    }

    @AfterEach
    void cleanup() {
        jdbcTemplate.update("DELETE FROM transaction_ingest_task");
        fixtures.cleanup(PREFIX);
    }

    @Test
    void 묶음_조회는_aptSeq별로_동_월_사유별_건수와_원문_지번_건축연도_후보_규칙_저장_거래를_준다() {
        PageResponse<TransactionGapGroupItem> page = service.getGroups(null, null, null, null, null);

        assertThat(page.totalElements()).as("aptSeq 없는 결손은 묶지 않는다").isEqualTo(2);
        assertThat(page.content()).extracting(TransactionGapGroupItem::aptSeq).containsExactly(X, W);
        TransactionGapGroupItem group = page.content().get(0);
        assertThat(group.pendingGapCount()).isEqualTo(12);
        assertThat(group.countsByDong()).containsExactly(entry("101", 7), entry("102", 5));
        assertThat(group.countsByMonth()).containsExactly(entry("202608", 6), entry("202609", 6));
        assertThat(group.countsByReason()).containsOnly(entry("AMBIGUOUS_MATCH", 1), entry("APARTMENT_NOT_FOUND", 11));
        assertThat(group.aptNames()).containsExactly("미등록" + X);
        assertThat(group.sigunguCodes()).containsExactly("11680");
        assertThat(group.legalDongs()).containsExactly(new LegalDong("1168010100", "역삼동"));
        assertThat(group.roadAddresses()).containsExactly("없는길" + X + " 1");
        assertThat(group.jibuns()).contains("77-1", "77-7");
        assertThat(group.buildYears()).containsExactly("1999");
        assertThat(group.candidateApartmentIds()).containsExactly(apartmentA, apartmentB);
        assertThat(group.activeRules()).singleElement().satisfies(rule -> {
            assertThat(rule.aptDong()).isEqualTo("103");
            assertThat(rule.apartmentId()).isEqualTo(apartmentA);
            assertThat(rule.apartmentName()).isEqualTo("조회단지에이");
        });
        assertThat(group.storedTransactionCount()).isEqualTo(2);
        assertThat(group.linkedApartments()).singleElement().satisfies(link -> {
            assertThat(link.apartmentId()).isEqualTo(apartmentA);
            assertThat(link.transactionCount()).isEqualTo(2);
        });
        assertThat(page.content().get(1).countsByDong()).containsExactly(entry("", 2));
    }

    @Test
    void 묶음_조회는_시군구_사유로_거르고_페이지를_나눈다() {
        assertThat(service.getGroups(null, "11650", null, null, null).totalElements()).isZero();
        PageResponse<TransactionGapGroupItem> ambiguous = service.getGroups(null, "11680", "AMBIGUOUS_MATCH", 0, 10);
        assertThat(ambiguous.content()).singleElement().satisfies(group -> {
            assertThat(group.aptSeq()).isEqualTo(X);
            assertThat(group.pendingGapCount()).isEqualTo(1);
        });
        PageResponse<TransactionGapGroupItem> second = service.getGroups(null, null, null, 1, 1);
        assertThat(second.content()).extracting(TransactionGapGroupItem::aptSeq).containsExactly(W);
        assertThat(second.totalPages()).isEqualTo(2);
    }

    @Test
    void 묶음_조회는_aptSeq_정확_일치로_그_묶음만_주고_다른_필터와_AND로_건다() {
        PageResponse<TransactionGapGroupItem> onlyW = service.getGroups(W, null, null, null, null);
        assertThat(onlyW.content()).as("결손이 더 많은 X보다 뒤였던 W만 나온다").singleElement().satisfies(group -> {
            assertThat(group.aptSeq()).isEqualTo(W);
            assertThat(group.pendingGapCount()).isEqualTo(2);
        });
        assertThat(onlyW.totalElements()).isEqualTo(1);
        assertThat(onlyW.totalPages()).isEqualTo(1);
        assertThat(onlyW.page()).isZero();
        assertThat(onlyW.size()).isEqualTo(20);

        PageResponse<TransactionGapGroupItem> ambiguousX = service.getGroups(X, "11680", "AMBIGUOUS_MATCH", 0, 10);
        assertThat(ambiguousX.content()).singleElement().satisfies(group -> {
            assertThat(group.aptSeq()).isEqualTo(X);
            assertThat(group.pendingGapCount()).as("사유 필터가 묶음 안 결손에도 걸린다").isEqualTo(1);
            assertThat(group.countsByReason()).containsOnly(entry("AMBIGUOUS_MATCH", 1));
        });
        assertThat(service.getGroups(W, null, "AMBIGUOUS_MATCH", null, null).totalElements())
                .as("W에는 AMBIGUOUS_MATCH 결손이 없다").isZero();
        assertThat(service.getGroups(X, "11650", null, null, null).totalElements()).isZero();
        assertThat(service.getGroups(" " + W + " ", null, null, null, null).content())
                .as("앞뒤 공백은 목록 조회 aptSeq와 같이 trim한다")
                .extracting(TransactionGapGroupItem::aptSeq).containsExactly(W);
        assertThat(service.getGroups("   ", null, null, null, null).totalElements())
                .as("빈 값은 필터 없음(목록 조회 aptSeq와 같다)").isEqualTo(2);
    }

    @Test
    void 없는_aptSeq나_접두어만_맞는_aptSeq는_빈_페이지다() {
        for (String aptSeq : List.of(PREFIX + "NONE", PREFIX, "t207q-x")) {
            PageResponse<TransactionGapGroupItem> empty = service.getGroups(aptSeq, null, null, null, null);
            assertThat(empty.content()).as(aptSeq).isEmpty();
            assertThat(empty.totalElements()).as(aptSeq).isZero();
            assertThat(empty.totalPages()).as(aptSeq).isZero();
        }
        PageResponse<TransactionGapGroupItem> beyond = service.getGroups(X, null, null, 1, 20);
        assertThat(beyond.content()).as("묶음은 하나라 두 번째 페이지는 비어 있다").isEmpty();
        assertThat(beyond.totalElements()).isEqualTo(1);
    }

    @Test
    void 결손_목록은_동_기간으로_거르고_시도_키_후보_원문_id를_준다() {
        AptTradeItem first = trade(X, "101", 8, 1);
        String gapKey = ((TradeNormalizer.Normalized) TradeNormalizer.normalize(first)).dedupKey();
        long taskId = jdbcTemplate.queryForObject("""
                INSERT INTO transaction_ingest_task (run_key, lawd_code, deal_ym, status)
                VALUES ('20261023_201', '11680', '202608', 'DONE') RETURNING id
                """, Long.class);
        new TransactionSourceRepository(jdbcTemplate).upsert(taskId, List.of(
                TransactionSourceRecord.of(TradeNormalizer.payload(first), gapKey, gapKey)
        ));

        PageResponse<TransactionGapItem> september = service.getGaps(X, "101", "202609", "202609", null, null, null);
        PageResponse<TransactionGapItem> august = service.getGaps(X, "101", "202608", "202608", null, null, null);

        assertThat(september.totalElements()).isEqualTo(3);
        assertThat(august.totalElements()).isEqualTo(4);
        TransactionGapItem ambiguous = august.content().stream()
                .filter(item -> item.id() == ambiguousGap)
                .findFirst()
                .orElseThrow();
        assertThat(ambiguous.triedKeys()).containsExactly("rule=T207Q-X|101", "road=11680|없는길|1|0");
        assertThat(ambiguous.candidateApartmentIds()).containsExactly(apartmentA, apartmentB);
        assertThat(ambiguous.candidateWarnings()).extracting(CandidateWarning::apartmentId)
                .containsExactly(apartmentA, apartmentB);
        assertThat(ambiguous.candidateWarnings()).allSatisfy(warning -> assertThat(warning.exists()).isTrue());
        assertThat(august.content()).filteredOn(item -> item.id() != ambiguousGap)
                .allSatisfy(item -> assertThat(item.candidateWarnings()).isEmpty());
        assertThat(ambiguous.sourceRecordIds()).hasSize(1);
        assertThat(ambiguous.payload().get("jibun").asText()).isEqualTo("77-1");
        assertThat(august.content()).filteredOn(item -> item.id() != ambiguousGap)
                .allSatisfy(item -> assertThat(item.sourceRecordIds()).isEmpty());
    }

    @Test
    void 원문이_없는_저장_거래는_sourceAvailable_false이고_원문이_있으면_true다() {
        String storedKey = X + "|2026-07-15|84.96|1|103";
        TransactionSourceResponse missing = service.getSources(storedKey, null);

        assertThat(missing.sourceAvailable()).isFalse();
        assertThat(missing.sources()).isEmpty();
        assertThat(missing.storedTransaction()).isNotNull();
        assertThat(missing.storedTransaction().apartmentId()).isEqualTo(apartmentA);

        long taskId = jdbcTemplate.queryForObject("""
                INSERT INTO transaction_ingest_task (run_key, lawd_code, deal_ym, status)
                VALUES ('20261023_202', '11680', '202607', 'DONE') RETURNING id
                """, Long.class);
        TransactionSourceRepository sources = new TransactionSourceRepository(jdbcTemplate);
        sources.upsert(taskId, List.of(TransactionSourceRecord.of(Map.of("aptSeq", X, "dealAmount", "100,000"), storedKey, storedKey)));
        sources.upsert(taskId, List.of(TransactionSourceRecord.of(Map.of("aptSeq", X, "dealAmount", "99,000"), storedKey, storedKey)));

        TransactionSourceResponse available = service.getSources(storedKey, null);

        assertThat(available.sourceAvailable()).isTrue();
        assertThat(available.keyType()).isEqualTo("DEDUP_KEY");
        assertThat(available.sources()).extracting(source -> source.payload().get("dealAmount").asText())
                .containsExactly("100,000", "99,000");
        assertThat(available.sources()).allSatisfy(source -> {
            assertThat(source.lawdCode()).isEqualTo("11680");
            assertThat(source.dealYm()).isEqualTo("202607");
            assertThat(source.firstSeenRunKey()).isEqualTo("20261023_202");
            assertThat(source.seenCount()).isEqualTo(1);
        });
    }

    @Test
    void 검토_필요_결손은_후보마다_원문과_비교한_주소_연도_경고를_묶음과_목록에_준다() {
        String gaepoSeq = PREFIX + "P";
        long gaepoXi = jdbcTemplate.queryForObject("""
                INSERT INTO apartment (
                    complex_code, name, address, district_code, dong_name, legal_dong_code, longitude, latitude,
                    completion_year_month
                ) VALUES (?, '개포자이아파트', '서울특별시 강남구 개포로109길 69', '11680', '개포동', '1168010300', 127.07, 37.48,
                          '2004-06')
                RETURNING id
                """, Long.class, PREFIX + "G");
        long missing = 987_654_321L;
        AptTradeItem gaepoXiRne = new AptTradeItem(
                "개포자이르네", gaepoSeq, "2023", "5", "2", "250,000", "84.97", "9", null, "언주로7길", "00006", "00000",
                "11680", "10300", "", null, "개포동", "1234", "2022"
        );
        long gap = fixtures.pendingGap(gaepoXiRne, "REVIEW_REQUIRED",
                "candidateApartmentIds=" + gaepoXi + "," + missing + " stage=NAME_PARTIAL, candidates=1");

        TransactionGapGroupItem group = service.getGroups(null, null, "REVIEW_REQUIRED", null, null).content().stream()
                .filter(item -> item.aptSeq().equals(gaepoSeq))
                .findFirst()
                .orElseThrow();
        TransactionGapItem item = service.getGaps(gaepoSeq, null, null, null, null, null, null).content().stream()
                .filter(row -> row.id() == gap)
                .findFirst()
                .orElseThrow();

        assertThat(group.candidateApartmentIds()).containsExactly(gaepoXi, missing);
        assertThat(group.candidateWarnings()).hasSize(2);
        CandidateWarning groupWarning = group.candidateWarnings().get(0);
        assertThat(groupWarning.apartmentId()).isEqualTo(gaepoXi);
        assertThat(groupWarning.exists()).isTrue();
        assertThat(groupWarning.apartmentName()).isEqualTo("개포자이아파트");
        assertThat(groupWarning.completionYearMonth()).isEqualTo("2004-06");
        assertThat(groupWarning.warnings()).as("언주로7길 6 ↔ 개포로109길 69, 2022 ↔ 2004")
                .containsExactly("ADDRESS_MISMATCH", "BUILD_YEAR_GAP");
        assertThat(group.candidateWarnings().get(1)).satisfies(warning -> {
            assertThat(warning.apartmentId()).isEqualTo(missing);
            assertThat(warning.exists()).as("병합·삭제로 사라진 후보").isFalse();
            assertThat(warning.warnings()).isEmpty();
        });
        assertThat(item.candidateWarnings()).extracting(CandidateWarning::apartmentId).containsExactly(gaepoXi, missing);
        assertThat(item.candidateWarnings().get(0).warnings()).containsExactly("ADDRESS_MISMATCH", "BUILD_YEAR_GAP");
    }

    @Test
    void 같은_값의_아파트가_없는_묶음은_원문_기준_값과_APARTMENT_NOT_FOUND_판정을_준다() {
        String seq = PREFIX + "S";
        fixtures.pendingGap(sangji(seq, "언주로", 1));

        MatchKeyCompare compare = onlyGroup(seq).matchKeyCompare();

        assertThat(compare.source().roadAddress()).isEqualTo(
                new MatchKeyValue("11680|언주로|320|0", "강남구 언주로 320", "언주로 00320-00000")
        );
        assertThat(compare.source().legalDong()).isEqualTo(new MatchKeyValue("1168010100", "역삼동", "역삼동 (1168010100)"));
        assertThat(compare.source().name()).isEqualTo(new MatchKeyValue("상지리츠빌", "상지리츠빌", "상지리츠빌"));
        assertThat(compare.sourceVariantCount()).isEqualTo(1);
        assertThat(compare.sameRoadApartmentIds()).isEmpty();
        assertThat(compare.sameNameApartmentIds()).isEmpty();
        assertThat(compare.verdict()).isEqualTo(
                new MatchKeyCompare.Verdict(false, null, null, "APARTMENT_NOT_FOUND", List.of())
        );
        assertThat(onlyGroup(X).matchKeyCompare().verdict().reasonCode())
                .as("setUp 묶음도 같은 값 아파트가 없다").isEqualTo("APARTMENT_NOT_FOUND");
    }

    @Test
    void 결손_뒤_같은_도로명_아파트가_생기면_지금_판정은_ROAD_ADDRESS_연결이다() {
        String seq = PREFIX + "S";
        fixtures.pendingGap(sangji(seq, "언주로", 1));
        long added = apartment(PREFIX + "N1", "새로등록한단지", "서울특별시 강남구 언주로 320");

        MatchKeyCompare compare = onlyGroup(seq).matchKeyCompare();

        assertThat(compare.sameRoadApartmentIds()).containsExactly(added);
        assertThat(compare.sameNameApartmentIds()).isEmpty();
        assertThat(compare.verdict()).isEqualTo(new MatchKeyCompare.Verdict(true, "ROAD_ADDRESS", added, null, List.of()));
    }

    @Test
    void 같은_도로명_아파트가_여럿이고_이름으로_좁히지_못하면_AMBIGUOUS_MATCH다() {
        String seq = PREFIX + "S";
        fixtures.pendingGap(sangji(seq, "언주로", 1));
        long first = apartment(PREFIX + "N1", "가단지", "서울특별시 강남구 언주로 320");
        long second = apartment(PREFIX + "N2", "나단지", "서울 강남구 언주로 320");

        MatchKeyCompare compare = onlyGroup(seq).matchKeyCompare();

        assertThat(compare.sameRoadApartmentIds()).containsExactly(first, second);
        assertThat(compare.verdict().matched()).isFalse();
        assertThat(compare.verdict().reasonCode()).isEqualTo("AMBIGUOUS_MATCH");
        assertThat(compare.verdict().candidateApartmentIds()).containsExactly(first, second);
    }

    @Test
    void 대표_원문은_가장_많은_키_조합이고_동수면_가장_큰_결손_id의_조합이다() {
        String majority = PREFIX + "M";
        fixtures.pendingGap(sangji(majority, "언주로", 1));
        fixtures.pendingGap(sangji(majority, "언주로", 2));
        fixtures.pendingGap(sangji(majority, "도곡로", 3));
        String tie = PREFIX + "T";
        fixtures.pendingGap(sangji(tie, "언주로", 1));
        fixtures.pendingGap(sangji(tie, "도곡로", 2));

        MatchKeyCompare byCount = onlyGroup(majority).matchKeyCompare();
        MatchKeyCompare byLatest = onlyGroup(tie).matchKeyCompare();

        assertThat(byCount.sourceVariantCount()).isEqualTo(2);
        assertThat(byCount.source().roadAddress().key()).isEqualTo("11680|언주로|320|0");
        assertThat(byLatest.sourceVariantCount()).isEqualTo(2);
        assertThat(byLatest.source().roadAddress().key()).as("동수면 가장 최근 결손의 조합").isEqualTo("11680|도곡로|320|0");
    }

    @Test
    void 원문_시군구_코드가_잘못되면_세_키가_null이고_INVALID_FIELD다() {
        String seq = PREFIX + "I";
        AptTradeItem invalid = new AptTradeItem(
                "상지리츠빌", seq, "2026", "9", "15", "100,000", "84.97", "3", null, "언주로", "00320", "00000", "1168",
                "10100", "", null, "역삼동", null, null
        );
        insertGap("RAW:t227-invalid", AdminTransactionPostgresFixtures.json(invalid), "INVALID_FIELD");

        MatchKeyCompare compare = onlyGroup(seq).matchKeyCompare();

        assertThat(compare.source().roadAddress().key()).isNull();
        assertThat(compare.source().legalDong().key()).isNull();
        assertThat(compare.source().name().key()).isNull();
        assertThat(compare.sameRoadApartmentIds()).isEmpty();
        assertThat(compare.verdict().reasonCode()).isEqualTo("INVALID_FIELD");
    }

    @Test
    void 묶음의_payload를_하나도_읽지_못하면_matchKeyCompare는_null이다() {
        String seq = PREFIX + "U";
        insertGap("RAW:t227-unreadable", "{\"aptSeq\":\"" + seq + "\",\"floor\":5}", "APARTMENT_NOT_FOUND");

        assertThat(onlyGroup(seq).matchKeyCompare()).isNull();
    }

    private TransactionGapGroupItem onlyGroup(String aptSeq) {
        List<TransactionGapGroupItem> content = service.getGroups(aptSeq, null, null, null, null).content();
        assertThat(content).hasSize(1);
        return content.get(0);
    }

    /** 역삼동 상지리츠빌 원문(언주로·도곡로 320). {@code floor}로 결손을 구분한다. */
    private static AptTradeItem sangji(String aptSeq, String roadNm, int floor) {
        return new AptTradeItem(
                "상지리츠빌", aptSeq, "2026", "9", "15", "100,000", "84.97", Integer.toString(floor), null, roadNm, "00320",
                "00000", "11680", "10100", "", null, "역삼동", null, null
        );
    }

    private static long apartment(String complexCode, String name, String address) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO apartment (complex_code, name, address, district_code, dong_name, legal_dong_code, longitude, latitude)
                VALUES (?, ?, ?, '11680', '역삼동', '1168010100', 127.03, 37.50)
                RETURNING id
                """, Long.class, complexCode, name, address);
    }

    private static void insertGap(String gapKey, String payloadJson, String reasonCode) {
        jdbcTemplate.update("""
                INSERT INTO ingest_gap (data_type, task_type, gap_key, payload, reason_code)
                VALUES ('TRANSACTION', 'TRANSACTION_INGEST', ?, CAST(? AS jsonb), ?)
                """, gapKey, payloadJson, reasonCode);
    }

    @Test
    void 잘못된_조회_값은_400이다() {
        assertInvalid(catchThrowable(() -> service.getGroups("1".repeat(21), null, null, null, null)), "aptSeq");
        assertInvalid(catchThrowable(() -> service.getGroups(null, "1168", null, null, null)), "districtCode");
        assertInvalid(catchThrowable(() -> service.getGroups(null, null, "NOPE", null, null)), "reasonCode");
        assertInvalid(catchThrowable(() -> service.getGroups(null, null, null, -1, null)), "page");
        assertInvalid(catchThrowable(() -> service.getGroups(null, null, null, null, 101)), "size");
        assertInvalid(catchThrowable(() -> service.getGaps(null, null, "2026-09", null, null, null, null)), "fromYm");
        assertInvalid(catchThrowable(() -> service.getGaps(null, null, "202610", "202609", null, null, null)), "fromYm");
        assertInvalid(catchThrowable(() -> service.getSources(null, null)), "dedupKey");
        assertInvalid(catchThrowable(() -> service.getSources("a", "b")), "dedupKey");
    }

    private static void assertInvalid(Throwable thrown, String field) {
        assertThat(thrown).isInstanceOfSatisfying(BusinessException.class, exception -> {
            assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.INVALID_INPUT_VALUE);
            assertThat(exception.getData()).containsEntry("field", field);
        });
    }
}

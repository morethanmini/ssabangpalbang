package com.ssafy.ssabangpalbang.apartment.admin.transaction;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.request.GeocodeBackfillRequest;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.request.GeocodeRefreshRequest;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.GapRecommendationResponse;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.GapRecommendationResponse.Candidate;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.GeocodeBackfillResponse;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.GeocodeCalibrationResponse;
import com.ssafy.ssabangpalbang.apartment.dataload.client.ExternalApiException;
import com.ssafy.ssabangpalbang.apartment.dataload.client.KakaoGeocodingClient;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptTradeItem;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.GeocodingCandidate;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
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

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 미매칭 묶음 거리 추천(V104 {@code apt_seq_geocode})을 실제 PostgreSQL(Flyway 전체)에서 검증한다. 카카오는 질의 문자열별로 답하는 대역이고
 * 호출 수를 센다(실제 API·키 없음). 좌표·단지·원문은 모두 가짜다.
 */
@Tag("postgres")
@Testcontainers
class AptSeqGeocodePostgresTest {

    private static final String PREFIX = "TGEO-";
    private static final double BASE_LAT = 37.65;
    private static final double BASE_LON = 127.07;
    private static final String JUNGGYE = "1135010600";
    private static final String JUNGGYE_JIBUN = "서울특별시 노원구 중계동 502-1";
    private static final String JUNGGYE_ROAD = "서울특별시 노원구 동일로207길 17";

    @Container
    static final PostgreSQLContainer<?> POSTGRES = Be033PostgresContainerFactory.create();

    private static JdbcTemplate jdbc;

    private final Map<String, Object> kakaoAnswers = new HashMap<>();
    private final AtomicInteger kakaoCalls = new AtomicInteger();
    private final AtomicInteger hashes = new AtomicInteger();
    private final GapRecommendationProperties properties = new GapRecommendationProperties();
    private AptSeqGeocodeRepository repository;
    private GapRecommendationQueryService queryService;
    private AptSeqGeocodeService geocodeService;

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
        jdbc = new JdbcTemplate(dataSource);
    }

    @BeforeEach
    void setUp() {
        KakaoGeocodingClient kakao = mock(KakaoGeocodingClient.class);
        when(kakao.findCandidates(anyString(), anyInt())).thenAnswer(invocation -> {
            kakaoCalls.incrementAndGet();
            Object answer = kakaoAnswers.getOrDefault(invocation.getArgument(0, String.class), List.of());
            if (answer instanceof RuntimeException exception) {
                throw exception;
            }
            return answer;
        });
        repository = new AptSeqGeocodeRepository(jdbc);
        queryService = new GapRecommendationQueryService(repository, properties);
        geocodeService = new AptSeqGeocodeService(repository, kakao, properties, queryService);
    }

    @AfterEach
    void cleanup() {
        jdbc.update("DELETE FROM apt_seq_geocode");
        jdbc.update("DELETE FROM transaction_source_record");
        jdbc.update("DELETE FROM ingest_gap");
        jdbc.update("DELETE FROM apartment_match_rule");
        jdbc.update("DELETE FROM apartment_transaction WHERE apt_seq LIKE ?", PREFIX + "%");
        jdbc.update("DELETE FROM apartment WHERE complex_code LIKE ? OR complex_code LIKE 'MANUAL-%'", PREFIX + "%");
    }

    @Test
    void 큰_단지_지번_성공_기존_연결_수_지운_규칙_MANUAL_포함_GET은_호출_없이_값을_바꾸지_않는다() {
        String aptSeq = PREFIX + "120";
        long green = apartment("G", "중계그린", JUNGGYE, north(111), BASE_LON, "1990-11", false);
        long jugong = apartment("J", "중계주공1단지", JUNGGYE, north(329), BASE_LON, "1992-03", false);
        long manual = apartment(null, "수동등록단지", JUNGGYE, north(500), BASE_LON, null, true);
        apartment("F", "먼단지", JUNGGYE, north(1500), BASE_LON, null, false);
        for (int index = 0; index < 5; index++) {
            source(trade(aptSeq, "11350", "10600", "중계동", "502-1", "동일로207길", "00017", "", "1990"));
        }
        for (int index = 0; index < 2; index++) {
            source(trade(aptSeq, "11350", "10600", "중계동", "502-2", "동일로207길", "00017", "", "1990"));
        }
        for (int floor = 1; floor <= 3; floor++) {
            storedTransaction(aptSeq, floor, green);
        }
        rule(aptSeq, "101", jugong, true);
        rule(aptSeq, "", green, false);
        kakaoAnswers.put(JUNGGYE_JIBUN, List.of(
                new GeocodingCandidate(null, "다른 동", "1111010100", 126.9, 37.57, "다른 건물"),
                new GeocodingCandidate(JUNGGYE_ROAD, "서울 노원구 중계동 502-1", JUNGGYE, BASE_LON, BASE_LAT, "중계그린아파트 A,B 상가")
        ));

        GapRecommendationResponse before = queryService.getRecommendations(aptSeq);
        assertThat(before.status()).isEqualTo("NOT_GEOCODED");
        assertThat(before.geocode()).isNull();
        assertThat(before.candidates()).isEmpty();
        assertThat(before.representative().jibunAddress()).isEqualTo(JUNGGYE_JIBUN);
        assertThat(before.representative().jibunCount()).isEqualTo(5);
        assertThat(before.representative().addressTotal()).isEqualTo(7);
        assertThat(before.representative().addressKind()).isNull();
        assertThat(kakaoCalls).hasValue(0);
        assertThat(count("SELECT COUNT(*) FROM apt_seq_geocode")).isZero();

        GapRecommendationResponse geocoded = geocodeService.geocode(aptSeq, new GeocodeRefreshRequest(false));

        assertThat(kakaoCalls).hasValue(1);
        assertThat(geocoded.status()).isEqualTo("GEOCODED");
        assertThat(geocoded.geocodeCalled()).isTrue();
        assertThat(geocoded.stale()).isFalse();
        assertThat(geocoded.representative().addressKind()).isEqualTo("JIBUN");
        assertThat(geocoded.geocode().buildingName()).isEqualTo("중계그린아파트 A,B 상가");
        assertThat(geocoded.candidates()).extracting(Candidate::apartmentId).containsExactly(green, jugong, manual);
        assertThat(geocoded.candidates()).extracting(Candidate::distanceMeters).containsExactly(111, 329, 500);
        Candidate first = geocoded.candidates().get(0);
        assertThat(first.linkedTransactionCount()).isEqualTo(3);
        assertThat(first.removedRule()).as("살아 있는 규칙은 지운 규칙이 아니다").isFalse();
        assertThat(first.name()).isEqualTo("중계그린");
        assertThat(first.source()).isEqualTo("KAPT");
        assertThat(first.buildYearDiff()).isZero();
        assertThat(geocoded.candidates().get(1).removedRule()).isTrue();
        assertThat(geocoded.candidates().get(1).linkedTransactionCount()).isZero();
        assertThat(geocoded.candidates().get(2).source()).isEqualTo("MANUAL");
        assertThat(geocoded.emptyReason()).isNull();
        assertThat(geocoded.maxDistanceMeters()).isEqualTo(1000);

        List<Map<String, Object>> cacheBefore = jdbc.queryForList("SELECT * FROM apt_seq_geocode");
        for (int index = 0; index < 3; index++) {
            GapRecommendationResponse get = queryService.getRecommendations(aptSeq);
            assertThat(get.geocodeCalled()).isFalse();
            assertThat(get.candidates()).hasSize(3);
        }
        assertThat(kakaoCalls).as("GET은 카카오를 부르지 않는다").hasValue(1);
        assertThat(jdbc.queryForList("SELECT * FROM apt_seq_geocode")).isEqualTo(cacheBefore);

        // 병합 흡수로 사라진 단지는 조회 때 빠진다(캐시를 지울 필요 없음)
        jdbc.update("DELETE FROM apartment WHERE id = ?", manual);
        assertThat(queryService.getRecommendations(aptSeq).candidates()).extracting(Candidate::apartmentId)
                .containsExactly(green, jugong);

        // MANUAL 제외 설정(Q5-B)이면 K-apt 단지만
        long manual2 = apartment(null, "수동등록단지2", JUNGGYE, north(200), BASE_LON, null, true);
        properties.setIncludeManual(false);
        assertThat(queryService.getRecommendations(aptSeq).candidates()).extracting(Candidate::apartmentId)
                .doesNotContain(manual2);
        properties.setIncludeManual(true);
    }

    @Test
    void 같은_좌표_두_단지는_동률이고_동_번호로_2단지가_1위이며_매처_후보다() {
        String aptSeq = PREFIX + "54";
        String deungchon = "1150010200";
        long first = apartment("D1", "등촌주공1단지", deungchon, north(55), BASE_LON, "1994-12", false);
        long second = apartment("D2", "등촌주공2단지", deungchon, north(55), BASE_LON, "1994-12", false);
        for (int index = 0; index < 117; index++) {
            source(trade(aptSeq, "11500", "10200", "등촌동", "687", "등촌로", "00100", Integer.toString(201 + index % 6), "1994"));
        }
        for (int index = 0; index < 22; index++) {
            source(trade(aptSeq, "11500", "10200", "등촌동", "687", "등촌로", "00100", "", "1994"));
        }
        pendingGap(trade(aptSeq, "11500", "10200", "등촌동", "687", "등촌로", "00100", "201", "1994"), "AMBIGUOUS_MATCH",
                "candidateApartmentIds=" + first + "," + second + " stage=ROAD_ADDRESS");
        kakaoAnswers.put("서울특별시 강서구 등촌동 687", List.of(
                new GeocodingCandidate(null, "서울 강서구 등촌동 687", deungchon, BASE_LON, BASE_LAT, "등촌주공1,2단지아파트")
        ));

        GapRecommendationResponse response = geocodeService.geocode(aptSeq, new GeocodeRefreshRequest(false));

        assertThat(response.representative().numericDongCount()).isEqualTo(117);
        assertThat(response.representative().addressTotal()).as("결손 payload는 원문이 있으면 쓰지 않는다").isEqualTo(139);
        assertThat(response.candidates()).extracting(Candidate::apartmentId).containsExactly(second, first);
        Candidate top = response.candidates().get(0);
        Candidate next = response.candidates().get(1);
        assertThat(top.distanceMeters()).isEqualTo(55);
        assertThat(next.distanceMeters()).isEqualTo(55);
        assertThat(top.distanceTied()).isTrue();
        assertThat(next.distanceTied()).isTrue();
        assertThat(top.rank()).isEqualTo(1);
        assertThat(top.complexNumber()).isEqualTo(2);
        assertThat(top.dongSeriesMatchCount()).isEqualTo(117);
        assertThat(next.rank()).isEqualTo(2);
        assertThat(next.complexNumber()).isEqualTo(1);
        assertThat(next.dongSeriesMatchCount()).isZero();
        assertThat(top.matcherCandidate()).isTrue();
        assertThat(next.matcherCandidate()).isTrue();
        assertThat(response.hiddenTiedCount()).isZero();
    }

    @Test
    void 지번_실패면_도로명_둘_다_실패면_NOT_FOUND_지번이_없으면_도로명만_묻는다() {
        apartment("A", "중계단지", JUNGGYE, north(100), BASE_LON, null, false);
        String road = PREFIX + "ROAD";
        source(trade(road, "11350", "10600", "중계동", "502-1", "동일로207길", "00017", "", null));
        kakaoAnswers.put(JUNGGYE_JIBUN, List.of(new GeocodingCandidate(null, "x", "1111010100", 126.9, 37.57)));
        kakaoAnswers.put(JUNGGYE_ROAD, List.of(new GeocodingCandidate(JUNGGYE_ROAD, "y", JUNGGYE, BASE_LON, BASE_LAT)));

        GapRecommendationResponse roadResponse = geocodeService.geocode(road, new GeocodeRefreshRequest(false));

        assertThat(kakaoCalls).hasValue(2);
        assertThat(roadResponse.status()).isEqualTo("GEOCODED");
        assertThat(roadResponse.representative().addressKind()).isEqualTo("ROAD");
        assertThat(jdbc.queryForObject("SELECT address_kind FROM apt_seq_geocode WHERE apt_seq = ?", String.class, road))
                .isEqualTo("ROAD");

        String notFound = PREFIX + "NF";
        source(trade(notFound, "11350", "10600", "중계동", "502-1", "동일로207길", "00017", "", null));
        kakaoAnswers.put(JUNGGYE_ROAD, List.of(new GeocodingCandidate(JUNGGYE_ROAD, "y", "1111010100", 126.9, 37.57)));
        kakaoCalls.set(0);

        GapRecommendationResponse notFoundResponse = geocodeService.geocode(notFound, new GeocodeRefreshRequest(false));

        assertThat(kakaoCalls).hasValue(2);
        assertThat(notFoundResponse.status()).isEqualTo("NOT_FOUND");
        assertThat(notFoundResponse.geocode()).isNull();
        assertThat(notFoundResponse.candidates()).isEmpty();
        assertThat(jdbc.queryForObject("SELECT latitude FROM apt_seq_geocode WHERE apt_seq = ?", Double.class, notFound))
                .isNull();

        String roadOnly = PREFIX + "RO";
        source(trade(roadOnly, "11350", "10600", "중계동", null, "동일로207길", "00017", "", null));
        kakaoAnswers.put(JUNGGYE_ROAD, List.of(new GeocodingCandidate(JUNGGYE_ROAD, "y", JUNGGYE, BASE_LON, BASE_LAT)));
        kakaoCalls.set(0);

        GapRecommendationResponse roadOnlyResponse = geocodeService.geocode(roadOnly, new GeocodeRefreshRequest(false));

        assertThat(kakaoCalls).hasValue(1);
        assertThat(roadOnlyResponse.representative().jibunAddress()).isNull();
        assertThat(roadOnlyResponse.representative().roadAddress()).isEqualTo(JUNGGYE_ROAD);
        assertThat(roadOnlyResponse.representative().addressKind()).isEqualTo("ROAD");
    }

    @Test
    void 법정동에_단지가_없으면_SKIPPED이고_단지가_생기면_stale이다() {
        String aptSeq = PREFIX + "SK";
        source(trade(aptSeq, "11350", "10700", "하계동", "1", "하계로", "00001", "", null));

        GapRecommendationResponse skipped = geocodeService.geocode(aptSeq, new GeocodeRefreshRequest(false));

        assertThat(kakaoCalls).hasValue(0);
        assertThat(skipped.status()).isEqualTo("SKIPPED_NO_APARTMENT");
        assertThat(skipped.geocodeCalled()).isFalse();
        assertThat(skipped.emptyReason()).isEqualTo("NO_APARTMENT_IN_LEGAL_DONG");
        assertThat(skipped.candidates()).isEmpty();
        assertThat(queryService.getRecommendations(aptSeq).stale()).isFalse();

        apartment("H", "하계단지", "1135010700", north(80), BASE_LON, null, false);
        assertThat(queryService.getRecommendations(aptSeq).stale()).isTrue();

        kakaoAnswers.put("서울특별시 노원구 하계동 1", List.of(new GeocodingCandidate(null, "x", "1135010700", BASE_LON, BASE_LAT)));
        GapRecommendationResponse geocoded = geocodeService.geocode(aptSeq, new GeocodeRefreshRequest(false));
        assertThat(geocoded.status()).isEqualTo("GEOCODED");
        assertThat(geocoded.stale()).isFalse();
        assertThat(geocoded.candidates()).extracting(Candidate::distanceMeters).containsExactly(80);
    }

    @Test
    void 반경_밖만_있으면_빈_후보와_가장_가까운_거리를_준다() {
        String aptSeq = PREFIX + "FAR";
        apartment("FAR", "먼단지", JUNGGYE, north(1420), BASE_LON, null, false);
        source(trade(aptSeq, "11350", "10600", "중계동", "502-1", null, null, "", null));
        kakaoAnswers.put(JUNGGYE_JIBUN, List.of(new GeocodingCandidate(null, "x", JUNGGYE, BASE_LON, BASE_LAT)));

        GapRecommendationResponse response = geocodeService.geocode(aptSeq, new GeocodeRefreshRequest(false));

        assertThat(response.status()).isEqualTo("GEOCODED");
        assertThat(response.candidates()).isEmpty();
        assertThat(response.emptyReason()).isEqualTo("NONE_WITHIN_RADIUS");
        assertThat(response.nearestDistanceMeters()).isEqualTo(1420);
        assertThat(response.maxDistanceMeters()).isEqualTo(1000);
    }

    @Test
    void 카카오_장애면_FAILED와_503이고_재시도_실패마다_시도_수가_오르며_성공하면_1이다() {
        String aptSeq = PREFIX + "FAIL";
        apartment("A", "중계단지", JUNGGYE, north(100), BASE_LON, null, false);
        source(trade(aptSeq, "11350", "10600", "중계동", "502-1", null, null, "", null));
        kakaoAnswers.put(JUNGGYE_JIBUN, new ExternalApiException(
                ExternalApiException.ErrorCode.EXTERNAL_API_FAILED, 503, true, "카카오 주소검색 API 호출 실패(status=503)"
        ));

        BusinessException exception = catchThrowableOfType(BusinessException.class,
                () -> geocodeService.geocode(aptSeq, new GeocodeRefreshRequest(false)));

        assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.APARTMENT_GEOCODING_UNAVAILABLE);
        Map<String, Object> row = jdbc.queryForMap("SELECT status, error_code, attempt_count FROM apt_seq_geocode WHERE apt_seq = ?", aptSeq);
        assertThat(row).containsEntry("status", "FAILED").containsEntry("error_code", "KAKAO_HTTP_503").containsEntry("attempt_count", 1);

        catchThrowableOfType(BusinessException.class, () -> geocodeService.geocode(aptSeq, new GeocodeRefreshRequest(false)));
        GapRecommendationResponse failed = queryService.getRecommendations(aptSeq);
        assertThat(failed.status()).isEqualTo("FAILED");
        assertThat(failed.failure().errorCode()).isEqualTo("KAKAO_HTTP_503");
        assertThat(failed.failure().attemptCount()).isEqualTo(2);
        assertThat(failed.candidates()).isEmpty();

        kakaoAnswers.put(JUNGGYE_JIBUN, List.of(new GeocodingCandidate(null, "x", JUNGGYE, BASE_LON, BASE_LAT)));
        GapRecommendationResponse recovered = geocodeService.geocode(aptSeq, new GeocodeRefreshRequest(false));
        assertThat(recovered.status()).isEqualTo("GEOCODED");
        assertThat(recovered.failure()).isNull();
        assertThat(count("SELECT attempt_count FROM apt_seq_geocode WHERE apt_seq = ?", aptSeq)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT error_code FROM apt_seq_geocode WHERE apt_seq = ?", String.class, aptSeq)).isNull();
    }

    @Test
    void 원문이_늘어도_대표_주소가_같으면_호출_없이_원문_id만_갱신하고_바뀌면_stale이며_force는_다시_부른다() {
        String aptSeq = PREFIX + "ST";
        long apartmentId = apartment("A", "중계단지", JUNGGYE, north(100), BASE_LON, null, false);
        for (int index = 0; index < 3; index++) {
            source(trade(aptSeq, "11350", "10600", "중계동", "502-1", null, null, "", null));
        }
        kakaoAnswers.put(JUNGGYE_JIBUN, List.of(new GeocodingCandidate(null, "x", JUNGGYE, BASE_LON, BASE_LAT)));
        geocodeService.geocode(aptSeq, new GeocodeRefreshRequest(false));
        assertThat(kakaoCalls).hasValue(1);

        long added = source(trade(aptSeq, "11350", "10600", "중계동", "502-1", null, null, "", null));
        assertThat(queryService.getRecommendations(aptSeq).stale()).isFalse();
        GapRecommendationResponse unchanged = geocodeService.geocode(aptSeq, new GeocodeRefreshRequest(false));
        assertThat(kakaoCalls).hasValue(1);
        assertThat(unchanged.geocodeCalled()).isFalse();
        assertThat(jdbc.queryForObject("SELECT source_max_id FROM apt_seq_geocode WHERE apt_seq = ?", Long.class, aptSeq))
                .isEqualTo(added);

        for (int index = 0; index < 5; index++) {
            source(trade(aptSeq, "11350", "10600", "중계동", "503", null, null, "", null));
        }
        GapRecommendationResponse stale = queryService.getRecommendations(aptSeq);
        assertThat(stale.stale()).isTrue();
        assertThat(stale.status()).isEqualTo("GEOCODED");
        assertThat(stale.candidates()).as("이전 좌표·후보는 그대로 보여 준다").extracting(Candidate::apartmentId)
                .containsExactly(apartmentId);
        kakaoAnswers.put("서울특별시 노원구 중계동 503", List.of(new GeocodingCandidate(null, "x", JUNGGYE, BASE_LON, BASE_LAT)));
        GapRecommendationResponse refreshed = geocodeService.geocode(aptSeq, new GeocodeRefreshRequest(false));
        assertThat(kakaoCalls.get()).isGreaterThanOrEqualTo(2);
        assertThat(refreshed.stale()).isFalse();
        assertThat(refreshed.representative().jibunAddress()).isEqualTo("서울특별시 노원구 중계동 503");

        int callsBeforeForce = kakaoCalls.get();
        GapRecommendationResponse forced = geocodeService.geocode(aptSeq, new GeocodeRefreshRequest(true));
        assertThat(forced.geocodeCalled()).isTrue();
        assertThat(kakaoCalls.get()).isEqualTo(callsBeforeForce + 1);
    }

    @Test
    void 원문_결손이_없으면_NO_ADDRESS이고_캐시를_쓰지_않으며_주소가_없으면_NO_ADDRESS를_저장한다() {
        String missing = PREFIX + "NONE";
        assertThat(queryService.getRecommendations(missing).status()).isEqualTo("NO_ADDRESS");
        assertThat(queryService.getRecommendations(missing).representative()).isNull();
        GapRecommendationResponse posted = geocodeService.geocode(missing, new GeocodeRefreshRequest(false));
        assertThat(posted.status()).isEqualTo("NO_ADDRESS");
        assertThat(posted.representative()).isNull();
        assertThat(count("SELECT COUNT(*) FROM apt_seq_geocode")).isZero();

        String noAddress = PREFIX + "NA";
        pendingGap(trade(noAddress, "11350", "10600", "중계동", null, null, null, "", null), "APARTMENT_NOT_FOUND", null);
        GapRecommendationResponse saved = geocodeService.geocode(noAddress, new GeocodeRefreshRequest(false));
        assertThat(saved.status()).isEqualTo("NO_ADDRESS");
        assertThat(saved.representative()).isNotNull();
        assertThat(kakaoCalls).hasValue(0);
        assertThat(jdbc.queryForObject("SELECT status FROM apt_seq_geocode WHERE apt_seq = ?", String.class, noAddress))
                .isEqualTo("NO_ADDRESS");
        assertThat(jdbc.queryForObject("SELECT source_max_id FROM apt_seq_geocode WHERE apt_seq = ?", Long.class, noAddress))
                .as("원문 없이 결손 payload로 계산").isNull();
    }

    @Test
    void PENDING_백필은_결손_많은_순_aptSeq_순으로_limit개를_처리하고_남은_수를_준다() {
        apartment("A", "중계단지", JUNGGYE, north(100), BASE_LON, null, false);
        kakaoAnswers.put(JUNGGYE_JIBUN, List.of(new GeocodingCandidate(null, "x", JUNGGYE, BASE_LON, BASE_LAT)));
        String big = PREFIX + "B10";
        String early = PREFIX + "C05";
        String late = PREFIX + "D05";
        for (int index = 0; index < 10; index++) {
            pendingGap(trade(big, "11350", "10600", "중계동", "502-1", null, null, "", null), "APARTMENT_NOT_FOUND", null);
        }
        for (int index = 0; index < 5; index++) {
            pendingGap(trade(late, "11350", "10600", "중계동", "502-1", null, null, "", null), "APARTMENT_NOT_FOUND", null);
            pendingGap(trade(early, "11350", "10600", "중계동", "502-1", null, null, "", null), "APARTMENT_NOT_FOUND", null);
        }
        AptSeqGeocodeBackfillService backfill = new AptSeqGeocodeBackfillService(repository, geocodeService, properties);

        GeocodeBackfillResponse first = backfill.backfill(new GeocodeBackfillRequest("PENDING", 2, null));

        assertThat(first.processed()).isEqualTo(2);
        assertThat(first.geocoded()).isEqualTo(2);
        assertThat(first.kakaoCalls()).isEqualTo(2);
        assertThat(first.remaining()).isEqualTo(1);
        assertThat(first.aborted()).isFalse();
        assertThat(jdbc.queryForList("SELECT apt_seq FROM apt_seq_geocode ORDER BY apt_seq", String.class))
                .containsExactly(big, early);

        GeocodeBackfillResponse second = backfill.backfill(new GeocodeBackfillRequest("PENDING", 2, null));
        assertThat(second.processed()).isEqualTo(1);
        assertThat(second.remaining()).isZero();

        // 원문이 새로 들어와도 대표 주소가 같으면 호출 없이 갱신만
        source(trade(big, "11350", "10600", "중계동", "502-1", null, null, "", null));
        GeocodeBackfillResponse third = backfill.backfill(new GeocodeBackfillRequest("PENDING", 10, null));
        assertThat(third.processed()).isEqualTo(1);
        assertThat(third.unchangedRefreshed()).isEqualTo(1);
        assertThat(third.kakaoCalls()).isZero();
        assertThat(third.remaining()).isZero();
    }

    @Test
    void PENDING_백필은_FAILED를_retryFailed일_때만_다시_잡는다() {
        apartment("A", "중계단지", JUNGGYE, north(100), BASE_LON, null, false);
        String aptSeq = PREFIX + "RF";
        pendingGap(trade(aptSeq, "11350", "10600", "중계동", "502-1", null, null, "", null), "APARTMENT_NOT_FOUND", null);
        kakaoAnswers.put(JUNGGYE_JIBUN, new ExternalApiException(
                ExternalApiException.ErrorCode.EXTERNAL_API_FAILED, 429, true, "카카오 주소검색 API 호출 실패(status=429)"
        ));
        AptSeqGeocodeBackfillService backfill = new AptSeqGeocodeBackfillService(repository, geocodeService, properties);

        GeocodeBackfillResponse failed = backfill.backfill(new GeocodeBackfillRequest("PENDING", 10, null));
        assertThat(failed.failed()).isEqualTo(1);
        assertThat(failed.remaining()).isZero();
        assertThat(backfill.backfill(new GeocodeBackfillRequest("PENDING", 10, null)).processed()).isZero();

        kakaoAnswers.put(JUNGGYE_JIBUN, List.of(new GeocodingCandidate(null, "x", JUNGGYE, BASE_LON, BASE_LAT)));
        GeocodeBackfillResponse retried = backfill.backfill(new GeocodeBackfillRequest("PENDING", 10, true));
        assertThat(retried.processed()).isEqualTo(1);
        assertThat(retried.geocoded()).isEqualTo(1);
    }

    @Test
    void LINKED_표본과_보정_집계() {
        String other = "1135010800";
        long nearest = apartment("N1", "가까운단지", JUNGGYE, north(50), BASE_LON, "1990-01", false);
        long secondNearest = apartment("N2", "두번째단지", JUNGGYE, north(200), BASE_LON, "1995-01", false);
        long outside = apartment("O1", "다른동단지", other, north(30), BASE_LON, null, false);
        String rank1 = PREFIX + "L1";
        String rank2 = PREFIX + "L2";
        String outsideSeq = PREFIX + "L3";
        String twoApartments = PREFIX + "L4";
        String pending = PREFIX + "L5";
        String noSource = PREFIX + "L6";
        storedTransaction(rank1, 1, nearest);
        storedTransaction(rank2, 1, secondNearest);
        storedTransaction(outsideSeq, 1, outside);
        storedTransaction(twoApartments, 1, nearest);
        storedTransaction(twoApartments, 2, secondNearest);
        storedTransaction(pending, 1, nearest);
        storedTransaction(noSource, 1, nearest);
        for (String aptSeq : List.of(rank1, rank2, outsideSeq, twoApartments, pending)) {
            source(trade(aptSeq, "11350", "10600", "중계동", "502-1", null, null, "", "1990"));
        }
        pendingGap(trade(pending, "11350", "10600", "중계동", "502-1", null, null, "", null), "APARTMENT_NOT_FOUND", null);
        kakaoAnswers.put(JUNGGYE_JIBUN, List.of(
                new GeocodingCandidate(null, "x", JUNGGYE, BASE_LON, BASE_LAT, "중계 건물")
        ));
        AptSeqGeocodeBackfillService backfill = new AptSeqGeocodeBackfillService(repository, geocodeService, properties);

        GeocodeBackfillResponse linked = backfill.backfill(new GeocodeBackfillRequest("LINKED", 500, null));

        assertThat(linked.target()).isEqualTo("LINKED");
        assertThat(linked.processed()).isEqualTo(3);
        assertThat(linked.remaining()).isZero();
        assertThat(jdbc.queryForList("SELECT apt_seq FROM apt_seq_geocode ORDER BY apt_seq", String.class))
                .containsExactly(rank1, rank2, outsideSeq);

        GeocodeCalibrationResponse calibration = new AptSeqGeocodeCalibrationService(repository, properties).calibrate();

        assertThat(calibration.sampleSize()).isEqualTo(3);
        assertThat(calibration.byStatus()).containsEntry("GEOCODED", 3).containsEntry("FAILED", 0);
        assertThat(calibration.rank1()).isEqualTo(1);
        assertThat(calibration.rank2()).isEqualTo(1);
        assertThat(calibration.rank3()).isZero();
        assertThat(calibration.correctOutsideLegalDong()).isEqualTo(1);
        assertThat(calibration.beyondRadius()).isZero();
        assertThat(calibration.correctDistanceMeters().max()).isEqualTo(200);
        assertThat(calibration.correctDistanceMeters().p50()).isEqualTo(50);
        assertThat(calibration.rank1GapMeters().p50()).isEqualTo(150);
        assertThat(calibration.buildYearDiffOfCorrect()).containsEntry("0", 1).containsEntry("3+", 1).containsEntry("null", 1);
        assertThat(calibration.buildingNamePresent()).isEqualTo(3);
        String json = json(calibration);
        assertThat(json).doesNotContain("가까운단지", "두번째단지", "다른동단지", "중계동", "502-1", "중계 건물");
    }

    @Test
    void 보정_표본이_없으면_0과_null이다() {
        GeocodeCalibrationResponse calibration = new AptSeqGeocodeCalibrationService(repository, properties).calibrate();

        assertThat(calibration.sampleSize()).isZero();
        assertThat(calibration.byStatus()).hasSize(5).allSatisfy((status, value) -> assertThat(value).isZero());
        assertThat(calibration.correctDistanceMeters().p50()).isNull();
        assertThat(calibration.rank1GapMeters().p10()).isNull();
    }

    // ---------------------------------------------------------------------

    private static double north(double meters) {
        return BASE_LAT + Math.toDegrees(meters / GapRecommendationRanker.EARTH_RADIUS_METERS);
    }

    private long apartment(
            String code,
            String name,
            String legalDongCode,
            double latitude,
            double longitude,
            String completionYearMonth,
            boolean manual
    ) {
        String complexCode = manual ? "MANUAL-" + UUID.randomUUID() : PREFIX + code + "-" + UUID.randomUUID().toString().substring(0, 8);
        return jdbc.queryForObject("""
                        INSERT INTO apartment (complex_code, name, address, district_code, dong_name, legal_dong_code,
                                               longitude, latitude, completion_year_month, source)
                        VALUES (?, ?, ?, ?, '가짜동', ?, ?, ?, ?, ?)
                        RETURNING id
                        """, Long.class,
                complexCode, name, "서울특별시 가짜구 가짜로 " + name, legalDongCode.substring(0, 5), legalDongCode,
                longitude, latitude, completionYearMonth, manual ? "MANUAL" : "KAPT");
    }

    private long source(AptTradeItem item) {
        int number = hashes.incrementAndGet();
        return jdbc.queryForObject("""
                        INSERT INTO transaction_source_record (
                            content_hash, dedup_key, gap_key, lawd_code, deal_ym, payload, first_seen_run_key, last_seen_run_key
                        ) VALUES (?, NULL, ?, ?, '202609', CAST(? AS jsonb), '20261105_001', '20261105_001')
                        RETURNING id
                        """, Long.class,
                "%064x".formatted(number), item.aptSeq() + "|gap|" + number, item.sigunguCode(),
                AdminTransactionPostgresFixtures.json(item));
    }

    private void pendingGap(AptTradeItem item, String reasonCode, String reasonDetail) {
        int number = hashes.incrementAndGet();
        jdbc.update("""
                        INSERT INTO ingest_gap (data_type, task_type, gap_key, payload, reason_code, reason_detail, matcher_version)
                        VALUES ('TRANSACTION', 'TRANSACTION_INGEST', ?, CAST(? AS jsonb), ?, ?, 'match-v2')
                        """,
                item.aptSeq() + "|pending|" + number, AdminTransactionPostgresFixtures.json(item), reasonCode, reasonDetail);
    }

    private void storedTransaction(String aptSeq, int floor, long apartmentId) {
        jdbc.update("""
                INSERT INTO apartment_transaction (
                    apartment_id, deal_date, exclusive_area, price, floor, dedup_key, apt_seq, apt_dong,
                    match_method, matcher_version
                ) VALUES (?, DATE '2026-07-15', 84.96, 100000, ?, ?, ?, '', 'ROAD_ADDRESS', 'match-v2')
                """, apartmentId, floor, aptSeq + "|2026-07-15|84.96|" + floor + "|", aptSeq);
    }

    private void rule(String aptSeq, String aptDong, long apartmentId, boolean deleted) {
        jdbc.update("""
                INSERT INTO apartment_match_rule (apt_seq, apt_dong, apartment_id, created_by, deleted_at)
                VALUES (?, ?, ?, 9, CASE WHEN ? THEN now() ELSE NULL END)
                """, aptSeq, aptDong, apartmentId, deleted);
    }

    private static AptTradeItem trade(
            String aptSeq,
            String sgg,
            String umd,
            String umdName,
            String jibun,
            String road,
            String roadMain,
            String dong,
            String buildYear
    ) {
        return new AptTradeItem(
                "가짜단지", aptSeq, "2026", "9", "15", "100,000", "84.9", "3", null,
                road, roadMain, road == null ? null : "00000", sgg, umd, dong, null, umdName, jibun, buildYear
        );
    }

    private static int count(String sql, Object... parameters) {
        Integer value = jdbc.queryForObject(sql, Integer.class, parameters);
        return value == null ? 0 : value;
    }

    private static String json(Object value) {
        try {
            return new ObjectMapper().registerModule(new JavaTimeModule()).writeValueAsString(value);
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }
}

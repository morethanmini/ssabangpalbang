package com.ssafy.ssabangpalbang.apartment.admin.transaction;

import com.ssafy.ssabangpalbang.apartment.admin.transaction.AptSeqGeocodeRepository.CacheRow;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.AptSeqGeocodeRepository.CacheWrite;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.AptSeqGeocodeRepository.PendingGapRow;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.AptSeqGeocodeService.Outcome;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.request.GeocodeRefreshRequest;
import com.ssafy.ssabangpalbang.apartment.dataload.client.ExternalApiException;
import com.ssafy.ssabangpalbang.apartment.dataload.client.KakaoGeocodingClient;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptTradeItem;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.GeocodingCandidate;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

/**
 * aptSeq 대표 주소 지오코딩: 지번 우선 → 도로명 대체 → NOT_FOUND, b_code 확인, 호출 0 경로(NO_ADDRESS·SKIPPED·대표 주소 그대로),
 * force, FAILED 저장과 503, 로그에 키·URL이 없음. 저장소·카카오는 대역이고 값은 모두 가짜다.
 */
@ExtendWith(OutputCaptureExtension.class)
class AptSeqGeocodeServiceTest {

    private static final String APT_SEQ = "11350-120";
    private static final String LEGAL_DONG = "1135010600";
    private static final String JIBUN = "서울특별시 노원구 중계동 502-1";
    private static final String ROAD = "서울특별시 노원구 동일로207길 17";

    private AptSeqGeocodeRepository repository;
    private KakaoGeocodingClient client;
    private GapRecommendationQueryService queryService;
    private AptSeqGeocodeService service;

    @BeforeEach
    void setUp() {
        repository = mock(AptSeqGeocodeRepository.class);
        client = mock(KakaoGeocodingClient.class);
        queryService = mock(GapRecommendationQueryService.class);
        service = new AptSeqGeocodeService(repository, client, new GapRecommendationProperties(), queryService);
        when(repository.find(APT_SEQ)).thenReturn(Optional.empty());
        when(repository.existsApartmentInLegalDong(eq(LEGAL_DONG), eq(true))).thenReturn(true);
    }

    @Test
    void 지번_결과_중_대표_법정동과_같은_결과의_좌표를_쓴다() {
        sources(100L, trade("502-1", "동일로207길"));
        when(client.findCandidates(JIBUN, 10)).thenReturn(List.of(
                new GeocodingCandidate(null, "서울 종로구 어딘가", "1111010100", 126.9, 37.57, "다른 건물"),
                new GeocodingCandidate(ROAD, "서울 노원구 중계동 502-1", LEGAL_DONG, 127.0761, 37.6487, "중계그린아파트 A,B 상가")
        ));

        Outcome outcome = service.refresh(APT_SEQ, false);

        assertThat(outcome.status()).isEqualTo(AptSeqGeocodeStatus.GEOCODED);
        assertThat(outcome.kakaoCalls()).isEqualTo(1);
        CacheWrite write = saved();
        assertThat(write.status()).isEqualTo(AptSeqGeocodeStatus.GEOCODED);
        assertThat(write.addressKind()).isEqualTo("JIBUN");
        assertThat(write.latitude()).isEqualTo(37.6487);
        assertThat(write.longitude()).isEqualTo(127.0761);
        assertThat(write.buildingName()).isEqualTo("중계그린아파트 A,B 상가");
        assertThat(write.kakaoAddress()).isEqualTo("서울 노원구 중계동 502-1");
        assertThat(write.jibunAddress()).isEqualTo(JIBUN);
        assertThat(write.roadAddress()).isEqualTo(ROAD);
        assertThat(write.sourceMaxId()).isEqualTo(100L);
        assertThat(write.errorCode()).isNull();
    }

    @Test
    void 지번_결과의_법정동이_다르면_도로명으로_한_번_더_묻는다() {
        sources(100L, trade("502-1", "동일로207길"));
        when(client.findCandidates(JIBUN, 10)).thenReturn(List.of(
                new GeocodingCandidate(null, "x", "1111010100", 126.9, 37.57)
        ));
        when(client.findCandidates(ROAD, 10)).thenReturn(List.of(
                new GeocodingCandidate(ROAD, "y", LEGAL_DONG, 127.07, 37.64)
        ));

        Outcome outcome = service.refresh(APT_SEQ, false);

        assertThat(outcome.status()).isEqualTo(AptSeqGeocodeStatus.GEOCODED);
        assertThat(outcome.kakaoCalls()).isEqualTo(2);
        assertThat(saved().addressKind()).isEqualTo("ROAD");
        assertThat(saved().kakaoAddress()).isEqualTo(ROAD);
    }

    @Test
    void 둘_다_법정동이_다르면_NOT_FOUND이고_좌표가_없다() {
        sources(100L, trade("502-1", "동일로207길"));
        when(client.findCandidates(anyString(), anyInt())).thenReturn(List.of(
                new GeocodingCandidate(null, "x", "1111010100", 126.9, 37.57)
        ));

        Outcome outcome = service.refresh(APT_SEQ, false);

        assertThat(outcome.status()).isEqualTo(AptSeqGeocodeStatus.NOT_FOUND);
        assertThat(outcome.kakaoCalls()).isEqualTo(2);
        assertThat(saved().latitude()).isNull();
        assertThat(saved().addressKind()).isNull();
    }

    @Test
    void 지번이_없으면_도로명만_1회_묻는다() {
        sources(100L, trade(null, "동일로207길"));
        when(client.findCandidates(ROAD, 10)).thenReturn(List.of());

        Outcome outcome = service.refresh(APT_SEQ, false);

        assertThat(outcome.status()).isEqualTo(AptSeqGeocodeStatus.NOT_FOUND);
        assertThat(outcome.kakaoCalls()).isEqualTo(1);
        verify(client).findCandidates(ROAD, 10);
        verify(client, never()).findCandidates(eq(JIBUN), anyInt());
    }

    @Test
    void 법정동에_단지가_없으면_호출_없이_SKIPPED다() {
        sources(100L, trade("502-1", "동일로207길"));
        when(repository.existsApartmentInLegalDong(LEGAL_DONG, true)).thenReturn(false);

        Outcome outcome = service.refresh(APT_SEQ, false);

        assertThat(outcome.status()).isEqualTo(AptSeqGeocodeStatus.SKIPPED_NO_APARTMENT);
        assertThat(outcome.kakaoCalls()).isZero();
        assertThat(saved().status()).isEqualTo(AptSeqGeocodeStatus.SKIPPED_NO_APARTMENT);
        verify(client, never()).findCandidates(anyString(), anyInt());
    }

    @Test
    void 주소가_없으면_호출_없이_NO_ADDRESS를_저장하고_원문이_하나도_없으면_저장하지_않는다() {
        sources(100L, trade(null, null));
        assertThat(service.refresh(APT_SEQ, false).status()).isEqualTo(AptSeqGeocodeStatus.NO_ADDRESS);
        assertThat(saved().status()).isEqualTo(AptSeqGeocodeStatus.NO_ADDRESS);

        AptSeqGeocodeRepository emptyRepository = mock(AptSeqGeocodeRepository.class);
        when(emptyRepository.findLatestSourcePayloads("none")).thenReturn(List.of());
        when(emptyRepository.findPendingGaps("none")).thenReturn(List.of());
        AptSeqGeocodeService emptyService = new AptSeqGeocodeService(
                emptyRepository, client, new GapRecommendationProperties(), queryService
        );
        Outcome none = emptyService.refresh("none", false);
        assertThat(none.status()).isEqualTo(AptSeqGeocodeStatus.NO_ADDRESS);
        assertThat(none.cached()).isFalse();
        verify(emptyRepository, never()).upsert(any());
        verify(client, never()).findCandidates(anyString(), anyInt());
    }

    @Test
    void 원문이_없으면_PENDING_결손_payload로_계산하고_원문_최대_id는_null이다() {
        when(repository.findLatestSourcePayloads(APT_SEQ)).thenReturn(List.of());
        when(repository.findPendingGaps(APT_SEQ)).thenReturn(List.of(
                new PendingGapRow(AdminTransactionPostgresFixtures.json(trade("502-1", "동일로207길")), null)
        ));
        when(client.findCandidates(JIBUN, 10)).thenReturn(List.of(new GeocodingCandidate(null, "x", LEGAL_DONG, 127.0, 37.6)));

        service.refresh(APT_SEQ, false);

        assertThat(saved().sourceMaxId()).isNull();
        verify(repository, never()).findSourceMaxId(any());
    }

    @Test
    void 대표_주소가_그대로면_호출_없이_원문_최대_id만_갱신하고_force면_다시_부른다() {
        sources(101L, trade("502-1", "동일로207길"));
        when(repository.find(APT_SEQ)).thenReturn(Optional.of(cache(AptSeqGeocodeStatus.GEOCODED, JIBUN, 100L)));

        Outcome unchanged = service.refresh(APT_SEQ, false);

        assertThat(unchanged.status()).isEqualTo(AptSeqGeocodeStatus.GEOCODED);
        assertThat(unchanged.unchanged()).isTrue();
        assertThat(unchanged.geocodeCalled()).isFalse();
        verify(repository).updateSourceMaxId(APT_SEQ, 101L);
        verify(repository, never()).upsert(any());
        verify(client, never()).findCandidates(anyString(), anyInt());

        when(client.findCandidates(JIBUN, 10)).thenReturn(List.of(new GeocodingCandidate(null, "x", LEGAL_DONG, 127.0, 37.6)));
        Outcome forced = service.refresh(APT_SEQ, true);
        assertThat(forced.geocodeCalled()).isTrue();
        assertThat(forced.unchanged()).isFalse();
    }

    @Test
    void 대표_주소가_바뀌었거나_이전이_FAILED면_다시_부른다() {
        sources(101L, trade("502-1", "동일로207길"));
        when(client.findCandidates(JIBUN, 10)).thenReturn(List.of(new GeocodingCandidate(null, "x", LEGAL_DONG, 127.0, 37.6)));

        when(repository.find(APT_SEQ)).thenReturn(Optional.of(cache(AptSeqGeocodeStatus.GEOCODED, "서울특별시 노원구 중계동 503", 100L)));
        assertThat(service.refresh(APT_SEQ, false).geocodeCalled()).isTrue();

        when(repository.find(APT_SEQ)).thenReturn(Optional.of(cache(AptSeqGeocodeStatus.FAILED, JIBUN, 100L)));
        assertThat(service.refresh(APT_SEQ, false).geocodeCalled()).isTrue();
    }

    @Test
    void 카카오_장애면_FAILED를_저장하고_관리자_POST는_503이다() {
        sources(100L, trade("502-1", "동일로207길"));
        when(client.findCandidates(anyString(), anyInt())).thenThrow(new ExternalApiException(
                ExternalApiException.ErrorCode.EXTERNAL_API_FAILED, 503, true, "카카오 주소검색 API 호출 실패(status=503)"
        ));

        BusinessException exception = catchThrowableOfType(BusinessException.class,
                () -> service.geocode(APT_SEQ, new GeocodeRefreshRequest(false)));

        assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.APARTMENT_GEOCODING_UNAVAILABLE);
        assertThat(saved().status()).isEqualTo(AptSeqGeocodeStatus.FAILED);
        assertThat(saved().errorCode()).isEqualTo("KAKAO_HTTP_503");
        assertThat(saved().latitude()).isNull();
        verify(queryService, never()).assemble(any());
    }

    @Test
    void 상태_없는_오류는_KAKAO_IO다() {
        sources(100L, trade("502-1", "동일로207길"));
        when(client.findCandidates(anyString(), anyInt())).thenThrow(new ExternalApiException(
                ExternalApiException.ErrorCode.EXTERNAL_API_FAILED, null, true, "카카오 주소검색 API 호출 실패(exception=ResourceAccessException)"
        ));

        Outcome outcome = service.refresh(APT_SEQ, false);

        assertThat(outcome.status()).isEqualTo(AptSeqGeocodeStatus.FAILED);
        assertThat(saved().errorCode()).isEqualTo("KAKAO_IO");
    }

    @Test
    void 실제_클라이언트_실패_로그와_예외에_키_헤더_URL이_없다(CapturedOutput output) {
        RestTemplate restTemplate = new RestTemplate();
        MockRestServiceServer server = MockRestServiceServer.bindTo(restTemplate).build();
        String fakeKey = "fake-geocode-test-credential";
        server.expect(requestTo(containsString("query="))).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        AptSeqGeocodeService realClientService = new AptSeqGeocodeService(
                repository, new KakaoGeocodingClient(restTemplate, fakeKey, 0), new GapRecommendationProperties(), queryService
        );
        sources(100L, trade("502-1", "동일로207길"));

        BusinessException exception = catchThrowableOfType(BusinessException.class,
                () -> realClientService.geocode(APT_SEQ, new GeocodeRefreshRequest(false)));

        assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.APARTMENT_GEOCODING_UNAVAILABLE);
        assertThat(saved().errorCode()).isEqualTo("KAKAO_HTTP_503");
        assertThat(output.getAll()).contains("[gap-geocode]").contains("status=FAILED")
                .doesNotContain("KakaoAK").doesNotContain(fakeKey).doesNotContain("dapi.kakao.com")
                .doesNotContain("중계동");
        assertThat(exception.getMessage()).doesNotContain(fakeKey).doesNotContain("dapi.kakao.com");
        server.verify();
    }

    private void sources(Long maxId, AptTradeItem... items) {
        when(repository.findLatestSourcePayloads(APT_SEQ)).thenReturn(
                java.util.Arrays.stream(items).map(AdminTransactionPostgresFixtures::json).toList()
        );
        when(repository.findSourceMaxId(APT_SEQ)).thenReturn(maxId);
    }

    private CacheWrite saved() {
        ArgumentCaptor<CacheWrite> captor = ArgumentCaptor.forClass(CacheWrite.class);
        verify(repository, org.mockito.Mockito.atLeastOnce()).upsert(captor.capture());
        return captor.getValue();
    }

    private static CacheRow cache(AptSeqGeocodeStatus status, String jibun, Long sourceMaxId) {
        boolean geocoded = status == AptSeqGeocodeStatus.GEOCODED;
        return new CacheRow(APT_SEQ, status, geocoded ? "JIBUN" : null, LEGAL_DONG, "중계동", jibun, 1, ROAD, 1, 1,
                geocoded ? 127.0 : null, geocoded ? 37.6 : null, null, null, sourceMaxId,
                status == AptSeqGeocodeStatus.FAILED ? "KAKAO_HTTP_503" : null, 1, null);
    }

    static AptTradeItem trade(String jibun, String road) {
        return new AptTradeItem(
                "중계그린1단지", APT_SEQ, "2026", "9", "1", "100,000", "84.9", "3", null,
                road, road == null ? null : "00017", road == null ? null : "00000", "11350", "10600", "201", null, "중계동",
                jibun, "1992"
        );
    }
}

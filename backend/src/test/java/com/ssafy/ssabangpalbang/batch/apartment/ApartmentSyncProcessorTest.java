package com.ssafy.ssabangpalbang.batch.apartment;

import com.ssafy.ssabangpalbang.apartment.dataload.client.AptBasisInfoClient;
import com.ssafy.ssabangpalbang.apartment.dataload.client.AptBasisInfoClientFixtures;
import com.ssafy.ssabangpalbang.apartment.dataload.client.ExternalApiException;
import com.ssafy.ssabangpalbang.apartment.dataload.client.ExternalApiException.ErrorCode;
import com.ssafy.ssabangpalbang.apartment.dataload.client.KakaoGeocodingClient;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptBasisInfo;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptDetailInfo;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptListItem;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.Coordinate;
import com.ssafy.ssabangpalbang.batch.apartment.ApartmentSnapshotRepository.AbsorbedAlias;
import com.ssafy.ssabangpalbang.batch.apartment.ApartmentSnapshotRepository.ApartmentSnapshot;
import com.ssafy.ssabangpalbang.batch.apartment.ApartmentSnapshotRepository.ManualApartment;
import com.ssafy.ssabangpalbang.batch.gap.ApartmentGapReason;
import com.ssafy.ssabangpalbang.batch.gap.RawGapKey;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

@ExtendWith(MockitoExtension.class)
class ApartmentSyncProcessorTest {

    private static final String CODE = "A10027136";
    private static final String ROAD = "서울특별시 강남구 역삼로 314";
    private static final String JIBUN = "서울특별시 강남구 역삼동 700";
    private static final AptListItem ITEM =
            new AptListItem(CODE, "역삼테스트", "1168010100", "강남구", "역삼동");

    @Mock
    private AptBasisInfoClient basisInfoClient;

    @Mock
    private KakaoGeocodingClient geocodingClient;

    @Mock
    private ApartmentSnapshotRepository snapshotRepository;

    private ApartmentSyncProcessor processor;

    @BeforeEach
    void setUp() {
        processor = new ApartmentSyncProcessor(
                basisInfoClient, geocodingClient, snapshotRepository,
                ApartmentSyncJobConfig.externalApiRetryTemplate(3)
        );
    }

    @Test
    void 신규_단지는_도로명_좌표로_저장_대상이_된다() {
        givenBasic("1297");
        when(basisInfoClient.getDetail(CODE)).thenReturn(Optional.of(new AptDetailInfo("100", "1200")));
        when(snapshotRepository.findByComplexCode(CODE)).thenReturn(Optional.empty());
        when(geocodingClient.find(ROAD)).thenReturn(Optional.of(new Coordinate(127.03, 37.50)));

        ApartmentSyncItem result = processor.process(ITEM);

        assertThat(result).isInstanceOfSatisfying(ApartmentSyncItem.Upsert.class, upsert -> {
            assertThat(upsert.complexCode()).isEqualTo(CODE);
            assertThat(upsert.name()).isEqualTo("역삼테스트");
            assertThat(upsert.address()).isEqualTo(ROAD);
            assertThat(upsert.districtCode()).isEqualTo("11680");
            assertThat(upsert.legalDongCode()).isEqualTo("1168010100");
            assertThat(upsert.longitude()).isEqualTo(127.03);
            assertThat(upsert.latitude()).isEqualTo(37.50);
            assertThat(upsert.householdCount()).isEqualTo(1297);
            assertThat(upsert.completionYearMonth()).isEqualTo("2005-03");
            assertThat(upsert.parkingSpaceCount()).isEqualTo(1300);
        });
        verify(geocodingClient, never()).find(JIBUN);
    }

    @Test
    void 신규_단지는_도로명이_실패하면_지번으로_찾는다() {
        givenBasic("1297");
        when(basisInfoClient.getDetail(CODE)).thenReturn(Optional.empty());
        when(snapshotRepository.findByComplexCode(CODE)).thenReturn(Optional.empty());
        when(geocodingClient.find(ROAD)).thenReturn(Optional.empty());
        when(geocodingClient.find(JIBUN)).thenReturn(Optional.of(new Coordinate(127.04, 37.51)));

        ApartmentSyncItem result = processor.process(ITEM);

        assertThat(result).isInstanceOfSatisfying(ApartmentSyncItem.Upsert.class, upsert -> {
            assertThat(upsert.longitude()).isEqualTo(127.04);
            assertThat(upsert.parkingSpaceCount()).isNull();
        });
    }

    @Test
    void 신규_단지의_좌표를_도로명_지번_모두_못_찾으면_GEOCODING_FAILED_결손이다() {
        givenBasic("1297");
        when(basisInfoClient.getDetail(CODE)).thenReturn(Optional.empty());
        when(snapshotRepository.findByComplexCode(CODE)).thenReturn(Optional.empty());
        when(geocodingClient.find(anyString())).thenReturn(Optional.empty());

        ApartmentSyncItem result = processor.process(ITEM);

        assertThat(result).isInstanceOfSatisfying(ApartmentSyncItem.Gap.class, gap -> {
            assertThat(gap.reason()).isEqualTo(ApartmentGapReason.GEOCODING_FAILED);
            assertThat(gap.payload()).containsOnlyKeys(
                    "kaptCode", "kaptName", "bjdCode", "as2", "as3", "doroJuso", "kaptAddr"
            );
            assertThat(gap.payload()).containsEntry("doroJuso", ROAD).containsEntry("kaptAddr", JIBUN);
        });
        verify(geocodingClient).find(ROAD);
        verify(geocodingClient).find(JIBUN);
    }

    @Test
    void 기본정보_item이_없으면_BASIC_INFO_NOT_FOUND_결손이고_다른_호출을_하지_않는다() {
        when(basisInfoClient.getBasic(CODE)).thenReturn(Optional.empty());

        ApartmentSyncItem result = processor.process(ITEM);

        assertThat(result).isInstanceOfSatisfying(ApartmentSyncItem.Gap.class, gap -> {
            assertThat(gap.reason()).isEqualTo(ApartmentGapReason.BASIC_INFO_NOT_FOUND);
            assertThat(gap.payload()).containsOnlyKeys("kaptCode", "kaptName", "bjdCode", "as2", "as3");
        });
        verify(basisInfoClient, never()).getDetail(anyString());
        verifyNoInteractions(geocodingClient);
    }

    @Test
    void V5_기본정보가_모든_필드_null이면_BASIC_INFO_NOT_FOUND_결손이다() {
        // 실제 AptBasisInfoClient로 V5 응답 픽스처(없는 kaptCode → resultCode=00, item 필드 전부 null)를 해석한다.
        RestTemplate restTemplate = new RestTemplate();
        MockRestServiceServer server = MockRestServiceServer.bindTo(restTemplate).build();
        server.expect(requestTo(containsString("getAphusBassInfoV5")))
                .andRespond(withSuccess(
                        AptBasisInfoClientFixtures.fixture("kapt-basic-info-v5-not-found.json"),
                        MediaType.APPLICATION_JSON
                ));
        when(snapshotRepository.findByComplexCode(CODE)).thenReturn(Optional.empty());
        ApartmentSyncProcessor realClientProcessor = new ApartmentSyncProcessor(
                new AptBasisInfoClient(restTemplate, "", 0), geocodingClient, snapshotRepository,
                ApartmentSyncJobConfig.externalApiRetryTemplate(3)
        );

        ApartmentSyncItem result = realClientProcessor.process(ITEM);

        assertThat(result).isInstanceOfSatisfying(ApartmentSyncItem.Gap.class, gap ->
                assertThat(gap.reason()).isEqualTo(ApartmentGapReason.BASIC_INFO_NOT_FOUND));
        server.verify();
        verifyNoInteractions(geocodingClient);
    }

    @Test
    void V5_기본_상세정보_숫자_필드를_저장_대상으로_바꾼다() {
        RestTemplate restTemplate = new RestTemplate();
        MockRestServiceServer server = MockRestServiceServer.bindTo(restTemplate).build();
        server.expect(requestTo(containsString("getAphusBassInfoV5")))
                .andRespond(withSuccess(
                        AptBasisInfoClientFixtures.fixture("kapt-basic-info-v5.json"), MediaType.APPLICATION_JSON
                ));
        server.expect(requestTo(containsString("getAphusDtlInfoV5")))
                .andRespond(withSuccess(
                        AptBasisInfoClientFixtures.fixture("kapt-detail-info-v5.json"), MediaType.APPLICATION_JSON
                ));
        when(snapshotRepository.findByComplexCode(CODE)).thenReturn(Optional.empty());
        when(geocodingClient.find("서울특별시 강남구 백오십팔로 15"))
                .thenReturn(Optional.of(new Coordinate(127.03, 37.50)));
        ApartmentSyncProcessor realClientProcessor = new ApartmentSyncProcessor(
                new AptBasisInfoClient(restTemplate, "", 0), geocodingClient, snapshotRepository,
                ApartmentSyncJobConfig.externalApiRetryTemplate(3)
        );

        ApartmentSyncItem result = realClientProcessor.process(ITEM);

        assertThat(result).isInstanceOfSatisfying(ApartmentSyncItem.Upsert.class, upsert -> {
            assertThat(upsert.address()).isEqualTo("서울특별시 강남구 백오십팔로 15");
            assertThat(upsert.householdCount()).as("kaptdaCnt=1297.0").isEqualTo(1297);
            assertThat(upsert.completionYearMonth()).isEqualTo("2005-03");
            assertThat(upsert.parkingSpaceCount()).as("kaptdPcnt=100 + kaptdPcntu=1200").isEqualTo(1300);
        });
        server.verify();
    }

    @Test
    void kaptCode가_없으면_RAW_키의_INVALID_FIELD_결손이고_외부_호출을_하지_않는다() {
        AptListItem noCode = new AptListItem(null, "코드없음단지", "1168010100", "강남구", "역삼동");

        ApartmentSyncItem result = processor.process(noCode);

        assertThat(result).isInstanceOfSatisfying(ApartmentSyncItem.Gap.class, gap -> {
            assertThat(gap.reason()).isEqualTo(ApartmentGapReason.INVALID_FIELD);
            assertThat(gap.gapKey()).isEqualTo(RawGapKey.of(gap.payload())).startsWith("RAW:").hasSize(68);
            assertThat(gap.payload()).doesNotContainKey("kaptCode").containsEntry("kaptName", "코드없음단지");
        });
        verifyNoInteractions(basisInfoClient, geocodingClient, snapshotRepository);
    }

    @Test
    void kaptName이_없는_신규_단지는_INVALID_FIELD_결손이다() {
        when(snapshotRepository.findByComplexCode(CODE)).thenReturn(Optional.empty());

        ApartmentSyncItem result = processor.process(new AptListItem(CODE, null, "1168010100", "강남구", "역삼동"));

        assertThat(result).isInstanceOfSatisfying(ApartmentSyncItem.Gap.class, gap -> {
            assertThat(gap.reason()).isEqualTo(ApartmentGapReason.INVALID_FIELD);
            assertThat(gap.gapKey()).isEqualTo(CODE);
        });
        verifyNoInteractions(basisInfoClient, geocodingClient);
    }

    @Test
    void kaptName이_없는_기존_단지는_기존_이름으로_저장한다() {
        givenBasic("1297");
        when(basisInfoClient.getDetail(CODE)).thenReturn(Optional.empty());
        when(snapshotRepository.findByComplexCode(CODE)).thenReturn(Optional.of(
                new ApartmentSnapshot("기존이름", ROAD, 127.03, 37.50)
        ));

        ApartmentSyncItem result = processor.process(new AptListItem(CODE, null, "1168010100", "강남구", "역삼동"));

        assertThat(result).isInstanceOfSatisfying(ApartmentSyncItem.Upsert.class,
                upsert -> assertThat(upsert.name()).isEqualTo("기존이름"));
    }

    @Test
    void 기존_단지의_주소가_같으면_카카오를_호출하지_않고_기존_좌표를_넘긴다() {
        givenBasic("0");
        when(basisInfoClient.getDetail(CODE)).thenReturn(Optional.empty());
        when(snapshotRepository.findByComplexCode(CODE)).thenReturn(Optional.of(
                new ApartmentSnapshot("역삼테스트", "서울특별시  강남구 역삼로 314 (역삼동)", 127.03, 37.50)
        ));

        ApartmentSyncItem result = processor.process(ITEM);

        assertThat(result).isInstanceOfSatisfying(ApartmentSyncItem.Upsert.class, upsert -> {
            assertThat(upsert.longitude()).isEqualTo(127.03);
            assertThat(upsert.latitude()).isEqualTo(37.50);
            assertThat(upsert.householdCount()).as("kaptdaCnt=0은 값 없음").isNull();
            assertThat(upsert.parkingSpaceCount()).as("상세정보 없음 → null → Writer가 기존 값 유지").isNull();
        });
        verifyNoInteractions(geocodingClient);
    }

    @Test
    void 기존_단지의_주소가_바뀌면_좌표를_다시_찾는다() {
        givenBasic("1297");
        when(basisInfoClient.getDetail(CODE)).thenReturn(Optional.empty());
        when(snapshotRepository.findByComplexCode(CODE)).thenReturn(Optional.of(
                new ApartmentSnapshot("역삼테스트", "서울특별시 강남구 역삼로 300", 127.00, 37.40)
        ));
        when(geocodingClient.find(ROAD)).thenReturn(Optional.of(new Coordinate(127.03, 37.50)));

        ApartmentSyncItem result = processor.process(ITEM);

        assertThat(result).isInstanceOfSatisfying(ApartmentSyncItem.Upsert.class, upsert -> {
            assertThat(upsert.longitude()).isEqualTo(127.03);
            assertThat(upsert.latitude()).isEqualTo(37.50);
        });
    }

    @Test
    void 기존_단지의_바뀐_주소로_좌표를_못_찾으면_결손이_아니고_기존_좌표를_유지한다() {
        givenBasic("1297");
        when(basisInfoClient.getDetail(CODE)).thenReturn(Optional.empty());
        when(snapshotRepository.findByComplexCode(CODE)).thenReturn(Optional.of(
                new ApartmentSnapshot("역삼테스트", "서울특별시 강남구 역삼로 300", 127.00, 37.40)
        ));
        when(geocodingClient.find(anyString())).thenReturn(Optional.empty());

        ApartmentSyncItem result = processor.process(ITEM);

        assertThat(result).isInstanceOfSatisfying(ApartmentSyncItem.Upsert.class, upsert -> {
            assertThat(upsert.address()).isEqualTo(ROAD);
            assertThat(upsert.longitude()).isEqualTo(127.00);
            assertThat(upsert.latitude()).isEqualTo(37.40);
        });
    }

    @Test
    void 일시_장애는_재시도해_성공하면_계속한다() {
        ExternalApiException timeout = timeout();
        when(basisInfoClient.getBasic(CODE))
                .thenThrow(timeout)
                .thenThrow(timeout)
                .thenReturn(Optional.of(new AptBasisInfo(ROAD, JIBUN, "1297", "20050301")));
        when(basisInfoClient.getDetail(CODE)).thenReturn(Optional.empty());
        when(snapshotRepository.findByComplexCode(CODE)).thenReturn(Optional.empty());
        when(geocodingClient.find(ROAD)).thenReturn(Optional.of(new Coordinate(127.03, 37.50)));

        assertThat(processor.process(ITEM)).isInstanceOf(ApartmentSyncItem.Upsert.class);
        verify(basisInfoClient, times(3)).getBasic(CODE);
    }

    @Test
    void 일시_장애가_최대_시도_횟수를_넘으면_예외를_그대로_던진다() {
        givenBasic("1297");
        when(basisInfoClient.getDetail(CODE)).thenReturn(Optional.empty());
        when(snapshotRepository.findByComplexCode(CODE)).thenReturn(Optional.empty());
        when(geocodingClient.find(ROAD)).thenThrow(timeout());

        ExternalApiException thrown = catchThrowableOfType(
                ExternalApiException.class, () -> processor.process(ITEM)
        );

        assertThat(thrown.getErrorCode()).isEqualTo(ErrorCode.EXTERNAL_API_FAILED);
        verify(geocodingClient, times(3)).find(ROAD);
    }

    @Test
    void 재시도할_수_없는_오류는_한_번만_호출한다() {
        when(basisInfoClient.getBasic(CODE)).thenThrow(new ExternalApiException(
                ErrorCode.EXTERNAL_API_FAILED, 401, false, "단지정보 API 호출 실패(status=401)"
        ));

        catchThrowableOfType(ExternalApiException.class, () -> processor.process(ITEM));

        verify(basisInfoClient, times(1)).getBasic(CODE);
    }

    @Test
    void 신규_단지가_같은_시군구_수동_단지와_도로명_키가_같으면_좌표_조회_없이_보류_결손이다() {
        givenNewItemWithDetail();
        when(snapshotRepository.findManualApartments("11680")).thenReturn(List.of(
                new ManualApartment(77L, "전혀다른이름", "서울특별시 강남구 역삼로 314 (역삼동)", "역삼동", "1168010100"),
                new ManualApartment(78L, "또다른이름", "서울특별시 강남구 역삼로 315", "역삼동", "1168010100")
        ));
        when(snapshotRepository.hasDistinctDecision(CODE)).thenReturn(false);

        ApartmentSyncItem result = processor.process(ITEM);

        assertThat(result).isInstanceOfSatisfying(ApartmentSyncItem.Gap.class, gap -> {
            assertThat(gap.gapKey()).isEqualTo(CODE);
            assertThat(gap.reason()).isEqualTo(ApartmentGapReason.MANUAL_DUPLICATE_SUSPECTED);
            assertThat(gap.detail()).endsWith("candidateApartmentIds=77");
            assertThat(ApartmentGapReason.candidateApartmentIds(gap.detail())).containsExactly(77L);
            assertThat(gap.payload()).containsEntry("doroJuso", ROAD).containsEntry("kaptName", "역삼테스트");
        });
        verifyNoInteractions(geocodingClient);
    }

    @Test
    void 카카오_약칭_주소로_등록한_수동_단지도_도로명_키로_보류한다() {
        // 수동 단지 주소가 카카오 약칭("서울 강남구 …")이어도 K-apt 정식 주소와 같은 키다(2026-10-26 검토 B High).
        givenNewItemWithDetail();
        when(snapshotRepository.findManualApartments("11680")).thenReturn(List.of(
                new ManualApartment(79L, "전혀다른이름", "서울 강남구 역삼로 314", "역삼동", "1168010100")
        ));
        when(snapshotRepository.hasDistinctDecision(CODE)).thenReturn(false);

        ApartmentSyncItem result = processor.process(ITEM);

        assertThat(result).isInstanceOfSatisfying(ApartmentSyncItem.Gap.class, gap -> {
            assertThat(gap.reason()).isEqualTo(ApartmentGapReason.MANUAL_DUPLICATE_SUSPECTED);
            assertThat(ApartmentGapReason.candidateApartmentIds(gap.detail())).containsExactly(79L);
        });
        verifyNoInteractions(geocodingClient);
    }

    @Test
    void 신규_단지가_같은_법정동_수동_단지와_정규화_단지명이_같으면_보류_결손이다() {
        givenNewItemWithDetail();
        when(snapshotRepository.findManualApartments("11680")).thenReturn(List.of(
                new ManualApartment(81L, "역삼 테스트 아파트", "서울특별시 강남구 다른로 5", "역삼동", "1168010100")
        ));
        when(snapshotRepository.hasDistinctDecision(CODE)).thenReturn(false);

        ApartmentSyncItem result = processor.process(ITEM);

        assertThat(result).isInstanceOfSatisfying(ApartmentSyncItem.Gap.class, gap -> {
            assertThat(gap.reason()).isEqualTo(ApartmentGapReason.MANUAL_DUPLICATE_SUSPECTED);
            assertThat(ApartmentGapReason.candidateApartmentIds(gap.detail())).containsExactly(81L);
        });
    }

    @Test
    void 별개_확정된_kaptCode는_수동_단지와_같아_보여도_저장_대상이다() {
        givenNewItemWithDetail();
        when(snapshotRepository.findManualApartments("11680")).thenReturn(List.of(
                new ManualApartment(77L, "역삼테스트", ROAD, "역삼동", "1168010100")
        ));
        when(snapshotRepository.hasDistinctDecision(CODE)).thenReturn(true);
        when(geocodingClient.find(ROAD)).thenReturn(Optional.of(new Coordinate(127.03, 37.50)));

        assertThat(processor.process(ITEM)).isInstanceOf(ApartmentSyncItem.Upsert.class);
    }

    @Test
    void 다른_법정동의_같은_이름이나_다른_도로명이면_보류하지_않는다() {
        givenNewItemWithDetail();
        when(snapshotRepository.findManualApartments("11680")).thenReturn(List.of(
                new ManualApartment(90L, "역삼테스트", "서울특별시 강남구 개포로 1", "개포동", "1168010300")
        ));
        when(geocodingClient.find(ROAD)).thenReturn(Optional.of(new Coordinate(127.03, 37.50)));

        assertThat(processor.process(ITEM)).isInstanceOf(ApartmentSyncItem.Upsert.class);
        verify(snapshotRepository, never()).hasDistinctDecision(anyString());
    }

    @Test
    void 기존_K_apt_단지는_수동_단지_중복_판정을_하지_않는다() {
        givenBasic("1297");
        when(basisInfoClient.getDetail(CODE)).thenReturn(Optional.empty());
        when(snapshotRepository.findByComplexCode(CODE)).thenReturn(Optional.of(
                new ApartmentSnapshot("역삼테스트", ROAD, 127.03, 37.50)
        ));

        assertThat(processor.process(ITEM)).isInstanceOf(ApartmentSyncItem.Upsert.class);
        verify(snapshotRepository, never()).findManualApartments(anyString());
    }

    @Test
    void 병합으로_흡수된_단지코드는_좌표를_찾지_않고_별칭_갱신으로_만든다() {
        when(snapshotRepository.findAbsorbedAlias(CODE)).thenReturn(Optional.of(new AbsorbedAlias(2107L, "기존별칭이름")));
        givenBasic("210");
        when(basisInfoClient.getDetail(CODE)).thenReturn(Optional.of(new AptDetailInfo("10", "20")));

        ApartmentSyncItem result = processor.process(ITEM);

        assertThat(result).isEqualTo(new ApartmentSyncItem.AliasUpdate(
                CODE, "역삼테스트", ROAD, "1168010100", "역삼동", 210, 30
        ));
        verify(snapshotRepository, never()).findByComplexCode(anyString());
        verify(snapshotRepository, never()).findManualApartments(anyString());
        verifyNoInteractions(geocodingClient);
    }

    @Test
    void 흡수된_단지코드의_이름이_비면_별칭의_기존_이름을_쓰고_기본정보가_없으면_결손이다() {
        AptListItem nameless = new AptListItem(CODE, null, "1168010100", "강남구", "역삼동");
        when(snapshotRepository.findAbsorbedAlias(CODE)).thenReturn(Optional.of(new AbsorbedAlias(2107L, "기존별칭이름")));
        givenBasic("210");

        assertThat(processor.process(nameless)).isInstanceOfSatisfying(ApartmentSyncItem.AliasUpdate.class,
                update -> assertThat(update.name()).isEqualTo("기존별칭이름"));

        when(basisInfoClient.getBasic(CODE)).thenReturn(Optional.empty());

        assertThat(processor.process(nameless)).isInstanceOfSatisfying(ApartmentSyncItem.Gap.class,
                gap -> assertThat(gap.reason()).isEqualTo(ApartmentGapReason.BASIC_INFO_NOT_FOUND));
        verifyNoInteractions(geocodingClient);
    }

    @Test
    void 후보_id_표기는_다시_읽을_수_있고_형식이_다르면_빈_목록이다() {
        String detail = ApartmentGapReason.manualDuplicateDetail(List.of(3L, 15L));

        assertThat(ApartmentGapReason.candidateApartmentIds(detail)).containsExactly(3L, 15L);
        assertThat(ApartmentGapReason.candidateApartmentIds("candidateApartmentIds=a,b")).isEmpty();
        assertThat(ApartmentGapReason.candidateApartmentIds(null)).isEmpty();
        assertThat(ApartmentGapReason.candidateApartmentIds("기본 설명")).isEmpty();
    }

    private void givenNewItemWithDetail() {
        givenBasic("1297");
        when(basisInfoClient.getDetail(CODE)).thenReturn(Optional.empty());
        when(snapshotRepository.findByComplexCode(CODE)).thenReturn(Optional.empty());
    }

    private void givenBasic(String householdCount) {
        when(basisInfoClient.getBasic(CODE))
                .thenReturn(Optional.of(new AptBasisInfo(ROAD, JIBUN, householdCount, "20050301")));
    }

    private ExternalApiException timeout() {
        return new ExternalApiException(
                ErrorCode.EXTERNAL_API_FAILED, null, true, "호출 실패(exception=ResourceAccessException)"
        );
    }
}

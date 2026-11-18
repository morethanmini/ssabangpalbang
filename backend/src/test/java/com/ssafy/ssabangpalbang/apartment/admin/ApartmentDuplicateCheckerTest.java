package com.ssafy.ssabangpalbang.apartment.admin;

import com.ssafy.ssabangpalbang.apartment.admin.AdminApartmentRepository.AbsorbedAliasRow;
import com.ssafy.ssabangpalbang.apartment.admin.AdminApartmentRepository.ApartmentKeyRow;
import com.ssafy.ssabangpalbang.apartment.admin.AdminApartmentRepository.KaptLoadGapRow;
import com.ssafy.ssabangpalbang.apartment.admin.domain.ApartmentSource;
import com.ssafy.ssabangpalbang.apartment.admin.domain.DuplicateMatchedBy;
import com.ssafy.ssabangpalbang.apartment.admin.domain.DuplicateVerdict;
import com.ssafy.ssabangpalbang.apartment.admin.dto.response.ApartmentDuplicateCheckResponse;
import com.ssafy.ssabangpalbang.apartment.admin.dto.response.ApartmentDuplicateCheckResponse.Candidate;
import com.ssafy.ssabangpalbang.apartment.admin.dto.response.ApartmentDuplicateCheckResponse.KaptLoadFailure;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * S15P31F104-223 중복 확인: 159 키(도로명·법정동+단지명·부분일치) 재사용, 같은 주소 다른 단지(개포주공6·7단지)는 후보로만
 * 보여 주기, K-apt 적재 실패 결손 일치는 KAPT_LOAD_FAILED 우선. 값은 모두 가짜다.
 */
@ExtendWith(MockitoExtension.class)
class ApartmentDuplicateCheckerTest {

    private static final String GANGNAM = "11680";
    private static final String GAEPO = "1168010300";
    private static final String DOGOK = "1168011800";
    private static final String GAEPO_ROAD = "서울특별시 강남구 개포로 311";

    @Mock
    private AdminApartmentRepository repository;

    private ApartmentDuplicateChecker checker;

    @BeforeEach
    void setUp() {
        checker = new ApartmentDuplicateChecker(repository);
    }

    @Test
    void 같은_도로명_키의_다른_단지는_ROAD_ADDRESS_후보로만_보여_준다() {
        givenApartments(apartment(7, "개포주공7단지", "서울특별시  강남구 개포로 311 (개포동)", GAEPO, ApartmentSource.KAPT));
        givenGaps();

        ApartmentDuplicateCheckResponse result = checker.check("개포주공6단지", GAEPO_ROAD, GAEPO);

        assertThat(result.verdict()).isEqualTo(DuplicateVerdict.DUPLICATE_SUSPECTED);
        assertThat(result.candidates()).containsExactly(new Candidate(
                7L, "개포주공7단지", "서울특별시  강남구 개포로 311 (개포동)", ApartmentSource.KAPT,
                DuplicateMatchedBy.ROAD_ADDRESS
        ));
        assertThat(result.kaptLoadFailures()).isEmpty();
        verify(repository).findApartmentsInDistrict(GANGNAM);
        verify(repository).findKaptLoadFailureGaps(GANGNAM);
    }

    @Test
    void 카카오_약칭_주소_입력도_정식_주소_단지와_ROAD_ADDRESS_후보다() {
        // 카카오 주소 검색 결과("서울 강남구 …")를 그대로 넣어도 K-apt 정식 주소와 같은 도로명 키다(2026-10-26 검토 B High).
        givenApartments(apartment(7, "개포주공7단지", "서울특별시 강남구 개포로 311", GAEPO, ApartmentSource.KAPT));
        givenGaps(new KaptLoadGapRow(
                901, "A99999999", "BASIC_INFO_NOT_FOUND", "전혀다른단지", GAEPO, "개포동", "서울특별시 강남구 개포로 311", null
        ));

        ApartmentDuplicateCheckResponse result = checker.check("개포주공6단지", "서울 강남구 개포로 311", GAEPO);

        assertThat(result.candidates()).extracting(Candidate::apartmentId, Candidate::matchedBy)
                .containsExactly(tuple(7L, DuplicateMatchedBy.ROAD_ADDRESS));
        assertThat(result.kaptLoadFailures()).extracting(KaptLoadFailure::kaptCode).containsExactly("A99999999");
        assertThat(result.verdict()).isEqualTo(DuplicateVerdict.KAPT_LOAD_FAILED);
    }

    @Test
    void 주소가_달라도_같은_법정동_정규화_단지명이_같으면_NAME_후보다() {
        givenApartments(apartment(11, "래미안 블레스티지 아파트", "서울특별시 강남구 개포로 999", GAEPO, ApartmentSource.MANUAL));
        givenGaps();

        ApartmentDuplicateCheckResponse result = checker.check("래미안블레스티지", "서울특별시 강남구 다른로 1", GAEPO);

        assertThat(result.candidates()).extracting(Candidate::apartmentId, Candidate::matchedBy, Candidate::source)
                .containsExactly(tuple(11L, DuplicateMatchedBy.NAME, ApartmentSource.MANUAL));
    }

    @Test
    void 같은_법정동에서_단지명_포함_관계면_NAME_PARTIAL_후보다() {
        givenApartments(
                apartment(21, "래미안블레스티지", "서울특별시 강남구 개포로 999", GAEPO, ApartmentSource.KAPT),
                apartment(22, "대치래미안", "서울특별시 강남구 개포로 998", DOGOK, ApartmentSource.KAPT)
        );
        givenGaps();

        ApartmentDuplicateCheckResponse result = checker.check("래미안", "서울특별시 강남구 다른로 1", GAEPO);

        assertThat(result.verdict()).isEqualTo(DuplicateVerdict.DUPLICATE_SUSPECTED);
        assertThat(result.candidates()).extracting(Candidate::apartmentId, Candidate::matchedBy)
                .as("다른 법정동은 이름이 겹쳐도 후보가 아니다")
                .containsExactly(tuple(21L, DuplicateMatchedBy.NAME_PARTIAL));
    }

    @Test
    void 한_글자_단지명은_부분일치로_보지_않는다() {
        givenApartments(apartment(31, "한신", "서울특별시 강남구 개포로 999", GAEPO, ApartmentSource.KAPT));
        givenGaps();

        ApartmentDuplicateCheckResponse result = checker.check("신", "서울특별시 강남구 다른로 1", GAEPO);

        assertThat(result.verdict()).isEqualTo(DuplicateVerdict.NO_CANDIDATE);
        assertThat(result.candidates()).isEmpty();
    }

    @Test
    void 기본정보_없음_결손과_법정동_단지명_키가_같으면_후보가_있어도_KAPT_LOAD_FAILED다() {
        givenApartments(apartment(7, "개포주공7단지", GAEPO_ROAD, GAEPO, ApartmentSource.KAPT));
        givenGaps(new KaptLoadGapRow(
                501, "A99000001", "BASIC_INFO_NOT_FOUND", "개포주공6단지", GAEPO, "개포동", null, null
        ));

        ApartmentDuplicateCheckResponse result = checker.check("개포 주공 6단지", GAEPO_ROAD, GAEPO);

        assertThat(result.verdict()).isEqualTo(DuplicateVerdict.KAPT_LOAD_FAILED);
        assertThat(result.candidates()).extracting(Candidate::apartmentId).containsExactly(7L);
        assertThat(result.kaptLoadFailures()).containsExactly(
                new KaptLoadFailure("A99000001", "개포주공6단지", "BASIC_INFO_NOT_FOUND", 501L)
        );
    }

    @Test
    void 좌표_실패_결손과_도로명_키가_같으면_KAPT_LOAD_FAILED다() {
        givenApartments();
        givenGaps(new KaptLoadGapRow(
                502, "A99000002", "GEOCODING_FAILED", "전혀다른이름", "1168010300", "개포동",
                "서울특별시 강남구 개포로 311", "서울특별시 강남구 개포동 12"
        ));

        ApartmentDuplicateCheckResponse result = checker.check("새단지", GAEPO_ROAD, GAEPO);

        assertThat(result.verdict()).isEqualTo(DuplicateVerdict.KAPT_LOAD_FAILED);
        assertThat(result.kaptLoadFailures()).extracting(KaptLoadFailure::gapId).containsExactly(502L);
    }

    @Test
    void K_apt_실패_결손은_부분일치로_막지_않는다() {
        givenApartments();
        givenGaps(new KaptLoadGapRow(
                503, "A99000003", "BASIC_INFO_NOT_FOUND", "래미안블레스티지", GAEPO, "개포동", null, null
        ));

        ApartmentDuplicateCheckResponse result = checker.check("래미안", "서울특별시 강남구 다른로 1", GAEPO);

        assertThat(result.verdict()).isEqualTo(DuplicateVerdict.NO_CANDIDATE);
    }

    @Test
    void 후보도_결손도_없으면_NO_CANDIDATE다() {
        givenApartments(apartment(41, "다른단지", "서울특별시 강남구 다른로 77", GAEPO, ApartmentSource.KAPT));
        givenGaps();

        ApartmentDuplicateCheckResponse result = checker.check("새단지", GAEPO_ROAD, GAEPO);

        assertThat(result.verdict()).isEqualTo(DuplicateVerdict.NO_CANDIDATE);
        assertThat(result.candidates()).isEmpty();
        assertThat(result.kaptLoadFailures()).isEmpty();
    }

    @Test
    void 지번_주소_입력은_도로명_키를_만들지_않고_단지명으로만_비교한다() {
        givenApartments(apartment(51, "개포주공7단지", "서울특별시 강남구 개포동 12", GAEPO, ApartmentSource.KAPT));
        givenGaps();

        ApartmentDuplicateCheckResponse result = checker.check("새단지", "서울특별시 강남구 개포동 12", GAEPO);

        assertThat(result.verdict()).isEqualTo(DuplicateVerdict.NO_CANDIDATE);
    }

    @Test
    void 병합된_단지는_흡수_별칭의_도로명으로도_대표_아파트_1건을_후보로_낸다() {
        givenApartments(apartment(61, "개포우성101동", "서울특별시 강남구 개포로 401", GAEPO, ApartmentSource.KAPT));
        when(repository.findAbsorbedAliasesInDistrict(GANGNAM)).thenReturn(List.of(
                new AbsorbedAliasRow(61, "개포우성102동", GAEPO_ROAD, "개포동", GAEPO)
        ));
        givenGaps();

        ApartmentDuplicateCheckResponse result = checker.check("새로운단지", GAEPO_ROAD, GAEPO);

        assertThat(result.candidates()).containsExactly(new Candidate(
                61L, "개포우성101동", "서울특별시 강남구 개포로 401", ApartmentSource.KAPT, DuplicateMatchedBy.ROAD_ADDRESS
        ));
    }

    @Test
    void 대표가_부분일치이고_별칭이_단지명_일치면_더_강한_NAME으로_낸다() {
        givenApartments(apartment(62, "개포우성", "서울특별시 강남구 개포로 401", GAEPO, ApartmentSource.KAPT));
        when(repository.findAbsorbedAliasesInDistrict(GANGNAM)).thenReturn(List.of(
                new AbsorbedAliasRow(62, "개포우성102동", "서울특별시 강남구 개포로 402", "개포동", GAEPO)
        ));
        givenGaps();

        ApartmentDuplicateCheckResponse result = checker.check("개포우성102동", "서울특별시 강남구 다른로 1", GAEPO);

        assertThat(result.candidates()).extracting(Candidate::apartmentId, Candidate::matchedBy)
                .containsExactly(tuple(62L, DuplicateMatchedBy.NAME));
    }

    private void givenApartments(ApartmentKeyRow... rows) {
        when(repository.findApartmentsInDistrict(GANGNAM)).thenReturn(List.of(rows));
    }

    private void givenGaps(KaptLoadGapRow... rows) {
        when(repository.findKaptLoadFailureGaps(GANGNAM)).thenReturn(List.of(rows));
    }

    private static ApartmentKeyRow apartment(
            long id,
            String name,
            String address,
            String legalDongCode,
            ApartmentSource source
    ) {
        String dongName = GAEPO.equals(legalDongCode) ? "개포동" : "도곡동";
        return new ApartmentKeyRow(id, name, address, dongName, legalDongCode, source);
    }
}

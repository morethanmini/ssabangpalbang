package com.ssafy.ssabangpalbang.apartment.admin;

import com.ssafy.ssabangpalbang.apartment.admin.AdminApartmentRepository.ApartmentKeyRow;
import com.ssafy.ssabangpalbang.apartment.admin.AdminApartmentRepository.KaptLoadGapRow;
import com.ssafy.ssabangpalbang.apartment.admin.domain.DuplicateMatchedBy;
import com.ssafy.ssabangpalbang.apartment.admin.dto.response.ApartmentDuplicateCheckResponse;
import com.ssafy.ssabangpalbang.apartment.admin.dto.response.ApartmentDuplicateCheckResponse.Candidate;
import com.ssafy.ssabangpalbang.apartment.admin.dto.response.ApartmentDuplicateCheckResponse.KaptLoadFailure;
import com.ssafy.ssabangpalbang.apartment.dataload.support.RoadAddressKey;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentNameKey;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 수동 등록 전 중복 확인(S15P31F104-223). 같은 시군구({@code legalDongCode} 앞 5자리) 안에서 159 매칭 키를 그대로 쓴다.
 *
 * <ul>
 *   <li>기존 단지 후보(K-apt·수동): 도로명 키({@link RoadAddressKey}) 일치 → {@code ROAD_ADDRESS}, 같은 법정동 정규화 단지명
 *       ({@link ApartmentNameKey}) 일치 → {@code NAME}, 같은 법정동 단지명 포함 관계(양쪽 2자 이상) → {@code NAME_PARTIAL}.
 *       한 단지가 여러 키로 맞으면 앞의 것을 쓴다.</li>
 *   <li>K-apt 적재 실패 결손({@code BASIC_INFO_NOT_FOUND}·{@code GEOCODING_FAILED}, PENDING): payload의 도로명·지번 주소
 *       도로명 키 또는 {@code bjdCode}+{@code kaptName} 단지명 키가 같은 것. 등록을 무조건 막으므로 부분일치는 쓰지 않는다.</li>
 * </ul>
 *
 * <p>입력 단지명의 동 접두사는 비교 대상 단지(결손)의 동 이름으로 뗀다. 같은 법정동끼리만 비교하므로 같은 동 이름이다.
 * 같은 주소라는 이유만으로 같은 단지로 확정하지 않는다(후보로 보여 줄 뿐이다, 개포주공6·7단지).
 */
@Component
@RequiredArgsConstructor
public class ApartmentDuplicateChecker {

    private static final int MIN_PARTIAL_NAME_LENGTH = 2;

    private final AdminApartmentRepository repository;

    /** @param legalDongCode 숫자 10자리(호출자가 검증한다) */
    public ApartmentDuplicateCheckResponse check(String name, String address, String legalDongCode) {
        String districtCode = legalDongCode.substring(0, 5);
        String roadPart = RoadAddressKey.fromFullAddress(address);

        List<Candidate> candidates = new ArrayList<>();
        for (ApartmentKeyRow apartment : repository.findApartmentsInDistrict(districtCode)) {
            DuplicateMatchedBy matchedBy = matchApartment(
                    name, roadPart, legalDongCode,
                    apartment.name(), apartment.address(), apartment.dongName(), apartment.legalDongCode()
            );
            if (matchedBy != null) {
                candidates.add(new Candidate(
                        apartment.id(), apartment.name(), apartment.address(), apartment.source(), matchedBy
                ));
            }
        }

        List<KaptLoadFailure> failures = new ArrayList<>();
        for (KaptLoadGapRow gap : repository.findKaptLoadFailureGaps(districtCode)) {
            if (matchesKaptLoadFailure(name, roadPart, legalDongCode, gap)) {
                failures.add(new KaptLoadFailure(gap.kaptCode(), gap.kaptName(), gap.reasonCode(), gap.id()));
            }
        }
        return ApartmentDuplicateCheckResponse.of(candidates, failures);
    }

    private static DuplicateMatchedBy matchApartment(
            String name,
            String roadPart,
            String legalDongCode,
            String apartmentName,
            String apartmentAddress,
            String apartmentDongName,
            String apartmentLegalDongCode
    ) {
        if (!roadPart.isEmpty() && roadPart.equals(RoadAddressKey.fromFullAddress(apartmentAddress))) {
            return DuplicateMatchedBy.ROAD_ADDRESS;
        }
        if (!legalDongCode.equals(trim(apartmentLegalDongCode))) {
            return null;
        }
        String inputKey = ApartmentNameKey.of(name, apartmentDongName);
        String apartmentKey = ApartmentNameKey.of(apartmentName, apartmentDongName);
        if (inputKey.isEmpty() || apartmentKey.isEmpty()) {
            return null;
        }
        if (inputKey.equals(apartmentKey)) {
            return DuplicateMatchedBy.NAME;
        }
        if (inputKey.length() >= MIN_PARTIAL_NAME_LENGTH
                && apartmentKey.length() >= MIN_PARTIAL_NAME_LENGTH
                && (inputKey.contains(apartmentKey) || apartmentKey.contains(inputKey))) {
            return DuplicateMatchedBy.NAME_PARTIAL;
        }
        return null;
    }

    private static boolean matchesKaptLoadFailure(
            String name,
            String roadPart,
            String legalDongCode,
            KaptLoadGapRow gap
    ) {
        if (!roadPart.isEmpty()
                && (roadPart.equals(RoadAddressKey.fromFullAddress(gap.doroJuso()))
                || roadPart.equals(RoadAddressKey.fromFullAddress(gap.kaptAddr())))) {
            return true;
        }
        if (!legalDongCode.equals(trim(gap.bjdCode()))) {
            return false;
        }
        String inputKey = ApartmentNameKey.of(name, gap.dongName());
        return !inputKey.isEmpty() && inputKey.equals(ApartmentNameKey.of(gap.kaptName(), gap.dongName()));
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }
}

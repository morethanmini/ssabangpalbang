package com.ssafy.ssabangpalbang.apartment.admin;

import com.ssafy.ssabangpalbang.apartment.admin.dto.response.ApartmentGeocodeResponse;
import com.ssafy.ssabangpalbang.apartment.dataload.client.ExternalApiException;
import com.ssafy.ssabangpalbang.apartment.dataload.client.KakaoGeocodingClient;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.GeocodingCandidate;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 관리자 수동 등록용 주소 검색(카카오, S15P31F104-223). 후보 여러 개와 법정동코드({@code b_code})를 돌려주고, 등록·수정 때
 * 주소의 법정동이 입력 법정동코드와 같은지 확인한다.
 *
 * <p>카카오 호출 실패는 {@code APARTMENT_GEOCODING_UNAVAILABLE}(503)이다. 로그에는 {@link ExternalApiException}의 안전한
 * 메시지만 남긴다(키·URL 원문 없음).
 */
@Service
@RequiredArgsConstructor
public class AdminGeocodingService {

    static final int MAX_CANDIDATES = 5;

    private static final Logger log = LoggerFactory.getLogger(AdminGeocodingService.class);

    private final KakaoGeocodingClient geocodingClient;

    public ApartmentGeocodeResponse geocode(String address) {
        return new ApartmentGeocodeResponse(search(address).stream()
                .map(candidate -> new ApartmentGeocodeResponse.Candidate(
                        candidate.roadAddress(),
                        candidate.jibunAddress(),
                        candidate.legalDongCode(),
                        candidate.latitude(),
                        candidate.longitude()
                ))
                .toList());
    }

    /**
     * 주소를 검색해 결과가 있으면, 결과 중 하나의 법정동코드가 입력 값과 같아야 한다. 결과가 없으면(카카오에 아직 없는 신축 단지 등)
     * 관리자가 좌표를 직접 넣은 것으로 보고 검사하지 않는다.
     *
     * @throws BusinessException {@code APARTMENT_LEGAL_DONG_MISMATCH}(400), {@code APARTMENT_GEOCODING_UNAVAILABLE}(503)
     */
    public void verifyLegalDong(String address, String legalDongCode) {
        List<GeocodingCandidate> candidates = search(address);
        if (candidates.isEmpty()) {
            return;
        }
        boolean matched = candidates.stream()
                .anyMatch(candidate -> Objects.equals(legalDongCode, candidate.legalDongCode()));
        if (!matched) {
            List<String> geocoded = candidates.stream()
                    .map(GeocodingCandidate::legalDongCode)
                    .filter(Objects::nonNull)
                    .distinct()
                    .toList();
            throw new BusinessException(
                    ErrorCode.APARTMENT_LEGAL_DONG_MISMATCH,
                    Map.of(
                            "field", "legalDongCode",
                            "reason", "주소 검색 결과의 법정동코드와 다릅니다.",
                            "geocodedLegalDongCodes", geocoded
                    )
            );
        }
    }

    private List<GeocodingCandidate> search(String address) {
        try {
            return geocodingClient.findCandidates(address, MAX_CANDIDATES);
        } catch (ExternalApiException exception) {
            log.warn("[admin-apartment] 주소 검색 실패 · {}", exception.getMessage());
            throw new BusinessException(ErrorCode.APARTMENT_GEOCODING_UNAVAILABLE);
        }
    }
}

package com.ssafy.ssabangpalbang.apartment.admin.transaction;

import com.ssafy.ssabangpalbang.apartment.admin.transaction.AptSeqGeocodeRepository.CacheRow;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.AptSeqGeocodeRepository.CacheWrite;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.AptSeqGeocodeRepository.PendingGapRow;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.AptSeqRepresentativeAddress.Representative;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.request.GeocodeRefreshRequest;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.GapRecommendationResponse;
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
import java.util.Objects;
import java.util.Optional;

/**
 * aptSeq 묶음 대표 주소 → 카카오 좌표 → 캐시({@code apt_seq_geocode}) 쓰기. 관리자 POST와 내부 백필이 함께 쓴다.
 *
 * <p>순서: 대표 주소 계산 → 원문·결손이 하나도 없으면 저장 없이 {@code NO_ADDRESS} → 주소 없음 {@code NO_ADDRESS} → 법정동에 단지 없음
 * {@code SKIPPED_NO_APARTMENT}(호출 0) → 캐시가 {@code GEOCODED}/{@code NOT_FOUND}이고 force 아님·대표 주소 같음이면 원문 최대 id만 갱신 →
 * 지번 검색 결과 중 {@code b_code}가 대표 법정동과 같은 첫 결과 → 없으면 도로명으로 한 번 더 → {@code GEOCODED}/{@code NOT_FOUND}.
 * aptSeq당 카카오 호출은 최대 2회다.
 *
 * <p>매칭·결손·규칙을 바꾸지 않으므로 {@code IngestJobRunner.runExclusive} 잠금을 쓰지 않는다. 카카오 실패는 {@code FAILED}로 저장하고,
 * 로그에는 {@link ExternalApiException}의 안전한 메시지만 남긴다(키·Authorization·URL·주소 없음).
 */
@Service
@RequiredArgsConstructor
public class AptSeqGeocodeService {

    static final int KAKAO_CANDIDATE_LIMIT = 10;

    private static final Logger log = LoggerFactory.getLogger(AptSeqGeocodeService.class);

    private final AptSeqGeocodeRepository repository;
    private final KakaoGeocodingClient geocodingClient;
    private final GapRecommendationProperties properties;
    private final GapRecommendationQueryService queryService;

    /**
     * 관리자 POST: 다시 계산하고 GET과 같은 형식으로 돌려준다.
     *
     * @throws BusinessException 400 {@code field=aptSeq}, 503 {@code APARTMENT_GEOCODING_UNAVAILABLE}(카카오 실패, 캐시는 FAILED)
     */
    public GapRecommendationResponse geocode(String rawAptSeq, GeocodeRefreshRequest request) {
        String aptSeq = GapRecommendationQueryService.aptSeq(rawAptSeq);
        Outcome outcome = refresh(aptSeq, request.force());
        if (outcome.status() == AptSeqGeocodeStatus.FAILED) {
            throw new BusinessException(ErrorCode.APARTMENT_GEOCODING_UNAVAILABLE);
        }
        return queryService.assemble(aptSeq).withGeocodeCalled(outcome.geocodeCalled());
    }

    /** 대표 주소를 다시 계산하고 필요하면 카카오를 불러 캐시를 쓴다. 카카오 실패도 예외 없이 {@code FAILED} 결과다. */
    public Outcome refresh(String aptSeq, boolean force) {
        List<String> sources = repository.findLatestSourcePayloads(aptSeq);
        Long sourceMaxId = sources.isEmpty() ? null : repository.findSourceMaxId(aptSeq);
        List<String> payloads = sources.isEmpty()
                ? repository.findPendingGaps(aptSeq).stream().map(PendingGapRow::payloadJson).toList()
                : sources;
        if (payloads.isEmpty()) {
            return done(aptSeq, new Outcome(AptSeqGeocodeStatus.NO_ADDRESS, 0, false, false));
        }
        Representative representative = AptSeqRepresentativeAddress.of(Representative.parse(payloads));
        if (!representative.hasAddress()) {
            repository.upsert(write(aptSeq, AptSeqGeocodeStatus.NO_ADDRESS, representative, sourceMaxId, null, null, null));
            return done(aptSeq, new Outcome(AptSeqGeocodeStatus.NO_ADDRESS, 0, false, true));
        }
        if (!repository.existsApartmentInLegalDong(representative.legalDongCode(), properties.isIncludeManual())) {
            repository.upsert(write(aptSeq, AptSeqGeocodeStatus.SKIPPED_NO_APARTMENT, representative, sourceMaxId, null, null,
                    null));
            return done(aptSeq, new Outcome(AptSeqGeocodeStatus.SKIPPED_NO_APARTMENT, 0, false, true));
        }
        Optional<CacheRow> cache = repository.find(aptSeq);
        if (!force && cache.isPresent() && reusable(cache.get(), representative)) {
            repository.updateSourceMaxId(aptSeq, sourceMaxId);
            return done(aptSeq, new Outcome(cache.get().status(), 0, true, true));
        }

        int calls = 0;
        try {
            if (representative.jibunAddress() != null) {
                calls++;
                Optional<GeocodingCandidate> match = sameLegalDong(representative.jibunAddress(), representative.legalDongCode());
                if (match.isPresent()) {
                    repository.upsert(write(aptSeq, AptSeqGeocodeStatus.GEOCODED, representative, sourceMaxId, "JIBUN",
                            match.get(), null));
                    return done(aptSeq, new Outcome(AptSeqGeocodeStatus.GEOCODED, calls, false, true));
                }
            }
            if (representative.roadAddress() != null) {
                calls++;
                Optional<GeocodingCandidate> match = sameLegalDong(representative.roadAddress(), representative.legalDongCode());
                if (match.isPresent()) {
                    repository.upsert(write(aptSeq, AptSeqGeocodeStatus.GEOCODED, representative, sourceMaxId, "ROAD",
                            match.get(), null));
                    return done(aptSeq, new Outcome(AptSeqGeocodeStatus.GEOCODED, calls, false, true));
                }
            }
        } catch (ExternalApiException exception) {
            String errorCode = exception.getHttpStatus() == null ? "KAKAO_IO" : "KAKAO_HTTP_" + exception.getHttpStatus();
            repository.upsert(write(aptSeq, AptSeqGeocodeStatus.FAILED, representative, sourceMaxId, null, null, errorCode));
            log.warn("[gap-geocode] aptSeq={} status={} calls={} · {}",
                    aptSeq, AptSeqGeocodeStatus.FAILED, calls, exception.getMessage());
            return new Outcome(AptSeqGeocodeStatus.FAILED, calls, false, true);
        }
        repository.upsert(write(aptSeq, AptSeqGeocodeStatus.NOT_FOUND, representative, sourceMaxId, null, null, null));
        return done(aptSeq, new Outcome(AptSeqGeocodeStatus.NOT_FOUND, calls, false, true));
    }

    /** 다시 부르지 않아도 되는 캐시: 이미 카카오 결과가 있고(GEOCODED·NOT_FOUND) 대표 주소가 같다. FAILED·SKIPPED·NO_ADDRESS는 다시 계산한다. */
    private static boolean reusable(CacheRow cache, Representative representative) {
        return (cache.status() == AptSeqGeocodeStatus.GEOCODED || cache.status() == AptSeqGeocodeStatus.NOT_FOUND)
                && representative.sameAddress(cache.jibunAddress(), cache.roadAddress(), cache.legalDongCode());
    }

    /** 카카오 결과 중 {@code address.b_code}가 대표 법정동과 같은 첫 결과. 다른 법정동 좌표는 쓰지 않는다. */
    private Optional<GeocodingCandidate> sameLegalDong(String query, String legalDongCode) {
        return geocodingClient.findCandidates(query, KAKAO_CANDIDATE_LIMIT).stream()
                .filter(candidate -> Objects.equals(legalDongCode, candidate.legalDongCode()))
                .filter(candidate -> candidate.latitude() != null && candidate.longitude() != null)
                .findFirst();
    }

    private static Outcome done(String aptSeq, Outcome outcome) {
        log.info("[gap-geocode] aptSeq={} status={} calls={}", aptSeq, outcome.status(), outcome.kakaoCalls());
        return outcome;
    }

    private static CacheWrite write(
            String aptSeq,
            AptSeqGeocodeStatus status,
            Representative representative,
            Long sourceMaxId,
            String addressKind,
            GeocodingCandidate match,
            String errorCode
    ) {
        String kakaoAddress = null;
        if (match != null) {
            kakaoAddress = "JIBUN".equals(addressKind)
                    ? Objects.requireNonNullElse(match.jibunAddress(), match.roadAddress())
                    : Objects.requireNonNullElse(match.roadAddress(), match.jibunAddress());
        }
        return new CacheWrite(
                aptSeq,
                status,
                addressKind,
                representative.legalDongCode(),
                representative.legalDongName(),
                representative.jibunAddress(),
                representative.jibunCount(),
                representative.roadAddress(),
                representative.roadCount(),
                representative.addressTotal(),
                match == null ? null : match.longitude(),
                match == null ? null : match.latitude(),
                kakaoAddress,
                match == null ? null : match.buildingName(),
                sourceMaxId,
                errorCode
        );
    }

    /**
     * @param status        이번 계산 결과(캐시를 쓰지 않은 "원문·결손 없음"도 {@code NO_ADDRESS})
     * @param kakaoCalls    이번 계산의 카카오 호출 수
     * @param unchanged     대표 주소가 같아 원문 최대 id만 갱신했다
     * @param cached        캐시를 쓰거나 갱신했다
     */
    public record Outcome(AptSeqGeocodeStatus status, int kakaoCalls, boolean unchanged, boolean cached) {

        public boolean geocodeCalled() {
            return kakaoCalls > 0;
        }
    }
}

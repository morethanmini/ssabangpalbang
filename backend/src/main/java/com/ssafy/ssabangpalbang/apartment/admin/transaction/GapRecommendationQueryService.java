package com.ssafy.ssabangpalbang.apartment.admin.transaction;

import com.ssafy.ssabangpalbang.apartment.admin.transaction.AptSeqGeocodeRepository.ApartmentRow;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.AptSeqGeocodeRepository.CacheRow;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.AptSeqGeocodeRepository.PendingGapRow;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.AptSeqRepresentativeAddress.Representative;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.GapRecommendationRanker.Point;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.GapRecommendationRanker.Ranked;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.GapRecommendationRanker.Ranking;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.GapRecommendationResponse;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.GapRecommendationResponse.Candidate;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.GapRecommendationResponse.Failure;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.GapRecommendationResponse.Geocode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 미매칭 aptSeq 묶음 거리 추천 조회(관리자 GET). 카카오를 부르지 않고 캐시·DB를 바꾸지 않는다.
 *
 * <p>캐시({@code apt_seq_geocode})에는 대표 주소와 카카오 좌표만 있다. 후보·근거는 요청마다 현재 {@code apartment}(같은 법정동, 병합으로 지워진
 * 행은 없다)·{@code apartment_transaction}·{@code apartment_match_rule}·PENDING 결손에서 계산하므로 단지 좌표·병합·규칙이 바뀌어도 캐시를 지울 필요가
 * 없다. 후보 법정동·좌표는 캐시 값이다(대표 주소가 바뀌어 {@code stale}이어도 이전 좌표·후보를 그대로 보여 준다).
 */
@Service
@RequiredArgsConstructor
public class GapRecommendationQueryService {

    private final AptSeqGeocodeRepository repository;
    private final GapRecommendationProperties properties;

    public GapRecommendationResponse getRecommendations(String aptSeq) {
        return assemble(aptSeq(aptSeq));
    }

    /** 경로 aptSeq 검증. 공백이거나 20자를 넘으면 400 {@code field=aptSeq}. */
    static String aptSeq(String value) {
        String normalized = AdminTransactionQueryParameters.aptSeq(value);
        if (normalized == null) {
            throw AdminTransactionQueryParameters.invalid("aptSeq", "aptSeq를 입력해 주세요.");
        }
        return normalized;
    }

    /** 검증된 aptSeq의 응답(GET·POST 공용, {@code geocodeCalled=false}). */
    GapRecommendationResponse assemble(String aptSeq) {
        Optional<CacheRow> cache = repository.find(aptSeq);
        List<PendingGapRow> pendingGaps = repository.findPendingGaps(aptSeq);
        List<String> sources = repository.findLatestSourcePayloads(aptSeq);
        List<String> payloads = sources.isEmpty()
                ? pendingGaps.stream().map(PendingGapRow::payloadJson).toList()
                : sources;
        Representative representative = payloads.isEmpty()
                ? null
                : AptSeqRepresentativeAddress.of(Representative.parse(payloads));
        int maxDistance = properties.getMaxDistanceMeters();

        if (cache.isEmpty()) {
            String status = representative == null ? AptSeqGeocodeStatus.NO_ADDRESS.name() : AptSeqGeocodeStatus.NOT_GEOCODED;
            return new GapRecommendationResponse(aptSeq, status, false, false, representative(representative, null),
                    null, List.of(), null, null, 0, maxDistance, null);
        }
        CacheRow row = cache.get();
        boolean stale = stale(row, representative);
        if (row.status() == AptSeqGeocodeStatus.FAILED) {
            return new GapRecommendationResponse(aptSeq, row.status().name(), stale, false,
                    representative(representative, null), null, List.of(), null, null, 0, maxDistance,
                    new Failure(row.errorCode(), row.attemptCount(), row.geocodedAt()));
        }
        if (row.status() == AptSeqGeocodeStatus.SKIPPED_NO_APARTMENT) {
            return new GapRecommendationResponse(aptSeq, row.status().name(), stale, false,
                    representative(representative, null), null, List.of(), GapRecommendationRanker.NO_APARTMENT_IN_LEGAL_DONG,
                    null, 0, maxDistance, null);
        }
        if (row.status() != AptSeqGeocodeStatus.GEOCODED) {
            return new GapRecommendationResponse(aptSeq, row.status().name(), stale, false,
                    representative(representative, null), null, List.of(), null, null, 0, maxDistance, null);
        }

        List<ApartmentRow> apartments = repository.findApartmentsInLegalDong(row.legalDongCode(), properties.isIncludeManual());
        Ranking ranking = GapRecommendationRanker.rank(
                row.latitude(),
                row.longitude(),
                apartments.stream().map(GapRecommendationQueryService::point).toList(),
                maxDistance,
                series -> representative == null ? 0 : representative.dongSeriesCount(series),
                representative == null ? null : representative.buildYear()
        );
        List<Candidate> candidates = List.of();
        if (!ranking.top().isEmpty()) {
            Map<Long, ApartmentRow> byId = apartments.stream()
                    .collect(Collectors.toMap(ApartmentRow::id, Function.identity()));
            Map<Long, Integer> linked = repository.countLinkedTransactions(aptSeq);
            Set<Long> removedRules = repository.findRemovedRuleApartmentIds(aptSeq);
            Set<Long> matcherCandidates = new HashSet<>();
            pendingGaps.forEach(gap -> matcherCandidates.addAll(
                    TransactionGapPayloads.candidateApartmentIds(gap.reasonDetail())
            ));
            candidates = ranking.top().stream()
                    .map(ranked -> candidate(ranked, byId.get(ranked.apartment().id()), linked, matcherCandidates, removedRules))
                    .toList();
        }
        return new GapRecommendationResponse(
                aptSeq,
                row.status().name(),
                stale,
                false,
                representative(representative, row.addressKind()),
                new Geocode(row.latitude(), row.longitude(), row.kakaoAddress(), row.buildingName(), row.geocodedAt()),
                candidates,
                ranking.emptyReason(),
                ranking.nearestDistanceMeters(),
                ranking.hiddenTiedCount(),
                maxDistance,
                null
        );
    }

    /**
     * 캐시가 낡았는지: 지금 대표 주소(지번·도로명·법정동)가 캐시와 다르거나, {@code SKIPPED_NO_APARTMENT}인데 지금 그 법정동에 단지가 있다.
     * 지금 원문·결손이 하나도 없으면 다시 계산할 것이 없어 false.
     */
    private boolean stale(CacheRow row, Representative representative) {
        if (representative == null) {
            return false;
        }
        if (!representative.sameAddress(row.jibunAddress(), row.roadAddress(), row.legalDongCode())) {
            return true;
        }
        return row.status() == AptSeqGeocodeStatus.SKIPPED_NO_APARTMENT
                && repository.existsApartmentInLegalDong(row.legalDongCode(), properties.isIncludeManual());
    }

    static Point point(ApartmentRow apartment) {
        return new Point(apartment.id(), apartment.name(), apartment.latitude(), apartment.longitude(),
                apartment.completionYearMonth());
    }

    private static GapRecommendationResponse.Representative representative(Representative value, String addressKind) {
        if (value == null) {
            return null;
        }
        return new GapRecommendationResponse.Representative(
                addressKind,
                value.jibunAddress(),
                value.jibunCount(),
                value.roadAddress(),
                value.roadCount(),
                value.addressTotal(),
                value.legalDongCode(),
                value.legalDongName(),
                value.buildYear(),
                value.numericDongCount()
        );
    }

    private static Candidate candidate(
            Ranked ranked,
            ApartmentRow apartment,
            Map<Long, Integer> linked,
            Set<Long> matcherCandidates,
            Set<Long> removedRules
    ) {
        return new Candidate(
                ranked.rank(),
                apartment.id(),
                apartment.name(),
                apartment.address(),
                apartment.source(),
                apartment.legalDongCode(),
                apartment.dongName(),
                apartment.completionYearMonth(),
                apartment.latitude(),
                apartment.longitude(),
                ranked.distanceMeters(),
                ranked.distanceTied(),
                ranked.buildYearDiff(),
                ranked.complexNumber(),
                ranked.dongSeriesMatchCount(),
                linked.getOrDefault(apartment.id(), 0),
                matcherCandidates.contains(apartment.id()),
                removedRules.contains(apartment.id())
        );
    }
}

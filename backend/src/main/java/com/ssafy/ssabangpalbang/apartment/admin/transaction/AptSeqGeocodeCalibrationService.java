package com.ssafy.ssabangpalbang.apartment.admin.transaction;

import com.ssafy.ssabangpalbang.apartment.admin.transaction.AptSeqGeocodeRepository.ApartmentRow;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.AptSeqGeocodeRepository.CacheRow;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.AptSeqGeocodeRepository.CalibrationRow;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.AptSeqGeocodeRepository.PendingGapRow;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.AptSeqRepresentativeAddress.Representative;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.GapRecommendationRanker.Ranked;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.GapRecommendationRanker.Ranking;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.GeocodeCalibrationResponse;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.GeocodeCalibrationResponse.DistancePercentiles;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.GeocodeCalibrationResponse.GapPercentiles;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 거리 추천 보정 측정(T-CAL) 집계. 표본 = 캐시가 있고 저장 거래가 단지 1개에만 연결된 aptSeq, 정답 = 그 단지. 카카오를 부르지 않고 쓰지 않는다.
 *
 * <p>LINKED 표본은 도로명으로 이미 매칭된 쉬운 단지에 치우친다(정답이 K-apt에 있음이 보장됨). 정답 거리 분포·동률 빈도·법정동 밖 비율을 재는 데 쓰고,
 * K-apt 미가입 묶음에서 추천이 틀릴 비율을 재는 데는 쓰지 않는다. 응답에는 주소·단지명을 넣지 않는다.
 */
@Service
@RequiredArgsConstructor
public class AptSeqGeocodeCalibrationService {

    private static final double TIE_METERS = 1.0;

    private final AptSeqGeocodeRepository repository;
    private final GapRecommendationProperties properties;

    public GeocodeCalibrationResponse calibrate() {
        int maxDistance = properties.getMaxDistanceMeters();
        Map<String, List<ApartmentRow>> apartmentsByLegalDong = new HashMap<>();
        Map<String, Integer> byStatus = new LinkedHashMap<>();
        for (AptSeqGeocodeStatus status : AptSeqGeocodeStatus.values()) {
            byStatus.put(status.name(), 0);
        }
        Map<String, Integer> buildYearDiffs = new LinkedHashMap<>();
        for (String bucket : List.of("0", "1", "2", "3+", "null")) {
            buildYearDiffs.put(bucket, 0);
        }
        List<Integer> correctDistances = new ArrayList<>();
        List<Integer> rank1Gaps = new ArrayList<>();
        int sampleSize = 0;
        int outside = 0;
        int rank1 = 0;
        int rank2 = 0;
        int rank3 = 0;
        int beyondTop3 = 0;
        int beyondRadius = 0;
        int rank1Tied = 0;
        int rank1TiedByDongSeries = 0;
        int buildingNamePresent = 0;

        for (CalibrationRow sample : repository.findCalibrationSamples()) {
            CacheRow cache = sample.cache();
            sampleSize++;
            byStatus.merge(cache.status().name(), 1, Integer::sum);
            if (cache.buildingName() != null) {
                buildingNamePresent++;
            }
            if (cache.status() != AptSeqGeocodeStatus.GEOCODED) {
                continue;
            }
            Representative representative = representative(cache.aptSeq());
            String buildYear = representative == null ? null : representative.buildYear();
            correctDistances.add((int) Math.round(GapRecommendationRanker.haversineMeters(
                    cache.latitude(), cache.longitude(), sample.correctLatitude(), sample.correctLongitude()
            )));
            Integer diff = GapRecommendationRanker.buildYearDiff(buildYear, sample.correctCompletionYearMonth());
            buildYearDiffs.merge(diff == null ? "null" : diff >= 3 ? "3+" : diff.toString(), 1, Integer::sum);

            List<ApartmentRow> apartments = apartmentsByLegalDong.computeIfAbsent(cache.legalDongCode(),
                    code -> repository.findApartmentsInLegalDong(code, properties.isIncludeManual()));
            Ranking ranking = GapRecommendationRanker.rank(
                    cache.latitude(),
                    cache.longitude(),
                    apartments.stream().map(GapRecommendationQueryService::point).toList(),
                    maxDistance,
                    series -> representative == null ? 0 : representative.dongSeriesCount(series),
                    buildYear
            );
            List<Ranked> within = ranking.withinRadius();
            int position = position(within, sample.correctApartmentId());
            if (!within.isEmpty() && within.get(0).distanceTied()) {
                rank1Tied++;
                if (position == 1 && wonByDongSeries(within)) {
                    rank1TiedByDongSeries++;
                }
            }
            if (!Objects.equals(cache.legalDongCode(), sample.correctLegalDongCode())) {
                outside++;
                continue;
            }
            switch (position) {
                case -1 -> beyondRadius++;
                case 1 -> rank1++;
                case 2 -> rank2++;
                case 3 -> rank3++;
                default -> beyondTop3++;
            }
            if (position == 1 && within.size() >= 2) {
                rank1Gaps.add(within.get(1).distanceMeters() - within.get(0).distanceMeters());
            }
        }

        return new GeocodeCalibrationResponse(
                sampleSize,
                byStatus,
                outside,
                rank1,
                rank2,
                rank3,
                beyondTop3,
                beyondRadius,
                rank1Tied,
                rank1TiedByDongSeries,
                new DistancePercentiles(
                        percentile(correctDistances, 50),
                        percentile(correctDistances, 90),
                        percentile(correctDistances, 95),
                        percentile(correctDistances, 99),
                        percentile(correctDistances, 100)
                ),
                new GapPercentiles(percentile(rank1Gaps, 10), percentile(rank1Gaps, 50)),
                buildYearDiffs,
                buildingNamePresent
        );
    }

    private Representative representative(String aptSeq) {
        List<String> payloads = repository.findLatestSourcePayloads(aptSeq);
        if (payloads.isEmpty()) {
            payloads = repository.findPendingGaps(aptSeq).stream().map(PendingGapRow::payloadJson).toList();
        }
        return payloads.isEmpty() ? null : AptSeqRepresentativeAddress.of(Representative.parse(payloads));
    }

    /** 반경 안 정렬에서 정답의 순위(1부터). 반경 안에 없으면 -1. */
    private static int position(List<Ranked> within, long apartmentId) {
        for (Ranked ranked : within) {
            if (ranked.apartment().id() == apartmentId) {
                return ranked.rank();
            }
        }
        return -1;
    }

    /** 1위가 동률이고, 1m 미만 차이의 다른 후보보다 동 번호 일치 건수가 많아 1위가 됐다. */
    private static boolean wonByDongSeries(List<Ranked> within) {
        Ranked first = within.get(0);
        int firstCount = first.dongSeriesMatchCount() == null ? 0 : first.dongSeriesMatchCount();
        for (Ranked other : within.subList(1, within.size())) {
            if (Math.abs(other.rawDistance() - first.rawDistance()) < TIE_METERS) {
                int otherCount = other.dongSeriesMatchCount() == null ? 0 : other.dongSeriesMatchCount();
                if (otherCount >= firstCount) {
                    return false;
                }
            }
        }
        return true;
    }

    /** nearest-rank 백분위. 값이 없으면 null. */
    static Integer percentile(List<Integer> values, int percent) {
        if (values.isEmpty()) {
            return null;
        }
        List<Integer> sorted = values.stream().sorted().toList();
        int index = (int) Math.ceil(percent / 100.0 * sorted.size()) - 1;
        return sorted.get(Math.max(0, Math.min(index, sorted.size() - 1)));
    }
}

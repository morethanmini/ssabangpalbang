package com.ssafy.ssabangpalbang.apartment.admin.transaction;

import com.ssafy.ssabangpalbang.apartment.admin.transaction.GapRecommendationRanker.Point;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.GapRecommendationRanker.Ranked;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.GapRecommendationRanker.Ranking;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 거리 추천 순위·근거(하버사인·반경·동률·단지 번호·동 번호 일치·준공연도 차). 좌표·이름은 가짜다. */
class GapRecommendationRankerTest {

    private static final double BASE_LAT = 37.5;
    private static final double BASE_LON = 127.0;

    @Test
    void 하버사인_거리() {
        assertThat(Math.round(GapRecommendationRanker.haversineMeters(37.0, 127.0, 37.001, 127.0))).isEqualTo(111);
        assertThat(Math.round(GapRecommendationRanker.haversineMeters(37.0, 127.0, 37.0, 127.001))).isEqualTo(89);
        assertThat(GapRecommendationRanker.haversineMeters(37.0, 127.0, 37.0, 127.0)).isZero();
    }

    @Test
    void 단지_번호_추출() {
        assertThat(GapRecommendationRanker.complexNumber("등촌8단지주공아파트")).isEqualTo(8);
        assertThat(GapRecommendationRanker.complexNumber("등촌주공2단지")).isEqualTo(2);
        assertThat(GapRecommendationRanker.complexNumber("중계그린")).isNull();
        assertThat(GapRecommendationRanker.complexNumber("등촌주공1,2단지")).isNull();
        assertThat(GapRecommendationRanker.complexNumber("신동아3차")).isEqualTo(3);
        assertThat(GapRecommendationRanker.complexNumber(null)).isNull();
    }

    @Test
    void 준공연도_차() {
        assertThat(GapRecommendationRanker.buildYearDiff("1992", "1995-06")).isEqualTo(3);
        assertThat(GapRecommendationRanker.buildYearDiff("1995", "1992-01")).isEqualTo(3);
        assertThat(GapRecommendationRanker.buildYearDiff(null, "1992-01")).isNull();
        assertThat(GapRecommendationRanker.buildYearDiff("1992", null)).isNull();
        assertThat(GapRecommendationRanker.buildYearDiff("abc", "1992-01")).isNull();
    }

    @Test
    void 같은_좌표_두_단지는_동률이고_동_번호_일치가_많은_단지가_1위다() {
        double lat = north(55);
        List<Point> apartments = List.of(
                new Point(4746L, "등촌주공1단지", lat, BASE_LON, "1994-12"),
                new Point(2058L, "등촌주공2단지", lat, BASE_LON, "1994-12")
        );
        Map<Integer, Integer> dongSeries = Map.of(2, 117);

        Ranking ranking = GapRecommendationRanker.rank(BASE_LAT, BASE_LON, apartments, 1000,
                series -> dongSeries.getOrDefault(series, 0), "1994");

        assertThat(ranking.top()).extracting(ranked -> ranked.apartment().id()).containsExactly(2058L, 4746L);
        Ranked first = ranking.top().get(0);
        Ranked second = ranking.top().get(1);
        assertThat(first.distanceMeters()).isEqualTo(55);
        assertThat(second.distanceMeters()).isEqualTo(55);
        assertThat(first.distanceTied()).isTrue();
        assertThat(second.distanceTied()).isTrue();
        assertThat(first.complexNumber()).isEqualTo(2);
        assertThat(first.dongSeriesMatchCount()).isEqualTo(117);
        assertThat(first.rank()).isEqualTo(1);
        assertThat(second.complexNumber()).isEqualTo(1);
        assertThat(second.dongSeriesMatchCount()).isZero();
        assertThat(second.rank()).isEqualTo(2);
        assertThat(first.buildYearDiff()).isZero();
        assertThat(ranking.emptyReason()).isNull();
    }

    @Test
    void 반경_안_최대_3개이고_잘린_동률_수를_센다() {
        List<Point> apartments = List.of(
                new Point(1L, "가", north(50), BASE_LON, null),
                new Point(2L, "나", north(120), BASE_LON, null),
                new Point(3L, "다", north(300), BASE_LON, null),
                new Point(4L, "라", north(300.4), BASE_LON, null),
                new Point(5L, "마", north(900), BASE_LON, null)
        );

        Ranking ranking = GapRecommendationRanker.rank(BASE_LAT, BASE_LON, apartments, 1000, series -> 0, null);

        assertThat(ranking.top()).extracting(Ranked::distanceMeters).containsExactly(50, 120, 300);
        assertThat(ranking.top()).extracting(Ranked::distanceTied).containsExactly(false, false, true);
        assertThat(ranking.hiddenTiedCount()).isEqualTo(1);
        assertThat(ranking.top().get(0).complexNumber()).isNull();
        assertThat(ranking.top().get(0).dongSeriesMatchCount()).isNull();

        Ranking narrow = GapRecommendationRanker.rank(BASE_LAT, BASE_LON, apartments, 250, series -> 0, null);
        assertThat(narrow.top()).extracting(Ranked::distanceMeters).containsExactly(50, 120);
        assertThat(narrow.hiddenTiedCount()).isZero();
    }

    @Test
    void 반경_밖만_있으면_빈_후보와_가장_가까운_거리다() {
        List<Point> apartments = List.of(
                new Point(1L, "가", north(1420), BASE_LON, null),
                new Point(2L, "나", north(2000), BASE_LON, null)
        );

        Ranking ranking = GapRecommendationRanker.rank(BASE_LAT, BASE_LON, apartments, 1000, series -> 0, null);

        assertThat(ranking.top()).isEmpty();
        assertThat(ranking.emptyReason()).isEqualTo(GapRecommendationRanker.NONE_WITHIN_RADIUS);
        assertThat(ranking.nearestDistanceMeters()).isEqualTo(1420);
    }

    @Test
    void 법정동에_단지가_없으면_빈_후보다() {
        Ranking ranking = GapRecommendationRanker.rank(BASE_LAT, BASE_LON, List.of(), 1000, series -> 0, null);

        assertThat(ranking.top()).isEmpty();
        assertThat(ranking.emptyReason()).isEqualTo(GapRecommendationRanker.NO_APARTMENT_IN_LEGAL_DONG);
        assertThat(ranking.nearestDistanceMeters()).isNull();
    }

    /** 기준점에서 북쪽으로 {@code meters}만큼 떨어진 위도. */
    static double north(double meters) {
        return BASE_LAT + Math.toDegrees(meters / GapRecommendationRanker.EARTH_RADIUS_METERS);
    }
}

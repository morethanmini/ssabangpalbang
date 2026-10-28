package com.ssafy.ssabangpalbang.fieldvisit.repository;

import com.ssafy.ssabangpalbang.fieldvisit.catalog.PastReportCaution;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class JdbcPastReportCautionReaderTest {

    private static final Map<String, String> CODES = Map.of(
            "주차·차량", "PRK",
            "소음·환경", "ENV",
            "현장 총평", "SUM"
    );

    @Test
    void 같은_리포트의_주의_의견은_한_번으로_세고_최근_방문일을_남긴다() {
        Map<String, PastReportCaution> result = JdbcPastReportCautionReader.aggregate(List.of(
                row(1, "2026-10-01", "주차·차량", 3, 0),
                row(1, "2026-10-01", "주차·차량", 2, 0),
                row(2, "2026-10-20", "주차·차량", 1, 0),
                row(2, "2026-10-20", "소음·환경", 0, 4)
        ), CODES);

        assertThat(result).containsOnlyKeys("PRK");
        assertThat(result.get("PRK").reportCount()).isEqualTo(2);
        assertThat(result.get("PRK").lastVisitedOn()).isEqualTo(LocalDate.of(2026, 10, 20));
        assertThat(result.get("PRK").positiveAlsoSeen()).isFalse();
    }

    @Test
    void 좋다는_의견도_있던_분류는_상충으로_표시한다() {
        Map<String, PastReportCaution> result = JdbcPastReportCautionReader.aggregate(List.of(
                row(1, "2026-10-01", "소음·환경", 2, 0),
                row(2, "2026-10-20", "소음·환경", 0, 3)
        ), CODES);

        assertThat(result.get("ENV").positiveAlsoSeen()).isTrue();
        assertThat(result.get("ENV").reason())
                .contains("2026년 10월 1일")
                .contains("다시 확인")
                .contains("좋다는 의견도");
    }

    @Test
    void 예전_분류_이름은_맞추고_현장_총평과_모르는_이름은_버린다() {
        Map<String, PastReportCaution> result = JdbcPastReportCautionReader.aggregate(List.of(
                row(1, "2026-09-01", "주차환경", 1, 0),
                row(1, "2026-09-01", "현장 총평", 5, 0),
                row(1, "2026-09-01", "언덕", 2, 0)
        ), CODES);

        assertThat(result).containsOnlyKeys("PRK");
        assertThat(result.get("PRK").reason()).startsWith("지난 임장(2026년 9월 1일)");
    }

    @Test
    void 여러_번_나온_분류는_횟수와_최근_날짜로_안내한다() {
        PastReportCaution caution = new PastReportCaution("PRK", 3, LocalDate.of(2026, 10, 20), false);

        assertThat(caution.reason())
                .isEqualTo("지난 임장 3번(최근 2026년 10월 20일)에서 주의 의견이 나온 분야라 지금도 그런지 다시 확인해요.");
        assertThat(caution.reason().length()).isLessThanOrEqualTo(200);
    }

    private static JdbcPastReportCautionReader.Row row(
            long reportId, String visitedOn, String category, int caution, int positive
    ) {
        return new JdbcPastReportCautionReader.Row(reportId, LocalDate.parse(visitedOn), category, caution, positive);
    }
}

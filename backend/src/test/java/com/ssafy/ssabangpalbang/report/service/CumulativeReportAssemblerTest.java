package com.ssafy.ssabangpalbang.report.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.report.dto.response.CumulativeReportResponse;
import com.ssafy.ssabangpalbang.report.repository.CumulativeReportQueryRepository.SourceRow;
import com.ssafy.ssabangpalbang.report.service.CumulativeReportAssembler.ParsedCategory;
import com.ssafy.ssabangpalbang.report.service.CumulativeReportAssembler.ParsedVisit;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CumulativeReportAssemblerTest {

    private final CumulativeReportAssembler assembler = new CumulativeReportAssembler(new ObjectMapper());

    @Test
    void 방문일_최근순으로_출처와_분야별_의견을_모은다() {
        CumulativeReportResponse result = CumulativeReportAssembler.assembleParsed(1L, List.of(
                visit(10, "2026-09-01", cat("주차·차량", "좁아요", 0, 2)),
                visit(20, "2026-10-20", cat("주차·차량", "여전히 좁아요", 0, 1), cat("교통 접근", "역이 가까워요", 2, 0))
        ));

        assertThat(result.visitCount()).isEqualTo(2);
        assertThat(result.firstVisitedOn()).isEqualTo(LocalDate.of(2026, 9, 1));
        assertThat(result.lastVisitedOn()).isEqualTo(LocalDate.of(2026, 10, 20));
        assertThat(result.visits()).extracting(CumulativeReportResponse.Visit::reportId).containsExactly(20L, 10L);

        CumulativeReportResponse.Category parking = category(result, "주차·차량");
        assertThat(parking.entries()).extracting(CumulativeReportResponse.Entry::reportId).containsExactly(20L, 10L);
        assertThat(parking.entries().get(1).summary()).isEqualTo("좁아요");
        assertThat(parking.signals()).containsExactly("REPEATED_CAUTION");
        assertThat(parking.recentChange()).isNull();
        assertThat(parking.note()).isEqualTo("의견이 있었던 방문 2번 중 2번 주의 의견이 나왔어요.");
        assertThat(result.categories().get(0).category()).isEqualTo("주차·차량");
    }

    @Test
    void 반대_의견과_최근_변화를_남긴다() {
        CumulativeReportResponse result = CumulativeReportAssembler.assembleParsed(1L, List.of(
                visit(10, "2026-09-01", cat("소음·환경", "시끄러워요", 0, 3)),
                visit(20, "2026-10-20", cat("소음·환경", "조용해요", 2, 0))
        ));

        CumulativeReportResponse.Category noise = category(result, "소음·환경");
        assertThat(noise.signals()).containsExactly("CONFLICTING");
        assertThat(noise.recentChange()).isEqualTo("IMPROVED");
        assertThat(noise.note())
                .contains("좋다는 의견과 주의 의견이 함께")
                .contains("최근 방문(2026년 10월 20일)에서는 주의 의견이 없었어요");
        assertThat(noise.entries()).hasSize(2);
    }

    @Test
    void 주의가_없다가_생기면_악화로_보고_최근에만_나온_분야는_새_관찰이다() {
        CumulativeReportResponse result = CumulativeReportAssembler.assembleParsed(1L, List.of(
                visit(10, "2026-09-01", cat("안전·재난", "밝아요", 1, 0)),
                visit(20, "2026-10-20", cat("안전·재난", "어두운 길", 0, 1), cat("녹지·여가", "공원 공사", 0, 1))
        ));

        assertThat(category(result, "안전·재난").recentChange()).isEqualTo("WORSENED");
        CumulativeReportResponse.Category green = category(result, "녹지·여가");
        assertThat(green.signals()).containsExactly("NEW_IN_LATEST");
        assertThat(green.note()).isEqualTo("최근 방문(2026년 10월 20일)에서 처음 의견이 나온 분야예요.");
    }

    @Test
    void 같은_날_방문은_앞뒤로_비교하지_않고_상충으로만_본다() {
        CumulativeReportResponse result = CumulativeReportAssembler.assembleParsed(1L, List.of(
                visit(10, "2026-10-20", cat("주차·차량", "좁아요", 0, 2)),
                visit(20, "2026-10-20", cat("주차·차량", "넉넉해요", 1, 0), cat("녹지·여가", "공원", 1, 0))
        ));

        CumulativeReportResponse.Category parking = category(result, "주차·차량");
        assertThat(parking.recentChange()).isNull();
        assertThat(parking.signals()).containsExactly("CONFLICTING");
        assertThat(category(result, "녹지·여가").signals()).isEmpty();
    }

    @Test
    void 직전_방문일에_같은_날_방문이_여럿이면_합쳐서_비교한다() {
        CumulativeReportResponse result = CumulativeReportAssembler.assembleParsed(1L, List.of(
                visit(10, "2026-09-01", cat("소음·환경", "조용해요", 1, 0)),
                visit(11, "2026-09-01", cat("소음·환경", "공사 소리", 0, 1)),
                visit(20, "2026-10-20", cat("소음·환경", "조용해요", 2, 0))
        ));

        assertThat(category(result, "소음·환경").recentChange()).isEqualTo("IMPROVED");
    }

    @Test
    void 예전_분야_이름은_지금_이름으로_합치고_현장_총평은_뺀다() {
        CumulativeReportResponse result = CumulativeReportAssembler.assembleParsed(1L, List.of(
                visit(10, "2026-09-01", cat("주차환경", "예전 이름", 0, 1), cat("현장 총평", "총평", 1, 1)),
                visit(20, "2026-10-20", cat("주차·차량", "지금 이름", 0, 1), cat(" 주차환경 ", "같은 리포트", 1, 0))
        ));

        assertThat(result.categories()).extracting(CumulativeReportResponse.Category::category)
                .containsExactly("주차·차량");
        CumulativeReportResponse.Category parking = result.categories().get(0);
        assertThat(parking.entries()).hasSize(2);
        assertThat(parking.entries().get(0).summary()).isEqualTo("지금 이름 같은 리포트");
        assertThat(parking.entries().get(0).positiveOpinionCount()).isEqualTo(1);
    }

    @Test
    void 방문이_하나면_반복_변화_새_관찰_없이_의견만_보여준다() {
        CumulativeReportResponse result = CumulativeReportAssembler.assembleParsed(1L, List.of(
                visit(10, "2026-09-01", cat("주차·차량", "좁아요", 0, 2))
        ));

        CumulativeReportResponse.Category parking = category(result, "주차·차량");
        assertThat(parking.signals()).isEmpty();
        assertThat(parking.recentChange()).isNull();
        assertThat(parking.note()).isNull();
    }

    @Test
    void 리포트가_없으면_빈_누적본이다() {
        CumulativeReportResponse result = CumulativeReportAssembler.assembleParsed(1L, List.of());

        assertThat(result.visitCount()).isZero();
        assertThat(result.firstVisitedOn()).isNull();
        assertThat(result.visits()).isEmpty();
        assertThat(result.categories()).isEmpty();
    }

    @Test
    void 읽을_수_없는_JSON과_숫자가_아닌_의견_수는_그_부분만_버린다() {
        CumulativeReportResponse result = assembler.assemble(1L, List.of(
                new SourceRow(10, LocalDate.of(2026, 9, 1), "{broken"),
                new SourceRow(11, LocalDate.of(2026, 9, 2), "[]"),
                new SourceRow(20, LocalDate.of(2026, 10, 20), """
                        {"title":"제목","summary":"요약","categories":[
                          {"category":"주차·차량","summary":"좁아요","positiveOpinionCount":"많음","cautionOpinionCount":2},
                          "문자열"
                        ]}
                        """)
        ));

        assertThat(result.visitCount()).isEqualTo(1);
        assertThat(result.visits().get(0).title()).isEqualTo("제목");
        CumulativeReportResponse.Entry entry = category(result, "주차·차량").entries().get(0);
        assertThat(entry.positiveOpinionCount()).isZero();
        assertThat(entry.cautionOpinionCount()).isEqualTo(2);
    }

    private static CumulativeReportResponse.Category category(CumulativeReportResponse result, String name) {
        return result.categories().stream()
                .filter(c -> c.category().equals(name))
                .findFirst()
                .orElseThrow();
    }

    private static ParsedVisit visit(long reportId, String visitedOn, ParsedCategory... categories) {
        return new ParsedVisit(reportId, LocalDate.parse(visitedOn), "제목" + reportId, "요약" + reportId,
                List.of(categories));
    }

    private static ParsedCategory cat(String name, String summary, int positive, int caution) {
        return new ParsedCategory(name, summary, positive, caution);
    }
}

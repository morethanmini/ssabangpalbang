package com.ssafy.ssabangpalbang.fieldvisit.catalog;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Objects;

/**
 * AI-010(S15P31F104-47) 같은 단지 과거 임장 리포트에서 주의 의견이 나온 체크리스트 분류 하나.
 *
 * <p>과거 의견은 지금 사실이 아니라 "다시 확인할 이유"다. 같은 분류는 리포트(임장) 단위로 센다. 한 리포트 안에서
 * 여러 사람이 같은 말을 해도 1번이다.</p>
 *
 * @param categoryCode       카탈로그 분류 코드(TRN, PRK 등)
 * @param reportCount        주의 의견이 있었던 과거 임장 수
 * @param lastVisitedOn      그중 가장 최근 임장 날짜
 * @param positiveAlsoSeen   같은 분류에 좋다는 의견도 있었으면 true(상충 의견 표시)
 */
public record PastReportCaution(
        String categoryCode,
        int reportCount,
        LocalDate lastVisitedOn,
        boolean positiveAlsoSeen
) {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy년 M월 d일");

    public PastReportCaution {
        Objects.requireNonNull(categoryCode);
        Objects.requireNonNull(lastVisitedOn);
        if (reportCount < 1) {
            throw new IllegalArgumentException("reportCount must be >= 1");
        }
    }

    /** 화면에 보이는 재확인 이유. 출처 방문일을 담고, 과거 의견을 사실처럼 말하지 않는다. */
    public String reason() {
        String visits = reportCount == 1
                ? "지난 임장(" + DATE.format(lastVisitedOn) + ")"
                : "지난 임장 " + reportCount + "번(최근 " + DATE.format(lastVisitedOn) + ")";
        String conflict = positiveAlsoSeen ? " 좋다는 의견도 함께 있었어요." : "";
        return visits + "에서 주의 의견이 나온 분야라 지금도 그런지 다시 확인해요." + conflict;
    }
}

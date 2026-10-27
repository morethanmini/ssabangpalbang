package com.ssafy.ssabangpalbang.fieldvisit.admin;

import com.ssafy.ssabangpalbang.fieldvisit.admin.dto.FieldVisitOverviewResponse.State;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** MENTOR-11 — 상태 우선순위·좌표 검증·날짜 범위. 집계 쿼리는 FieldVisitOverviewPostgresTest가 실제 DB로 확인한다. */
class FieldVisitOverviewServiceTest {

    @Test
    void 진행_중_세션은_일정이나_스터디_상태보다_먼저다() {
        assertThat(FieldVisitOverviewService.classify("CANCELED", "CANCELED", "IN_PROGRESS"))
                .isEqualTo(State.IN_PROGRESS);
        assertThat(FieldVisitOverviewService.classify("IN_PROGRESS", "SCHEDULED", "IN_PROGRESS"))
                .isEqualTo(State.IN_PROGRESS);
    }

    @Test
    void 끝난_세션은_종료이고_일정이_취소여도_종료다() {
        assertThat(FieldVisitOverviewService.classify("COMPLETED", "COMPLETED", "ENDED")).isEqualTo(State.ENDED);
        assertThat(FieldVisitOverviewService.classify("IN_PROGRESS", "CANCELED", "ENDED")).isEqualTo(State.ENDED);
    }

    @Test
    void 세션이_없으면_취소_완료_예정_순으로_판단한다() {
        assertThat(FieldVisitOverviewService.classify("RECRUITING", "CANCELED", null)).isEqualTo(State.CANCELED);
        assertThat(FieldVisitOverviewService.classify("CANCELED", "SCHEDULED", null)).isEqualTo(State.CANCELED);
        assertThat(FieldVisitOverviewService.classify("COMPLETED", "COMPLETED", null)).isEqualTo(State.ENDED);
        assertThat(FieldVisitOverviewService.classify("CLOSED", "SCHEDULED", null)).isEqualTo(State.SCHEDULED);
        assertThat(FieldVisitOverviewService.classify("CLOSED", null, null)).isEqualTo(State.SCHEDULED);
    }

    @Test
    void 좌표는_범위_안이고_0_0이_아닐_때만_쓴다() {
        assertThat(FieldVisitOverviewService.validCoordinate(37.5, 127.0)).isTrue();
        assertThat(FieldVisitOverviewService.validCoordinate(-90, 180)).isTrue();
        assertThat(FieldVisitOverviewService.validCoordinate(0, 0)).isFalse();
        assertThat(FieldVisitOverviewService.validCoordinate(90.01, 127)).isFalse();
        assertThat(FieldVisitOverviewService.validCoordinate(37, -180.5)).isFalse();
        assertThat(FieldVisitOverviewService.validCoordinate(Double.NaN, 127)).isFalse();
        assertThat(FieldVisitOverviewService.validCoordinate(37, Double.POSITIVE_INFINITY)).isFalse();
    }

    @Test
    void 오늘에서_366일_넘게_벗어난_날짜는_조회_전에_400이다() {
        Clock clock = Clock.fixed(Instant.parse("2026-10-27T05:00:00Z"), ZoneOffset.UTC);
        FieldVisitOverviewService service = new FieldVisitOverviewService(null, clock);

        assertThatThrownBy(() -> service.overview(LocalDate.of(2027, 10, 29))).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.overview(LocalDate.of(2025, 10, 25))).isInstanceOf(BusinessException.class);
    }
}

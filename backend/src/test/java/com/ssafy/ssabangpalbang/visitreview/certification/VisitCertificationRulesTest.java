package com.ssafy.ssabangpalbang.visitreview.certification;

import com.ssafy.ssabangpalbang.visitreview.certification.VisitCertificationRules.Decision;
import com.ssafy.ssabangpalbang.visitreview.certification.VisitCertificationRules.OverrideEvent;
import com.ssafy.ssabangpalbang.visitreview.certification.VisitCertificationRules.Source;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static com.ssafy.ssabangpalbang.visitreview.certification.VisitCertificationAction.CLEAR;
import static com.ssafy.ssabangpalbang.visitreview.certification.VisitCertificationAction.GRANT;
import static com.ssafy.ssabangpalbang.visitreview.certification.VisitCertificationAction.REVOKE;
import static org.assertj.core.api.Assertions.assertThat;

/** BE-073 임장 인증 판정 규칙(PM-025 #7·#8)의 경계. */
class VisitCertificationRulesTest {

    private static final Instant T0 = Instant.parse("2026-11-01T00:00:00Z");

    @Test
    void 참여_기록도_보정도_없으면_인증이_아니다() {
        assertThat(VisitCertificationRules.decide(null, List.of(), T0))
                .isEqualTo(new Decision(false, Source.NONE));
    }

    @Test
    void 참여_종료_시각부터_인증이고_그_전에는_아니다() {
        Instant ended = T0.plusSeconds(60);

        assertThat(VisitCertificationRules.decide(ended, List.of(), T0).certified()).isFalse();
        assertThat(VisitCertificationRules.decide(ended, List.of(), ended))
                .isEqualTo(new Decision(true, Source.PARTICIPATION));
        assertThat(VisitCertificationRules.decide(ended, List.of(), ended.plusSeconds(1)).certified()).isTrue();
    }

    @Test
    void 회수는_기준_시각과_상관없이_적용된다_대리_참여면_이전_리뷰도_작성_당시_미인증() {
        List<OverrideEvent> revoked = List.of(new OverrideEvent(1, REVOKE));

        assertThat(VisitCertificationRules.decide(T0, revoked, T0.plusSeconds(5)))
                .isEqualTo(new Decision(false, Source.ADMIN_REVOKE));
    }

    @Test
    void 해제하면_참여_기록으로_돌아가고_기준_시각을_다시_본다() {
        List<OverrideEvent> events = List.of(new OverrideEvent(1, REVOKE), new OverrideEvent(2, CLEAR));

        assertThat(VisitCertificationRules.decide(T0, events, T0.plusSeconds(5)))
                .isEqualTo(new Decision(true, Source.PARTICIPATION));
        assertThat(VisitCertificationRules.decide(T0, events, T0.minusSeconds(5)))
                .isEqualTo(new Decision(false, Source.NONE));
    }

    @Test
    void 참여하지_않았어도_인정하면_이미_쓴_리뷰까지_인증이다_GPS_오차() {
        List<OverrideEvent> granted = List.of(new OverrideEvent(1, GRANT));

        assertThat(VisitCertificationRules.decide(null, granted, T0.minusSeconds(3600)))
                .isEqualTo(new Decision(true, Source.ADMIN_GRANT));
    }

    @Test
    void 마지막_보정은_저장_순서로_정한다_입력_순서와_무관() {
        List<OverrideEvent> events = List.of(new OverrideEvent(9, REVOKE), new OverrideEvent(3, GRANT));

        assertThat(VisitCertificationRules.decide(null, events, T0))
                .isEqualTo(new Decision(false, Source.ADMIN_REVOKE));
    }
}

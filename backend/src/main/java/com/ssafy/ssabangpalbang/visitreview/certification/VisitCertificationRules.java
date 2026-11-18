package com.ssafy.ssabangpalbang.visitreview.certification;

import java.time.Instant;
import java.util.List;

/**
 * 스터디 임장 인증 판정 규칙(PM-025 #7·#8). 저장하지 않고 매번 계산한다.
 *
 * <ul>
 *   <li>관리자 보정은 참여 사실 자체를 바로잡는 것이다. 지금 효력이 있는 마지막 보정(저장 순서 기준)이 GRANT면 인증,
 *       REVOKE면 미인증이며, 기준 시각과 상관없이 적용한다. 예: 대리 참여를 회수하면 그 회원의 이전 리뷰도 "작성 당시 미인증"이 되고,
 *       GPS 오차를 인정하면 이미 쓴 리뷰도 "작성 당시 인증"이 된다.</li>
 *   <li>보정이 없거나 마지막 보정이 CLEAR면 계산값: 그 단지 스터디의 임장 세션에서 GPS 반경 검증을 통과해 참여하고 ENDED된
 *       가장 이른 시각({@code certifiedSince})이 기준 시각 이전이면 인증이다. 가입·일정만으로는 참여 행이 없어 인증이 아니다.</li>
 * </ul>
 *
 * <p>본인 종료를 취소했다가 다시 끝내면 종료 시각이 늦어지므로, 그 사이에 쓴 리뷰의 작성 당시 값이 바뀔 수 있다(참여 기록을 따른다).
 */
public final class VisitCertificationRules {

    private VisitCertificationRules() {
    }

    /** 보정 이력 한 행. 순서는 저장 순서({@code id})다(같은 회원·단지 보정은 잠금으로 한 줄로 저장된다). */
    public record OverrideEvent(long id, VisitCertificationAction action) {
    }

    /** 판정 결과의 출처. */
    public enum Source {
        PARTICIPATION,
        NONE,
        ADMIN_GRANT,
        ADMIN_REVOKE
    }

    public record Decision(boolean certified, Source source) {
    }

    /**
     * @param certifiedSince 계산값의 시작 시각(실제 참여가 없으면 null)
     * @param overrides      같은 회원·단지의 보정 이력(순서 무관)
     * @param at             계산값을 볼 기준 시각(리뷰 작성 시각 또는 지금)
     */
    public static Decision decide(Instant certifiedSince, List<OverrideEvent> overrides, Instant at) {
        OverrideEvent latest = null;
        for (OverrideEvent event : overrides) {
            if (latest == null || event.id() > latest.id()) {
                latest = event;
            }
        }
        if (latest != null && latest.action() == VisitCertificationAction.GRANT) {
            return new Decision(true, Source.ADMIN_GRANT);
        }
        if (latest != null && latest.action() == VisitCertificationAction.REVOKE) {
            return new Decision(false, Source.ADMIN_REVOKE);
        }
        boolean participated = certifiedSince != null && !certifiedSince.isAfter(at);
        return new Decision(participated, participated ? Source.PARTICIPATION : Source.NONE);
    }
}

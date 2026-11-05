package com.ssafy.ssabangpalbang.visitreview.certification.dto;

import com.ssafy.ssabangpalbang.visitreview.certification.VisitCertificationAction;
import com.ssafy.ssabangpalbang.visitreview.certification.VisitCertificationRules.Source;

import java.time.Instant;
import java.util.List;

/**
 * 관리자용 스터디 임장 인증 상세. 계산 근거(실제 참여)와 보정 이력을 함께 보여 준다. 좌표는 없다.
 *
 * @param certified    지금 인증 상태인지
 * @param source       판정 출처: PARTICIPATION(참여 기록) · NONE(참여 없음) · ADMIN_GRANT · ADMIN_REVOKE
 * @param participated 보정과 상관없이 참여 기록상 인증 조건을 충족하는지
 * @param changed      이번 보정 요청으로 새 이력이 생겼는지(조회와 같은 동작 재전송은 false)
 */
public record AdminVisitCertificationResponse(
        long memberId,
        long apartmentId,
        boolean certified,
        Source source,
        boolean participated,
        List<Participation> participations,
        List<OverrideHistory> overrides,
        boolean changed
) {

    /** GPS 반경 검증을 통과해 참여하고 끝까지 마친(ENDED) 임장. */
    public record Participation(
            long fieldSessionId,
            long studyId,
            Instant startedAt,
            Instant endedAt,
            String endReason,
            Integer stayDurationSec
    ) {
    }

    public record OverrideHistory(
            long overrideId,
            VisitCertificationAction action,
            String reason,
            String adminLoginId,
            Instant createdAt
    ) {
    }
}

package com.ssafy.ssabangpalbang.visitreview.certification;

import com.ssafy.ssabangpalbang.visitreview.certification.VisitCertificationRules.Decision;
import com.ssafy.ssabangpalbang.visitreview.certification.VisitCertificationRules.OverrideEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 스터디 임장 인증 판정(BE-073 2단계, PM-025 #7·#8). 인증은 저장하지 않고 참여 기록과 관리자 보정 이력에서 계산한다.
 * 리뷰(214)는 이 서비스로 "작성 당시"와 "지금" 인증 표시를 붙인다.
 */
@Service
@RequiredArgsConstructor
public class VisitCertificationService {

    private final VisitCertificationRepository repository;
    private final Clock clock;

    /** 리뷰 작성자 한 명분. {@code writtenAt}은 리뷰 내용을 마지막으로 쓴 시각이다. */
    public record Subject(long memberId, Instant writtenAt) {
    }

    /**
     * 한 단지의 리뷰 작성자들에 대한 인증 표시. 회원 ID로 찾는다(회원·단지당 리뷰 1개, PM-025 #4).
     * 쿼리는 목록 크기와 상관없이 두 번이다.
     */
    public Map<Long, VisitCertificationBadge> badgesFor(long apartmentId, List<Subject> subjects) {
        if (subjects.isEmpty()) {
            return Map.of();
        }
        Set<Long> memberIds = new LinkedHashSet<>();
        subjects.forEach(subject -> memberIds.add(subject.memberId()));
        Map<Long, Instant> since = repository.certifiedSince(apartmentId, memberIds);
        Map<Long, List<OverrideEvent>> overrides = repository.overrides(apartmentId, memberIds);
        Instant now = clock.instant();
        Map<Long, VisitCertificationBadge> badges = new HashMap<>();
        for (Subject subject : subjects) {
            Instant memberSince = since.get(subject.memberId());
            List<OverrideEvent> memberOverrides = overrides.getOrDefault(subject.memberId(), List.of());
            boolean whenWritten = VisitCertificationRules.decide(memberSince, memberOverrides, subject.writtenAt())
                    .certified();
            boolean currently = VisitCertificationRules.decide(memberSince, memberOverrides, now).certified();
            badges.put(subject.memberId(), new VisitCertificationBadge(whenWritten, currently));
        }
        return badges;
    }

    public VisitCertificationBadge badgeFor(long apartmentId, long memberId, Instant writtenAt) {
        return badgesFor(apartmentId, List.of(new Subject(memberId, writtenAt)))
                .getOrDefault(memberId, VisitCertificationBadge.NONE);
    }

    /** 지금 시각의 판정과 그 출처(관리자 화면용). */
    public Decision currentDecision(long apartmentId, long memberId) {
        Set<Long> ids = Set.of(memberId);
        return VisitCertificationRules.decide(
                repository.certifiedSince(apartmentId, ids).get(memberId),
                repository.overrides(apartmentId, ids).getOrDefault(memberId, List.of()),
                clock.instant()
        );
    }
}

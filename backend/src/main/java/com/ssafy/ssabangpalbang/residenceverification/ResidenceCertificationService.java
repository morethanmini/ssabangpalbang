package com.ssafy.ssabangpalbang.residenceverification;

import com.ssafy.ssabangpalbang.residenceverification.ResidenceApplicationRepository.Interval;
import com.ssafy.ssabangpalbang.visitreview.certification.VisitCertificationService.Subject;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 리뷰 작성자들의 거주 인증 표시(BE-075). 쿼리는 목록 크기와 상관없이 한 번이다. */
@Service
@RequiredArgsConstructor
public class ResidenceCertificationService {

    private final ResidenceApplicationRepository repository;
    private final Clock clock;

    public Map<Long, ResidenceCertificationBadge> badgesFor(long apartmentId, List<Subject> subjects) {
        if (subjects.isEmpty()) {
            return Map.of();
        }
        Set<Long> memberIds = new LinkedHashSet<>();
        subjects.forEach(subject -> memberIds.add(subject.memberId()));
        Map<Long, List<Interval>> byMember = new HashMap<>();
        repository.intervals(apartmentId, memberIds).forEach(interval ->
                byMember.computeIfAbsent(interval.memberId(), key -> new ArrayList<>()).add(interval));
        Instant now = clock.instant();
        Map<Long, ResidenceCertificationBadge> badges = new HashMap<>();
        for (Subject subject : subjects) {
            List<Interval> intervals = byMember.getOrDefault(subject.memberId(), List.of());
            badges.put(subject.memberId(), new ResidenceCertificationBadge(
                    covers(intervals, subject.writtenAt()), covers(intervals, now)));
        }
        return badges;
    }

    public ResidenceCertificationBadge badgeFor(long apartmentId, long memberId, Instant writtenAt) {
        return badgesFor(apartmentId, List.of(new Subject(memberId, writtenAt)))
                .getOrDefault(memberId, ResidenceCertificationBadge.NONE);
    }

    private static boolean covers(List<Interval> intervals, Instant at) {
        return intervals.stream()
                .anyMatch(interval -> !at.isBefore(interval.approvedAt()) && at.isBefore(interval.until()));
    }
}

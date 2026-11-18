package com.ssafy.ssabangpalbang.study.service;

import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.member.domain.MemberStatus;
import com.ssafy.ssabangpalbang.member.repository.MemberRepository;
import com.ssafy.ssabangpalbang.study.domain.Study;
import com.ssafy.ssabangpalbang.study.domain.StudyApplicationStatus;
import com.ssafy.ssabangpalbang.study.domain.StudyMemberStatus;
import com.ssafy.ssabangpalbang.study.domain.StudyStatus;
import com.ssafy.ssabangpalbang.study.dto.response.StudyCancelResponse;
import com.ssafy.ssabangpalbang.study.repository.StudyApplicationRepository;
import com.ssafy.ssabangpalbang.study.repository.StudyMemberRepository;
import com.ssafy.ssabangpalbang.study.repository.StudyRepository;
import com.ssafy.ssabangpalbang.study.service.port.StudyNotificationPort;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class StudyCancelService {

    private static final ZoneId SEOUL_ZONE_ID = ZoneId.of("Asia/Seoul");

    private final StudyRepository studyRepository;
    private final MemberRepository memberRepository;
    private final StudyMemberRepository studyMemberRepository;
    private final StudyApplicationRepository studyApplicationRepository;
    private final StudyNotificationPort studyNotificationPort;

    @Transactional
    public StudyCancelResponse cancel(Long memberId, Long studyId) {
        requireActiveMember(memberId);
        Study study = studyRepository.findForUpdateByIdAndDeletedAtIsNull(studyId)
                .orElseThrow(() -> new BusinessException(ErrorCode.STUDY_NOT_FOUND));
        if (!StudyAccessPolicy.isLeader(study, memberId)) {
            throw new BusinessException(ErrorCode.STUDY_CANCEL_FORBIDDEN);
        }
        if (study.getStatus() == StudyStatus.CANCELED) {
            throw new BusinessException(ErrorCode.STUDY_ALREADY_CANCELED);
        }
        if (!StudyAccessPolicy.canCancel(study.getStatus())) {
            throw new BusinessException(
                    ErrorCode.STUDY_CANCEL_NOT_ALLOWED,
                    Map.of("studyId", studyId, "status", study.getStatus().name())
            );
        }

        cancelAndNotify(study, memberId, Instant.now());

        return new StudyCancelResponse(
                studyId,
                study.getStatus().name(),
                DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(
                        study.getCanceledAt().atZone(SEOUL_ZONE_ID)
                )
        );
    }

    /**
     * 탈퇴 유예가 끝나 파기되는 스터디장의 운영 중 스터디(진행 중 포함)를 취소하고
     * 스터디원·대기 신청자에게 알린다(BE-037). 회원 파기와 같은 트랜잭션에서만 부른다.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void cancelLeaderStudiesOfPurgedMember(Long leaderId, Instant canceledAt) {
        for (Long studyId : studyRepository.findActiveLeaderStudyIds(leaderId)) {
            studyRepository.findForUpdateByIdAndDeletedAtIsNull(studyId)
                    .ifPresent(study -> cancelAndNotify(study, leaderId, canceledAt));
        }
    }

    /** 스터디원이 임장 중인 스터디가 있으면 true. 그동안은 파기를 미룬다(취소하면 임장 세션만 진행 중으로 남는다). */
    @Transactional(readOnly = true)
    public boolean hasFieldVisitInProgress(Long leaderId) {
        return studyRepository.existsFieldVisitInProgressByLeaderId(leaderId);
    }

    private void cancelAndNotify(Study study, Long actorId, Instant canceledAt) {
        Long studyId = study.getId();
        Set<Long> recipientIds = cancellationRecipientIds(studyId, actorId);
        study.cancel(canceledAt);
        studyRepository.saveAndFlush(study);
        recipientIds.forEach(recipientId -> studyNotificationPort.notifyStudyCanceled(
                new StudyNotificationPort.StudyCanceledNotification(
                        recipientId,
                        actorId,
                        studyId,
                        study.getTitle()
                )
        ));
    }

    private void requireActiveMember(Long memberId) {
        memberRepository.findById(memberId)
                .filter(member -> member.getStatus() == MemberStatus.ACTIVE)
                .filter(member -> member.getDeletedAt() == null)
                .orElseThrow(() -> new BusinessException(ErrorCode.MEMBER_NOT_FOUND));
    }

    private Set<Long> cancellationRecipientIds(Long studyId, Long actorId) {
        Set<Long> recipientIds = new LinkedHashSet<>();
        studyMemberRepository.findByStudyIdAndStatus(studyId, StudyMemberStatus.ACTIVE)
                .forEach(member -> recipientIds.add(member.getMemberId()));
        studyApplicationRepository.findByStudyIdAndStatus(
                        studyId, StudyApplicationStatus.PENDING)
                .forEach(application -> recipientIds.add(application.getApplicantId()));
        recipientIds.remove(actorId);
        return recipientIds;
    }
}

package com.ssafy.ssabangpalbang.member.service;

import com.ssafy.ssabangpalbang.auth.token.RefreshTokenStore;
import com.ssafy.ssabangpalbang.member.domain.Member;
import com.ssafy.ssabangpalbang.member.domain.MemberStatus;
import com.ssafy.ssabangpalbang.member.domain.MemberWithdrawal;
import com.ssafy.ssabangpalbang.member.repository.MemberDataPurgeRepository;
import com.ssafy.ssabangpalbang.member.repository.MemberRepository;
import com.ssafy.ssabangpalbang.member.repository.MemberWithdrawalRepository;
import com.ssafy.ssabangpalbang.study.service.StudyCancelService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

/**
 * 탈퇴 유예가 끝난 회원의 개인정보를 파기한다. 회원 한 명이 한 트랜잭션이다.
 */
@Service
@RequiredArgsConstructor
public class MemberDataPurgeService {

    private final MemberWithdrawalRepository memberWithdrawalRepository;
    private final MemberRepository memberRepository;
    private final MemberDataPurgeRepository memberDataPurgeRepository;
    private final StudyCancelService studyCancelService;
    private final RefreshTokenStore refreshTokenStore;
    private final Clock clock;

    @Transactional(readOnly = true)
    public List<MemberDataPurgeRepository.FileToErase> findFilesToErase(int limit) {
        return memberDataPurgeRepository.findFilesToErase(clock.instant(), limit);
    }

    @Transactional(readOnly = true)
    public List<Long> findPurgeDueIds(int limit) {
        return memberWithdrawalRepository.findPurgeDueIds(
                clock.instant(),
                limit
        );
    }

    /**
     * @return 이번 호출에서 파기했으면 true. 이미 처리됐거나 다른 곳에서 잡고 있거나,
     *         스터디장으로 있는 스터디에서 임장이 진행 중이면 false.
     */
    @Transactional
    public boolean purge(Long withdrawalId) {
        Instant now = clock.instant();
        MemberWithdrawal withdrawal = memberWithdrawalRepository
                .findPendingByIdForUpdateSkipLocked(withdrawalId)
                .filter(pending -> pending.isPurgeDueAt(now))
                .orElse(null);
        if (withdrawal == null) {
            return false;
        }

        Long memberId = withdrawal.getMemberId();
        Member member = memberRepository.findByIdForUpdate(memberId)
                .orElseThrow(() -> new IllegalStateException(
                        "파기 대상 회원이 없습니다. memberId=" + memberId
                ));
        if (member.getStatus() != MemberStatus.WITHDRAWN) {
            throw new IllegalStateException(
                    "탈퇴 상태가 아닌 회원은 파기하지 않습니다. memberId=" + memberId
            );
        }

        if (studyCancelService.hasFieldVisitInProgress(memberId)) {
            return false; // 임장이 끝난 뒤 다음 실행에서 파기한다
        }
        studyCancelService.cancelLeaderStudiesOfPurgedMember(memberId, now);
        memberDataPurgeRepository.deletePersonalData(memberId, now);
        if (withdrawal.isDeleteContents()) {
            memberDataPurgeRepository.softDeleteContents(memberId, now);
        }
        member.anonymize();
        withdrawal.complete(now);
        memberRepository.flush();
        refreshTokenStore.revokeAll(memberId);
        return true;
    }
}

package com.ssafy.ssabangpalbang.member.service;

import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.member.domain.Member;
import com.ssafy.ssabangpalbang.member.domain.MemberWithdrawal;
import com.ssafy.ssabangpalbang.member.domain.MemberWithdrawalStatus;
import com.ssafy.ssabangpalbang.member.repository.MemberRepository;
import com.ssafy.ssabangpalbang.member.repository.MemberWithdrawalRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.Map;

/**
 * 탈퇴 유예 기간 안의 회원을 로그인 시점에 복구한다.
 *
 * <p>본인 확인(비밀번호·소셜 인증)은 호출하는 로그인 흐름이 끝낸 뒤에 부른다.
 */
@Service
@RequiredArgsConstructor
public class MemberWithdrawalRecoveryService {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private final MemberRepository memberRepository;
    private final MemberWithdrawalRepository memberWithdrawalRepository;
    private final Clock clock;

    /**
     * 탈퇴 상태 회원을 복구하거나, 복구할 수 없는 이유로 거절한다.
     *
     * @param restore 사용자가 복구를 선택했는지 여부. false면 유예 중임을 알려 선택하게 한다.
     */
    @Transactional
    public void restoreOrReject(Long memberId, boolean restore) {
        Instant now = clock.instant();
        MemberWithdrawal withdrawal = memberWithdrawalRepository
                .findForUpdateByMemberIdAndStatus(
                        memberId,
                        MemberWithdrawalStatus.PENDING
                )
                .filter(pending -> pending.isRestorableAt(now))
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.AUTH_MEMBER_WITHDRAWN
                ));

        if (!restore) {
            throw new BusinessException(
                    ErrorCode.AUTH_MEMBER_WITHDRAWAL_PENDING,
                    Map.of(
                            "purgeScheduledAt",
                            OffsetDateTime.ofInstant(
                                    withdrawal.getPurgeScheduledAt(),
                                    SEOUL
                            )
                    )
            );
        }

        Member member = memberRepository.findByIdForUpdate(memberId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.MEMBER_NOT_FOUND
                ));
        withdrawal.cancel(now);
        member.restore();
    }

    /**
     * 유예 중이라 복구할 수 있는 회원인지. 비밀번호를 잊은 회원이 재설정 후 복구할 수 있게 한다.
     */
    @Transactional(readOnly = true)
    public boolean isRestorable(Long memberId) {
        return memberWithdrawalRepository
                .existsByMemberIdAndStatusAndPurgeScheduledAtAfter(
                        memberId,
                        MemberWithdrawalStatus.PENDING,
                        clock.instant()
                );
    }

    @Transactional(readOnly = true)
    public boolean isPendingEmail(String email) {
        return memberWithdrawalRepository.existsPendingByMemberEmail(email);
    }
}

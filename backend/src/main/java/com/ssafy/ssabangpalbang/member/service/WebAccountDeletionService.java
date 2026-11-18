package com.ssafy.ssabangpalbang.member.service;

import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.member.domain.Member;
import com.ssafy.ssabangpalbang.member.domain.MemberStatus;
import com.ssafy.ssabangpalbang.member.domain.MemberWithdrawalChannel;
import com.ssafy.ssabangpalbang.member.domain.MemberWithdrawalStatus;
import com.ssafy.ssabangpalbang.member.dto.response.MemberWithdrawalResponse;
import com.ssafy.ssabangpalbang.member.repository.MemberRepository;
import com.ssafy.ssabangpalbang.member.repository.MemberWithdrawalRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.Locale;

/**
 * 앱 없이 브라우저에서 계정 삭제를 요청한다(Google Play 계정 삭제 요구사항).
 *
 * <p>본인 확인은 앱 로그인과 같은 이메일·비밀번호로 한다. 가입 시 이메일 인증이 없어
 * 이메일 코드만으로는 계정 소유를 증명할 수 없기 때문이다.
 */
@Service
@RequiredArgsConstructor
public class WebAccountDeletionService {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private final MemberRepository memberRepository;
    private final MemberWithdrawalRepository memberWithdrawalRepository;
    private final MemberWithdrawalService memberWithdrawalService;
    private final PasswordEncoder passwordEncoder;

    /**
     * 이미 탈퇴 유예 중인 계정이면 새로 접수하지 않고 현재 처리 상태를 돌려준다.
     */
    @Transactional
    public Result request(
            String email,
            String password,
            String confirmationText,
            boolean deleteContents
    ) {
        memberWithdrawalService.validateConfirmationText(confirmationText);
        Member member = verifyOwner(email, password);
        return requestFor(member.getId(), deleteContents);
    }

    /**
     * 본인 확인을 마친 회원의 웹 탈퇴를 접수한다. 비밀번호·소셜 로그인 경로가 같이 쓴다.
     */
    @Transactional
    public Result requestFor(Long memberId, boolean deleteContents) {
        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.AUTH_LOGIN_FAILED
                ));
        if (member.getStatus() != MemberStatus.ACTIVE) {
            return memberWithdrawalRepository
                    .findForUpdateByMemberIdAndStatus(
                            memberId,
                            MemberWithdrawalStatus.PENDING
                    )
                    .map(pending -> new Result(
                            true,
                            OffsetDateTime.ofInstant(
                                    pending.getPurgeScheduledAt(),
                                    SEOUL
                            )
                    ))
                    .orElseThrow(() -> new BusinessException(
                            ErrorCode.MEMBER_ALREADY_WITHDRAWN
                    ));
        }

        MemberWithdrawalResponse response =
                memberWithdrawalService.requestWithdrawal(
                        memberId,
                        MemberWithdrawalChannel.WEB,
                        deleteContents
                );
        return new Result(false, response.purgeScheduledAt());
    }

    /**
     * 이메일 존재 여부·소셜 전용 계정 여부를 구분해 알려주지 않는다.
     */
    private Member verifyOwner(String email, String password) {
        if (email == null || email.isBlank()
                || password == null || password.isEmpty()) {
            throw new BusinessException(ErrorCode.AUTH_LOGIN_FAILED);
        }
        String normalizedEmail = email.strip().toLowerCase(Locale.ROOT);
        return memberRepository.findByEmail(normalizedEmail)
                .filter(member -> member.getPasswordHash() != null)
                .filter(member -> passwordEncoder.matches(
                        password,
                        member.getPasswordHash()
                ))
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.AUTH_LOGIN_FAILED
                ));
    }

    /**
     * @param alreadyRequested 이번 요청 전에 이미 탈퇴 유예 중이었는지
     */
    public record Result(
            boolean alreadyRequested,
            OffsetDateTime purgeScheduledAt
    ) {
    }
}

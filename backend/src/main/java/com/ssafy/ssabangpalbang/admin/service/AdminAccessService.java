package com.ssafy.ssabangpalbang.admin.service;

import com.ssafy.ssabangpalbang.admin.repository.AdminMemberRepository;
import com.ssafy.ssabangpalbang.admin.security.AdminSessionVerifier;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.member.domain.Member;
import com.ssafy.ssabangpalbang.member.domain.MemberStatus;
import com.ssafy.ssabangpalbang.member.repository.MemberRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AdminAccessService {
    private final MemberRepository members;
    private final AdminMemberRepository admins;
    private final ObjectProvider<AdminSessionVerifier> sessionVerifiers;

    @Transactional(propagation = Propagation.MANDATORY)
    public Long requireActiveAdmin() {
        AdminSessionVerifier verifier = sessionVerifiers.getIfAvailable();
        Long memberId = verifier == null ? null : verifier.requireVerifiedMemberId();
        if (memberId == null || memberId <= 0) {
            throw new BusinessException(ErrorCode.ADMIN_SESSION_REQUIRED);
        }
        // Also serializes this operator's create retries and coordinates with member withdrawal.
        Member member = members.findByIdForUpdate(memberId)
                .orElseThrow(() -> new BusinessException(ErrorCode.MEMBER_NOT_FOUND));
        if (member.getStatus() != MemberStatus.ACTIVE || member.getDeletedAt() != null) {
            throw new BusinessException(ErrorCode.AUTH_MEMBER_WITHDRAWN);
        }
        // Lock the grant until the operation commits, so revocation cannot race an in-flight write.
        if (admins.findForShare(memberId).isEmpty()) {
            throw new BusinessException(ErrorCode.ADMIN_ACCESS_DENIED);
        }
        return memberId;
    }
}

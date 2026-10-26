package com.ssafy.ssabangpalbang.admin.service;

import com.ssafy.ssabangpalbang.admin.repository.AdminAccountRepository;
import com.ssafy.ssabangpalbang.admin.security.AdminWebSessionVerifier;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AdminBmAccessService {
    private final AdminAccountRepository accounts;
    private final AdminWebSessionVerifier session;

    @Transactional(propagation = Propagation.MANDATORY)
    public Long requireActiveBmAdmin() {
        Long adminId = session.requireVerifiedAdminId();
        if (adminId == null || adminId <= 0) {
            throw new BusinessException(ErrorCode.ADMIN_SESSION_REQUIRED);
        }
        // Scalar locking reads avoid a stale JPA account/permission snapshot from the filter.
        // Lock order for every BM transaction: admin account -> BM grant -> business -> campaign/office/partner.
        if (accounts.findActiveIdForUpdate(adminId).isEmpty()
                || accounts.findBmPermissionForUpdate(adminId).isEmpty()) {
            throw new BusinessException(ErrorCode.ADMIN_ACCESS_DENIED);
        }
        return adminId;
    }
}

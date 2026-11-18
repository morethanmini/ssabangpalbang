package com.ssafy.ssabangpalbang.admin.security;

import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/** Uses only the principal established by BE-071's admin cookie filter. */
@Component
public class SecurityContextAdminWebSessionVerifier implements AdminWebSessionVerifier {
    @Override
    public Long requireVerifiedAdminId() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()
                || !(authentication.getPrincipal() instanceof AdminPrincipal principal)
                || principal.adminId() == null || principal.adminId() <= 0) {
            throw new BusinessException(ErrorCode.ADMIN_SESSION_REQUIRED);
        }
        return principal.adminId();
    }
}

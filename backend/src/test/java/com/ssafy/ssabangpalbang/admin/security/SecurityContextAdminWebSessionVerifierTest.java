package com.ssafy.ssabangpalbang.admin.security;

import com.ssafy.ssabangpalbang.admin.domain.AdminPermission;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SecurityContextAdminWebSessionVerifierTest {
    private final AdminWebSessionVerifier verifier = new SecurityContextAdminWebSessionVerifier();

    @AfterEach void clear() { SecurityContextHolder.clearContext(); }

    @Test void verifiedPrincipalReturnsAdminIdAndDoesNotLeakAcrossRequests() {
        authenticate(new AdminPrincipal(7L, "operator", "운영자", Set.of(AdminPermission.BM)));
        assertThat(verifier.requireVerifiedAdminId()).isEqualTo(7L);
        SecurityContextHolder.clearContext();
        denied();
        authenticate(new AdminPrincipal(9L, "other", "다른 운영자", Set.of(AdminPermission.COMMUNITY)));
        assertThat(verifier.requireVerifiedAdminId()).isEqualTo(9L);
    }

    @Test void rejectsMissingAnonymousAppPrincipalAndNonpositiveId() {
        denied();
        authenticate(7L); // ordinary app principal, even if its ID matches an admin
        denied();
        authenticate("anonymousUser");
        denied();
        for (Long id : new Long[]{null, 0L, -1L}) {
            authenticate(new AdminPrincipal(id, "invalid", "무효", Set.of(AdminPermission.BM)));
            denied();
        }
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                new AdminPrincipal(7L, "operator", "운영자", Set.of(AdminPermission.BM)), null));
        denied();
    }

    private void authenticate(Object principal) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, List.of()));
    }
    private void denied() {
        assertThatThrownBy(verifier::requireVerifiedAdminId).isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.ADMIN_SESSION_REQUIRED));
    }
}

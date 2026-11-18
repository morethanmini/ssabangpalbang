package com.ssafy.ssabangpalbang.admin.service;

import com.ssafy.ssabangpalbang.admin.domain.AdminAccount;
import com.ssafy.ssabangpalbang.admin.domain.AdminAuditAction;
import com.ssafy.ssabangpalbang.admin.domain.AdminAuditLog;
import com.ssafy.ssabangpalbang.admin.dto.response.AdminSessionResponse;
import com.ssafy.ssabangpalbang.admin.repository.AdminAccountRepository;
import com.ssafy.ssabangpalbang.admin.repository.AdminAuditLogRepository;
import com.ssafy.ssabangpalbang.admin.security.AdminLoginFailureStore;
import com.ssafy.ssabangpalbang.admin.security.AdminPrincipal;
import com.ssafy.ssabangpalbang.admin.security.AdminSessionStore;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

/**
 * 관리자 웹 로그인·로그아웃(BE-071).
 *
 * <p>실패 이력이 롤백되지 않도록 트랜잭션으로 묶지 않는다 — 감사 이력은 저장마다 따로 커밋된다.
 */
@Service
public class AdminAuthService {

    static final String LOGIN_FAILED_MESSAGE = "아이디 또는 비밀번호를 확인해 주세요.";
    static final String LOGIN_LOCKED_MESSAGE = "로그인 실패가 많아 잠시 잠겼어요. 잠시 후 다시 시도해 주세요.";

    private final AdminAccountRepository adminAccountRepository;
    private final AdminAuditLogRepository adminAuditLogRepository;
    private final AdminSessionStore sessionStore;
    private final AdminLoginFailureStore loginFailureStore;
    private final PasswordEncoder passwordEncoder;
    // 없는 아이디도 비밀번호 검사를 한 번 해서, 응답 시간으로 아이디 존재 여부가 드러나지 않게 한다.
    private final String dummyPasswordHash;

    public AdminAuthService(
            AdminAccountRepository adminAccountRepository,
            AdminAuditLogRepository adminAuditLogRepository,
            AdminSessionStore sessionStore,
            AdminLoginFailureStore loginFailureStore,
            PasswordEncoder passwordEncoder
    ) {
        this.adminAccountRepository = adminAccountRepository;
        this.adminAuditLogRepository = adminAuditLogRepository;
        this.sessionStore = sessionStore;
        this.loginFailureStore = loginFailureStore;
        this.passwordEncoder = passwordEncoder;
        this.dummyPasswordHash = passwordEncoder.encode("admin-login-timing-guard");
    }

    public AdminLogin login(String loginId, String password, String ipAddress) {
        if (loginFailureStore.isLocked(loginId)) {
            audit(null, loginId, AdminAuditAction.LOGIN_LOCKED, ipAddress);
            throw new BusinessException(ErrorCode.TOO_MANY_REQUESTS, LOGIN_LOCKED_MESSAGE);
        }

        AdminAccount account = adminAccountRepository.findByLoginId(loginId).orElse(null);
        boolean passwordMatches = passwordEncoder.matches(
                password,
                account == null ? dummyPasswordHash : account.getPasswordHash()
        );
        if (account == null || !passwordMatches || !account.isActive()) {
            loginFailureStore.recordFailure(loginId);
            audit(account == null ? null : account.getId(), loginId, AdminAuditAction.LOGIN_FAILED, ipAddress);
            throw new BusinessException(ErrorCode.AUTH_LOGIN_FAILED, LOGIN_FAILED_MESSAGE);
        }

        loginFailureStore.clear(loginId);
        String sessionToken = sessionStore.create(account.getId());
        audit(account.getId(), loginId, AdminAuditAction.LOGIN_SUCCEEDED, ipAddress);
        return new AdminLogin(
                sessionToken,
                AdminSessionResponse.from(AdminPrincipal.from(account))
        );
    }

    public void logout(AdminPrincipal principal, String sessionToken, String ipAddress) {
        sessionStore.delete(sessionToken);
        audit(principal.adminId(), principal.loginId(), AdminAuditAction.LOGOUT, ipAddress);
    }

    private void audit(Long adminId, String loginId, AdminAuditAction action, String ipAddress) {
        adminAuditLogRepository.save(AdminAuditLog.of(adminId, loginId, action, ipAddress));
    }

    public record AdminLogin(String sessionToken, AdminSessionResponse session) {
    }
}

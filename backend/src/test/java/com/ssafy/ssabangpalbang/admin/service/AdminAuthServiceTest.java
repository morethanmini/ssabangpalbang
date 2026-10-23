package com.ssafy.ssabangpalbang.admin.service;

import com.ssafy.ssabangpalbang.admin.domain.AdminAccount;
import com.ssafy.ssabangpalbang.admin.domain.AdminAccountStatus;
import com.ssafy.ssabangpalbang.admin.domain.AdminAuditAction;
import com.ssafy.ssabangpalbang.admin.domain.AdminAuditLog;
import com.ssafy.ssabangpalbang.admin.domain.AdminPermission;
import com.ssafy.ssabangpalbang.admin.repository.AdminAccountRepository;
import com.ssafy.ssabangpalbang.admin.repository.AdminAuditLogRepository;
import com.ssafy.ssabangpalbang.admin.security.AdminLoginFailureStore;
import com.ssafy.ssabangpalbang.admin.security.AdminPrincipal;
import com.ssafy.ssabangpalbang.admin.security.AdminSessionStore;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AdminAuthServiceTest {

    // 테스트 속도를 위해 BCrypt 비용을 최소(4)로 둔다.
    private static final PasswordEncoder ENCODER = new BCryptPasswordEncoder(4);
    private static final String IP = "10.0.0.1";

    @Mock
    private AdminAccountRepository adminAccountRepository;

    @Mock
    private AdminAuditLogRepository adminAuditLogRepository;

    @Mock
    private AdminSessionStore sessionStore;

    @Mock
    private AdminLoginFailureStore loginFailureStore;

    private AdminAuthService service;

    @BeforeEach
    void setUp() {
        service = new AdminAuthService(
                adminAccountRepository,
                adminAuditLogRepository,
                sessionStore,
                loginFailureStore,
                ENCODER
        );
    }

    @Test
    void 비밀번호가_맞으면_세션을_만들고_실패_횟수를_지우고_성공을_기록한다() {
        when(adminAccountRepository.findByLoginId("admin")).thenReturn(Optional.of(account(AdminAccountStatus.ACTIVE)));
        when(sessionStore.create(7L)).thenReturn("session");

        AdminAuthService.AdminLogin login = service.login("admin", "correct-password", IP);

        assertThat(login.sessionToken()).isEqualTo("session");
        assertThat(login.session().adminId()).isEqualTo(7L);
        assertThat(login.session().permissions()).containsExactly(AdminPermission.BM);
        verify(loginFailureStore).clear("admin");
        assertAudited(7L, AdminAuditAction.LOGIN_SUCCEEDED);
    }

    @Test
    void 비밀번호가_틀리면_실패를_세고_기록하고_401이다() {
        when(adminAccountRepository.findByLoginId("admin")).thenReturn(Optional.of(account(AdminAccountStatus.ACTIVE)));

        assertLoginFailed("wrong-password");

        verify(loginFailureStore).recordFailure("admin");
        verify(sessionStore, never()).create(any());
        assertAudited(7L, AdminAuditAction.LOGIN_FAILED);
    }

    @Test
    void 없는_아이디도_같은_401이고_아이디_없이_실패를_기록한다() {
        when(adminAccountRepository.findByLoginId("admin")).thenReturn(Optional.empty());

        assertLoginFailed("whatever");

        verify(loginFailureStore).recordFailure("admin");
        assertAudited(null, AdminAuditAction.LOGIN_FAILED);
    }

    @Test
    void 정지된_관리자는_비밀번호가_맞아도_로그인할_수_없다() {
        when(adminAccountRepository.findByLoginId("admin")).thenReturn(Optional.of(account(AdminAccountStatus.DISABLED)));

        assertLoginFailed("correct-password");

        verify(sessionStore, never()).create(any());
    }

    @Test
    void 잠긴_아이디는_비밀번호를_확인하지_않고_429다() {
        when(loginFailureStore.isLocked("admin")).thenReturn(true);

        assertThatThrownBy(() -> service.login("admin", "correct-password", IP))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.TOO_MANY_REQUESTS);

        verify(adminAccountRepository, never()).findByLoginId(any());
        assertAudited(null, AdminAuditAction.LOGIN_LOCKED);
    }

    @Test
    void 로그아웃은_세션을_지우고_기록한다() {
        service.logout(new AdminPrincipal(7L, "admin", "운영자", Set.of(AdminPermission.BM)), "session", IP);

        verify(sessionStore).delete("session");
        assertAudited(7L, AdminAuditAction.LOGOUT);
    }

    private void assertLoginFailed(String password) {
        assertThatThrownBy(() -> service.login("admin", password, IP))
                .isInstanceOf(BusinessException.class)
                .hasMessage(AdminAuthService.LOGIN_FAILED_MESSAGE)
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.AUTH_LOGIN_FAILED);
    }

    private void assertAudited(Long adminId, AdminAuditAction action) {
        ArgumentCaptor<AdminAuditLog> captor = ArgumentCaptor.forClass(AdminAuditLog.class);
        verify(adminAuditLogRepository).save(captor.capture());
        assertThat(captor.getValue().getAdminAccountId()).isEqualTo(adminId);
        assertThat(captor.getValue().getLoginId()).isEqualTo("admin");
        assertThat(captor.getValue().getAction()).isEqualTo(action);
        assertThat(captor.getValue().getIpAddress()).isEqualTo(IP);
    }

    private static AdminAccount account(AdminAccountStatus status) {
        AdminAccount account = AdminAccount.create(
                "admin",
                ENCODER.encode("correct-password"),
                "운영자",
                Set.of(AdminPermission.BM)
        );
        ReflectionTestUtils.setField(account, "id", 7L);
        ReflectionTestUtils.setField(account, "status", status);
        return account;
    }
}

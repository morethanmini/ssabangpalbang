package com.ssafy.ssabangpalbang.admin.service;

import com.ssafy.ssabangpalbang.admin.repository.AdminAccountRepository;
import com.ssafy.ssabangpalbang.admin.security.AdminWebSessionVerifier;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class AdminBmAccessServiceTest {
    final AdminAccountRepository accounts = mock(AdminAccountRepository.class);
    final AdminWebSessionVerifier session = mock(AdminWebSessionVerifier.class);
    final AdminBmAccessService service = new AdminBmAccessService(accounts, session);

    @Test void checksCurrentAccountThenBmGrant() {
        when(session.requireVerifiedAdminId()).thenReturn(7L);
        when(accounts.findActiveIdForUpdate(7L)).thenReturn(Optional.of(7L));
        when(accounts.findBmPermissionForUpdate(7L)).thenReturn(Optional.of("BM"));
        assertThat(service.requireActiveBmAdmin()).isEqualTo(7L);
        var order = inOrder(accounts);
        order.verify(accounts).findActiveIdForUpdate(7L);
        order.verify(accounts).findBmPermissionForUpdate(7L);
    }

    @Test void missingOrDisabledCurrentAccountIsDenied() {
        when(session.requireVerifiedAdminId()).thenReturn(7L);
        when(accounts.findActiveIdForUpdate(7L)).thenReturn(Optional.empty());
        denied(ErrorCode.ADMIN_ACCESS_DENIED);
        verify(accounts, never()).findBmPermissionForUpdate(anyLong());
    }

    @Test void currentGrantIsRequiredRegardlessOfEarlierAuthentication() {
        when(session.requireVerifiedAdminId()).thenReturn(7L);
        when(accounts.findActiveIdForUpdate(7L)).thenReturn(Optional.of(7L));
        when(accounts.findBmPermissionForUpdate(7L)).thenReturn(Optional.empty());
        denied(ErrorCode.ADMIN_ACCESS_DENIED);
    }

    @Test void missingIdentityNeverQueriesDatabase() {
        for (Long id : new Long[]{null, 0L, -1L}) {
            when(session.requireVerifiedAdminId()).thenReturn(id);
            denied(ErrorCode.ADMIN_SESSION_REQUIRED);
        }
        verifyNoInteractions(accounts);
    }

    private void denied(ErrorCode expected) {
        assertThatThrownBy(service::requireActiveBmAdmin).isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(expected));
    }
}

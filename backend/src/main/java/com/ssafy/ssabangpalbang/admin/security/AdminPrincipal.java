package com.ssafy.ssabangpalbang.admin.security;

import com.ssafy.ssabangpalbang.admin.domain.AdminAccount;
import com.ssafy.ssabangpalbang.admin.domain.AdminPermission;

import java.util.Set;

/**
 * 관리자 세션으로 인증된 관리자. 관리자 API 컨트롤러에서 {@code @AuthenticationPrincipal AdminPrincipal}로 받는다.
 */
public record AdminPrincipal(
        Long adminId,
        String loginId,
        String name,
        Set<AdminPermission> permissions
) {

    public static AdminPrincipal from(AdminAccount account) {
        return new AdminPrincipal(
                account.getId(),
                account.getLoginId(),
                account.getName(),
                Set.copyOf(account.getPermissions())
        );
    }
}

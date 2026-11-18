package com.ssafy.ssabangpalbang.admin.dto.response;

import com.ssafy.ssabangpalbang.admin.domain.AdminPermission;
import com.ssafy.ssabangpalbang.admin.security.AdminPrincipal;

import java.util.List;

/** 관리자 웹(admin/src/auth/types.ts)의 {@code AdminSession}과 같은 모양이다. */
public record AdminSessionResponse(
        Long adminId,
        String name,
        List<AdminPermission> permissions
) {

    public static AdminSessionResponse from(AdminPrincipal principal) {
        return new AdminSessionResponse(
                principal.adminId(),
                principal.name(),
                principal.permissions().stream().sorted().toList()
        );
    }
}

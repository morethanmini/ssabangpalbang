package com.ssafy.ssabangpalbang.admin.domain;

/**
 * 관리자 웹 메뉴 묶음 권한. 관리자 웹(admin/src/auth/types.ts)의 ADMIN_PERMISSIONS와 같은 값이다.
 *
 * <p>권한마다 관리자 API 경로 묶음이 정해져 있다. 예: {@code BM} → {@code /api/v1/admin/bm/**}.
 */
public enum AdminPermission {

    COMMUNITY("community"),
    BM("bm"),
    APARTMENT("apartment"),
    REVIEW("review"),
    AI_OPS("ai-ops");

    private final String pathSegment;

    AdminPermission(String pathSegment) {
        this.pathSegment = pathSegment;
    }

    public String pathPattern() {
        return "/api/v1/admin/" + pathSegment + "/**";
    }

    public String authority() {
        return "ADMIN_" + name();
    }
}

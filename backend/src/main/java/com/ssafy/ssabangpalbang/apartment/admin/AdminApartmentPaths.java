package com.ssafy.ssabangpalbang.apartment.admin;

import com.ssafy.ssabangpalbang.admin.domain.AdminPermission;

/**
 * 관리자 아파트·실거래 API 경로(S15P31F104-223·238·207·226). 모두 {@link #BASE} 아래라 BE-071 관리자 보안 체인이
 * {@link AdminPermission#APARTMENT} 권한으로 검사한다(AdminSecurityConfiguration). 이 접두 밖에 두면 관리자 체인의
 * denyAll에 걸려 403이므로, 새 경로도 여기 상수로만 만든다({@code AdminApartmentPathsTest}가 컨트롤러 매핑과 대조한다).
 */
public final class AdminApartmentPaths {

    /** {@link AdminPermission#APARTMENT}의 경로 묶음 {@code /api/v1/admin/apartment/**}의 접두. */
    public static final String BASE = "/api/v1/admin/apartment";

    public static final String APARTMENTS = BASE + "/apartments";
    public static final String TRANSACTION_GAPS = BASE + "/transaction-gaps";
    public static final String TRANSACTION_SOURCES = BASE + "/transaction-sources";
    public static final String TRANSACTIONS = BASE + "/transactions";
    public static final String MATCH_RULES = BASE + "/match-rules";
    public static final String EXCLUSIONS = BASE + "/exclusions";
    public static final String TRANSACTION_LINKS = BASE + "/transaction-links";
    public static final String RELINKS = BASE + "/relinks";

    private AdminApartmentPaths() {
    }
}

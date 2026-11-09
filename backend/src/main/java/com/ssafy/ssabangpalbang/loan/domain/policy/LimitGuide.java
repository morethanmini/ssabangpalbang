package com.ssafy.ssabangpalbang.loan.domain.policy;

/**
 * 공식 안내의 최대 한도 문구. 산출한 한도가 아니며 실제 한도는 심사로 정해진다.
 * {@code maxAmountWon}은 해당 구분이 입력으로 확정될 때만 채운다.
 */
public record LimitGuide(boolean available, String reason, String ruleVersion, Long maxAmountWon, String description) {

    public static final String CONTRACT_DATE_REQUIRED = "CONTRACT_DATE_REQUIRED";

    public static LimitGuide unavailable(String reason, String description) {
        return new LimitGuide(false, reason, null, null, description);
    }
}

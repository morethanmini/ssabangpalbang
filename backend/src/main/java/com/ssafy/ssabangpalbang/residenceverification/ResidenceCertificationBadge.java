package com.ssafy.ssabangpalbang.residenceverification;

/**
 * 리뷰에 붙이는 거주 인증 표시(BE-075, PM-025 #3). 저장하지 않고 승인 기간에서 계산한다.
 *
 * @param certifiedWhenWritten 리뷰 내용을 쓴 시각(수정했으면 마지막 수정 시각)에 이 단지 거주 인증 기간이었는지.
 *                             만료·이사·다른 단지 승인 뒤에도 남고, 심사자 회수만 없앤다
 * @param certifiedNow         지금 이 단지 거주 인증이 유효한지
 */
public record ResidenceCertificationBadge(boolean certifiedWhenWritten, boolean certifiedNow) {

    public static final ResidenceCertificationBadge NONE = new ResidenceCertificationBadge(false, false);
}

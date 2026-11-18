package com.ssafy.ssabangpalbang.visitreview.certification;

/**
 * 리뷰에 붙이는 스터디 임장 인증 표시. 작성 당시와 지금을 구분한다(BE-073, PM-025).
 *
 * @param certifiedWhenWritten 리뷰 내용을 쓴 시각(수정했으면 마지막 수정 시각)에 인증 상태였는지
 * @param certifiedNow         지금 인증 상태인지(관리자 회수·부여 반영)
 */
public record VisitCertificationBadge(boolean certifiedWhenWritten, boolean certifiedNow) {

    public static final VisitCertificationBadge NONE = new VisitCertificationBadge(false, false);
}

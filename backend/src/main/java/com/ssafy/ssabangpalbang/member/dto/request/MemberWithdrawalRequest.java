package com.ssafy.ssabangpalbang.member.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

@Schema(description = "회원 탈퇴 요청")
public record MemberWithdrawalRequest(
        @Schema(
                description = "폐기할 현재 Refresh Token",
                requiredMode = Schema.RequiredMode.REQUIRED
        )
        @NotBlank(message = "Refresh Token은 필수 값입니다.")
        String refreshToken,
        @Schema(
                description = "회원 탈퇴 확인 문구",
                example = "회원탈퇴",
                requiredMode = Schema.RequiredMode.REQUIRED
        )
        String confirmationText,
        @Schema(
                description = "작성한 게시글·댓글·채팅·스터디원 평가·아파트 리뷰와 보낸 쪽지도 함께 삭제할지 여부. "
                        + "생략하면 false이며, 남긴 게시글·댓글·아파트 리뷰는 작성자가 \"탈퇴한 회원\"으로, "
                        + "채팅·보낸 쪽지는 파기 뒤 익명화된 닉네임(탈퇴회원#…)으로 표시됩니다. "
                        + "true면 게시글 제목·본문과 댓글·리뷰 본문도 비웁니다. "
                        + "삭제는 유예 기간(14일)이 끝나 개인정보를 파기할 때 처리합니다.",
                example = "false"
        )
        Boolean deleteContents
) {

    public boolean deleteContentsOrDefault() {
        return Boolean.TRUE.equals(deleteContents);
    }
}

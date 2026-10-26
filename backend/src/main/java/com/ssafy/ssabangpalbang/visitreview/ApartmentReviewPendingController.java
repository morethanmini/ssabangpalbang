package com.ssafy.ssabangpalbang.visitreview;

import com.ssafy.ssabangpalbang.auth.security.AuthenticatedMember;
import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import com.ssafy.ssabangpalbang.global.response.ResponseCode;
import com.ssafy.ssabangpalbang.visitreview.dto.ReviewPendingResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 임장 종료 뒤 아직 쓰지 않은 아파트 리뷰 대기(BE-073). 응답 계약은 초안이며 본인 것만 돌려준다. */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/members/me/apartment-review-pendings")
@Tag(name = "아파트 리뷰 작성 대기", description = "BE-073 초안. 앱 로그인 회원 본인의 대기만 조회합니다.")
public class ApartmentReviewPendingController {

    private final ApartmentReviewPendingService service;

    @GetMapping
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "내 리뷰 작성 대기 목록",
            description = "임장을 마쳤지만 리뷰를 제출하지 않은 단지 목록(최신순, 최대 50). 앱을 닫았다 열어도 복구됩니다.")
    public ApiResponse<ReviewPendingResponse> list(@AuthenticationPrincipal AuthenticatedMember member) {
        return ApiResponse.success(Code.LIST_SUCCESS,
                new ReviewPendingResponse(service.listPending(member.memberId())));
    }

    private enum Code implements ResponseCode {
        LIST_SUCCESS("APARTMENT_REVIEW_PENDING_LIST_SUCCESS", "리뷰 작성 대기 목록을 조회했습니다.");

        private final String code;
        private final String message;

        Code(String code, String message) {
            this.code = code;
            this.message = message;
        }

        @Override
        public String getCode() {
            return code;
        }

        @Override
        public String getMessage() {
            return message;
        }
    }
}

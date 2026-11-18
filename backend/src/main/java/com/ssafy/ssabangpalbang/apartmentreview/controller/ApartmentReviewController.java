package com.ssafy.ssabangpalbang.apartmentreview.controller;

import com.ssafy.ssabangpalbang.apartmentreview.domain.ApartmentReviewExperienceType;
import com.ssafy.ssabangpalbang.apartmentreview.dto.request.ApartmentReviewUpsertRequest;
import com.ssafy.ssabangpalbang.apartmentreview.dto.response.ApartmentReviewListResponse;
import com.ssafy.ssabangpalbang.apartmentreview.dto.response.ApartmentReviewMyResponse;
import com.ssafy.ssabangpalbang.apartmentreview.dto.response.ApartmentReviewSummaryResponse;
import com.ssafy.ssabangpalbang.apartmentreview.service.ApartmentReviewService;
import com.ssafy.ssabangpalbang.auth.security.AuthenticatedMember;
import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import com.ssafy.ssabangpalbang.global.response.ResponseCode;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** BE-072 아파트 리뷰. 앱 로그인 회원만 쓴다. */
@RestController
@RequiredArgsConstructor
@Validated
@RequestMapping("/api/v1/apartments/{apartmentId}/reviews")
@Tag(name = "아파트 리뷰", description = "BE-072 회원·아파트당 리뷰 1개, 별점 1~5점 0.5 단위, 본문 500자")
public class ApartmentReviewController {

    private final ApartmentReviewService service;

    @PutMapping("/me")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "내 리뷰 작성·수정",
            description = "없으면 만들고 있으면 고칩니다. 같은 요청을 다시 보내도 리뷰는 하나입니다. "
                    + "관리자가 숨긴 리뷰는 고칠 수 없습니다(409). 임장 뒤 작성 대기가 있으면 완료됩니다.")
    public ApiResponse<ApartmentReviewMyResponse> upsert(
            @AuthenticationPrincipal AuthenticatedMember member,
            @PathVariable @Positive Long apartmentId,
            @Valid @RequestBody ApartmentReviewUpsertRequest request
    ) {
        return ApiResponse.success(Code.UPSERT_SUCCESS, service.upsert(member.memberId(), apartmentId, request));
    }

    @GetMapping("/me")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "내 리뷰 조회", description = "없으면 data가 null입니다.")
    public ApiResponse<ApartmentReviewMyResponse> findMine(
            @AuthenticationPrincipal AuthenticatedMember member,
            @PathVariable @Positive Long apartmentId
    ) {
        return ApiResponse.success(Code.MY_SUCCESS, service.findMine(member.memberId(), apartmentId));
    }

    @DeleteMapping("/me")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "내 리뷰 삭제", description = "지울 리뷰가 없어도 성공합니다. 삭제 뒤 다시 쓰면 새 리뷰가 됩니다. 관리자가 숨긴 리뷰는 409 APARTMENT_REVIEW_HIDDEN.")
    public ApiResponse<Void> deleteMine(
            @AuthenticationPrincipal AuthenticatedMember member,
            @PathVariable @Positive Long apartmentId
    ) {
        service.deleteMine(member.memberId(), apartmentId);
        return ApiResponse.success(Code.DELETE_SUCCESS);
    }

    @GetMapping
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "공개 리뷰 목록",
            description = "최신순. cursor는 이전 응답의 nextCursor입니다. 내가 차단한 회원의 리뷰는 보이지 않습니다. "
                    + "experienceType을 주면 그 경험 유형만 봅니다.")
    public ApiResponse<ApartmentReviewListResponse> list(
            @AuthenticationPrincipal AuthenticatedMember member,
            @PathVariable @Positive Long apartmentId,
            @RequestParam(required = false) ApartmentReviewExperienceType experienceType,
            @RequestParam(required = false) @Positive Long cursor,
            @RequestParam(defaultValue = "20") @Min(1) @Max(50) int size
    ) {
        return ApiResponse.success(Code.LIST_SUCCESS,
                service.list(member.memberId(), apartmentId, experienceType, cursor, size));
    }

    @GetMapping("/summary")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "리뷰 집계",
            description = "공개 리뷰 수·평균 별점·1~5점 분포(0.5점은 내림). experienceType을 주면 그 경험 유형만 셉니다.")
    public ApiResponse<ApartmentReviewSummaryResponse> summarize(
            @PathVariable @Positive Long apartmentId,
            @RequestParam(required = false) ApartmentReviewExperienceType experienceType
    ) {
        return ApiResponse.success(Code.SUMMARY_SUCCESS, service.summarize(apartmentId, experienceType));
    }

    private enum Code implements ResponseCode {
        UPSERT_SUCCESS("APARTMENT_REVIEW_UPSERT_SUCCESS", "리뷰를 저장했습니다."),
        MY_SUCCESS("APARTMENT_REVIEW_MY_SUCCESS", "내 리뷰를 조회했습니다."),
        DELETE_SUCCESS("APARTMENT_REVIEW_DELETE_SUCCESS", "리뷰를 삭제했습니다."),
        LIST_SUCCESS("APARTMENT_REVIEW_LIST_SUCCESS", "리뷰 목록을 조회했습니다."),
        SUMMARY_SUCCESS("APARTMENT_REVIEW_SUMMARY_SUCCESS", "리뷰 집계를 조회했습니다.");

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

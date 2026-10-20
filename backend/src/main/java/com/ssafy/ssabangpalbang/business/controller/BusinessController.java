package com.ssafy.ssabangpalbang.business.controller;

import com.ssafy.ssabangpalbang.auth.security.AuthenticatedMember;
import com.ssafy.ssabangpalbang.business.dto.request.BusinessDraftCreateRequest;
import com.ssafy.ssabangpalbang.business.dto.response.BusinessDraftResponse;
import com.ssafy.ssabangpalbang.business.response.BusinessResponseCode;
import com.ssafy.ssabangpalbang.business.service.BusinessDraftService;
import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/businesses")
@Tag(name = "사업자", description = "사업자 등록 초안 관리. 초안 생성만으로 승인·노출·청구되지 않습니다.")
@SecurityRequirement(name = "bearerAuth")
public class BusinessController {
    private final BusinessDraftService businessDraftService;

    @PostMapping
    @Operation(summary = "사업자 등록 초안 생성",
            description = "활성 회원이 사업자 계정과 최초 DRAFT 신청서를 생성합니다. "
                    + "같은 clientRequestId와 businessType으로 재요청하면 기존 결과를 반환합니다.")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "201", description = "초안 최초 생성"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "기존 생성 결과 반환"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "유형·UUID·필수값 오류"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "인증 토큰 없음·오류"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "탈퇴·삭제된 회원"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "회원 없음"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "같은 요청 ID에 다른 유형 사용")
    })
    public ResponseEntity<ApiResponse<BusinessDraftResponse>> create(
            @AuthenticationPrincipal AuthenticatedMember member,
            @Valid @RequestBody BusinessDraftCreateRequest request
    ) {
        BusinessDraftService.CreateResult result = businessDraftService.create(member.memberId(), request);
        return ResponseEntity.status(result.alreadyCreated() ? HttpStatus.OK : HttpStatus.CREATED)
                .body(ApiResponse.success(
                        result.alreadyCreated() ? BusinessResponseCode.BUSINESS_DRAFT_ALREADY_CREATED
                                : BusinessResponseCode.BUSINESS_DRAFT_CREATED,
                        result.response()));
    }
}

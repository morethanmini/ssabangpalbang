package com.ssafy.ssabangpalbang.moderation.controller;

import com.ssafy.ssabangpalbang.auth.security.AuthenticatedMember;
import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import com.ssafy.ssabangpalbang.moderation.dto.request.UgcRulesAgreementRequest;
import com.ssafy.ssabangpalbang.moderation.dto.response.UgcRulesAgreementResponse;
import com.ssafy.ssabangpalbang.moderation.dto.response.UgcRulesAgreementResponseCode;
import com.ssafy.ssabangpalbang.moderation.service.UgcRulesAgreementService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/members/me/ugc-rules-agreement")
@RequiredArgsConstructor
@Tag(name = "커뮤니티 이용 규칙 동의", description = "게시글·댓글·채팅·쪽지·리뷰 작성 전 필요한 이용 규칙 동의(FE-012)")
public class UgcRulesAgreementController {

    private final UgcRulesAgreementService ugcRulesAgreementService;

    @GetMapping
    @Operation(
            summary = "내 이용 규칙 동의 상태 조회",
            description = "현재 이용 규칙 버전과 그 버전에 동의했는지 돌려줍니다. 규칙이 개정되면 이전 버전 동의자도 agreed=false입니다."
    )
    @SecurityRequirement(name = "bearerAuth")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "200", description = "조회 성공"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "401", description = "인증 실패")
    })
    public ApiResponse<UgcRulesAgreementResponse> getMyAgreement(
            @AuthenticationPrincipal AuthenticatedMember member
    ) {
        return ApiResponse.success(
                UgcRulesAgreementResponseCode.RETRIEVED,
                ugcRulesAgreementService.getStatus(member.memberId())
        );
    }

    @PostMapping
    @Operation(
            summary = "이용 규칙 동의",
            description = "앱이 보여 준 규칙 버전으로 동의합니다. 같은 버전에 다시 보내도 결과가 같고 동의 시각은 처음 값으로 남습니다. "
                    + "버전이 현재와 다르면 409 UGC_RULES_VERSION_MISMATCH와 data.currentVersion을 돌려줍니다."
    )
    @SecurityRequirement(name = "bearerAuth")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "200", description = "동의 저장(이미 동의한 경우 포함)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "400", description = "version이 없거나 양수가 아님"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "401", description = "인증 실패"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "409", description = "현재 규칙 버전과 다름")
    })
    public ApiResponse<UgcRulesAgreementResponse> agree(
            @AuthenticationPrincipal AuthenticatedMember member,
            @Valid @RequestBody UgcRulesAgreementRequest request
    ) {
        return ApiResponse.success(
                UgcRulesAgreementResponseCode.AGREED,
                ugcRulesAgreementService.agree(member.memberId(), request.version())
        );
    }
}

package com.ssafy.ssabangpalbang.moderation.controller;

import com.ssafy.ssabangpalbang.auth.security.AuthenticatedMember;
import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import com.ssafy.ssabangpalbang.moderation.dto.response.MemberSanctionResponseCode;
import com.ssafy.ssabangpalbang.moderation.dto.response.MyMemberSanctionsResponse;
import com.ssafy.ssabangpalbang.moderation.service.MemberSanctionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/members/me/sanctions")
@RequiredArgsConstructor
@Tag(name = "내 제재", description = "운영자가 내린 경고·7일 소통 제한 조회(BE-025, PM-009)")
public class MemberSanctionController {

    private final MemberSanctionService memberSanctionService;

    @GetMapping
    @Operation(
            summary = "내 제재 조회",
            description = "본인 제재만 최근 시작 순으로 돌려줍니다. 지금 소통 제한 중이면 restrictedUntil에 연장까지 포함한 "
                    + "마지막 종료 시각을 줍니다. 내부 메모와 처리 관리자는 담지 않습니다."
    )
    @SecurityRequirement(name = "bearerAuth")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "200", description = "조회 성공(제재가 없으면 빈 목록)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "401", description = "인증 실패")
    })
    public ApiResponse<MyMemberSanctionsResponse> getMySanctions(
            @AuthenticationPrincipal AuthenticatedMember member
    ) {
        return ApiResponse.success(
                MemberSanctionResponseCode.MY_SANCTIONS_RETRIEVED,
                memberSanctionService.listMine(member.memberId())
        );
    }
}

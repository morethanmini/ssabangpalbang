package com.ssafy.ssabangpalbang.moderation.controller;

import com.ssafy.ssabangpalbang.auth.security.AuthenticatedMember;
import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import com.ssafy.ssabangpalbang.moderation.dto.response.BlockedMemberListResponse;
import com.ssafy.ssabangpalbang.moderation.dto.response.MemberBlockResponse;
import com.ssafy.ssabangpalbang.moderation.dto.response.MemberBlockResponseCode;
import com.ssafy.ssabangpalbang.moderation.service.MemberBlockService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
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
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/members")
@RequiredArgsConstructor
@Validated
@Tag(name = "사용자 차단", description = "차단한 회원 기준의 개인 보호 설정. 운영자 소통 제한과 별개입니다.")
public class MemberBlockController {

    private final MemberBlockService memberBlockService;

    @PutMapping("/{memberId}/block")
    @Operation(
            summary = "사용자 차단",
            description = "활성 회원을 멱등하게 차단합니다. 이미 차단했으면 MEMBER_ALREADY_BLOCKED로 응답합니다."
    )
    @SecurityRequirement(name = "bearerAuth")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "200", description = "신규 차단 또는 이미 차단한 상태"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "400", description = "회원 ID가 올바르지 않거나 본인을 차단함"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "401", description = "인증 실패"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "404", description = "차단할 회원을 찾을 수 없음(없음·탈퇴)")
    })
    public ApiResponse<MemberBlockResponse> block(
            @AuthenticationPrincipal AuthenticatedMember member,
            @PathVariable @Positive Long memberId
    ) {
        boolean blocked = memberBlockService.block(member.memberId(), memberId);
        return ApiResponse.success(
                blocked ? MemberBlockResponseCode.BLOCKED : MemberBlockResponseCode.ALREADY_BLOCKED,
                new MemberBlockResponse(memberId, true)
        );
    }

    @DeleteMapping("/{memberId}/block")
    @Operation(
            summary = "사용자 차단 해제",
            description = "멱등하게 차단을 해제합니다. 원래 차단하지 않았으면 MEMBER_ALREADY_UNBLOCKED로 응답합니다."
    )
    @SecurityRequirement(name = "bearerAuth")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "200", description = "차단 해제 또는 원래 차단하지 않은 상태"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "400", description = "회원 ID가 올바르지 않음"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "401", description = "인증 실패")
    })
    public ApiResponse<MemberBlockResponse> unblock(
            @AuthenticationPrincipal AuthenticatedMember member,
            @PathVariable @Positive Long memberId
    ) {
        boolean unblocked = memberBlockService.unblock(member.memberId(), memberId);
        return ApiResponse.success(
                unblocked ? MemberBlockResponseCode.UNBLOCKED : MemberBlockResponseCode.ALREADY_UNBLOCKED,
                new MemberBlockResponse(memberId, false)
        );
    }

    @GetMapping("/me/blocks")
    @Operation(summary = "내 차단 목록 조회", description = "최근 차단한 순서로 조회합니다. 탈퇴한 회원은 빠집니다.")
    @SecurityRequirement(name = "bearerAuth")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "200", description = "조회 성공"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "400", description = "cursor 또는 size가 올바르지 않음"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "401", description = "인증 실패")
    })
    public ApiResponse<BlockedMemberListResponse> getMyBlocks(
            @AuthenticationPrincipal AuthenticatedMember member,
            @Parameter(description = "이전 응답의 nextCursor", example = "30")
            @RequestParam(required = false) @Positive Long cursor,
            @Parameter(description = "조회 개수 (1~100)", example = "20")
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size
    ) {
        return ApiResponse.success(
                MemberBlockResponseCode.BLOCK_LIST_RETRIEVED,
                memberBlockService.getBlocks(member.memberId(), cursor, size)
        );
    }
}

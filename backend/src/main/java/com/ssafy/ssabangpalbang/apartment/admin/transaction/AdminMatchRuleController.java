package com.ssafy.ssabangpalbang.apartment.admin.transaction;

import com.ssafy.ssabangpalbang.admin.security.AdminPrincipal;
import com.ssafy.ssabangpalbang.apartment.admin.AdminApartmentPaths;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.request.MatchRuleRequest;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.AdminTransactionResponseCode;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.MatchRuleApplyResponse;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.MatchRuleDeletePreviewResponse;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.MatchRuleDeleteResponse;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.MatchRuleItem;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.MatchRulePreviewResponse;
import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 관리자 수동 매칭 규칙 API(S15P31F104-207, ADMIN-BE-002).
 * BE-071 관리자 보안 체인이 {@link AdminApartmentPaths#BASE} 아래 경로를 관리자 웹 세션과
 * {@code APARTMENT} 권한으로 검사한다(없으면 401, 권한 없으면 403).
 * 인증된 관리자({@link AdminPrincipal})의 관리자 계정 id를 규칙 작성자·결손 처리자({@code ADMIN:{id}})로 남긴다.
 */
@RestController
@RequestMapping(AdminApartmentPaths.MATCH_RULES)
@RequiredArgsConstructor
@Validated
@Tag(
        name = "관리자 수동 매칭 규칙",
        description = "aptSeq(+동)을 아파트에 연결하는 수동 매칭 규칙의 미리보기·적용·목록·삭제. 적용 후 그 범위의 미매칭 실거래를 즉시 재처리합니다. "
                + "BE-071 관리자 웹 세션과 APARTMENT 권한 필수(변경 요청은 XSRF 토큰 포함)"
)
public class AdminMatchRuleController {

    private final AdminMatchRuleService matchRuleService;

    @PostMapping("/preview")
    @Operation(
            summary = "수동 매칭 규칙 미리보기",
            description = "규칙으로 다시 매칭될 미매칭 거래 수, 덮이지 않는 수, 다른 아파트로 이미 저장된 거래 수, 적용 가능 여부와 분할 단지 경고를 계산합니다. "
                    + "데이터를 바꾸지 않습니다."
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "미리보기 계산 성공"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "aptSeq·동·아파트 ID 형식 오류"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "관리자 세션 없음·만료(AUTH_ACCESS_TOKEN_INVALID)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "APARTMENT 권한 없음 또는 변경 요청의 XSRF 토큰 누락·불일치(COMMON_FORBIDDEN)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "아파트 없음")
    })
    public ApiResponse<MatchRulePreviewResponse> preview(@Valid @RequestBody MatchRuleRequest request) {
        return ApiResponse.success(
                AdminTransactionResponseCode.ADMIN_MATCH_RULE_PREVIEW_SUCCESS,
                matchRuleService.preview(request)
        );
    }

    @PostMapping
    @Operation(
            summary = "수동 매칭 규칙 적용",
            description = "미리보기를 서버에서 다시 계산해 적용할 수 있을 때만 규칙을 저장하고, 이어서 그 aptSeq(+동)의 미매칭 거래를 재처리합니다. "
                    + "새로 만들면 201, 같은 규칙이 이미 같은 아파트로 있으면 200(재처리는 다시 함)입니다. 적재 Job 실행 중이면 409입니다."
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "같은 규칙이 이미 있음·재처리"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "201", description = "규칙 생성·재처리"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "aptSeq·동·아파트 ID 형식 오류"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "관리자 세션 없음·만료(AUTH_ACCESS_TOKEN_INVALID)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "APARTMENT 권한 없음 또는 변경 요청의 XSRF 토큰 누락·불일치(COMMON_FORBIDDEN)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "아파트 없음"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "저장 거래 영향·덮을 결손 없음·다른 아파트 규칙 있음·적재 실행 중")
    })
    public ResponseEntity<ApiResponse<MatchRuleApplyResponse>> apply(
            @AuthenticationPrincipal AdminPrincipal admin,
            @Valid @RequestBody MatchRuleRequest request
    ) {
        MatchRuleApplyResponse response = matchRuleService.apply(request, admin.adminId());
        if (response.created()) {
            return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(
                    AdminTransactionResponseCode.ADMIN_MATCH_RULE_CREATE_SUCCESS, response
            ));
        }
        return ResponseEntity.ok(ApiResponse.success(AdminTransactionResponseCode.ADMIN_MATCH_RULE_ALREADY_EXISTS, response));
    }

    @GetMapping
    @Operation(summary = "수동 매칭 규칙 목록 조회", description = "최근 생성순으로 반환합니다. includeDeleted=true면 지운 규칙도 포함합니다.")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "목록 조회 성공"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "aptSeq가 20자를 넘음"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "관리자 세션 없음·만료(AUTH_ACCESS_TOKEN_INVALID)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "APARTMENT 권한 없음 또는 변경 요청의 XSRF 토큰 누락·불일치(COMMON_FORBIDDEN)")
    })
    public ApiResponse<List<MatchRuleItem>> getRules(
            @Parameter(description = "aptSeq", example = "11680-4220") @RequestParam(required = false) String aptSeq,
            @Parameter(description = "지운 규칙 포함 여부", example = "false")
            @RequestParam(required = false, defaultValue = "false") boolean includeDeleted
    ) {
        return ApiResponse.success(
                AdminTransactionResponseCode.ADMIN_MATCH_RULE_LIST_SUCCESS,
                matchRuleService.getRules(aptSeq, includeDeleted)
        );
    }

    @PostMapping("/{ruleId}/delete-preview")
    @Operation(summary = "수동 매칭 규칙 삭제 미리보기", description = "지금 삭제하면 단지에서 떼어내 미매칭으로 돌아갈 저장 거래 수를 계산합니다.")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "계산 성공"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "규칙 ID가 올바르지 않음"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "관리자 세션 없음·만료(AUTH_ACCESS_TOKEN_INVALID)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "APARTMENT 권한 없음 또는 변경 요청의 XSRF 토큰 누락·불일치(COMMON_FORBIDDEN)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "규칙 없음")
    })
    public ApiResponse<MatchRuleDeletePreviewResponse> previewDelete(
            @Parameter(description = "규칙 ID", example = "17")
            @PathVariable @Min(value = 1, message = "규칙 ID는 1 이상이어야 합니다.") Long ruleId
    ) {
        return ApiResponse.success(
                AdminTransactionResponseCode.ADMIN_MATCH_RULE_DELETE_PREVIEW_SUCCESS,
                matchRuleService.previewDelete(ruleId)
        );
    }

    @DeleteMapping("/{ruleId}")
    @Operation(
            summary = "수동 매칭 규칙 삭제",
            description = "규칙을 소프트 삭제하고 그 규칙으로 붙어 있던 저장 거래를 단지에서 떼어내 미매칭(PENDING)으로 되돌립니다. 지운 규칙은 "
                    + "그 aptSeq(+동) 거래를 그 아파트에 자동 매칭하지 않는 표시로 남습니다. 적재 Job 실행 중이면 409입니다."
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "삭제 성공(이미 지운 규칙이면 ALREADY_DELETED)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "규칙 ID가 올바르지 않음"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "관리자 세션 없음·만료(AUTH_ACCESS_TOKEN_INVALID)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "APARTMENT 권한 없음 또는 변경 요청의 XSRF 토큰 누락·불일치(COMMON_FORBIDDEN)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "규칙 없음"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "적재 Job 실행 중")
    })
    public ApiResponse<MatchRuleDeleteResponse> delete(
            @AuthenticationPrincipal AdminPrincipal admin,
            @Parameter(description = "규칙 ID", example = "17")
            @PathVariable @Min(value = 1, message = "규칙 ID는 1 이상이어야 합니다.") Long ruleId
    ) {
        return ApiResponse.success(
                AdminTransactionResponseCode.ADMIN_MATCH_RULE_DELETE_SUCCESS,
                matchRuleService.delete(ruleId, admin.adminId())
        );
    }
}

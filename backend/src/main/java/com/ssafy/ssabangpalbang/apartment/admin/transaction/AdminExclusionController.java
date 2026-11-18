package com.ssafy.ssabangpalbang.apartment.admin.transaction;

import com.ssafy.ssabangpalbang.admin.security.AdminPrincipal;
import com.ssafy.ssabangpalbang.apartment.admin.AdminApartmentPaths;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.request.ExclusionCreateRequest;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.AdminTransactionResponseCode;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.ExclusionCreateResponse;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.ExclusionDeleteResponse;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.ExclusionItem;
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
 * 관리자 결손 제외 규칙 API(S15P31F104-207, ADMIN-BE-002).
 * BE-071 관리자 보안 체인이 {@link AdminApartmentPaths#BASE} 아래 경로를 관리자 웹 세션과
 * {@code APARTMENT} 권한으로 검사한다(없으면 401, 권한 없으면 403).
 * 처리자는 인증된 관리자({@link AdminPrincipal})의 관리자 계정 id({@code ADMIN:{id}})다.
 */
@RestController
@RequestMapping(AdminApartmentPaths.EXCLUSIONS)
@RequiredArgsConstructor
@Validated
@Tag(
        name = "관리자 결손 제외 규칙",
        description = "연결하지 않을 실거래(데이터 오류·대상 아님)를 거래 1건 또는 단지(동) 단위로 정규 수집·재처리에서 제외합니다. "
                + "BE-071 관리자 웹 세션과 APARTMENT 권한 필수(변경 요청은 XSRF 토큰 포함)"
)
public class AdminExclusionController {

    private final AdminExclusionService exclusionService;

    @PostMapping
    @Operation(
            summary = "결손 제외 규칙 생성",
            description = "범위 안의 미매칭 거래를 IGNORED로 바꾸고, 이후 수집·재처리에서 결손·저장 없이 건수만 셉니다. 범위 안에 이미 저장된 거래가 "
                    + "있으면 409입니다. 새로 만들면 201, 같은 대상 규칙이 이미 있으면 200입니다. 적재 Job 실행 중이면 409입니다."
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "같은 대상 규칙이 이미 있음"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "201", description = "제외 규칙 생성"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "범위·대상·사유 형식 오류"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "관리자 세션 없음·만료(AUTH_ACCESS_TOKEN_INVALID)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "APARTMENT 권한 없음 또는 변경 요청의 XSRF 토큰 누락·불일치(COMMON_FORBIDDEN)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "결손 없음"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "범위 안 저장 거래 있음·적재 실행 중")
    })
    public ResponseEntity<ApiResponse<ExclusionCreateResponse>> create(
            @AuthenticationPrincipal AdminPrincipal admin,
            @Valid @RequestBody ExclusionCreateRequest request
    ) {
        ExclusionCreateResponse response = exclusionService.create(request, admin.adminId());
        if (response.created()) {
            return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(
                    AdminTransactionResponseCode.ADMIN_EXCLUSION_CREATE_SUCCESS, response
            ));
        }
        return ResponseEntity.ok(ApiResponse.success(AdminTransactionResponseCode.ADMIN_EXCLUSION_ALREADY_EXISTS, response));
    }

    @GetMapping
    @Operation(summary = "결손 제외 규칙 목록 조회", description = "최근 생성순으로 반환합니다. includeDeleted=true면 해제한 규칙도 포함합니다.")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "목록 조회 성공"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "관리자 세션 없음·만료(AUTH_ACCESS_TOKEN_INVALID)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "APARTMENT 권한 없음 또는 변경 요청의 XSRF 토큰 누락·불일치(COMMON_FORBIDDEN)")
    })
    public ApiResponse<List<ExclusionItem>> getExclusions(
            @Parameter(description = "해제한 규칙 포함 여부", example = "false")
            @RequestParam(required = false, defaultValue = "false") boolean includeDeleted
    ) {
        return ApiResponse.success(
                AdminTransactionResponseCode.ADMIN_EXCLUSION_LIST_SUCCESS,
                exclusionService.getExclusions(includeDeleted)
        );
    }

    @DeleteMapping("/{exclusionId}")
    @Operation(
            summary = "결손 제외 규칙 해제",
            description = "규칙을 해제하고 그 규칙으로 IGNORED된 결손을 PENDING으로 되돌린 뒤(같은 키 PENDING이 있으면 그쪽을 남김), 범위 안 "
                    + "보관 원문으로 PENDING 결손을 다시 만들어(recreatedFromSource, 저장·PENDING·다른 제외 키 제외) 함께 즉시 재처리합니다. "
                    + "적재 Job 또는 다른 관리자 변경 실행 중이면 409입니다."
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "해제 성공(이미 해제한 규칙이면 ALREADY_DELETED)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "규칙 ID가 올바르지 않음"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "관리자 세션 없음·만료(AUTH_ACCESS_TOKEN_INVALID)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "APARTMENT 권한 없음 또는 변경 요청의 XSRF 토큰 누락·불일치(COMMON_FORBIDDEN)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "규칙 없음"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "적재 Job 실행 중")
    })
    public ApiResponse<ExclusionDeleteResponse> delete(
            @AuthenticationPrincipal AdminPrincipal admin,
            @Parameter(description = "제외 규칙 ID", example = "3")
            @PathVariable @Min(value = 1, message = "제외 규칙 ID는 1 이상이어야 합니다.") Long exclusionId
    ) {
        return ApiResponse.success(
                AdminTransactionResponseCode.ADMIN_EXCLUSION_DELETE_SUCCESS,
                exclusionService.delete(exclusionId, admin.adminId())
        );
    }
}

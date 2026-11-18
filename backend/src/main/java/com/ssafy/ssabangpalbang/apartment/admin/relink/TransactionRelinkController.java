package com.ssafy.ssabangpalbang.apartment.admin.relink;

import com.ssafy.ssabangpalbang.admin.security.AdminPrincipal;
import com.ssafy.ssabangpalbang.apartment.admin.AdminApartmentPaths;
import com.ssafy.ssabangpalbang.apartment.admin.relink.domain.RelinkStatus;
import com.ssafy.ssabangpalbang.apartment.admin.relink.dto.request.NamePartialConversionRequest;
import com.ssafy.ssabangpalbang.apartment.admin.relink.dto.request.RelinkRequest;
import com.ssafy.ssabangpalbang.apartment.admin.relink.dto.response.RelinkHistoryItem;
import com.ssafy.ssabangpalbang.apartment.admin.relink.dto.response.RelinkItemResponse;
import com.ssafy.ssabangpalbang.apartment.admin.relink.dto.response.RelinkPreviewResponse;
import com.ssafy.ssabangpalbang.apartment.admin.relink.dto.response.RelinkResponseCode;
import com.ssafy.ssabangpalbang.apartment.admin.relink.dto.response.RelinkResultResponse;
import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import com.ssafy.ssabangpalbang.global.response.PageResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 관리자 저장 실거래 재연결 API(S15P31F104-226, ADMIN-BE-003).
 * BE-071 관리자 보안 체인이 {@link AdminApartmentPaths#BASE} 아래 경로를 관리자 웹 세션과
 * {@code APARTMENT} 권한으로 검사한다(없으면 401, 권한 없으면 403).
 * 인증된 관리자({@link AdminPrincipal})의 관리자 계정 id를 이력 요청자·규칙 작성자·결손 처리자로 남긴다.
 * 실행은 동기이며, 적재 Job·결손 재처리·다른 관리자 변경이 실행 중이면 409다. 결과 상태가 {@code PARTIAL}·{@code FAILED}여도 HTTP 200이고
 * 응답 코드·{@code status}로 구분한다(재시도 API로 이어서 맞춘다).
 */
@RestController
@RequestMapping(AdminApartmentPaths.RELINKS)
@RequiredArgsConstructor
@Validated
@Tag(
        name = "관리자 실거래 재연결",
        description = "aptSeq(+동)의 저장 거래를 수동 규칙 적용·수정·해제 또는 재판정(기간 지정은 REMATCH만)으로 다시 연결합니다. 미리보기 → 실행 → (부분 실패 시) 재시도 순서이며 "
                + "모든 변경은 이력으로 남습니다. BE-071 관리자 웹 세션과 APARTMENT 권한 필수(변경 요청은 XSRF 토큰 포함)"
)
public class TransactionRelinkController {

    private final TransactionRelinkEngine relinkEngine;
    private final TransactionRelinkHistoryService historyService;

    @PostMapping("/preview")
    @Operation(
            summary = "재연결 미리보기",
            description = "범위 안 저장 거래의 변경 전·후 아파트별 건수, 결손이 될 거래 수, 함께 복구될 미매칭 수, 원문이 없어 재판정할 수 없는 거래 수를 "
                    + "계산합니다. 데이터를 바꾸지 않습니다."
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "미리보기 계산 성공"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "범위·목표 형식 오류, 규칙 키가 범위와 다름"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "관리자 세션 없음·만료(AUTH_ACCESS_TOKEN_INVALID)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "APARTMENT 권한 없음 또는 변경 요청의 XSRF 토큰 누락·불일치(COMMON_FORBIDDEN)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "아파트·규칙 없음"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "같은 키 규칙이 다른 아파트로 있음(RULE_UPDATE 안내)")
    })
    public ApiResponse<RelinkPreviewResponse> preview(@Valid @RequestBody RelinkRequest request) {
        return ApiResponse.success(RelinkResponseCode.ADMIN_RELINK_PREVIEW_SUCCESS, relinkEngine.preview(request));
    }

    @PostMapping
    @Operation(
            summary = "재연결 실행",
            description = "규칙을 바꾸고 범위 안 저장 거래를 500건 묶음으로 다시 판정한 뒤 범위 안 미매칭을 재처리합니다. 묶음 실패 시 그 묶음만 롤백하고 "
                    + "PARTIAL로 멈춥니다. 적재·다른 관리자 변경이 실행 중이면 409입니다."
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "실행 결과(status: SUCCEEDED·PARTIAL·FAILED)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "범위·목표 형식 오류"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "관리자 세션 없음·만료(AUTH_ACCESS_TOKEN_INVALID)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "APARTMENT 권한 없음 또는 변경 요청의 XSRF 토큰 누락·불일치(COMMON_FORBIDDEN)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "아파트·규칙 없음"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "규칙 충돌·적재 또는 다른 관리자 변경 실행 중")
    })
    public ApiResponse<RelinkResultResponse> execute(
            @AuthenticationPrincipal AdminPrincipal admin,
            @Valid @RequestBody RelinkRequest request
    ) {
        return result(relinkEngine.execute(request, admin.adminId()));
    }

    @PostMapping("/{historyId}/retry")
    @Operation(
            summary = "재연결 재시도",
            description = "PARTIAL·FAILED(또는 서버 중단으로 RUNNING에 남은) 이력을 남은 범위부터 이어서 실행합니다. 이미 맞춰진 거래는 바뀌지 않습니다."
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "실행 결과(status: SUCCEEDED·PARTIAL·FAILED)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "관리자 세션 없음·만료(AUTH_ACCESS_TOKEN_INVALID)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "APARTMENT 권한 없음 또는 변경 요청의 XSRF 토큰 누락·불일치(COMMON_FORBIDDEN)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "이력 없음"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "완료된 이력·목표 규칙/아파트 무효(RELINK_TARGET_INVALID, 이력 FAILED)·적재 또는 다른 관리자 변경 실행 중")
    })
    public ApiResponse<RelinkResultResponse> retry(
            @AuthenticationPrincipal AdminPrincipal admin,
            @Parameter(description = "재연결 이력 ID", example = "12")
            @PathVariable @Min(value = 1, message = "이력 ID는 1 이상이어야 합니다.") Long historyId
    ) {
        return result(relinkEngine.retry(historyId, admin.adminId()));
    }

    @PostMapping("/name-partial-conversion/preview")
    @Operation(
            summary = "부분일치 저장 거래 전환 미리보기(배포 시 운영 절차)",
            description = "match_method=NAME_PARTIAL 저장 거래 전체를 match-v2로 다시 판정했을 때 결손(REVIEW_REQUIRED 등)으로 옮겨질 수를 계산합니다."
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "미리보기 계산 성공"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "관리자 세션 없음·만료(AUTH_ACCESS_TOKEN_INVALID)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "APARTMENT 권한 없음 또는 변경 요청의 XSRF 토큰 누락·불일치(COMMON_FORBIDDEN)")
    })
    public ApiResponse<RelinkPreviewResponse> previewNamePartialConversion() {
        return ApiResponse.success(
                RelinkResponseCode.ADMIN_RELINK_PREVIEW_SUCCESS,
                relinkEngine.previewNamePartialConversion()
        );
    }

    @PostMapping("/name-partial-conversion")
    @Operation(
            summary = "부분일치 저장 거래 전환(배포 시 운영 절차)",
            description = "match_method=NAME_PARTIAL 저장 거래를 재연결 엔진으로 다시 판정해 REVIEW_REQUIRED 결손으로 옮기고 이력을 남깁니다. "
                    + "원문이 없는 거래도 저장 행 값으로 결손을 만들어 옮깁니다."
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "실행 결과(status: SUCCEEDED·PARTIAL·FAILED)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "사유 누락"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "관리자 세션 없음·만료(AUTH_ACCESS_TOKEN_INVALID)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "APARTMENT 권한 없음 또는 변경 요청의 XSRF 토큰 누락·불일치(COMMON_FORBIDDEN)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "적재 또는 다른 관리자 변경 실행 중")
    })
    public ApiResponse<RelinkResultResponse> executeNamePartialConversion(
            @AuthenticationPrincipal AdminPrincipal admin,
            @Valid @RequestBody NamePartialConversionRequest request
    ) {
        return result(relinkEngine.executeNamePartialConversion(request.reason(), admin.adminId()));
    }

    @GetMapping
    @Operation(summary = "재연결 이력 목록 조회", description = "최근 이력부터 반환합니다.")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "조회 성공"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "파라미터 형식 오류"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "관리자 세션 없음·만료(AUTH_ACCESS_TOKEN_INVALID)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "APARTMENT 권한 없음 또는 변경 요청의 XSRF 토큰 누락·불일치(COMMON_FORBIDDEN)")
    })
    public ApiResponse<PageResponse<RelinkHistoryItem>> getHistories(
            @Parameter(description = "aptSeq", example = "11680-4220") @RequestParam(required = false) String aptSeq,
            @Parameter(description = "상태 RUNNING, SUCCEEDED, PARTIAL, FAILED", example = "PARTIAL")
            @RequestParam(required = false) String status,
            @Parameter(description = "페이지(0부터)", example = "0") @RequestParam(required = false) Integer page,
            @Parameter(description = "페이지 크기(1~100)", example = "20") @RequestParam(required = false) Integer size
    ) {
        return ApiResponse.success(
                RelinkResponseCode.ADMIN_RELINK_HISTORIES_SUCCESS,
                historyService.getHistories(aptSeq, status, page, size)
        );
    }

    @GetMapping("/{historyId}")
    @Operation(summary = "재연결 이력 상세 조회", description = "범위·목표·상태·건수·진행 위치를 반환합니다.")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "조회 성공"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "관리자 세션 없음·만료(AUTH_ACCESS_TOKEN_INVALID)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "APARTMENT 권한 없음 또는 변경 요청의 XSRF 토큰 누락·불일치(COMMON_FORBIDDEN)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "이력 없음")
    })
    public ApiResponse<RelinkHistoryItem> getHistory(
            @Parameter(description = "재연결 이력 ID", example = "12")
            @PathVariable @Min(value = 1, message = "이력 ID는 1 이상이어야 합니다.") Long historyId
    ) {
        return ApiResponse.success(RelinkResponseCode.ADMIN_RELINK_HISTORIES_SUCCESS, historyService.getHistory(historyId));
    }

    @GetMapping("/{historyId}/items")
    @Operation(summary = "재연결 항목 조회", description = "이력이 판정한 저장 거래별 변경 전·후 아파트와 결과를 처리 순서대로 반환합니다.")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "조회 성공"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "파라미터 형식 오류"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "관리자 세션 없음·만료(AUTH_ACCESS_TOKEN_INVALID)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "APARTMENT 권한 없음 또는 변경 요청의 XSRF 토큰 누락·불일치(COMMON_FORBIDDEN)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "이력 없음")
    })
    public ApiResponse<PageResponse<RelinkItemResponse>> getItems(
            @Parameter(description = "재연결 이력 ID", example = "12")
            @PathVariable @Min(value = 1, message = "이력 ID는 1 이상이어야 합니다.") Long historyId,
            @Parameter(description = "페이지(0부터)", example = "0") @RequestParam(required = false) Integer page,
            @Parameter(description = "페이지 크기(1~100)", example = "20") @RequestParam(required = false) Integer size
    ) {
        return ApiResponse.success(RelinkResponseCode.ADMIN_RELINK_ITEMS_SUCCESS, historyService.getItems(historyId, page, size));
    }

    private static ApiResponse<RelinkResultResponse> result(RelinkResultResponse response) {
        RelinkResponseCode code = switch (RelinkStatus.valueOf(response.status())) {
            case SUCCEEDED -> RelinkResponseCode.ADMIN_RELINK_SUCCESS;
            case FAILED -> RelinkResponseCode.ADMIN_RELINK_FAILED;
            case PARTIAL, RUNNING -> RelinkResponseCode.ADMIN_RELINK_PARTIAL;
        };
        return ApiResponse.success(code, response);
    }
}

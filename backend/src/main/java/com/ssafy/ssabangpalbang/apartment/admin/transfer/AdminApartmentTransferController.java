package com.ssafy.ssabangpalbang.apartment.admin.transfer;

import com.ssafy.ssabangpalbang.admin.security.AdminPrincipal;
import com.ssafy.ssabangpalbang.apartment.admin.AdminApartmentPaths;
import com.ssafy.ssabangpalbang.apartment.admin.dto.response.AdminApartmentResponseCode;
import com.ssafy.ssabangpalbang.apartment.admin.transfer.dto.request.ApartmentTransferRequest;
import com.ssafy.ssabangpalbang.apartment.admin.transfer.dto.response.ApartmentTransferPreviewResponse;
import com.ssafy.ssabangpalbang.apartment.admin.transfer.dto.response.ApartmentTransferResponse;
import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 관리자 수동 단지 삭제·이관 API(S15P31F104-223 검토 반영, 2026-10-26 결정 D1).
 * BE-071 관리자 보안 체인이 {@link AdminApartmentPaths#BASE} 아래 경로를 관리자 웹 세션과
 * {@code APARTMENT} 권한으로 검사한다(없으면 401, 권한 없으면 403).
 * 인증된 관리자({@link AdminPrincipal})의 관리자 계정 id를 처리자({@code transferred_by}, 재연결 이력 {@code ADMIN:{id}})로 남긴다.
 */
@RestController
@RequestMapping(AdminApartmentPaths.APARTMENTS)
@RequiredArgsConstructor
@Validated
@Tag(
        name = "관리자 수동 단지 삭제·이관",
        description = "수동 등록 단지를 같은 시군구의 다른 아파트로 이관하고 삭제합니다. 거래는 aptSeq(+동)별 수동 규칙과 재연결(전체 기간)로, "
                + "그 밖의 참조는 병합과 같은 규칙으로 옮깁니다. BE-071 관리자 웹 세션과 APARTMENT 권한 필수(변경 요청은 XSRF 토큰 포함)"
)
public class AdminApartmentTransferController {

    private final ApartmentTransferService transferService;

    @PostMapping("/{manualApartmentId}/transfer/preview")
    @Operation(
            summary = "수동 단지 삭제·이관 미리보기",
            description = "옮길 거래 수(aptSeq별), 만들거나 바꿀 수동 규칙과 그 재연결 미리보기, 테이블별 이전·삭제 수, 경고를 계산합니다. "
                    + "데이터를 바꾸지 않습니다."
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "미리보기 계산 성공"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "요청 값 오류, 대상이 같은 아파트, 다른 시군구"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "관리자 세션 없음·만료(AUTH_ACCESS_TOKEN_INVALID)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "APARTMENT 권한 없음 또는 변경 요청의 XSRF 토큰 누락·불일치(COMMON_FORBIDDEN)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "아파트 없음"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "수동 단지가 아님, 같은 aptSeq·동 규칙이 다른 아파트를 가리킴")
    })
    public ApiResponse<ApartmentTransferPreviewResponse> preview(
            @Parameter(description = "수동 단지 아파트 ID", example = "3382")
            @PathVariable @Min(value = 1, message = "아파트 ID는 1 이상이어야 합니다.") Long manualApartmentId,
            @Valid @RequestBody ApartmentTransferRequest request
    ) {
        return ApiResponse.success(
                AdminApartmentResponseCode.ADMIN_APARTMENT_TRANSFER_PREVIEW_SUCCESS,
                transferService.preview(manualApartmentId, request)
        );
    }

    @PostMapping("/{manualApartmentId}/transfer")
    @Operation(
            summary = "수동 단지 삭제·이관 실행",
            description = "aptSeq(+동)별 수동 규칙을 대상 아파트로 저장·수정하고 재연결로 과거 거래까지 옮긴 뒤, 그 밖의 참조를 옮기고 수동 단지를 "
                    + "삭제합니다. 재연결이 끝나지 않으면 수동 단지를 지우지 않고 status PARTIAL·FAILED(HTTP 200, code "
                    + "ADMIN_APARTMENT_TRANSFER_INCOMPLETE)로 응답합니다. 되돌릴 수 없습니다."
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "이관 완료 또는 재연결 미완료(code로 구분)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "요청 값 오류, 대상이 같은 아파트, 다른 시군구"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "관리자 세션 없음·만료(AUTH_ACCESS_TOKEN_INVALID)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "APARTMENT 권한 없음 또는 변경 요청의 XSRF 토큰 누락·불일치(COMMON_FORBIDDEN)"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "아파트 없음"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "수동 단지가 아님, 규칙 충돌, 적재 또는 다른 관리자 변경 실행 중")
    })
    public ApiResponse<ApartmentTransferResponse> transfer(
            @AuthenticationPrincipal AdminPrincipal admin,
            @Parameter(description = "수동 단지 아파트 ID", example = "3382")
            @PathVariable @Min(value = 1, message = "아파트 ID는 1 이상이어야 합니다.") Long manualApartmentId,
            @Valid @RequestBody ApartmentTransferRequest request
    ) {
        ApartmentTransferResponse response = transferService.transfer(
                manualApartmentId, request, admin.adminId()
        );
        return ApiResponse.success(
                response.succeeded()
                        ? AdminApartmentResponseCode.ADMIN_APARTMENT_TRANSFER_SUCCESS
                        : AdminApartmentResponseCode.ADMIN_APARTMENT_TRANSFER_INCOMPLETE,
                response
        );
    }
}

package com.ssafy.ssabangpalbang.residenceverification;

import com.ssafy.ssabangpalbang.admin.security.AdminPrincipal;
import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import com.ssafy.ssabangpalbang.global.response.PageResponse;
import com.ssafy.ssabangpalbang.global.response.ResponseCode;
import com.ssafy.ssabangpalbang.residenceverification.ResidenceApplicationRequests.AdminRevoke;
import com.ssafy.ssabangpalbang.residenceverification.ResidenceApplicationRequests.Approve;
import com.ssafy.ssabangpalbang.residenceverification.ResidenceApplicationRequests.Reject;
import com.ssafy.ssabangpalbang.residenceverification.ResidenceApplicationRequests.Supplement;
import com.ssafy.ssabangpalbang.residenceverification.ResidenceApplicationTypes.Status;
import com.ssafy.ssabangpalbang.residenceverification.ResidenceApplicationViews.AdminDetail;
import com.ssafy.ssabangpalbang.residenceverification.ResidenceApplicationViews.AdminListItem;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * BE-075 거주 인증 심사(관리자 웹, FE-039). {@code /api/v1/admin/review/**}라 REVIEW 권한·세션·CSRF는 경로 규칙이,
 * 지정 심사자(allowlist)는 서비스가 검사한다. 원본·이름은 기존 열람 API로 따로 연다(각각 열람 기록).
 */
@RestController
@RequiredArgsConstructor
@Validated
@RequestMapping("/api/v1/admin/review/residence-applications")
@Tag(name = "관리자 거주 인증 심사", description = "BE-075. 지정 심사자만. 기능 꺼짐 503")
public class AdminResidenceApplicationController {

    private final ResidenceApplicationService service;

    @GetMapping
    @Operation(summary = "심사 목록", description = "status가 없으면 열린 신청(SUBMITTED·IN_REVIEW·SUPPLEMENT_REQUESTED). 오래 기다린 순.")
    public ResponseEntity<ApiResponse<PageResponse<AdminListItem>>> list(
            @AuthenticationPrincipal AdminPrincipal admin,
            @RequestParam(required = false) Status status,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(50) int size
    ) {
        return noStore(Code.LIST, service.list(admin, status, page, size));
    }

    @GetMapping("/{applicationId}")
    @Operation(summary = "심사 상세", description = "대조 결과·파일·이력. identityLinked가 false면 승인할 수 없다.")
    public ResponseEntity<ApiResponse<AdminDetail>> detail(
            @AuthenticationPrincipal AdminPrincipal admin,
            @PathVariable UUID applicationId
    ) {
        return noStore(Code.DETAIL, service.detail(admin, applicationId));
    }

    @PostMapping("/{applicationId}/start-review")
    @Operation(summary = "심사 시작", description = "SUBMITTED·IN_REVIEW에서 담당 심사자를 나로 바꾼다.")
    public ResponseEntity<ApiResponse<AdminDetail>> startReview(
            @AuthenticationPrincipal AdminPrincipal admin,
            @PathVariable UUID applicationId
    ) {
        return noStore(Code.UPDATED, service.startReview(admin, applicationId));
    }

    @PostMapping("/{applicationId}/request-supplement")
    @Operation(summary = "보완 요청", description = "기한 14일. 넘기면 자동 취소되고 원본·이름이 파기된다.")
    public ResponseEntity<ApiResponse<AdminDetail>> requestSupplement(
            @AuthenticationPrincipal AdminPrincipal admin,
            @PathVariable UUID applicationId,
            @Valid @RequestBody Supplement request
    ) {
        return noStore(Code.UPDATED, service.requestSupplement(admin, applicationId, request));
    }

    @PostMapping("/{applicationId}/approve")
    @Operation(summary = "승인", description = "네 항목이 모두 true여야 한다. 회원의 기존 인증은 REVOKED(REPLACED). 원본·이름 +30일 파기 예약.")
    public ResponseEntity<ApiResponse<AdminDetail>> approve(
            @AuthenticationPrincipal AdminPrincipal admin,
            @PathVariable UUID applicationId,
            @Valid @RequestBody Approve request
    ) {
        return noStore(Code.UPDATED, service.approve(admin, applicationId, request));
    }

    @PostMapping("/{applicationId}/reject")
    @Operation(summary = "반려", description = "사유 필수. 원본·이름 +30일 파기 예약.")
    public ResponseEntity<ApiResponse<AdminDetail>> reject(
            @AuthenticationPrincipal AdminPrincipal admin,
            @PathVariable UUID applicationId,
            @Valid @RequestBody Reject request
    ) {
        return noStore(Code.UPDATED, service.reject(admin, applicationId, request));
    }

    @PostMapping("/{applicationId}/revoke")
    @Operation(summary = "회수", description = "부정 의심 등. 승인된 적 있는 신청만. 리뷰의 \"작성 당시 인증\"까지 없앤다.")
    public ResponseEntity<ApiResponse<AdminDetail>> revoke(
            @AuthenticationPrincipal AdminPrincipal admin,
            @PathVariable UUID applicationId,
            @Valid @RequestBody AdminRevoke request
    ) {
        return noStore(Code.UPDATED, service.revoke(admin, applicationId, request));
    }

    private static <T> ResponseEntity<ApiResponse<T>> noStore(Code code, T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.success(code, body));
    }

    private enum Code implements ResponseCode {
        LIST("ADMIN_RESIDENCE_APPLICATION_LIST_SUCCESS", "거주 인증 심사 목록을 조회했습니다."),
        DETAIL("ADMIN_RESIDENCE_APPLICATION_DETAIL_SUCCESS", "거주 인증 신청을 조회했습니다."),
        UPDATED("ADMIN_RESIDENCE_APPLICATION_UPDATED", "거주 인증 심사를 반영했습니다.");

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

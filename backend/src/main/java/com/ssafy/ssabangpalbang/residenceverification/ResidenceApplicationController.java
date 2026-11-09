package com.ssafy.ssabangpalbang.residenceverification;

import com.ssafy.ssabangpalbang.auth.security.AuthenticatedMember;
import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import com.ssafy.ssabangpalbang.global.response.ResponseCode;
import com.ssafy.ssabangpalbang.residenceevidence.service.ResidenceEvidenceFileService.UploadGrant;
import com.ssafy.ssabangpalbang.residenceverification.ResidenceApplicationRequests.Resubmit;
import com.ssafy.ssabangpalbang.residenceverification.ResidenceApplicationRequests.ReserveUpload;
import com.ssafy.ssabangpalbang.residenceverification.ResidenceApplicationRequests.Submit;
import com.ssafy.ssabangpalbang.residenceverification.ResidenceApplicationViews.ApplicationView;
import com.ssafy.ssabangpalbang.residenceverification.ResidenceApplicationViews.MyView;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * BE-075 거주 인증 신청(앱). 순서: 거주 인증 동의, 본인확인(BE-074, 10분), 증빙 업로드 예약·PUT, 제출.
 * 제출은 본인확인 요청 10분 안에 해야 한다. 증빙 기능이 꺼져 있으면 내 상태 조회 말고는 503이다.
 */
@RestController
@RequiredArgsConstructor
@Validated
@Tag(name = "거주 인증", description = "BE-075 거주 증빙 제출·보완·취소·이사. 원본은 다시 내려받을 수 없다(PM-010)")
public class ResidenceApplicationController {

    private final ResidenceApplicationService service;

    @PostMapping("/api/v1/residence-evidence-files")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "증빙 업로드 예약",
            description = "서명 PUT 주소를 준다(JPEG·PNG, 10MiB 이하). 업로드 확인은 제출·재제출 때 서버가 한다. "
                    + "주소는 저장·공유하지 않는다.")
    public ResponseEntity<ApiResponse<UploadGrant>> reserveUpload(
            @AuthenticationPrincipal AuthenticatedMember member,
            @Valid @RequestBody ReserveUpload request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .body(ApiResponse.success(Code.UPLOAD_RESERVED, service.reserveUpload(member.memberId(), request)));
    }

    @PostMapping("/api/v1/residence-applications")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "거주 인증 신청",
            description = "증빙 1~3장과 본인확인 요청 ID를 낸다. 열린 신청이 있거나, 파일이 내 것이 아니거나 이미 쓴 파일이거나, "
                    + "본인확인 결과가 만료·사용됨이면 409.")
    public ResponseEntity<ApiResponse<ApplicationView>> submit(
            @AuthenticationPrincipal AuthenticatedMember member,
            @Valid @RequestBody Submit request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success(Code.SUBMITTED, service.submit(member.memberId(), request)));
    }

    @GetMapping("/api/v1/residence-applications/me")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "내 거주 인증 상태", description = "지금 유효한 인증(badge)과 가장 최근 신청(latest). 없으면 각각 null.")
    public ApiResponse<MyView> me(@AuthenticationPrincipal AuthenticatedMember member) {
        return ApiResponse.success(Code.ME, service.me(member.memberId()));
    }

    @PostMapping("/api/v1/residence-applications/{applicationId}/resubmit")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "보완 재제출",
            description = "보완 요청 상태에서만. 보완 사유가 IDENTITY_REVERIFY면 새 본인확인 요청 ID도 보낸다.")
    public ApiResponse<ApplicationView> resubmit(
            @AuthenticationPrincipal AuthenticatedMember member,
            @PathVariable UUID applicationId,
            @Valid @RequestBody Resubmit request
    ) {
        return ApiResponse.success(Code.RESUBMITTED, service.resubmit(member.memberId(), applicationId, request));
    }

    @PostMapping("/api/v1/residence-applications/{applicationId}/cancel")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "신청 취소", description = "심사 전·중·보완 대기에서만. 증빙 원본과 본인확인 이름을 바로 파기한다.")
    public ApiResponse<ApplicationView> cancel(
            @AuthenticationPrincipal AuthenticatedMember member,
            @PathVariable UUID applicationId
    ) {
        return ApiResponse.success(Code.CANCELED, service.cancel(member.memberId(), applicationId));
    }

    @PostMapping("/api/v1/residence-applications/{applicationId}/revoke")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "이사했어요", description = "유효한 인증을 내린다. 이미 쓴 리뷰의 \"작성 당시 인증\"은 남는다(PM-025 #3).")
    public ApiResponse<ApplicationView> moveOut(
            @AuthenticationPrincipal AuthenticatedMember member,
            @PathVariable UUID applicationId
    ) {
        return ApiResponse.success(Code.REVOKED, service.moveOut(member.memberId(), applicationId));
    }

    private enum Code implements ResponseCode {
        UPLOAD_RESERVED("RESIDENCE_EVIDENCE_UPLOAD_RESERVED", "증빙 업로드 주소를 발급했습니다."),
        SUBMITTED("RESIDENCE_APPLICATION_SUBMITTED", "거주 인증을 신청했습니다."),
        ME("RESIDENCE_APPLICATION_ME_SUCCESS", "거주 인증 상태를 조회했습니다."),
        RESUBMITTED("RESIDENCE_APPLICATION_RESUBMITTED", "보완 자료를 다시 냈습니다."),
        CANCELED("RESIDENCE_APPLICATION_CANCELED", "거주 인증 신청을 취소했습니다."),
        REVOKED("RESIDENCE_APPLICATION_REVOKED", "거주 인증을 내렸습니다.");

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

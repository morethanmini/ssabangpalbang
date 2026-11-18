package com.ssafy.ssabangpalbang.moderation.controller;

import com.ssafy.ssabangpalbang.admin.security.AdminPrincipal;
import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import com.ssafy.ssabangpalbang.moderation.domain.ContentReportTargetType;
import com.ssafy.ssabangpalbang.moderation.dto.request.MemberSanctionReleaseRequest;
import com.ssafy.ssabangpalbang.moderation.dto.request.MemberSanctionRequest;
import com.ssafy.ssabangpalbang.moderation.dto.request.ModerationDecisionRequest;
import com.ssafy.ssabangpalbang.moderation.dto.response.AdminModerationResponseCode;
import com.ssafy.ssabangpalbang.moderation.dto.response.MemberSanctionResponse;
import com.ssafy.ssabangpalbang.moderation.dto.response.ModerationDecisionResponse;
import com.ssafy.ssabangpalbang.moderation.service.MemberSanctionService;
import com.ssafy.ssabangpalbang.moderation.service.ModerationDecisionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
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
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 관리자 신고 판정·회원 제재(BE-022). 권한·관리자 세션·CSRF는 AdminSecurityConfiguration의 경로 규칙이 검사한다:
 * 판정은 신고함과 같은 권한 경로, 제재는 {@code /community}(COMMUNITY)만.
 */
@RestController
@RequiredArgsConstructor
@Validated
@RequestMapping("/api/v1/admin")
@Tag(name = "관리자 신고 판정·회원 제재", description = "BE-022. 관리자 세션 전용 변경 API입니다.")
public class AdminModerationActionController {

    private final ModerationDecisionService decisionService;
    private final MemberSanctionService sanctionService;

    @PostMapping("/{scope:community|review|ai-ops|bm}/reports/targets/{targetType}/{targetId}/decision")
    @Operation(summary = "신고 판정",
            description = "대상의 열린 신고를 한 번에 조치(ACTIONED)·기각(DISMISSED)으로 닫고 콘텐츠 조치와 판정 기록을 남긴다. "
                    + "신고자에게 결과, 작성자에게 조치·사유·이의제기 안내를 SYSTEM 알림으로 보낸다. 허용 조치: 글 숨김·삭제·복구, "
                    + "댓글·채팅 삭제, 아파트 리뷰·스터디원 평가 숨김·복구, 나머지는 NONE. RESTORE는 열린 신고가 없어도 된다. "
                    + "400 경로 권한 밖 대상·허용 안 되는 조치, 404 신고 없음, 409 이미 판정됨·콘텐츠 상태 바뀜.")
    public ResponseEntity<ApiResponse<ModerationDecisionResponse>> decide(
            @PathVariable String scope,
            @PathVariable ContentReportTargetType targetType,
            @PathVariable @Positive Long targetId,
            @AuthenticationPrincipal AdminPrincipal admin,
            @Valid @RequestBody ModerationDecisionRequest request
    ) {
        return noStore(
                AdminModerationResponseCode.ADMIN_REPORT_DECISION_SUCCESS,
                decisionService.decide(admin, AdminModerationController.scopeOf(scope), targetType, targetId, request)
        );
    }

    @PostMapping("/community/members/{memberId}/sanctions")
    @Operation(summary = "회원 제재 부과",
            description = "경고 또는 소통 제한(168시간). 이미 제한 중이면 기존 종료 시각부터 이어 붙인다. 대상 회원에게 SYSTEM 알림. "
                    + "404 회원 없음·탈퇴(유예 포함), 400 관련 판정 없음.")
    public ResponseEntity<ApiResponse<MemberSanctionResponse>> impose(
            @PathVariable @Positive Long memberId,
            @AuthenticationPrincipal AdminPrincipal admin,
            @Valid @RequestBody MemberSanctionRequest request
    ) {
        return noStore(
                AdminModerationResponseCode.ADMIN_MEMBER_SANCTION_CREATE_SUCCESS,
                sanctionService.impose(admin, memberId, request)
        );
    }

    @PostMapping("/community/members/{memberId}/sanctions/{sanctionId}/release")
    @Operation(summary = "회원 제재 조기 해제",
            description = "BE-026. 제재 1건을 해제한다. 경고·이미 끝난 제한도 해제해 이의 인용을 남길 수 있다. appealAccepted면 해제 사유 앞에 "
                    + "\"이의 인용: \"을 붙인다. 이어 붙은 다른 제한은 그대로다. 해제 직후 다음 쓰기 요청부터 풀린다. 대상 회원에게 SYSTEM 알림. "
                    + "404 이 회원의 제재가 아님, 409 이미 해제됨.")
    public ResponseEntity<ApiResponse<MemberSanctionResponse>> release(
            @PathVariable @Positive Long memberId,
            @PathVariable @Positive Long sanctionId,
            @AuthenticationPrincipal AdminPrincipal admin,
            @Valid @RequestBody MemberSanctionReleaseRequest request
    ) {
        return noStore(
                AdminModerationResponseCode.ADMIN_MEMBER_SANCTION_RELEASE_SUCCESS,
                sanctionService.release(admin, memberId, sanctionId, request)
        );
    }

    @GetMapping("/community/members/{memberId}/sanctions")
    @Operation(summary = "회원 제재 이력", description = "최근 시작 순. 90일 안 재위반·1년 안 세 번째 제한 판단에 쓴다. 회원이 없으면 404.")
    public ResponseEntity<ApiResponse<List<MemberSanctionResponse>>> sanctions(@PathVariable @Positive Long memberId) {
        return noStore(AdminModerationResponseCode.ADMIN_MEMBER_SANCTION_LIST_SUCCESS, sanctionService.list(memberId));
    }

    private static <T> ResponseEntity<ApiResponse<T>> noStore(AdminModerationResponseCode code, T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.success(code, body));
    }
}

package com.ssafy.ssabangpalbang.moderation.controller;

import com.ssafy.ssabangpalbang.admin.domain.AdminPermission;
import com.ssafy.ssabangpalbang.admin.security.AdminPrincipal;
import com.ssafy.ssabangpalbang.auth.security.PublicEndpointRateLimitFilter;
import com.ssafy.ssabangpalbang.community.domain.BoardType;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import com.ssafy.ssabangpalbang.global.response.PageResponse;
import com.ssafy.ssabangpalbang.moderation.domain.ContentReportReason;
import com.ssafy.ssabangpalbang.moderation.domain.ContentReportStatus;
import com.ssafy.ssabangpalbang.moderation.domain.ContentReportTargetType;
import com.ssafy.ssabangpalbang.moderation.dto.response.AdminModerationResponseCode;
import com.ssafy.ssabangpalbang.moderation.dto.response.AdminModerationResponses.ContentDetail;
import com.ssafy.ssabangpalbang.moderation.dto.response.AdminModerationResponses.ContentItem;
import com.ssafy.ssabangpalbang.moderation.dto.response.AdminModerationResponses.ContentState;
import com.ssafy.ssabangpalbang.moderation.dto.response.AdminModerationResponses.InboxItem;
import com.ssafy.ssabangpalbang.moderation.dto.response.AdminModerationResponses.TargetDetail;
import com.ssafy.ssabangpalbang.moderation.repository.AdminModerationQueryRepository.ContentQuery;
import com.ssafy.ssabangpalbang.moderation.service.AdminModerationQueryService;
import com.ssafy.ssabangpalbang.moderation.service.AdminModerationQueryService.InboxFilter;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 관리자 신고함·콘텐츠 조회(BE-021). 모두 읽기 전용이다. 판정·조치와 아파트 리뷰 점수·본문 수정 입력은 없다.
 *
 * <p>신고함은 권한 경로마다 하나다: {@code /community/reports}(COMMUNITY), {@code /review/reports}(REVIEW),
 * {@code /ai-ops/reports}(AI_OPS), {@code /bm/reports}(BM, BE-043). 권한은 AdminSecurityConfiguration의 경로 규칙이 검사한다.
 * BM 광고 중지·복구는 각 BM 관리 API의 상태 변경으로 한다.
 */
@RestController
@RequiredArgsConstructor
@Validated
@RequestMapping("/api/v1/admin")
@Tag(name = "관리자 신고함·콘텐츠 조회", description = "BE-021. 관리자 세션 전용 읽기 API입니다.")
public class AdminModerationController {

    private static final String SCOPE = "/{scope:community|review|ai-ops|bm}";

    private final AdminModerationQueryService service;

    @GetMapping(SCOPE + "/reports")
    @Operation(summary = "신고함",
            description = "신고 대상 하나가 한 줄이다. 가장 오래된 미처리 신고 순. 집계는 필터를 통과한 신고만 센다. "
                    + "status는 여러 번 줄 수 있다. 이 경로 권한 밖의 targetType, from >= to, 모르는 source는 400.")
    public ApiResponse<PageResponse<InboxItem>> inbox(
            @PathVariable String scope,
            @RequestParam(required = false) List<ContentReportStatus> status,
            @RequestParam(required = false) ContentReportTargetType targetType,
            @RequestParam(required = false) ContentReportReason reason,
            @RequestParam(required = false) String source,
            @RequestParam(required = false) @Positive Long ownerId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime to,
            @RequestParam(defaultValue = "0") @PositiveOrZero int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size
    ) {
        return ApiResponse.success(
                AdminModerationResponseCode.ADMIN_REPORT_INBOX_SUCCESS,
                service.inbox(
                        scopeOf(scope),
                        new InboxFilter(status, targetType, reason, source, ownerId, from, to),
                        page,
                        size
                )
        );
    }

    @GetMapping(SCOPE + "/reports/targets/{targetType}/{targetId}")
    @Operation(summary = "신고 대상 상세",
            description = "지금 원문과 신고별 신고자·사유·설명·신고 당시 스냅샷. 원문이 없으면 content는 null. "
                    + "열 때마다 관리자 감사 기록을 남긴다. 채팅은 신고된 메시지 하나만 보인다. 신고가 없으면 404.")
    public ApiResponse<TargetDetail> target(
            @PathVariable String scope,
            @PathVariable ContentReportTargetType targetType,
            @PathVariable @Positive Long targetId,
            @AuthenticationPrincipal AdminPrincipal admin,
            HttpServletRequest request
    ) {
        return ApiResponse.success(
                AdminModerationResponseCode.ADMIN_REPORT_TARGET_GET_SUCCESS,
                service.targetDetail(
                        admin,
                        PublicEndpointRateLimitFilter.clientIp(request),
                        scopeOf(scope),
                        targetType,
                        targetId
                )
        );
    }

    @GetMapping("/community/posts")
    @Operation(summary = "게시글 검색", description = "신고 없는 글·숨김·삭제 글도 나온다. keyword는 제목·본문. 최신순.")
    public ApiResponse<PageResponse<ContentItem>> posts(
            @RequestParam(required = false) @Size(max = 100) String keyword,
            @RequestParam(required = false) @Positive Long authorId,
            @RequestParam(required = false) BoardType boardType,
            @RequestParam(required = false) ContentState state,
            @RequestParam(defaultValue = "0") @PositiveOrZero int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size
    ) {
        ContentQuery query = new ContentQuery(
                keyword, authorId, null, boardType == null ? null : boardType.name(), state);
        return contentList(ContentReportTargetType.POST, query, page, size);
    }

    @GetMapping("/community/posts/{postId}")
    @Operation(summary = "게시글 상세", description = "원문과 신고 이력 요약(신고자·설명·스냅샷 제외). 없으면 404.")
    public ApiResponse<ContentDetail> post(@PathVariable @Positive Long postId) {
        return contentDetail(ContentReportTargetType.POST, postId, ErrorCode.POST_NOT_FOUND);
    }

    @GetMapping("/community/comments")
    @Operation(summary = "댓글 검색", description = "신고 없는 댓글·삭제 댓글도 나온다. 최신순.")
    public ApiResponse<PageResponse<ContentItem>> comments(
            @RequestParam(required = false) @Size(max = 100) String keyword,
            @RequestParam(required = false) @Positive Long postId,
            @RequestParam(required = false) @Positive Long authorId,
            @RequestParam(required = false) ContentState state,
            @RequestParam(defaultValue = "0") @PositiveOrZero int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size
    ) {
        ContentQuery query = new ContentQuery(keyword, authorId, postId, null, state);
        return contentList(ContentReportTargetType.COMMENT, query, page, size);
    }

    @GetMapping("/community/comments/{commentId}")
    @Operation(summary = "댓글 상세", description = "원문과 신고 이력 요약. 없으면 404.")
    public ApiResponse<ContentDetail> comment(@PathVariable @Positive Long commentId) {
        return contentDetail(ContentReportTargetType.COMMENT, commentId, ErrorCode.COMMENT_NOT_FOUND);
    }

    @GetMapping("/review/apartment-reviews")
    @Operation(summary = "아파트 리뷰 검색", description = "신고 없는 리뷰·숨김·삭제 리뷰도 나온다. 최신순. 수정 입력은 없다.")
    public ApiResponse<PageResponse<ContentItem>> apartmentReviews(
            @RequestParam(required = false) @Size(max = 100) String keyword,
            @RequestParam(required = false) @Positive Long apartmentId,
            @RequestParam(required = false) @Positive Long memberId,
            @RequestParam(required = false) ContentState state,
            @RequestParam(defaultValue = "0") @PositiveOrZero int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size
    ) {
        ContentQuery query = new ContentQuery(keyword, memberId, apartmentId, null, state);
        return contentList(ContentReportTargetType.APARTMENT_REVIEW, query, page, size);
    }

    @GetMapping("/review/apartment-reviews/{reviewId}")
    @Operation(summary = "아파트 리뷰 상세", description = "원문과 신고 이력 요약. 없으면 404.")
    public ApiResponse<ContentDetail> apartmentReview(@PathVariable @Positive Long reviewId) {
        return contentDetail(ContentReportTargetType.APARTMENT_REVIEW, reviewId, ErrorCode.RESOURCE_NOT_FOUND);
    }

    private ApiResponse<PageResponse<ContentItem>> contentList(
            ContentReportTargetType type,
            ContentQuery query,
            int page,
            int size
    ) {
        return ApiResponse.success(
                AdminModerationResponseCode.ADMIN_CONTENT_LIST_SUCCESS,
                service.search(type, query, page, size)
        );
    }

    private ApiResponse<ContentDetail> contentDetail(ContentReportTargetType type, Long id, ErrorCode notFound) {
        return ApiResponse.success(
                AdminModerationResponseCode.ADMIN_CONTENT_GET_SUCCESS,
                service.contentDetail(type, id, notFound)
        );
    }

    /** 경로 정규식이 네 값만 받는다. 판정(AdminModerationActionController)도 같은 경로를 쓴다. */
    static AdminPermission scopeOf(String scope) {
        return switch (scope) {
            case "community" -> AdminPermission.COMMUNITY;
            case "review" -> AdminPermission.REVIEW;
            case "bm" -> AdminPermission.BM;
            default -> AdminPermission.AI_OPS;
        };
    }
}

package com.ssafy.ssabangpalbang.moderation.service;

import com.ssafy.ssabangpalbang.admin.domain.AdminAuditAction;
import com.ssafy.ssabangpalbang.admin.domain.AdminAuditLog;
import com.ssafy.ssabangpalbang.admin.domain.AdminPermission;
import com.ssafy.ssabangpalbang.admin.repository.AdminAuditLogRepository;
import com.ssafy.ssabangpalbang.admin.security.AdminPrincipal;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.global.response.PageResponse;
import com.ssafy.ssabangpalbang.moderation.domain.ContentReportReason;
import com.ssafy.ssabangpalbang.moderation.domain.ContentReportStatus;
import com.ssafy.ssabangpalbang.moderation.domain.ContentReportTargetType;
import com.ssafy.ssabangpalbang.moderation.dto.response.AdminModerationResponses.ContentDetail;
import com.ssafy.ssabangpalbang.moderation.dto.response.AdminModerationResponses.ContentItem;
import com.ssafy.ssabangpalbang.moderation.dto.response.AdminModerationResponses.InboxItem;
import com.ssafy.ssabangpalbang.moderation.dto.response.AdminModerationResponses.Member;
import com.ssafy.ssabangpalbang.moderation.dto.response.AdminModerationResponses.TargetDetail;
import com.ssafy.ssabangpalbang.moderation.repository.AdminModerationQueryRepository;
import com.ssafy.ssabangpalbang.moderation.repository.AdminModerationQueryRepository.ContentQuery;
import com.ssafy.ssabangpalbang.moderation.repository.AdminModerationQueryRepository.InboxQuery;
import com.ssafy.ssabangpalbang.moderation.repository.AdminModerationQueryRepository.ReportRow;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * 관리자 신고함·콘텐츠 조회(BE-021).
 *
 * <p>신고 대상은 PM-010 역할표대로 권한에 묶인다: {@code COMMUNITY} 게시글·댓글·채팅·멤버 평가,
 * {@code REVIEW} 아파트 리뷰, {@code AI_OPS} AI 리포트·챗봇 답변, {@code BM} 분양 광고·제휴 업체·중개 매물(BE-043). 권한 자체는 경로 규칙
 * (AdminSecurityConfiguration)이 검사하고, 여기서는 그 경로가 볼 수 있는 대상 유형으로만 좁힌다.
 */
@Service
@RequiredArgsConstructor
public class AdminModerationQueryService {

    private static final Set<String> SOURCES = Set.of("MEMBER", "AUTO_MODERATION");

    private final AdminModerationQueryRepository repository;
    private final AdminAuditLogRepository auditLogRepository;

    private static AdminPermission permissionOf(ContentReportTargetType type) {
        return switch (type) {
            case POST, COMMENT, CHAT_MESSAGE, MEMBER_REVIEW, MESSAGE -> AdminPermission.COMMUNITY;
            case APARTMENT_REVIEW -> AdminPermission.REVIEW;
            case AI_REPORT, CHATBOT_ANSWER -> AdminPermission.AI_OPS;
            case PRESALE_CAMPAIGN, PARTNER_PROFILE, PROPERTY_LISTING -> AdminPermission.BM;
        };
    }

    @Transactional(readOnly = true)
    public PageResponse<InboxItem> inbox(AdminPermission scope, InboxFilter filter, int page, int size) {
        List<ContentReportTargetType> types = filter.targetType() == null
                ? Arrays.stream(ContentReportTargetType.values()).filter(type -> permissionOf(type) == scope).toList()
                : List.of(requireInScope(scope, filter.targetType()));
        if (filter.source() != null && !SOURCES.contains(filter.source())) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
        if (filter.from() != null && filter.to() != null && !filter.from().isBefore(filter.to())) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
        InboxQuery query = new InboxQuery(
                types,
                // ?status= 처럼 빈 값은 null 원소로 들어온다. 상태 조건 없음으로 본다.
                filter.statuses() == null ? List.of() : filter.statuses().stream().filter(Objects::nonNull).toList(),
                filter.reason(),
                filter.source(),
                filter.ownerId(),
                filter.from(),
                filter.to()
        );
        return page(repository.findInbox(query, page, size), repository.countInbox(query), page, size);
    }

    /** 신고 설명·신고 당시 스냅샷·신고자를 보여 주므로 열 때마다 감사 기록을 남긴다(PM-010). */
    @Transactional
    public TargetDetail targetDetail(
            AdminPrincipal admin,
            String ipAddress,
            AdminPermission scope,
            ContentReportTargetType type,
            Long targetId
    ) {
        requireInScope(scope, type);
        List<ReportRow> rows = repository.findReports(type, targetId);
        if (rows.isEmpty()) {
            throw new BusinessException(ErrorCode.CONTENT_REPORT_NOT_FOUND);
        }
        Member owner = rows.stream().map(ReportRow::owner).filter(Objects::nonNull).findFirst().orElse(null);
        auditLogRepository.save(AdminAuditLog.ofTarget(
                admin.adminId(),
                admin.loginId(),
                AdminAuditAction.REPORT_TARGET_VIEWED,
                ipAddress,
                type.name(),
                targetId
        ));
        return new TargetDetail(
                type,
                targetId,
                owner,
                repository.findContent(type, targetId).orElse(null),
                rows.stream().map(ReportRow::report).toList()
        );
    }

    @Transactional(readOnly = true)
    public PageResponse<ContentItem> search(ContentReportTargetType type, ContentQuery query, int page, int size) {
        ContentQuery normalized = new ContentQuery(
                query.keyword() == null || query.keyword().isBlank() ? null : query.keyword().strip(),
                query.authorId(),
                query.parentId(),
                query.category(),
                query.state()
        );
        return page(
                repository.searchContent(type, normalized, page, size),
                repository.countContent(type, normalized),
                page,
                size
        );
    }

    @Transactional(readOnly = true)
    public ContentDetail contentDetail(ContentReportTargetType type, Long id, ErrorCode notFound) {
        return repository.findContent(type, id)
                .map(content -> new ContentDetail(content, repository.findReportBriefs(type, id)))
                .orElseThrow(() -> new BusinessException(notFound));
    }

    /** 다른 권한 경로의 대상 유형은 400. 판정(ModerationDecisionService)도 같은 경로 규칙을 쓴다. */
    static ContentReportTargetType requireInScope(AdminPermission scope, ContentReportTargetType type) {
        if (permissionOf(type) != scope) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
        return type;
    }

    private static <T> PageResponse<T> page(List<T> content, long total, int page, int size) {
        return new PageResponse<>(content, total, page, size, (int) ((total + size - 1) / size));
    }

    /** statuses가 비었거나 null이면 모든 상태. source는 MEMBER 또는 AUTO_MODERATION. 기간은 [from, to). */
    public record InboxFilter(
            List<ContentReportStatus> statuses,
            ContentReportTargetType targetType,
            ContentReportReason reason,
            String source,
            Long ownerId,
            OffsetDateTime from,
            OffsetDateTime to
    ) {
    }
}

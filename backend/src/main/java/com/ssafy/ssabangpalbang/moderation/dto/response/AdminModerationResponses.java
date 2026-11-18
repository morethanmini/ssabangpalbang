package com.ssafy.ssabangpalbang.moderation.dto.response;

import com.fasterxml.jackson.databind.JsonNode;

import com.ssafy.ssabangpalbang.moderation.domain.ContentReportReason;
import com.ssafy.ssabangpalbang.moderation.domain.ContentReportStatus;
import com.ssafy.ssabangpalbang.moderation.domain.ContentReportTargetType;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * 관리자 신고함·콘텐츠 조회 응답(BE-021). 회원은 ID와 닉네임만 담는다(이메일 등 개인정보 없음).
 */
public final class AdminModerationResponses {

    private AdminModerationResponses() {
    }

    /** 원문 상태. 게시글·아파트 리뷰의 숨김과 삭제를 같은 값으로 맞춘다. */
    public enum ContentState {
        ACTIVE,
        HIDDEN,
        DELETED
    }

    public record Member(Long memberId, String nickname) {
    }

    /**
     * 지금 원문. 유형마다 쓰는 칸이 다르다.
     *
     * <ul>
     *   <li>{@code parentId}: 댓글은 게시글 ID, 채팅·멤버 평가·AI 리포트는 스터디 ID, 아파트 리뷰는 단지 ID</li>
     *   <li>{@code category}: 게시글 게시판, 채팅 메시지 종류, 아파트 리뷰 경험 유형, AI 리포트 생성 상태</li>
     *   <li>{@code rating}: 멤버 평가·아파트 리뷰 별점</li>
     * </ul>
     */
    public record Content(
            ContentReportTargetType type,
            Long id,
            ContentState state,
            Member author,
            String title,
            String body,
            Long parentId,
            String category,
            BigDecimal rating,
            Instant createdAt
    ) {
    }

    /** 콘텐츠 검색 목록 한 줄. body는 앞 200자만 담는다. */
    public record ContentItem(Content content, long reportCount, long openReportCount) {
    }

    /** 콘텐츠 상세. 신고 설명·스냅샷·신고자는 감사 기록이 남는 신고 대상 상세에서만 본다. */
    public record ContentDetail(Content content, List<ReportBrief> reports) {
    }

    public record ReportBrief(
            Long reportId,
            String source,
            ContentReportReason reason,
            String targetPart,
            ContentReportStatus status,
            Instant createdAt,
            Instant updatedAt
    ) {
    }

    /** 신고함 한 줄 = 신고 대상 하나. 집계는 필터를 통과한 신고만 센다. */
    public record InboxItem(
            ContentReportTargetType targetType,
            Long targetId,
            Member owner,
            long reportCount,
            long openReportCount,
            Map<ContentReportReason, Long> reasonCounts,
            Instant oldestOpenReportedAt,
            Instant latestReportedAt
    ) {
    }

    /** 신고 대상 상세. 원문이 없으면 content는 null이고 신고 당시 스냅샷은 그대로 보인다. */
    public record TargetDetail(
            ContentReportTargetType targetType,
            Long targetId,
            Member owner,
            Content content,
            List<Report> reports
    ) {
    }

    public record Report(
            Long reportId,
            String source,
            Member reporter,
            ContentReportReason reason,
            String description,
            String snapshot,
            String targetPart,
            ContentReportStatus status,
            Instant createdAt,
            Instant updatedAt,
            JsonNode generation
    ) {
        public Report(Long reportId, String source, Member reporter, ContentReportReason reason,
                      String description, String snapshot, String targetPart, ContentReportStatus status,
                      Instant createdAt, Instant updatedAt) {
            this(reportId, source, reporter, reason, description, snapshot, targetPart, status, createdAt, updatedAt, null);
        }
    }
}

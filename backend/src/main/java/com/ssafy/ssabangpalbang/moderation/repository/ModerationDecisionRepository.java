package com.ssafy.ssabangpalbang.moderation.repository;

import com.ssafy.ssabangpalbang.moderation.domain.ContentReportReason;
import com.ssafy.ssabangpalbang.moderation.domain.ContentReportTargetType;
import com.ssafy.ssabangpalbang.moderation.domain.ModerationContentAction;
import com.ssafy.ssabangpalbang.moderation.domain.ModerationResult;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** BE-022 신고 판정 기록(V105 moderation_decision)과 판정에 딸린 신고 닫기·콘텐츠 상태 변경. */
@Repository
@RequiredArgsConstructor
public class ModerationDecisionRepository {

    private final JdbcClient jdbc;

    /**
     * 대상의 열린 신고를 잠근다. 다른 관리자가 먼저 판정해 닫았으면 잠금을 기다린 뒤 조건을 다시 보아 비어 있다
     * (PostgreSQL READ COMMITTED의 FOR UPDATE 재검사). 그래서 동시 판정은 한 명만 성공한다.
     */
    public List<OpenReport> lockOpenReports(ContentReportTargetType type, Long targetId) {
        return jdbc.sql("""
                        SELECT id, reporter_id, target_owner_id
                        FROM content_report
                        WHERE target_type = :type AND target_id = :targetId
                          AND status IN ('RECEIVED', 'IN_REVIEW')
                        ORDER BY id
                        FOR UPDATE
                        """)
                .param("type", type.name())
                .param("targetId", targetId)
                .query((rs, row) -> new OpenReport(
                        rs.getLong("id"),
                        rs.getObject("reporter_id", Long.class),
                        rs.getObject("target_owner_id", Long.class)
                ))
                .list();
    }

    public boolean hasReport(ContentReportTargetType type, Long targetId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM content_report WHERE target_type = :type AND target_id = :targetId)")
                .param("type", type.name())
                .param("targetId", targetId)
                .query(Boolean.class)
                .single();
    }

    /**
     * 열린 신고가 없을 때(숨김 되돌리기) 작성자를 찾는다. 신고 당시 기록한 피신고자다.
     * AI 리포트는 피신고자가 없어 조치한 공개본을 공개한 스터디장에게 알린다.
     */
    public Optional<Long> findOwnerId(ContentReportTargetType type, Long targetId) {
        if (type == ContentReportTargetType.AI_REPORT) {
            return jdbc.sql("SELECT published_by FROM report_publication WHERE report_id = :reportId ORDER BY id DESC LIMIT 1")
                    .param("reportId", targetId)
                    .query(Long.class)
                    .optional();
        }
        return jdbc.sql("""
                        SELECT target_owner_id
                        FROM content_report
                        WHERE target_type = :type AND target_id = :targetId AND target_owner_id IS NOT NULL
                        ORDER BY id DESC
                        LIMIT 1
                        """)
                .param("type", type.name())
                .param("targetId", targetId)
                .query(Long.class)
                .optional();
    }

    public Decision insert(NewDecision decision) {
        return jdbc.sql("""
                        INSERT INTO moderation_decision (
                            target_type, target_id, result, content_action, reason_code,
                            public_reason, internal_memo, report_count, admin_account_id, admin_login_id
                        )
                        VALUES (
                            :type, :targetId, :result, :action, :reasonCode,
                            :publicReason, :internalMemo, :reportCount, :adminId, :adminLoginId
                        )
                        RETURNING id, created_at
                        """)
                .param("type", decision.targetType().name())
                .param("targetId", decision.targetId())
                .param("result", decision.result().name())
                .param("action", decision.contentAction().name())
                .param("reasonCode", decision.reasonCode() == null ? null : decision.reasonCode().name())
                .param("publicReason", decision.publicReason())
                .param("internalMemo", decision.internalMemo())
                .param("reportCount", decision.reportCount())
                .param("adminId", decision.adminAccountId())
                .param("adminLoginId", decision.adminLoginId())
                .query((rs, row) -> new Decision(rs.getLong("id"), rs.getTimestamp("created_at").toInstant()))
                .single();
    }

    public void closeReports(List<Long> reportIds, ModerationResult result, Long decisionId) {
        if (reportIds.isEmpty()) {
            return;
        }
        jdbc.sql("""
                        UPDATE content_report
                        SET status = :status, decision_id = :decisionId, updated_at = now()
                        WHERE id IN (:ids)
                        """)
                .param("status", result.name())
                .param("decisionId", decisionId)
                .param("ids", reportIds)
                .update();
    }

    public boolean exists(Long decisionId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM moderation_decision WHERE id = :id)")
                .param("id", decisionId)
                .query(Boolean.class)
                .single();
    }

    /**
     * 상태 칸이 있는 콘텐츠의 숨김·삭제·복구. 지금 상태가 맞을 때만 바꾸고 바뀐 행이 없으면 false다.
     * 앱 조회는 이미 이 상태로 거른다(글 ACTIVE, 리뷰·평가 PUBLISHED, 댓글·공개본 hidden_at, 댓글 deleted_at).
     * 채팅은 실시간 전파가 있어 서비스가 한다.
     *
     * <p>AI 리포트는 원본(report)이 아니라 살아 있는 공개본을 숨긴다. 숨긴 공개본은 철회돼도 hidden_at이 남아 다시 공개를 막고,
     * 복구는 hidden_at만 지운다. 그사이 동의 철회 등으로 철회됐으면 철회 상태 그대로라 다시 보이지 않는다.
     */
    public boolean applyContentAction(ContentReportTargetType type, Long targetId, ModerationContentAction action) {
        String sql = switch (type) {
            case POST -> switch (action) {
                case HIDE -> "UPDATE post SET status = 'HIDDEN' WHERE id = :id AND deleted_at IS NULL AND status = 'ACTIVE'";
                case DELETE -> "UPDATE post SET deleted_at = now(), updated_at = now() WHERE id = :id AND deleted_at IS NULL";
                case RESTORE -> "UPDATE post SET status = 'ACTIVE' WHERE id = :id AND deleted_at IS NULL AND status = 'HIDDEN'";
                case NONE -> null;
            };
            case COMMENT -> switch (action) {
                case HIDE -> "UPDATE post_comment SET hidden_at = now() WHERE id = :id AND deleted_at IS NULL AND hidden_at IS NULL";
                case DELETE -> "UPDATE post_comment SET deleted_at = now(), updated_at = now() WHERE id = :id AND deleted_at IS NULL";
                case RESTORE -> "UPDATE post_comment SET hidden_at = NULL WHERE id = :id AND deleted_at IS NULL AND hidden_at IS NOT NULL";
                case NONE -> null;
            };
            case AI_REPORT -> switch (action) {
                case HIDE -> """
                        UPDATE report_publication SET hidden_at = now(), updated_at = now()
                        WHERE report_id = :id AND status = 'PUBLISHED' AND hidden_at IS NULL
                        """;
                case RESTORE -> "UPDATE report_publication SET hidden_at = NULL, updated_at = now() WHERE report_id = :id AND hidden_at IS NOT NULL";
                default -> null;
            };
            case APARTMENT_REVIEW -> switch (action) {
                case HIDE -> "UPDATE apartment_review SET status = 'HIDDEN', updated_at = now() WHERE id = :id AND status = 'PUBLISHED'";
                case RESTORE -> "UPDATE apartment_review SET status = 'PUBLISHED', updated_at = now() WHERE id = :id AND status = 'HIDDEN'";
                default -> null;
            };
            case MEMBER_REVIEW -> switch (action) {
                case HIDE -> "UPDATE member_review SET status = 'HIDDEN' WHERE id = :id AND status = 'PUBLISHED'";
                case RESTORE -> "UPDATE member_review SET status = 'PUBLISHED' WHERE id = :id AND status = 'HIDDEN'";
                default -> null;
            };
            default -> null;
        };
        if (sql == null) {
            throw new IllegalArgumentException("지원하지 않는 콘텐츠 조치: " + type + " " + action);
        }
        return jdbc.sql(sql).param("id", targetId).update() == 1;
    }

    public record OpenReport(Long id, Long reporterId, Long ownerId) {
    }

    public record NewDecision(
            ContentReportTargetType targetType,
            Long targetId,
            ModerationResult result,
            ModerationContentAction contentAction,
            ContentReportReason reasonCode,
            String publicReason,
            String internalMemo,
            int reportCount,
            Long adminAccountId,
            String adminLoginId
    ) {
    }

    public record Decision(Long id, Instant createdAt) {
    }
}

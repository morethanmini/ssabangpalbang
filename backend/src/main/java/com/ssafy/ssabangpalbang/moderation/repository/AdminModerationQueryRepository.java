package com.ssafy.ssabangpalbang.moderation.repository;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import com.ssafy.ssabangpalbang.moderation.domain.ContentReportReason;
import com.ssafy.ssabangpalbang.moderation.domain.ContentReportStatus;
import com.ssafy.ssabangpalbang.moderation.domain.ContentReportTargetType;
import com.ssafy.ssabangpalbang.moderation.dto.response.AdminModerationResponses.Content;
import com.ssafy.ssabangpalbang.moderation.dto.response.AdminModerationResponses.ContentItem;
import com.ssafy.ssabangpalbang.moderation.dto.response.AdminModerationResponses.ContentState;
import com.ssafy.ssabangpalbang.moderation.dto.response.AdminModerationResponses.InboxItem;
import com.ssafy.ssabangpalbang.moderation.dto.response.AdminModerationResponses.Member;
import com.ssafy.ssabangpalbang.moderation.dto.response.AdminModerationResponses.Report;
import com.ssafy.ssabangpalbang.moderation.dto.response.AdminModerationResponses.ReportBrief;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * 관리자 신고함·콘텐츠 조회(BE-021) 읽기 쿼리. 쓰기는 하지 않는다(판정·조치는 BE-022).
 *
 * <p>원문은 유형마다 테이블이 달라 {@link #contentSelect}가 같은 열 이름(id, author_id, body, ...)으로 맞춰 읽는다.
 * 채팅은 신고된 메시지 한 개만 읽고, 대화 목록이나 채팅 검색은 두지 않는다(PM-010 개인 채팅 조회 최소화).
 */
@Repository
@RequiredArgsConstructor
public class AdminModerationQueryRepository {

    private static final ObjectMapper GENERATION_JSON = new ObjectMapper();

    private static final String OPEN = "status IN ('RECEIVED', 'IN_REVIEW')";

    private static final String REASON_COLUMNS = Arrays.stream(ContentReportReason.values())
            .map(reason -> ",\n count(*) FILTER (WHERE reason = '" + reason.name() + "') AS " + reasonColumn(reason))
            .collect(Collectors.joining());

    private final JdbcClient jdbc;

    public List<InboxItem> findInbox(InboxQuery query, int page, int size) {
        Map<String, Object> params = new HashMap<>();
        String where = inboxWhere(query, params);
        params.put("limit", size);
        params.put("offset", (long) page * size);
        return jdbc.sql("""
                        SELECT g.*, m.nickname AS owner_nickname
                        FROM (
                            SELECT target_type, target_id,
                                   max(target_owner_id) AS owner_id,
                                   count(*) AS report_count,
                                   count(*) FILTER (WHERE %s) AS open_count,
                                   min(created_at) FILTER (WHERE %s) AS oldest_open_at,
                                   max(created_at) AS latest_at%s
                            FROM content_report
                            %s
                            GROUP BY target_type, target_id
                        ) g
                        LEFT JOIN member m ON m.id = g.owner_id
                        ORDER BY g.oldest_open_at ASC NULLS LAST, g.latest_at DESC, g.target_type, g.target_id
                        LIMIT :limit OFFSET :offset
                        """.formatted(OPEN, OPEN, REASON_COLUMNS, where))
                .params(params)
                .query((rs, rowNum) -> new InboxItem(
                        ContentReportTargetType.valueOf(rs.getString("target_type")),
                        rs.getLong("target_id"),
                        member(rs, "owner_id", "owner_nickname"),
                        rs.getLong("report_count"),
                        rs.getLong("open_count"),
                        reasonCounts(rs),
                        instant(rs, "oldest_open_at"),
                        instant(rs, "latest_at")
                ))
                .list();
    }

    public long countInbox(InboxQuery query) {
        Map<String, Object> params = new HashMap<>();
        String where = inboxWhere(query, params);
        return jdbc.sql("SELECT count(*) FROM (SELECT 1 FROM content_report " + where
                        + " GROUP BY target_type, target_id) t")
                .params(params)
                .query(Long.class)
                .single();
    }

    /** 대상의 모든 신고(최신순). 신고마다 신고 당시 피신고자가 같이 온다. */
    public List<ReportRow> findReports(ContentReportTargetType type, Long targetId) {
        return jdbc.sql("""
                        SELECT r.id, r.source, r.reporter_id, rm.nickname AS reporter_nickname,
                               r.reason, r.description, r.snapshot, r.target_part, r.status,
                               r.created_at, r.updated_at, r.generation_snapshot_json::text AS generation_json,
                               r.target_owner_id, om.nickname AS owner_nickname
                        FROM content_report r
                        LEFT JOIN member rm ON rm.id = r.reporter_id
                        LEFT JOIN member om ON om.id = r.target_owner_id
                        WHERE r.target_type = :targetType AND r.target_id = :targetId
                        ORDER BY r.created_at DESC, r.id DESC
                        """)
                .param("targetType", type.name())
                .param("targetId", targetId)
                .query((rs, rowNum) -> new ReportRow(
                        new Report(
                                rs.getLong("id"),
                                rs.getString("source"),
                                member(rs, "reporter_id", "reporter_nickname"),
                                ContentReportReason.valueOf(rs.getString("reason")),
                                rs.getString("description"),
                                rs.getString("snapshot"),
                                emptyToNull(rs.getString("target_part")),
                                ContentReportStatus.valueOf(rs.getString("status")),
                                instant(rs, "created_at"),
                                instant(rs, "updated_at"),
                                generation(rs.getString("generation_json"))
                        ),
                        member(rs, "target_owner_id", "owner_nickname")
                ))
                .list();
    }

    private static JsonNode generation(String json) {
        if (json == null) return null;
        try {
            return GENERATION_JSON.readTree(json);
        } catch (Exception exception) {
            throw new IllegalStateException("신고 당시 생성 정보를 읽지 못했습니다.", exception);
        }
    }

    /** 신고 이력 요약. 신고자·설명·스냅샷은 빼고 상태만 담는다. */
    public List<ReportBrief> findReportBriefs(ContentReportTargetType type, Long targetId) {
        return jdbc.sql("""
                        SELECT id, source, reason, target_part, status, created_at, updated_at
                        FROM content_report
                        WHERE target_type = :targetType AND target_id = :targetId
                        ORDER BY created_at DESC, id DESC
                        """)
                .param("targetType", type.name())
                .param("targetId", targetId)
                .query((rs, rowNum) -> new ReportBrief(
                        rs.getLong("id"),
                        rs.getString("source"),
                        ContentReportReason.valueOf(rs.getString("reason")),
                        emptyToNull(rs.getString("target_part")),
                        ContentReportStatus.valueOf(rs.getString("status")),
                        instant(rs, "created_at"),
                        instant(rs, "updated_at")
                ))
                .list();
    }

    /** 지운 글·숨긴 리뷰도 읽는다. 행 자체가 없을 때만 비어 있다. */
    public Optional<Content> findContent(ContentReportTargetType type, Long id) {
        return jdbc.sql(contentSelect(type) + " WHERE t.id = :id")
                .param("id", id)
                .query((rs, rowNum) -> content(type, rs))
                .optional();
    }

    /** 게시글·댓글·아파트 리뷰 검색(최신순). 신고 없는 것도 나온다. */
    public List<ContentItem> searchContent(ContentReportTargetType type, ContentQuery query, int page, int size) {
        Map<String, Object> params = new HashMap<>();
        String where = contentWhere(type, query, params);
        params.put("targetType", type.name());
        params.put("limit", size);
        params.put("offset", (long) page * size);
        return jdbc.sql("""
                        SELECT c.id, c.author_id, c.author_nickname, c.title, left(c.body, 200) AS body,
                               c.parent_id, c.category, c.rating, c.raw_state, c.deleted_at, c.created_at,
                               rc.report_count, rc.open_count
                        FROM (
                            %s
                            %s
                            ORDER BY t.id DESC
                            LIMIT :limit OFFSET :offset
                        ) c
                        LEFT JOIN LATERAL (
                            SELECT count(*) AS report_count,
                                   count(*) FILTER (WHERE %s) AS open_count
                            FROM content_report r
                            WHERE r.target_type = :targetType AND r.target_id = c.id
                        ) rc ON TRUE
                        ORDER BY c.id DESC
                        """.formatted(contentSelect(type), where, OPEN))
                .params(params)
                .query((rs, rowNum) -> new ContentItem(
                        content(type, rs),
                        rs.getLong("report_count"),
                        rs.getLong("open_count")
                ))
                .list();
    }

    public long countContent(ContentReportTargetType type, ContentQuery query) {
        Map<String, Object> params = new HashMap<>();
        String where = contentWhere(type, query, params);
        return jdbc.sql("SELECT count(*) FROM (" + contentSelect(type) + " " + where + ") c")
                .params(params)
                .query(Long.class)
                .single();
    }

    private static String inboxWhere(InboxQuery query, Map<String, Object> params) {
        StringBuilder where = new StringBuilder("WHERE target_type IN (:targetTypes)");
        params.put("targetTypes", query.targetTypes().stream().map(Enum::name).toList());
        if (!query.statuses().isEmpty()) {
            where.append(" AND status IN (:statuses)");
            params.put("statuses", query.statuses().stream().map(Enum::name).toList());
        }
        if (query.reason() != null) {
            where.append(" AND reason = :reason");
            params.put("reason", query.reason().name());
        }
        if (query.source() != null) {
            where.append(" AND source = :source");
            params.put("source", query.source());
        }
        if (query.ownerId() != null) {
            where.append(" AND target_owner_id = :ownerId");
            params.put("ownerId", query.ownerId());
        }
        if (query.from() != null) {
            where.append(" AND created_at >= :from");
            params.put("from", query.from());
        }
        if (query.to() != null) {
            where.append(" AND created_at < :to");
            params.put("to", query.to());
        }
        return where.toString();
    }

    private static String contentWhere(ContentReportTargetType type, ContentQuery query, Map<String, Object> params) {
        SearchSpec spec = searchSpec(type);
        StringBuilder where = new StringBuilder("WHERE TRUE");
        if (query.keyword() != null) {
            where.append(" AND ").append(spec.keywordCondition());
            params.put("keyword", "%" + escapeLike(query.keyword()) + "%");
        }
        if (query.authorId() != null) {
            where.append(" AND ").append(spec.authorColumn()).append(" = :authorId");
            params.put("authorId", query.authorId());
        }
        if (query.parentId() != null) {
            where.append(" AND ").append(spec.parentColumn()).append(" = :parentId");
            params.put("parentId", query.parentId());
        }
        if (query.category() != null) {
            where.append(" AND ").append(spec.categoryColumn()).append(" = :category");
            params.put("category", query.category());
        }
        if (query.state() != null) {
            where.append(" AND (").append(spec.stateConditions().get(query.state())).append(")");
        }
        return where.toString();
    }

    /** 유형마다 같은 열 이름으로 원문을 읽는 SELECT. 본 테이블 별칭은 항상 t다. */
    private static String contentSelect(ContentReportTargetType type) {
        return switch (type) {
            case POST -> """
                    SELECT t.id, t.author_id, m.nickname AS author_nickname, t.title, t.content AS body,
                           NULL::BIGINT AS parent_id, t.board_type AS category, NULL::NUMERIC AS rating,
                           t.status AS raw_state, t.deleted_at, t.created_at
                    FROM post t
                    LEFT JOIN member m ON m.id = t.author_id
                    """;
            case COMMENT -> """
                    SELECT t.id, t.author_id, m.nickname AS author_nickname, NULL::TEXT AS title, t.content AS body,
                           t.post_id AS parent_id, NULL::TEXT AS category, NULL::NUMERIC AS rating,
                           CASE WHEN t.hidden_at IS NOT NULL THEN 'HIDDEN' END AS raw_state, t.deleted_at, t.created_at
                    FROM post_comment t
                    LEFT JOIN member m ON m.id = t.author_id
                    """;
            case CHAT_MESSAGE -> """
                    SELECT t.id, t.sender_id AS author_id, m.nickname AS author_nickname, NULL::TEXT AS title,
                           t.content AS body, t.study_id AS parent_id, t.message_type AS category,
                           NULL::NUMERIC AS rating, NULL::TEXT AS raw_state, t.deleted_at, t.created_at
                    FROM chat_message t
                    LEFT JOIN member m ON m.id = t.sender_id
                    """;
            case MEMBER_REVIEW -> """
                    SELECT t.id, t.reviewer_id AS author_id, m.nickname AS author_nickname, NULL::TEXT AS title,
                           t.content AS body, t.study_id AS parent_id, NULL::TEXT AS category,
                           t.rating::NUMERIC AS rating, t.status AS raw_state,
                           NULL::TIMESTAMPTZ AS deleted_at, t.created_at
                    FROM member_review t
                    LEFT JOIN member m ON m.id = t.reviewer_id
                    """;
            case APARTMENT_REVIEW -> """
                    SELECT t.id, t.member_id AS author_id, m.nickname AS author_nickname, NULL::TEXT AS title,
                           t.content AS body, t.apartment_id AS parent_id, t.experience_type AS category,
                           t.rating, t.status AS raw_state, NULL::TIMESTAMPTZ AS deleted_at, t.created_at
                    FROM apartment_review t
                    LEFT JOIN member m ON m.id = t.member_id
                    """;
            // 원본 리포트는 숨기지 않는다. 운영자가 숨긴 공개본이 있으면 HIDDEN이다(BE-027).
            case AI_REPORT -> """
                    SELECT t.id, NULL::BIGINT AS author_id, NULL::TEXT AS author_nickname, NULL::TEXT AS title,
                           NULL::TEXT AS body, t.study_id AS parent_id, t.status AS category,
                           NULL::NUMERIC AS rating,
                           CASE WHEN EXISTS (
                               SELECT 1 FROM report_publication p WHERE p.report_id = t.id AND p.hidden_at IS NOT NULL
                           ) THEN 'HIDDEN' END AS raw_state,
                           NULL::TIMESTAMPTZ AS deleted_at, t.created_at
                    FROM report t
                    """;
            case CHATBOT_ANSWER -> """
                    SELECT t.id, NULL::BIGINT AS author_id, NULL::TEXT AS author_nickname, NULL::TEXT AS title,
                           t.content AS body, NULL::BIGINT AS parent_id, NULL::TEXT AS category,
                           NULL::NUMERIC AS rating, NULL::TEXT AS raw_state,
                           NULL::TIMESTAMPTZ AS deleted_at, t.created_at
                    FROM chatbot_message t
                    """;
            // findContent가 뒤에 WHERE t.id를 붙이므로 쪽지 종류 조건은 파생 테이블에 둔다. 수신자는 노출하지 않는다.
            case MESSAGE -> """
                    SELECT t.id, t.actor_id AS author_id, m.nickname AS author_nickname, NULL::TEXT AS title,
                           t.body AS body, NULL::BIGINT AS parent_id, NULL::TEXT AS category,
                           NULL::NUMERIC AS rating, NULL::TEXT AS raw_state,
                           NULL::TIMESTAMPTZ AS deleted_at, t.sent_at AS created_at
                    FROM (SELECT * FROM notification WHERE type = 'MESSAGE') t
                    LEFT JOIN member m ON m.id = t.actor_id
                    """;
            // BM 광고(BE-043): 작성자는 회원이 아니라 비우고 parent_id에 사업자 ID를 둔다(사업자째 중지할지 판단용).
            // category는 지금 상태 값 그대로, state는 자기 상태가 운영 중(APPROVED·ACTIVE)일 때만 ACTIVE이고 나머지는 HIDDEN이다.
            // 사업자·중개사무소가 중지돼 앱에서 빠졌는지는 BM 관리 API(parent_id 사업자)에서 본다.
            case PRESALE_CAMPAIGN -> """
                    SELECT t.id, NULL::BIGINT AS author_id, NULL::TEXT AS author_nickname, r.details->>'title' AS title,
                           r.details->>'description' AS body, t.business_id AS parent_id, t.status AS category,
                           NULL::NUMERIC AS rating, CASE WHEN t.status = 'APPROVED' THEN 'ACTIVE' ELSE 'HIDDEN' END AS raw_state,
                           t.deleted_at, t.created_at
                    FROM presale_campaign t
                    JOIN presale_campaign_revision r ON r.campaign_id = t.id AND r.revision = t.current_revision
                    """;
            case PARTNER_PROFILE -> """
                    SELECT t.id, NULL::BIGINT AS author_id, NULL::TEXT AS author_nickname, t.content->>'displayName' AS title,
                           t.content->>'introduction' AS body, t.business_id AS parent_id, t.status AS category,
                           NULL::NUMERIC AS rating, CASE WHEN t.status = 'ACTIVE' THEN 'ACTIVE' ELSE 'HIDDEN' END AS raw_state,
                           t.deleted_at, t.created_at
                    FROM partner_profile t
                    """;
            case PROPERTY_LISTING -> """
                    SELECT t.id, NULL::BIGINT AS author_id, NULL::TEXT AS author_nickname, t.content->>'title' AS title,
                           NULL::TEXT AS body, o.business_id AS parent_id, t.status AS category,
                           NULL::NUMERIC AS rating, CASE WHEN t.status = 'ACTIVE' THEN 'ACTIVE' ELSE 'HIDDEN' END AS raw_state,
                           t.deleted_at, t.created_at
                    FROM property_listing t
                    JOIN broker_office o ON o.id = t.office_id
                    """;
        };
    }

    private static SearchSpec searchSpec(ContentReportTargetType type) {
        return switch (type) {
            case POST -> new SearchSpec(
                    "t.author_id",
                    null,
                    "t.board_type",
                    // 앱 게시글 검색과 같은 식이라야 idx_post_search_trgm(GIN trigram)을 탄다.
                    "(t.title || ' ' || coalesce(t.content, '')) ILIKE :keyword ESCAPE '\\'",
                    Map.of(
                            ContentState.ACTIVE, "t.deleted_at IS NULL AND t.status = 'ACTIVE'",
                            ContentState.HIDDEN, "t.deleted_at IS NULL AND t.status = 'HIDDEN'",
                            ContentState.DELETED, "t.deleted_at IS NOT NULL"
                    )
            );
            case COMMENT -> new SearchSpec(
                    "t.author_id",
                    "t.post_id",
                    null,
                    "t.content ILIKE :keyword ESCAPE '\\'",
                    Map.of(
                            ContentState.ACTIVE, "t.deleted_at IS NULL AND t.hidden_at IS NULL",
                            ContentState.HIDDEN, "t.deleted_at IS NULL AND t.hidden_at IS NOT NULL",
                            ContentState.DELETED, "t.deleted_at IS NOT NULL"
                    )
            );
            case APARTMENT_REVIEW -> new SearchSpec(
                    "t.member_id",
                    "t.apartment_id",
                    null,
                    "t.content ILIKE :keyword ESCAPE '\\'",
                    Map.of(
                            ContentState.ACTIVE, "t.status = 'PUBLISHED'",
                            ContentState.HIDDEN, "t.status = 'HIDDEN'",
                            ContentState.DELETED, "t.status = 'DELETED'"
                    )
            );
            default -> throw new IllegalArgumentException("검색하지 않는 신고 대상: " + type);
        };
    }

    private static Content content(ContentReportTargetType type, ResultSet rs) throws SQLException {
        return new Content(
                type,
                rs.getLong("id"),
                state(rs),
                member(rs, "author_id", "author_nickname"),
                rs.getString("title"),
                rs.getString("body"),
                rs.getObject("parent_id", Long.class),
                rs.getString("category"),
                rs.getBigDecimal("rating"),
                instant(rs, "created_at")
        );
    }

    private static ContentState state(ResultSet rs) throws SQLException {
        if (rs.getTimestamp("deleted_at") != null) {
            return ContentState.DELETED;
        }
        String raw = rs.getString("raw_state");
        if ("HIDDEN".equals(raw)) {
            return ContentState.HIDDEN;
        }
        return "DELETED".equals(raw) ? ContentState.DELETED : ContentState.ACTIVE;
    }

    private static Map<ContentReportReason, Long> reasonCounts(ResultSet rs) throws SQLException {
        Map<ContentReportReason, Long> counts = new EnumMap<>(ContentReportReason.class);
        for (ContentReportReason reason : ContentReportReason.values()) {
            long count = rs.getLong(reasonColumn(reason));
            if (count > 0) {
                counts.put(reason, count);
            }
        }
        return counts;
    }

    private static String reasonColumn(ContentReportReason reason) {
        return "reason_" + reason.name().toLowerCase(Locale.ROOT);
    }

    private static Member member(ResultSet rs, String idColumn, String nicknameColumn) throws SQLException {
        Long id = rs.getObject(idColumn, Long.class);
        return id == null ? null : new Member(id, rs.getString(nicknameColumn));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp timestamp = rs.getTimestamp(column);
        return timestamp == null ? null : timestamp.toInstant();
    }

    private static String emptyToNull(String value) {
        return value == null || value.isEmpty() ? null : value;
    }

    private static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    /** statuses가 비어 있으면 상태로 거르지 않는다. */
    public record InboxQuery(
            List<ContentReportTargetType> targetTypes,
            List<ContentReportStatus> statuses,
            ContentReportReason reason,
            String source,
            Long ownerId,
            OffsetDateTime from,
            OffsetDateTime to
    ) {
    }

    /** parentId는 댓글의 게시글, 아파트 리뷰의 단지. category는 게시글 게시판. */
    public record ContentQuery(
            String keyword,
            Long authorId,
            Long parentId,
            String category,
            ContentState state
    ) {
    }

    public record ReportRow(Report report, Member owner) {
    }

    private record SearchSpec(
            String authorColumn,
            String parentColumn,
            String categoryColumn,
            String keywordCondition,
            Map<ContentState, String> stateConditions
    ) {
    }
}

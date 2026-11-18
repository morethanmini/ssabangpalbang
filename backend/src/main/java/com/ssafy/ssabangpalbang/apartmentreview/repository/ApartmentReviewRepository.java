package com.ssafy.ssabangpalbang.apartmentreview.repository;

import com.ssafy.ssabangpalbang.apartmentreview.domain.ApartmentReviewExperienceType;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * BE-072 아파트 리뷰. 회원·아파트당 지우지 않은 리뷰는 하나(V78 부분 유니크)라 작성·수정을 한 문장으로 처리한다.
 */
@Repository
@RequiredArgsConstructor
public class ApartmentReviewRepository {

    private final JdbcClient jdbc;

    public boolean apartmentExists(Long apartmentId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM apartment WHERE id = :id)")
                .param("id", apartmentId)
                .query(Boolean.class)
                .single();
    }

    /**
     * 없으면 만들고, 공개 중이면 고친다. 내용이 실제로 바뀐 경우에만 edited_at을 찍어 같은 요청 재전송은 "수정됨"이 되지 않는다.
     *
     * @return 리뷰 ID. 관리자가 숨긴(HIDDEN) 리뷰라 고치지 못했으면 비어 있다.
     */
    public Optional<Long> upsert(
            Long memberId,
            Long apartmentId,
            BigDecimal rating,
            String content,
            ApartmentReviewExperienceType experienceType
    ) {
        return jdbc.sql("""
                        INSERT INTO apartment_review (apartment_id, member_id, rating, content, experience_type)
                        VALUES (:apartmentId, :memberId, :rating, :content, :experienceType)
                        ON CONFLICT (member_id, apartment_id) WHERE status <> 'DELETED' DO UPDATE
                            SET rating = EXCLUDED.rating,
                                content = EXCLUDED.content,
                                experience_type = EXCLUDED.experience_type,
                                edited_at = CASE
                                    WHEN (apartment_review.rating, apartment_review.content, apartment_review.experience_type)
                                        IS DISTINCT FROM (EXCLUDED.rating, EXCLUDED.content, EXCLUDED.experience_type)
                                    THEN now()
                                    ELSE apartment_review.edited_at
                                END,
                                updated_at = now()
                            WHERE apartment_review.status = 'PUBLISHED'
                        RETURNING id
                        """)
                .param("apartmentId", apartmentId)
                .param("memberId", memberId)
                .param("rating", rating)
                .param("content", content)
                .param("experienceType", experienceType.name())
                .query(Long.class)
                .optional();
    }

    public Optional<MyRow> findMine(Long memberId, Long apartmentId) {
        return jdbc.sql("""
                        SELECT id, apartment_id, rating, content, experience_type, status, edited_at, created_at,
                               coalesce(edited_at, created_at) AS written_at
                        FROM apartment_review
                        WHERE member_id = :memberId AND apartment_id = :apartmentId AND status <> 'DELETED'
                        """)
                .param("memberId", memberId)
                .param("apartmentId", apartmentId)
                .query((rs, row) -> new MyRow(
                        rs.getLong("id"),
                        rs.getLong("apartment_id"),
                        rs.getBigDecimal("rating"),
                        rs.getString("content"),
                        ApartmentReviewExperienceType.valueOf(rs.getString("experience_type")),
                        rs.getString("status"),
                        rs.getTimestamp("edited_at") != null,
                        rs.getTimestamp("created_at").toInstant(),
                        rs.getTimestamp("written_at").toInstant()
                ))
                .optional();
    }

    /** 작성자 삭제. 운영자가 숨긴 리뷰는 지우지 않는다(지우고 다시 쓰면 숨김을 우회한다). 지운 행이 없으면 0. */
    public int deleteMine(Long memberId, Long apartmentId) {
        return jdbc.sql("""
                        UPDATE apartment_review
                        SET status = 'DELETED', deleted_reason = 'AUTHOR', updated_at = now()
                        WHERE member_id = :memberId AND apartment_id = :apartmentId AND status = 'PUBLISHED'
                        """)
                .param("memberId", memberId)
                .param("apartmentId", apartmentId)
                .update();
    }

    /**
     * 공개 리뷰 최신순(id 내림차순). 조회자가 차단한 작성자의 리뷰는 뺀다(BE-024: 숨김은 차단한 사람 화면에서만).
     *
     * @param experienceType 이 경험 유형만(null이면 전체)
     * @param beforeId       이 ID보다 작은 리뷰만(첫 페이지는 null)
     */
    public List<ListRow> findPublished(
            Long apartmentId,
            ApartmentReviewExperienceType experienceType,
            Long viewerId,
            Long beforeId,
            int limit
    ) {
        return jdbc.sql("""
                        SELECT r.id, r.member_id, r.rating, r.content, r.experience_type, r.edited_at, r.created_at,
                               coalesce(r.edited_at, r.created_at) AS written_at,
                               m.nickname, m.profile_image_url, m.selected_character_id,
                               m.status AS author_status, m.deleted_at AS author_deleted_at
                        FROM apartment_review r
                        JOIN member m ON m.id = r.member_id
                        WHERE r.apartment_id = :apartmentId
                          AND r.status = 'PUBLISHED'
                          AND (CAST(:experienceType AS VARCHAR) IS NULL OR r.experience_type = :experienceType)
                          AND r.id < :beforeId
                          AND NOT EXISTS (
                              SELECT 1
                              FROM member_block mb
                              WHERE mb.blocker_id = :viewerId
                                AND mb.blocked_id = r.member_id
                          )
                        ORDER BY r.id DESC
                        LIMIT :limit
                        """)
                .param("apartmentId", apartmentId)
                .param("experienceType", nameOrNull(experienceType))
                .param("viewerId", viewerId)
                .param("beforeId", beforeId == null ? Long.MAX_VALUE : beforeId)
                .param("limit", limit)
                .query(ApartmentReviewRepository::listRow)
                .list();
    }

    /** @param experienceType 이 경험 유형만(null이면 전체) */
    public SummaryRow summarize(Long apartmentId, ApartmentReviewExperienceType experienceType) {
        return jdbc.sql("""
                        SELECT count(*) AS review_count,
                               round(avg(rating), 1) AS average_rating,
                               count(*) FILTER (WHERE rating < 2) AS star1,
                               count(*) FILTER (WHERE rating >= 2 AND rating < 3) AS star2,
                               count(*) FILTER (WHERE rating >= 3 AND rating < 4) AS star3,
                               count(*) FILTER (WHERE rating >= 4 AND rating < 5) AS star4,
                               count(*) FILTER (WHERE rating = 5) AS star5
                        FROM apartment_review
                        WHERE apartment_id = :apartmentId
                          AND status = 'PUBLISHED'
                          AND (CAST(:experienceType AS VARCHAR) IS NULL OR experience_type = :experienceType)
                        """)
                .param("apartmentId", apartmentId)
                .param("experienceType", nameOrNull(experienceType))
                .query((rs, row) -> new SummaryRow(
                        rs.getLong("review_count"),
                        rs.getBigDecimal("average_rating"),
                        List.of(rs.getLong("star1"), rs.getLong("star2"), rs.getLong("star3"),
                                rs.getLong("star4"), rs.getLong("star5"))
                ))
                .single();
    }

    private static String nameOrNull(ApartmentReviewExperienceType experienceType) {
        return experienceType == null ? null : experienceType.name();
    }

    private static ListRow listRow(ResultSet rs, int row) throws SQLException {
        Timestamp authorDeletedAt = rs.getTimestamp("author_deleted_at");
        return new ListRow(
                rs.getLong("id"),
                rs.getLong("member_id"),
                rs.getBigDecimal("rating"),
                rs.getString("content"),
                ApartmentReviewExperienceType.valueOf(rs.getString("experience_type")),
                rs.getTimestamp("edited_at") != null,
                rs.getTimestamp("created_at").toInstant(),
                rs.getTimestamp("written_at").toInstant(),
                rs.getString("nickname"),
                rs.getString("profile_image_url"),
                rs.getString("selected_character_id"),
                "ACTIVE".equals(rs.getString("author_status")) && authorDeletedAt == null
        );
    }

    public record MyRow(
            long id,
            long apartmentId,
            BigDecimal rating,
            String content,
            ApartmentReviewExperienceType experienceType,
            String status,
            boolean edited,
            Instant createdAt,
            Instant writtenAt
    ) {
    }

    public record ListRow(
            long id,
            long memberId,
            BigDecimal rating,
            String content,
            ApartmentReviewExperienceType experienceType,
            boolean edited,
            Instant createdAt,
            Instant writtenAt,
            String nickname,
            String profileImageUrl,
            String selectedCharacterId,
            boolean authorActive
    ) {
    }

    /** starCounts는 1점~5점 순서(0.5점은 내림). */
    public record SummaryRow(long reviewCount, BigDecimal averageRating, List<Long> starCounts) {
    }
}

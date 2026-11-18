package com.ssafy.ssabangpalbang.community.repository;

import com.querydsl.core.types.dsl.EnumExpression;
import com.querydsl.core.types.dsl.BooleanExpression;
import com.querydsl.core.types.dsl.Expressions;
import com.querydsl.core.types.Projections;
import com.querydsl.jpa.JPAExpressions;
import com.querydsl.jpa.impl.JPAQueryFactory;
import com.ssafy.ssabangpalbang.apartment.domain.QApartment;
import com.ssafy.ssabangpalbang.community.domain.BoardType;
import com.ssafy.ssabangpalbang.community.domain.PostStatus;
import com.ssafy.ssabangpalbang.community.domain.QPost;
import com.ssafy.ssabangpalbang.community.domain.QPostHotMetric;
import com.ssafy.ssabangpalbang.community.dto.request.PostSort;
import com.ssafy.ssabangpalbang.community.dto.response.PostRecruitStudyResponse;
import com.ssafy.ssabangpalbang.community.repository.projection.PostDetailRow;
import com.ssafy.ssabangpalbang.community.repository.projection.PostInteractionRow;
import com.ssafy.ssabangpalbang.community.repository.projection.PostListCardRow;
import com.ssafy.ssabangpalbang.community.repository.projection.PostListKeyRow;
import com.ssafy.ssabangpalbang.community.repository.projection.PostReactionCountRow;
import com.ssafy.ssabangpalbang.community.support.PostCursor;
import com.ssafy.ssabangpalbang.member.domain.MemberStatus;
import com.ssafy.ssabangpalbang.member.domain.QMember;
import com.ssafy.ssabangpalbang.report.domain.QReport;
import com.ssafy.ssabangpalbang.study.domain.QStudy;
import com.ssafy.ssabangpalbang.study.domain.StudyStatus;
import jakarta.persistence.EntityManager;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Repository
public class PostQueryRepository {

    private static final ZoneId SEOUL_ZONE_ID = ZoneId.of("Asia/Seoul");

    private final JPAQueryFactory queryFactory;
    private final JdbcTemplate jdbcTemplate;

    public PostQueryRepository(
            EntityManager entityManager,
            JdbcTemplate jdbcTemplate
    ) {
        this.queryFactory = new JPAQueryFactory(entityManager);
        this.jdbcTemplate = jdbcTemplate;
    }

    public Optional<PostDetailRow> findVisibleDetail(Long postId) {
        QPost post = QPost.post;
        QMember author = QMember.member;
        QApartment apartment = QApartment.apartment;
        QReport report = QReport.report;

        PostDetailRow row = queryFactory
                .select(Projections.constructor(
                        PostDetailRow.class,
                        post.id,
                        visibleBoardType(post),
                        post.title,
                        post.content,
                        post.status,
                        post.autoReport,
                        post.authorId,
                        author.nickname,
                        author.profileImageUrl,
                        author.selectedCharacterId,
                        author.status,
                        author.deletedAt,
                        apartment.id,
                        apartment.name,
                        apartment.address,
                        post.reportId,
                        report.status,
                        post.createdAt,
                        post.updatedAt
                ))
                .from(post)
                .leftJoin(author).on(author.id.eq(post.authorId))
                .leftJoin(apartment).on(apartment.id.eq(post.apartmentId))
                .leftJoin(report).on(report.id.eq(post.reportId))
                .where(
                        post.id.eq(postId),
                        visible(post)
                )
                .fetchOne();

        return Optional.ofNullable(row);
    }

    /** 목록·상세와 같은 기준으로 지금 보이는 글인지(BE-013: 원본 스터디가 삭제·취소된 자동 리포트 글은 숨김). */
    public boolean isVisible(Long postId) {
        QPost post = QPost.post;
        return queryFactory.selectOne()
                .from(post)
                .where(post.id.eq(postId), visible(post))
                .fetchFirst() != null;
    }

    /** 댓글 수는 댓글 목록 totalCount와 같게 조회자가 차단한 작성자의 댓글을 뺀다. */
    public Optional<PostInteractionRow> findInteractions(
            Long postId,
            Long memberId
    ) {
        return jdbcTemplate.query(
                """
                        SELECT
                            (
                                SELECT COUNT(*)
                                FROM post_like post_like_count
                                WHERE post_like_count.post_id = post.id
                            ) AS like_count,
                            (
                                SELECT COUNT(*)
                                FROM post_comment post_comment_count
                                WHERE post_comment_count.post_id = post.id
                                  AND post_comment_count.deleted_at IS NULL
                                  AND post_comment_count.hidden_at IS NULL
                                  AND NOT EXISTS (
                                      SELECT 1
                                      FROM member_block mb
                                      WHERE mb.blocker_id = ?
                                        AND mb.blocked_id = post_comment_count.author_id
                                  )
                            ) AS comment_count,
                            EXISTS (
                                SELECT 1
                                FROM post_like my_like
                                WHERE my_like.post_id = post.id
                                  AND my_like.member_id = ?
                            ) AS liked_by_me,
                            metric.hot_score,
                            metric.is_hot,
                            metric.hot_rank
                        FROM post
                        LEFT JOIN post_hot_metric metric
                          ON metric.post_id = post.id
                        WHERE post.id = ?
                        """,
                (resultSet, rowNumber) -> new PostInteractionRow(
                        resultSet.getLong("like_count"),
                        resultSet.getLong("comment_count"),
                        resultSet.getBoolean("liked_by_me"),
                        resultSet.getBigDecimal("hot_score"),
                        resultSet.getObject("is_hot", Boolean.class),
                        resultSet.getObject("hot_rank", Long.class)
                ),
                memberId,
                memberId,
                postId
        ).stream().findFirst();
    }

    public List<PostListKeyRow> findListKeys(
            BoardType boardType,
            PostSort sort,
            String keyword,
            PostCursor cursor,
            int limit,
            Collection<Long> excludedAuthorIds
    ) {
        return findListKeys(
                boardType,
                sort,
                keyword,
                cursor,
                limit,
                excludedAuthorIds,
                PostListFilter.NONE
        );
    }

    public List<PostListKeyRow> findListKeys(
            BoardType boardType,
            PostSort sort,
            String keyword,
            PostCursor cursor,
            int limit,
            Collection<Long> excludedAuthorIds,
            PostListFilter filter
    ) {
        if (sort == PostSort.HOT) {
            return findHotKeys(
                    boardType,
                    keyword,
                    cursor,
                    limit,
                    excludedAuthorIds,
                    filter
            );
        }
        return findLatestKeys(
                boardType,
                keyword,
                cursor,
                limit,
                excludedAuthorIds,
                filter
        );
    }

    public List<PostListCardRow> findListCards(
            Collection<Long> postIds
    ) {
        if (postIds.isEmpty()) {
            return List.of();
        }

        QPost post = QPost.post;
        QMember author = QMember.member;
        QApartment apartment = QApartment.apartment;
        QReport report = QReport.report;
        QPostHotMetric metric = QPostHotMetric.postHotMetric;

        return queryFactory
                .select(Projections.constructor(
                        PostListCardRow.class,
                        post.id,
                        visibleBoardType(post),
                        post.title,
                        post.content,
                        post.autoReport,
                        post.authorId,
                        author.nickname,
                        author.profileImageUrl,
                        author.selectedCharacterId,
                        author.status,
                        author.deletedAt,
                        apartment.id,
                        apartment.name,
                        post.reportId,
                        report.status,
                        post.viewCount,
                        metric.hotScore,
                        metric.hot,
                        metric.hotRank,
                        post.createdAt,
                        post.updatedAt
                ))
                .from(post)
                .leftJoin(author).on(author.id.eq(post.authorId))
                .leftJoin(apartment).on(apartment.id.eq(post.apartmentId))
                .leftJoin(report).on(report.id.eq(post.reportId))
                .leftJoin(metric).on(metric.postId.eq(post.id))
                .where(
                        post.id.in(postIds),
                        visible(post)
                )
                .fetch();
    }

    /** 댓글 수는 {@link #findInteractions}와 같이 조회자가 차단한 작성자의 댓글을 뺀다. */
    public List<PostReactionCountRow> findReactionCounts(
            Collection<Long> postIds,
            Long memberId
    ) {
        if (postIds.isEmpty()) {
            return List.of();
        }

        String placeholders = String.join(
                ", ",
                Collections.nCopies(postIds.size(), "?")
        );
        String sql = """
                SELECT
                    selected.id AS post_id,
                    (
                        SELECT COUNT(*)
                        FROM post_like like_count
                        WHERE like_count.post_id = selected.id
                    ) AS like_count,
                    (
                        SELECT COUNT(*)
                        FROM post_comment comment_count
                        WHERE comment_count.post_id = selected.id
                          AND comment_count.deleted_at IS NULL
                          AND comment_count.hidden_at IS NULL
                          AND NOT EXISTS (
                              SELECT 1
                              FROM member_block mb
                              WHERE mb.blocker_id = ?
                                AND mb.blocked_id = comment_count.author_id
                          )
                    ) AS comment_count,
                    EXISTS (
                        SELECT 1
                        FROM post_like my_like
                        WHERE my_like.post_id = selected.id
                          AND my_like.member_id = ?
                    ) AS liked_by_me
                FROM post selected
                WHERE selected.id IN (%s)
                """.formatted(placeholders);

        List<Object> arguments = new ArrayList<>(postIds.size() + 2);
        arguments.add(memberId);
        arguments.add(memberId);
        arguments.addAll(postIds);
        return jdbcTemplate.query(
                sql,
                (resultSet, rowNumber) -> new PostReactionCountRow(
                        resultSet.getLong("post_id"),
                        resultSet.getLong("like_count"),
                        resultSet.getLong("comment_count"),
                        resultSet.getBoolean("liked_by_me")
                ),
                arguments.toArray()
        );
    }

    private List<PostListKeyRow> findLatestKeys(
            BoardType boardType,
            String keyword,
            PostCursor cursor,
            int limit,
            Collection<Long> excludedAuthorIds,
            PostListFilter filter
    ) {
        QPost post = QPost.post;

        return queryFactory
                .select(Projections.constructor(
                        PostListKeyRow.class,
                        post.id,
                        post.createdAt,
                        Expressions.nullExpression(
                                java.math.BigDecimal.class
                        )
                ))
                .from(post)
                .where(
                        visible(post),
                        boardTypeEquals(post, boardType),
                        keywordContains(post, keyword),
                        authorNotIn(post, excludedAuthorIds),
                        recruitStudyListed(post, boardType, filter),
                        regionStartsWith(post, filter.regionPrefix()),
                        apartmentEquals(post, filter.apartmentId()),
                        latestAfter(post, cursor)
                )
                .orderBy(
                        post.createdAt.desc(),
                        post.id.desc()
                )
                .limit(limit)
                .fetch();
    }

    private List<PostListKeyRow> findHotKeys(
            BoardType boardType,
            String keyword,
            PostCursor cursor,
            int limit,
            Collection<Long> excludedAuthorIds,
            PostListFilter filter
    ) {
        QPost post = QPost.post;
        QPostHotMetric metric = QPostHotMetric.postHotMetric;

        return queryFactory
                .select(Projections.constructor(
                        PostListKeyRow.class,
                        post.id,
                        metric.createdAt,
                        metric.hotScore
                ))
                .from(metric)
                .join(post).on(post.id.eq(metric.postId))
                .where(
                        visible(post),
                        metric.hot.isTrue(),
                        boardTypeEquals(post, boardType),
                        keywordContains(post, keyword),
                        authorNotIn(post, excludedAuthorIds),
                        recruitStudyListed(post, boardType, filter),
                        regionStartsWith(post, filter.regionPrefix()),
                        apartmentEquals(post, filter.apartmentId()),
                        hotAfter(metric, cursor)
                )
                .orderBy(
                        metric.hotScore.desc(),
                        metric.createdAt.desc(),
                        metric.postId.desc()
                )
                .limit(limit)
                .fetch();
    }

    private BooleanExpression visible(QPost post) {
        return post.status.eq(PostStatus.ACTIVE)
                .and(post.deletedAt.isNull())
                .and(post.autoReport.isFalse().or(autoReportSourceValid(post)));
    }

    /**
     * BE-013: 자동 리포트 글은 원본 리포트를 볼 수 있을 때만 보인다. 스터디가 삭제·취소되면 리포트 상세(source_valid)와
     * 챗봇 RAG가 막히므로 커뮤니티 목록·상세에서도 같이 숨긴다. 글 자체는 바꾸지 않아(조회 조건) 다시 실행해도 같다.
     * JDBC 쿼리용 같은 조건은 {@link AutoReportPostVisibilitySql#SOURCE_VISIBLE}.
     */
    private BooleanExpression autoReportSourceValid(QPost post) {
        QReport sourceReport = new QReport("autoReportSource");
        QStudy sourceStudy = new QStudy("autoReportStudy");
        return JPAExpressions.selectOne()
                .from(sourceReport)
                .join(sourceStudy).on(sourceStudy.id.eq(sourceReport.studyId))
                .where(
                        sourceReport.id.eq(post.reportId),
                        sourceStudy.deletedAt.isNull(),
                        sourceStudy.canceledAt.isNull(),
                        sourceStudy.status.ne(StudyStatus.CANCELED)
                )
                .exists();
    }

    /** 조회자가 차단한 작성자의 글을 뺀다(BE-024). 작성자 없는 자동 리포트 글은 남긴다(NULL NOT IN은 거짓). */
    private BooleanExpression authorNotIn(
            QPost post,
            Collection<Long> excludedAuthorIds
    ) {
        return excludedAuthorIds.isEmpty()
                ? null
                : post.authorId.isNull()
                        .or(post.authorId.notIn(excludedAuthorIds));
    }

    /** 앱에 보이는 게시판({@link com.ssafy.ssabangpalbang.community.domain.Post#getBoardType()}과 같은 규칙). */
    private EnumExpression<BoardType> visibleBoardType(QPost post) {
        // 바인드 파라미터로 넣으면 H2에서 cast(? as varchar(null))로 렌더돼 깨진다. HQL enum 리터럴로 둔다.
        return Expressions.enumTemplate(
                BoardType.class,
                "case when {0} is not null then "
                        + BoardType.class.getName() + "." + BoardType.RECRUIT.name()
                        + " else {1} end",
                post.studyId,
                post.boardType
        );
    }

    private BooleanExpression boardTypeEquals(
            QPost post,
            BoardType boardType
    ) {
        // 모집글은 FREE + study_id로 저장된다(V116). 전체·FREE에서는 빼고 RECRUIT에서만 낸다.
        if (boardType == null) {
            return post.studyId.isNull();
        }
        if (boardType == BoardType.RECRUIT) {
            return post.studyId.isNotNull();
        }
        return post.boardType.eq(boardType).and(post.studyId.isNull());
    }

    /**
     * MENTOR-06: 모집 게시판은 스터디가 살아 있는 글만 낸다(삭제·취소된 스터디의 글은 목록에서 빠진다).
     * recruitingOnly면 지금 신청할 수 있는 스터디만: 모집 중이고 스터디장이 활동 회원(탈퇴 유예 중이면 신청이 막힌다).
     * 모집 상태·일정을 글에 복사하지 않고 여기서 읽으므로 마감·재개·취소가 바로 반영된다.
     */
    private BooleanExpression recruitStudyListed(
            QPost post,
            BoardType boardType,
            PostListFilter filter
    ) {
        if (boardType != BoardType.RECRUIT) {
            return null;
        }
        QStudy study = new QStudy("recruitStudy");
        QMember leader = new QMember("recruitLeader");
        BooleanExpression alive = study.id.eq(post.studyId)
                .and(study.deletedAt.isNull())
                .and(study.canceledAt.isNull())
                .and(study.status.ne(StudyStatus.CANCELED));
        if (!filter.recruitingOnly()) {
            return JPAExpressions.selectOne()
                    .from(study)
                    .where(alive)
                    .exists();
        }
        return JPAExpressions.selectOne()
                .from(study)
                .join(leader).on(leader.id.eq(study.leaderId))
                .where(
                        alive,
                        study.status.eq(StudyStatus.RECRUITING),
                        leader.status.eq(MemberStatus.ACTIVE),
                        leader.deletedAt.isNull()
                )
                .exists();
    }

    private BooleanExpression regionStartsWith(
            QPost post,
            String regionPrefix
    ) {
        if (regionPrefix == null) {
            return null;
        }
        QApartment apartment = new QApartment("regionApartment");
        return JPAExpressions.selectOne()
                .from(apartment)
                .where(
                        apartment.id.eq(post.apartmentId),
                        apartment.districtCode.startsWith(regionPrefix)
                )
                .exists();
    }

    private BooleanExpression apartmentEquals(
            QPost post,
            Long apartmentId
    ) {
        return apartmentId == null
                ? null
                : post.apartmentId.eq(apartmentId);
    }

    /** 목록·상세 카드에 붙는 모집글의 스터디 요약. 모집글이 아닌 글은 결과에 없다. */
    public Map<Long, PostRecruitStudyResponse> findRecruitStudies(
            Collection<Long> postIds
    ) {
        if (postIds.isEmpty()) {
            return Map.of();
        }
        String sql = """
                SELECT
                    p.id AS post_id,
                    s.id AS study_id,
                    s.title,
                    s.status,
                    s.capacity,
                    (
                        SELECT COUNT(*)
                        FROM study_member sm
                        WHERE sm.study_id = s.id
                          AND sm.status = 'ACTIVE'
                    ) AS member_count,
                    sch.start_at,
                    (
                        s.deleted_at IS NULL
                        AND s.canceled_at IS NULL
                        AND s.status = 'RECRUITING'
                    ) AS recruiting
                FROM post p
                JOIN study s ON s.id = p.study_id
                LEFT JOIN schedule sch ON sch.study_id = s.id
                WHERE p.id IN (%s)
                """.formatted(String.join(
                ", ",
                Collections.nCopies(postIds.size(), "?")
        ));
        Map<Long, PostRecruitStudyResponse> studies = new HashMap<>();
        jdbcTemplate.query(
                sql,
                resultSet -> {
                    long memberCount = resultSet.getLong("member_count");
                    int capacity = resultSet.getInt("capacity");
                    Timestamp startAt = resultSet.getTimestamp("start_at");
                    studies.put(
                            resultSet.getLong("post_id"),
                            new PostRecruitStudyResponse(
                                    resultSet.getLong("study_id"),
                                    resultSet.getString("title"),
                                    resultSet.getString("status"),
                                    capacity,
                                    memberCount,
                                    startAt == null
                                            ? null
                                            : OffsetDateTime.ofInstant(
                                                    startAt.toInstant(),
                                                    SEOUL_ZONE_ID
                                            ),
                                    resultSet.getBoolean("recruiting")
                                            && memberCount < capacity
                            )
                    );
                },
                postIds.toArray()
        );
        return studies;
    }

    private BooleanExpression keywordContains(
            QPost post,
            String keyword
    ) {
        if (keyword == null) {
            return null;
        }

        String pattern = "%" + escapeLike(keyword) + "%";
        return Expressions.booleanTemplate(
                "({0} || ' ' || coalesce({1}, '')) "
                        + "ilike {2} escape '\\'",
                post.title,
                post.content,
                pattern
        );
    }

    private String escapeLike(String keyword) {
        return keyword
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
    }

    private BooleanExpression latestAfter(
            QPost post,
            PostCursor cursor
    ) {
        if (cursor == null) {
            return null;
        }

        return post.createdAt.lt(cursor.createdAt())
                .or(post.createdAt.eq(cursor.createdAt())
                        .and(post.id.lt(cursor.postId())));
    }

    private BooleanExpression hotAfter(
            QPostHotMetric metric,
            PostCursor cursor
    ) {
        if (cursor == null) {
            return null;
        }

        return metric.hotScore.lt(cursor.hotScore())
                .or(metric.hotScore.eq(cursor.hotScore())
                        .and(metric.createdAt.lt(cursor.createdAt())))
                .or(metric.hotScore.eq(cursor.hotScore())
                        .and(metric.createdAt.eq(cursor.createdAt()))
                        .and(metric.postId.lt(cursor.postId())));
    }
}

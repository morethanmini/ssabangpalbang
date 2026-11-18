package com.ssafy.ssabangpalbang.report.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

/** MENTOR-02 공개 리포트 별점(V114)과 랭킹. */
@Repository
@RequiredArgsConstructor
public class ReportRatingRepository {

    private final JdbcClient jdbc;

    /** 그 스터디의 스터디장·스터디원·임장 참여자인가. 자기 리포트에는 별점을 남길 수 없다. */
    public boolean isInsider(Long reportId, Long memberId) {
        return jdbc.sql("""
                        SELECT EXISTS (
                            SELECT 1
                            FROM report r
                            JOIN study s ON s.id = r.study_id
                            WHERE r.id = :reportId
                              AND (s.leader_id = :memberId
                                   OR EXISTS (SELECT 1 FROM study_member sm
                                              WHERE sm.study_id = s.id AND sm.member_id = :memberId)
                                   OR EXISTS (SELECT 1 FROM field_participant fp
                                              WHERE fp.session_id = r.field_session_id AND fp.member_id = :memberId))
                        )
                        """)
                .param("reportId", reportId)
                .param("memberId", memberId)
                .query(Boolean.class)
                .single();
    }

    public void upsert(Long reportId, Long memberId, int score) {
        jdbc.sql("""
                        INSERT INTO report_rating (report_id, member_id, score)
                        VALUES (:reportId, :memberId, :score)
                        ON CONFLICT (report_id, member_id) DO UPDATE
                        SET score = EXCLUDED.score,
                            updated_at = now()
                        """)
                .param("reportId", reportId)
                .param("memberId", memberId)
                .param("score", score)
                .update();
    }

    public int delete(Long reportId, Long memberId) {
        return jdbc.sql("DELETE FROM report_rating WHERE report_id = :reportId AND member_id = :memberId")
                .param("reportId", reportId)
                .param("memberId", memberId)
                .update();
    }

    public SummaryRow summarize(Long reportId) {
        return jdbc.sql("""
                        SELECT COUNT(*) AS rating_count, AVG(score) AS average_score
                        FROM report_rating
                        WHERE report_id = :reportId
                        """)
                .param("reportId", reportId)
                .query((rs, row) -> new SummaryRow(rs.getInt("rating_count"), rs.getBigDecimal("average_score")))
                .single();
    }

    public Optional<Integer> findScore(Long reportId, Long memberId) {
        return jdbc.sql("SELECT score FROM report_rating WHERE report_id = :reportId AND member_id = :memberId")
                .param("reportId", reportId)
                .param("memberId", memberId)
                .query(Integer.class)
                .optional();
    }

    /**
     * 범위(전체·시도·시군구) 안 살아 있는 공개본을 베이지안 평균으로 줄 세운다. 공개 조건은
     * {@link ReportPublicationRepository#findPublished}와 같다(철회·운영자 숨김·원본 스터디 삭제·취소 제외).
     * 평가가 minCount 미만인 리포트는 빼고, 남은 리포트 점수는 범위 전체 평균 쪽으로 minCount건만큼 당긴다.
     */
    // ponytail: 요청마다 report_rating 전체를 집계한다. 평가가 수만 건을 넘으면 리포트별 집계 열이나 물질화 뷰로 옮긴다.
    public List<RankingRow> findRanking(String cityCode, String districtCode, int minCount, int limit) {
        return jdbc.sql("""
                        WITH rated AS (
                            SELECT report_id, COUNT(*) AS rating_count, AVG(score) AS average_score
                            FROM report_rating
                            GROUP BY report_id
                        ), scoped AS (
                            SELECT p.id AS publication_id, p.report_id, p.published_at,
                                   p.content_json -> 'text' ->> 'title' AS title,
                                   a.id AS apartment_id, a.name AS apartment_name,
                                   a.district_code, a.district_name,
                                   CAST((fs.started_at AT TIME ZONE 'Asia/Seoul') AS DATE) AS visited_on,
                                   rated.rating_count, rated.average_score
                            FROM report_publication p
                            JOIN rated ON rated.report_id = p.report_id
                            JOIN report r ON r.id = p.report_id
                            JOIN study s ON s.id = r.study_id
                            JOIN field_session fs ON fs.id = r.field_session_id
                            JOIN apartment a ON a.id = r.apartment_id
                            WHERE p.status = 'PUBLISHED'
                              AND p.hidden_at IS NULL
                              AND r.status = 'DONE'
                              AND s.deleted_at IS NULL
                              AND s.canceled_at IS NULL
                              AND s.status <> 'CANCELED'
                              AND (CAST(:cityCode AS TEXT) IS NULL OR LEFT(a.district_code, 2) = :cityCode)
                              AND (CAST(:districtCode AS TEXT) IS NULL OR a.district_code = :districtCode)
                        ), prior AS (
                            SELECT SUM(rating_count * average_score) / SUM(rating_count) AS mean
                            FROM scoped
                        )
                        SELECT scoped.*,
                               (scoped.rating_count * scoped.average_score + :minCount * prior.mean)
                                   / (scoped.rating_count + :minCount) AS weighted_score
                        FROM scoped CROSS JOIN prior
                        WHERE scoped.rating_count >= :minCount
                        ORDER BY weighted_score DESC, scoped.rating_count DESC,
                                 scoped.published_at DESC, scoped.publication_id DESC
                        LIMIT :limit
                        """)
                .param("cityCode", cityCode)
                .param("districtCode", districtCode)
                .param("minCount", minCount)
                .param("limit", limit)
                .query((rs, row) -> new RankingRow(
                        rs.getLong("publication_id"),
                        rs.getLong("report_id"),
                        rs.getString("title"),
                        rs.getLong("apartment_id"),
                        rs.getString("apartment_name"),
                        rs.getString("district_code"),
                        rs.getString("district_name"),
                        rs.getObject("visited_on", LocalDate.class),
                        rs.getObject("published_at", OffsetDateTime.class),
                        rs.getBigDecimal("average_score"),
                        rs.getInt("rating_count")
                ))
                .list();
    }

    public record SummaryRow(int ratingCount, BigDecimal averageScore) {
    }

    public record RankingRow(
            Long publicationId,
            Long reportId,
            String title,
            Long apartmentId,
            String apartmentName,
            String districtCode,
            String districtName,
            LocalDate visitedOn,
            OffsetDateTime publishedAt,
            BigDecimal averageScore,
            int ratingCount
    ) {
    }
}

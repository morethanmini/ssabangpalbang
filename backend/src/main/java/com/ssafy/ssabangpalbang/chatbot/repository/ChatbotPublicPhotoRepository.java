package com.ssafy.ssabangpalbang.chatbot.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;

/**
 * 챗봇이 내보낼 수 있는 임장 공개 사진을 찾는다(BE-011/012 공개본, V79·V80).
 *
 * <p>살아 있는(PUBLISHED) 공개본에 들어 있고, 그 사본이 READY이며 원본·사본 파일이 지워지지 않았고
 * 재처리로 더 새 버전이 생기지 않은 사진만 돌려준다. 원본 파일 ID는 조회하지 않는다.</p>
 */
@Repository
@RequiredArgsConstructor
public class ChatbotPublicPhotoRepository {

    private static final String SERVABLE_SQL = """
            SELECT p.report_id,
                   CAST(photo ->> 'category' AS TEXT) AS category,
                   d.id AS derivative_id,
                   d.derivative_file_id,
                   CAST((fs.started_at AT TIME ZONE 'Asia/Seoul') AS DATE) AS visited_on
            FROM report_publication p
            JOIN report r ON r.id = p.report_id
            JOIN study s ON s.id = r.study_id
            JOIN field_session fs ON fs.id = r.field_session_id
            CROSS JOIN LATERAL jsonb_array_elements(p.content_json -> 'photos') photo
            JOIN file_derivative d ON d.id = CAST(photo ->> 'derivativeId' AS BIGINT)
            JOIN file_meta src ON src.id = d.source_file_id
            JOIN file_meta copy ON copy.id = d.derivative_file_id
            WHERE r.apartment_id = :apartmentId
              AND p.status = 'PUBLISHED'
              AND p.hidden_at IS NULL
              AND r.status = 'DONE'
              AND s.deleted_at IS NULL
              AND s.canceled_at IS NULL
              AND s.status <> 'CANCELED'
              AND d.status = 'READY'
              AND src.deleted_at IS NULL
              AND copy.deleted_at IS NULL
              AND NOT EXISTS (
                  SELECT 1 FROM file_derivative newer
                  WHERE newer.source_file_id = d.source_file_id
                    AND newer.derivative_kind = d.derivative_kind
                    AND newer.version > d.version
              )
            """;

    private final JdbcClient jdbc;

    /** 그 단지의 내보낼 수 있는 사진 전부. 최근 방문·최근 사본 순이다. */
    public List<ServablePhoto> findServableByApartment(Long apartmentId) {
        return jdbc.sql(SERVABLE_SQL + " ORDER BY fs.started_at DESC, d.id DESC")
                .param("apartmentId", apartmentId)
                .query(ChatbotPublicPhotoRepository::map)
                .list();
    }

    /** 저장된 참조 중 지금도 그 단지에서 내보낼 수 있는 것만. 철회·재처리·삭제된 사진은 빠진다. */
    public List<ServablePhoto> findServableByDerivativeIds(Long apartmentId, Collection<Long> derivativeIds) {
        if (derivativeIds.isEmpty()) {
            return List.of();
        }
        return jdbc.sql(SERVABLE_SQL + " AND d.id IN (:ids) ORDER BY fs.started_at DESC, d.id DESC")
                .param("apartmentId", apartmentId)
                .param("ids", derivativeIds)
                .query(ChatbotPublicPhotoRepository::map)
                .list();
    }

    private static ServablePhoto map(ResultSet rs, int row) throws SQLException {
        return new ServablePhoto(
                rs.getLong("derivative_id"),
                rs.getLong("derivative_file_id"),
                rs.getLong("report_id"),
                rs.getString("category"),
                rs.getObject("visited_on", LocalDate.class)
        );
    }

    public record ServablePhoto(
            Long derivativeId,
            Long derivativeFileId,
            Long reportId,
            String category,
            LocalDate visitedOn
    ) {
    }
}

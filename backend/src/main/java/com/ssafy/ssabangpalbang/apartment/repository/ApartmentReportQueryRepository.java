package com.ssafy.ssabangpalbang.apartment.repository;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collection;
import java.util.List;

@Repository
@RequiredArgsConstructor
public class ApartmentReportQueryRepository {

    public static final String APARTMENT_REPORT_PUBLIC_FROM = """
            FROM report r
            JOIN study s ON s.id = r.study_id
            WHERE r.status = 'DONE'
              AND s.deleted_at IS NULL
              AND s.status <> 'CANCELED'
            """;

    public static final String APARTMENT_REPORT_COUNT_FROM =
            APARTMENT_REPORT_PUBLIC_FROM
                    + " AND r.apartment_id = :apartmentId";

    /** 살아 있는 공개본이 있는 리포트. 조건은 공개본 단건 조회(ReportPublicationRepository.findPublished)와 같다. */
    public static final String APARTMENT_PUBLICATION_FROM = """
            FROM report r
            JOIN study s ON s.id = r.study_id
            JOIN report_publication rp
              ON rp.report_id = r.id
             AND rp.status = 'PUBLISHED'
             AND rp.hidden_at IS NULL
            WHERE r.status = 'DONE'
              AND s.deleted_at IS NULL
              AND s.canceled_at IS NULL
              AND s.status <> 'CANCELED'
            """;

    private final EntityManager entityManager;

    public Page<ApartmentReportRow> findPublicReports(
            Long apartmentId,
            Long memberId,
            int page,
            int size
    ) {
        return findReports(apartmentId, memberId, page, size, false);
    }

    /** 살아 있는 공개본이 있는 리포트만. 총 건수는 countPublishedByApartmentId와 같다. */
    public Page<ApartmentReportRow> findPublishedReports(
            Long apartmentId,
            Long memberId,
            int page,
            int size
    ) {
        return findReports(apartmentId, memberId, page, size, true);
    }

    private Page<ApartmentReportRow> findReports(
            Long apartmentId,
            Long memberId,
            int page,
            int size,
            boolean publishedOnly
    ) {
        List<?> rows = entityManager.createNativeQuery("""
                        SELECT r.id,
                               CAST(r.result_json AS TEXT),
                               r.completed_at,
                               CASE WHEN rf.id IS NULL THEN FALSE ELSE TRUE END,
                               rp.id,
                               r.generation_json ->> 'mode'
                        FROM report r
                        JOIN study s ON s.id = r.study_id
                        LEFT JOIN report_favorite rf
                          ON rf.report_id = r.id
                         AND rf.member_id = :memberId
                        LEFT JOIN report_publication rp
                          ON rp.report_id = r.id
                         AND rp.status = 'PUBLISHED'
                         AND rp.hidden_at IS NULL
                        WHERE r.apartment_id = :apartmentId
                          AND r.status = 'DONE'
                          AND s.deleted_at IS NULL
                          AND s.status <> 'CANCELED'
                        """
                        + (publishedOnly
                        ? " AND rp.id IS NOT NULL AND s.canceled_at IS NULL"
                        : "")
                        + """
                         ORDER BY r.completed_at DESC NULLS LAST, r.id DESC
                        LIMIT :size OFFSET :offset
                        """)
                .setParameter("memberId", memberId)
                .setParameter("apartmentId", apartmentId)
                .setParameter("size", size)
                .setParameter("offset", page * size)
                .getResultList();
        long total = publishedOnly
                ? countPublishedByApartmentId(apartmentId)
                : countByApartmentId(apartmentId);
        List<ApartmentReportRow> content = rows.stream()
                .map(this::toRow)
                .toList();
        return new PageImpl<>(
                content,
                PageRequest.of(page, size),
                total
        );
    }

    public long countByApartmentId(Long apartmentId) {
        Number count = (Number) entityManager.createNativeQuery(
                        "SELECT COUNT(*) " + APARTMENT_REPORT_COUNT_FROM)
                .setParameter("apartmentId", apartmentId)
                .getSingleResult();
        return count.longValue();
    }

    public long countPublishedByApartmentId(Long apartmentId) {
        Number count = (Number) entityManager.createNativeQuery(
                        "SELECT COUNT(*) " + APARTMENT_PUBLICATION_FROM
                                + " AND r.apartment_id = :apartmentId")
                .setParameter("apartmentId", apartmentId)
                .getSingleResult();
        return count.longValue();
    }

    public List<ApartmentCountRow> countByApartmentIds(
            Collection<Long> apartmentIds
    ) {
        return countByApartmentIds(APARTMENT_REPORT_PUBLIC_FROM, apartmentIds);
    }

    public List<ApartmentCountRow> countPublishedByApartmentIds(
            Collection<Long> apartmentIds
    ) {
        return countByApartmentIds(APARTMENT_PUBLICATION_FROM, apartmentIds);
    }

    private List<ApartmentCountRow> countByApartmentIds(
            String from,
            Collection<Long> apartmentIds
    ) {
        if (apartmentIds.isEmpty()) {
            return List.of();
        }
        List<?> rows = entityManager.createNativeQuery(
                        "SELECT r.apartment_id, COUNT(*) "
                                + from
                                + " AND r.apartment_id IN (:apartmentIds)"
                                + " GROUP BY r.apartment_id")
                .setParameter("apartmentIds", apartmentIds)
                .getResultList();
        return rows.stream().map(row -> {
            Object[] values = (Object[]) row;
            return new ApartmentCountRow(
                    ((Number) values[0]).longValue(),
                    ((Number) values[1]).longValue()
            );
        }).toList();
    }

    private ApartmentReportRow toRow(Object row) {
        Object[] values = (Object[]) row;
        return new ApartmentReportRow(
                ((Number) values[0]).longValue(),
                (String) values[1],
                toInstant(values[2]),
                Boolean.TRUE.equals(values[3]),
                values[4] == null ? null : ((Number) values[4]).longValue(),
                values.length > 5 ? (String) values[5] : null
        );
    }

    private Instant toInstant(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Instant instant) {
            return instant;
        }
        return ((Timestamp) value).toInstant();
    }
}

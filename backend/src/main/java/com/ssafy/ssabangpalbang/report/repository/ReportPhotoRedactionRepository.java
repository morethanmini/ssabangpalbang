package com.ssafy.ssabangpalbang.report.repository;

import com.ssafy.ssabangpalbang.media.domain.FileDerivativeStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.Objects;
import java.util.Optional;

/** FE-004 작성자 추가 가림에 필요한 사진 기록 1건과 최신 공개 사본(버전 최댓값). */
@Repository
@RequiredArgsConstructor
public class ReportPhotoRedactionRepository {

    private final JdbcClient jdbc;

    /**
     * 그 임장의 살아 있는 사진 기록과 원본, 최신 PUBLIC_REDACTED 사본. 업로드가 끝나지 않았거나 지운 원본은 없는 것으로 본다
     * ({@link ReportPublicationRepository#findSessionPhotos}와 같은 기준).
     */
    public Optional<PhotoTarget> findTarget(Long sessionId, Long fieldRecordId) {
        return jdbc.sql("""
                        SELECT fr.id AS field_record_id,
                               fr.author_id,
                               fr.photo_file_id,
                               f.study_id,
                               d.id AS derivative_id,
                               d.version AS derivative_version,
                               d.status AS derivative_status,
                               d.derivative_file_id
                        FROM field_record fr
                        JOIN file_meta f ON f.id = fr.photo_file_id
                        LEFT JOIN LATERAL (
                            SELECT fd.id, fd.version, fd.status, fd.derivative_file_id
                            FROM file_derivative fd
                            WHERE fd.source_file_id = fr.photo_file_id
                              AND fd.derivative_kind = 'PUBLIC_REDACTED'
                            ORDER BY fd.version DESC
                            LIMIT 1
                        ) d ON TRUE
                        WHERE fr.id = :fieldRecordId
                          AND fr.session_id = :sessionId
                          AND fr.deleted_at IS NULL
                          AND fr.source_type = 'PHOTO'
                          AND f.deleted_at IS NULL
                          AND f.upload_status = 'COMPLETED'
                        """)
                .param("sessionId", sessionId)
                .param("fieldRecordId", fieldRecordId)
                .query((rs, row) -> new PhotoTarget(
                        rs.getLong("field_record_id"),
                        rs.getLong("author_id"),
                        rs.getLong("photo_file_id"),
                        (Long) rs.getObject("study_id", Long.class),
                        (Long) rs.getObject("derivative_id", Long.class),
                        (Integer) rs.getObject("derivative_version", Integer.class),
                        rs.getString("derivative_status") == null
                                ? null
                                : FileDerivativeStatus.valueOf(rs.getString("derivative_status")),
                        (Long) rs.getObject("derivative_file_id", Long.class)
                ))
                .optional();
    }

    /** S15P31F104-289 가리기 취소. 사본을 만든 처리기와 상자 기록(detections jsonb 문자열). */
    public Optional<DerivativeDetections> findDetections(Long derivativeId) {
        if (derivativeId == null) {
            return Optional.empty();
        }
        return jdbc.sql("""
                        SELECT processor, detections::text AS detections
                        FROM file_derivative
                        WHERE id = :derivativeId
                        """)
                .param("derivativeId", derivativeId)
                .query((rs, row) -> new DerivativeDetections(rs.getString("processor"), rs.getString("detections")))
                .optional();
    }

    public record DerivativeDetections(String processor, String detections) {
    }

    /** 사본에 연결된 파일 ID. 아직 연결 전이면 비어 있다. */
    public Optional<Long> findDerivativeFileId(Long derivativeId) {
        return jdbc.sql("SELECT derivative_file_id FROM file_derivative WHERE id = :derivativeId")
                .param("derivativeId", derivativeId)
                .query((rs, row) -> (Long) rs.getObject("derivative_file_id", Long.class))
                .optional()
                .filter(Objects::nonNull);
    }

    public record PhotoTarget(
            Long fieldRecordId,
            Long authorId,
            Long photoFileId,
            Long studyId,
            Long derivativeId,
            Integer derivativeVersion,
            FileDerivativeStatus derivativeStatus,
            Long derivativeFileId
    ) {
    }
}

package com.ssafy.ssabangpalbang.report.repository;

import com.ssafy.ssabangpalbang.media.domain.FileDerivativeStatus;
import com.ssafy.ssabangpalbang.report.domain.ReportPublicationTextOverride;
import com.ssafy.ssabangpalbang.report.domain.ReportStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

/** BE-011 리포트 공개본·작성자 동의·사진 사본 승인(V79). */
@Repository
@RequiredArgsConstructor
public class ReportPublicationRepository {

    private static final String SOURCE_SQL = """
            SELECT r.id AS report_id,
                   r.field_session_id,
                   r.status,
                   r.progress_stage,
                   r.completed_at,
                   CAST(r.result_json AS TEXT) AS result_json,
                   s.leader_id,
                   (s.apartment_id = r.apartment_id
                       AND fs.study_id = r.study_id
                       AND s.deleted_at IS NULL
                       AND s.canceled_at IS NULL
                       AND s.status <> 'CANCELED') AS source_valid
            FROM report r
            JOIN study s ON s.id = r.study_id
            JOIN field_session fs ON fs.id = r.field_session_id
            WHERE r.id = :reportId
            """;

    private final JdbcClient jdbc;

    public Optional<SourceRow> findSource(Long reportId) {
        return findSource(SOURCE_SQL, reportId);
    }

    /** 공개 요청을 한 줄로 세운다. 같은 리포트의 동시 공개 요청이 버전·공개본을 겹쳐 만들지 않게 한다. */
    public Optional<SourceRow> findSourceForUpdate(Long reportId) {
        return findSource(SOURCE_SQL + " FOR UPDATE OF r", reportId);
    }

    private Optional<SourceRow> findSource(String sql, Long reportId) {
        return jdbc.sql(sql)
                .param("reportId", reportId)
                .query((rs, row) -> new SourceRow(
                        rs.getLong("report_id"),
                        rs.getLong("field_session_id"),
                        ReportStatus.valueOf(rs.getString("status")),
                        rs.getString("progress_stage"),
                        rs.getObject("completed_at", OffsetDateTime.class),
                        rs.getString("result_json"),
                        rs.getLong("leader_id"),
                        rs.getBoolean("source_valid")
                ))
                .optional();
    }

    public boolean isParticipant(Long sessionId, Long memberId) {
        return jdbc.sql("""
                        SELECT EXISTS (
                            SELECT 1 FROM field_participant
                            WHERE session_id = :sessionId AND member_id = :memberId
                        )
                        """)
                .param("sessionId", sessionId)
                .param("memberId", memberId)
                .query(Boolean.class)
                .single();
    }

    /**
     * 리포트 분석문에 들어간 기록의 작성자와 공개 동의 여부. 리포트 완료 뒤에 지운 기록(본인 삭제·탈퇴 파기)의
     * 작성자도 남긴다. 분석문에는 이미 그 기록이 반영돼 있어서, 빼면 동의 없이 공개된다.
     */
    public List<ContributorRow> findContributors(Long reportId, Long sessionId) {
        return jdbc.sql("""
                        SELECT a.author_id,
                               EXISTS (
                                   SELECT 1 FROM report_publication_consent c
                                   WHERE c.report_id = :reportId AND c.member_id = a.author_id
                               ) AS consented
                        FROM (
                            SELECT DISTINCT fr.author_id
                            FROM field_record fr
                            JOIN report r ON r.id = :reportId
                            WHERE fr.session_id = :sessionId
                              AND (fr.deleted_at IS NULL OR fr.deleted_at > r.completed_at)
                        ) a
                        ORDER BY a.author_id
                        """)
                .param("reportId", reportId)
                .param("sessionId", sessionId)
                .query((rs, row) -> new ContributorRow(rs.getLong("author_id"), rs.getBoolean("consented")))
                .list();
    }

    public void saveConsent(Long reportId, Long memberId) {
        jdbc.sql("""
                        INSERT INTO report_publication_consent (report_id, member_id)
                        VALUES (:reportId, :memberId)
                        ON CONFLICT DO NOTHING
                        """)
                .param("reportId", reportId)
                .param("memberId", memberId)
                .update();
    }

    /**
     * 그 임장의 사진 기록과 최신 비식별 사본(버전 최댓값) 상태. 업로드가 끝나지 않았거나 지운 원본은 사진으로 보지 않는다.
     * approved는 최신 사본을 작성자가 승인했는지다. 이전 버전 승인은 세지 않는다.
     */
    public List<PhotoRow> findSessionPhotos(Long sessionId) {
        return jdbc.sql("""
                        SELECT fr.id AS field_record_id,
                               fr.author_id,
                               ci.category,
                               d.id AS derivative_id,
                               d.status AS derivative_status,
                               d.derivative_file_id,
                               (d.id IS NOT NULL AND EXISTS (
                                   SELECT 1 FROM report_publication_photo_approval pa
                                   WHERE pa.field_record_id = fr.id AND pa.derivative_id = d.id
                               )) AS approved
                        FROM field_record fr
                        JOIN checklist_item ci ON ci.id = fr.checklist_item_id
                        JOIN file_meta f ON f.id = fr.photo_file_id
                        LEFT JOIN LATERAL (
                            SELECT fd.id, fd.status, fd.derivative_file_id
                            FROM file_derivative fd
                            WHERE fd.source_file_id = fr.photo_file_id
                              AND fd.derivative_kind = 'PUBLIC_REDACTED'
                            ORDER BY fd.version DESC
                            LIMIT 1
                        ) d ON TRUE
                        WHERE fr.session_id = :sessionId
                          AND fr.deleted_at IS NULL
                          AND fr.source_type = 'PHOTO'
                          AND f.deleted_at IS NULL
                          AND f.upload_status = 'COMPLETED'
                        ORDER BY fr.id
                        """)
                .param("sessionId", sessionId)
                .query((rs, row) -> new PhotoRow(
                        rs.getLong("field_record_id"),
                        rs.getLong("author_id"),
                        rs.getString("category"),
                        nullableLong(rs.getObject("derivative_id")),
                        rs.getString("derivative_status") == null
                                ? null
                                : FileDerivativeStatus.valueOf(rs.getString("derivative_status")),
                        nullableLong(rs.getObject("derivative_file_id")),
                        rs.getBoolean("approved")
                ))
                .list();
    }

    public void savePhotoApproval(Long fieldRecordId, Long derivativeId) {
        jdbc.sql("""
                        INSERT INTO report_publication_photo_approval (field_record_id, derivative_id)
                        VALUES (:fieldRecordId, :derivativeId)
                        ON CONFLICT DO NOTHING
                        """)
                .param("fieldRecordId", fieldRecordId)
                .param("derivativeId", derivativeId)
                .update();
    }

    public int deleteConsent(Long reportId, Long memberId) {
        return jdbc.sql("DELETE FROM report_publication_consent WHERE report_id = :reportId AND member_id = :memberId")
                .param("reportId", reportId)
                .param("memberId", memberId)
                .update();
    }

    /** 그 사진 기록의 사본 승인을 모두 지우고, 지운 사본 ID를 돌려준다. */
    public List<Long> deletePhotoApprovals(Long fieldRecordId) {
        return jdbc.sql("""
                        DELETE FROM report_publication_photo_approval
                        WHERE field_record_id = :fieldRecordId
                        RETURNING derivative_id
                        """)
                .param("fieldRecordId", fieldRecordId)
                .query(Long.class)
                .list();
    }

    /** 살아 있는 공개본 스냅샷에 이 사본 중 하나라도 들어 있는가. */
    public boolean livePublicationHasPhoto(Long reportId, List<Long> derivativeIds) {
        if (derivativeIds.isEmpty()) {
            return false;
        }
        return jdbc.sql("""
                        SELECT EXISTS (
                            SELECT 1
                            FROM report_publication p,
                                 jsonb_array_elements(p.content_json -> 'photos') photo
                            WHERE p.report_id = :reportId
                              AND p.status = 'PUBLISHED'
                              AND CAST(photo ->> 'derivativeId' AS BIGINT) IN (:ids)
                        )
                        """)
                .param("reportId", reportId)
                .param("ids", derivativeIds)
                .query(Boolean.class)
                .single();
    }

    /** 살아 있는 공개본을 철회한다. 없거나 이미 철회됐으면 비어 있다. */
    public Optional<Long> withdrawLive(Long reportId, Long actorId, String reason) {
        return jdbc.sql("""
                        UPDATE report_publication
                        SET status = 'WITHDRAWN',
                            withdrawn_at = now(),
                            withdrawn_by = :actorId,
                            withdraw_reason = :reason,
                            updated_at = now()
                        WHERE report_id = :reportId AND status = 'PUBLISHED'
                        RETURNING id
                        """)
                .param("reportId", reportId)
                .param("actorId", actorId)
                .param("reason", reason)
                .query(Long.class)
                .optional();
    }

    /** 운영자가 숨긴 공개본(BE-027)은 살아 있어도 비어 있다. */
    public Optional<Long> findLivePublicationId(Long reportId) {
        return jdbc.sql("""
                        SELECT id FROM report_publication
                        WHERE report_id = :reportId AND status = 'PUBLISHED' AND hidden_at IS NULL
                        """)
                .param("reportId", reportId)
                .query(Long.class)
                .optional();
    }

    /** 운영자가 숨긴 공개본이 있는가(BE-027). 철회된 뒤에도 복구 전까지 남는다. */
    public boolean hasHiddenPublication(Long reportId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM report_publication WHERE report_id = :reportId AND hidden_at IS NOT NULL)")
                .param("reportId", reportId)
                .query(Boolean.class)
                .single();
    }

    /** 리포트 행을 잠근 상태에서 부른다. 버전은 그 리포트의 마지막 버전 다음이다. */
    public Long insertPublication(Long reportId, Long publishedBy, String contentJson) {
        return jdbc.sql("""
                        INSERT INTO report_publication (report_id, version, content_json, published_by)
                        SELECT :reportId, COALESCE(MAX(version), 0) + 1, CAST(:content AS JSONB), :publishedBy
                        FROM report_publication
                        WHERE report_id = :reportId
                        RETURNING id
                        """)
                .param("reportId", reportId)
                .param("content", contentJson)
                .param("publishedBy", publishedBy)
                .query(Long.class)
                .single();
    }

    /** 살아 있는 공개본. 원본 스터디가 삭제·취소됐으면 공개 경로에서 뺀다. */
    public Optional<PublicationRow> findPublished(Long publicationId) {
        return jdbc.sql("""
                        SELECT p.id, p.report_id, p.version, CAST(p.content_json AS TEXT) AS content_json, p.published_at,
                               a.id AS apartment_id, a.name AS apartment_name,
                               CAST((fs.started_at AT TIME ZONE 'Asia/Seoul') AS DATE) AS visited_on
                        FROM report_publication p
                        JOIN report r ON r.id = p.report_id
                        JOIN study s ON s.id = r.study_id
                        JOIN field_session fs ON fs.id = r.field_session_id
                        JOIN apartment a ON a.id = r.apartment_id
                        WHERE p.id = :publicationId
                          AND p.status = 'PUBLISHED'
                          AND p.hidden_at IS NULL
                          AND r.status = 'DONE'
                          AND s.deleted_at IS NULL
                          AND s.canceled_at IS NULL
                          AND s.status <> 'CANCELED'
                        """)
                .param("publicationId", publicationId)
                .query((rs, row) -> new PublicationRow(
                        rs.getLong("id"),
                        rs.getLong("report_id"),
                        rs.getInt("version"),
                        rs.getString("content_json"),
                        rs.getObject("published_at", OffsetDateTime.class),
                        rs.getLong("apartment_id"),
                        rs.getString("apartment_name"),
                        rs.getObject("visited_on", LocalDate.class)
                ))
                .optional();
    }

    /**
     * 공개본에 넣은 사본 중 지금도 내보낼 수 있는 것과 그 파일 ID. 원본·사본이 지워졌거나,
     * 사본이 READY가 아니거나, 재처리로 더 새 버전이 생겼으면 빠진다.
     */
    public List<ServablePhotoRow> findServablePhotos(List<Long> derivativeIds) {
        if (derivativeIds.isEmpty()) {
            return List.of();
        }
        return jdbc.sql("""
                        SELECT d.id, d.derivative_file_id
                        FROM file_derivative d
                        JOIN file_meta src ON src.id = d.source_file_id
                        JOIN file_meta copy ON copy.id = d.derivative_file_id
                        WHERE d.id IN (:ids)
                          AND d.status = 'READY'
                          AND src.deleted_at IS NULL
                          AND copy.deleted_at IS NULL
                          AND NOT EXISTS (
                              SELECT 1 FROM file_derivative newer
                              WHERE newer.source_file_id = d.source_file_id
                                AND newer.derivative_kind = d.derivative_kind
                                AND newer.version > d.version
                          )
                        """)
                .param("ids", derivativeIds)
                .query((rs, row) -> new ServablePhotoRow(rs.getLong("id"), rs.getLong("derivative_file_id")))
                .list();
    }

    private static Long nullableLong(Object value) {
        return value == null ? null : ((Number) value).longValue();
    }

    /** BE-010 2단계: 스터디장이 가리거나 고친 공개 문장. */
    public List<ReportPublicationTextOverride> findTextOverrides(Long reportId) {
        return jdbc.sql("""
                        SELECT field_key, action, replacement_text, source_text_sha256
                        FROM report_publication_text_override
                        WHERE report_id = :reportId
                        ORDER BY field_key
                        """)
                .param("reportId", reportId)
                .query((rs, row) -> new ReportPublicationTextOverride(
                        rs.getString("field_key"),
                        ReportPublicationTextOverride.Action.valueOf(rs.getString("action")),
                        rs.getString("replacement_text"),
                        rs.getString("source_text_sha256")
                ))
                .list();
    }

    /** 같은 필드는 덮어쓴다. */
    public void upsertTextOverride(Long reportId, ReportPublicationTextOverride override, Long updatedBy) {
        jdbc.sql("""
                        INSERT INTO report_publication_text_override
                            (report_id, field_key, action, replacement_text, source_text_sha256, updated_by)
                        VALUES (:reportId, :fieldKey, :action, :text, :sha, :updatedBy)
                        ON CONFLICT (report_id, field_key) DO UPDATE
                        SET action = EXCLUDED.action,
                            replacement_text = EXCLUDED.replacement_text,
                            source_text_sha256 = EXCLUDED.source_text_sha256,
                            updated_by = EXCLUDED.updated_by,
                            updated_at = now()
                        """)
                .param("reportId", reportId)
                .param("fieldKey", override.fieldKey())
                .param("action", override.action().name())
                .param("text", override.replacementText())
                .param("sha", override.sourceTextSha256())
                .param("updatedBy", updatedBy)
                .update();
    }

    public int deleteTextOverride(Long reportId, String fieldKey) {
        return jdbc.sql("""
                        DELETE FROM report_publication_text_override
                        WHERE report_id = :reportId AND field_key = :fieldKey
                        """)
                .param("reportId", reportId)
                .param("fieldKey", fieldKey)
                .update();
    }

    public record SourceRow(
            Long reportId,
            Long sessionId,
            ReportStatus status,
            String progressStage,
            OffsetDateTime completedAt,
            String resultJson,
            Long leaderId,
            boolean sourceValid
    ) {
    }

    public record ContributorRow(Long memberId, boolean consented) {
    }

    public record PhotoRow(
            Long fieldRecordId,
            Long authorId,
            String category,
            Long derivativeId,
            FileDerivativeStatus derivativeStatus,
            Long derivativeFileId,
            boolean approved
    ) {
    }

    public record PublicationRow(
            Long id,
            Long reportId,
            int version,
            String contentJson,
            OffsetDateTime publishedAt,
            Long apartmentId,
            String apartmentName,
            LocalDate visitedOn
    ) {
    }

    public record ServablePhotoRow(Long derivativeId, Long derivativeFileId) {
    }
}

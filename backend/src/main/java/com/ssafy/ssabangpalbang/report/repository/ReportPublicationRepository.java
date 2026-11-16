package com.ssafy.ssabangpalbang.report.repository;

import com.ssafy.ssabangpalbang.media.domain.FileDerivativeStatus;
import com.ssafy.ssabangpalbang.report.domain.ReportPublicationTextOverride;
import com.ssafy.ssabangpalbang.report.domain.ReportStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
     * 사진 한 장을 여러 체크리스트 항목에 적용하면 사진 기록이 항목 수만큼 생기지만 원본·사본은 하나다.
     * 그래서 같은 임장·작성자·원본 파일의 살아 있는 기록 중 하나라도 승인돼 있으면 그 사진의 모든 행이 approved다.
     * approvedDirectly는 그 행의 기록으로 직접 승인했는지다. 한 장으로 세려면 {@link #onePerPhoto}로 묶는다.
     */
    /** S15P31F104-289 스터디장이 정한 사진 공개 여부. 세션이 없으면 false. */
    public boolean photosPublic(Long sessionId) {
        return jdbc.sql("SELECT photos_public FROM field_session WHERE id = :sessionId")
                .param("sessionId", sessionId)
                .query(Boolean.class)
                .optional()
                .orElse(false);
    }

    /** 스터디장 ID. 스터디가 없으면 비어 있다. */
    public java.util.Optional<Long> findStudyLeaderId(Long studyId) {
        return jdbc.sql("SELECT leader_id FROM study WHERE id = :studyId")
                .param("studyId", studyId)
                .query(Long.class)
                .optional();
    }

    public void updatePhotosPublic(Long sessionId, boolean photosPublic) {
        jdbc.sql("UPDATE field_session SET photos_public = :photosPublic WHERE id = :sessionId")
                .param("photosPublic", photosPublic)
                .param("sessionId", sessionId)
                .update();
    }

    /** S15P31F104-289 리포트 생성 전 내 기록 공개 미리 동의(끄면 지운다). */
    public void updatePublicationPreConsent(Long sessionId, Long memberId, boolean consented) {
        jdbc.sql("""
                        UPDATE field_participant
                        SET publication_consented_at = CASE WHEN :consented THEN now() ELSE NULL END
                        WHERE session_id = :sessionId AND member_id = :memberId
                        """)
                .param("consented", consented)
                .param("sessionId", sessionId)
                .param("memberId", memberId)
                .update();
    }

    public boolean publicationPreConsented(Long sessionId, Long memberId) {
        return jdbc.sql("""
                        SELECT publication_consented_at IS NOT NULL FROM field_participant
                        WHERE session_id = :sessionId AND member_id = :memberId
                        """)
                .param("sessionId", sessionId)
                .param("memberId", memberId)
                .query(Boolean.class)
                .optional()
                .orElse(false);
    }

    /** 미리 받은 동의를 리포트 동의로 옮긴다. 이미 있으면 그대로 둔다. */
    public void copyPreConsents(Long reportId, Long sessionId) {
        jdbc.sql("""
                        INSERT INTO report_publication_consent (report_id, member_id)
                        SELECT :reportId, member_id FROM field_participant
                        WHERE session_id = :sessionId AND publication_consented_at IS NOT NULL
                        ON CONFLICT DO NOTHING
                        """)
                .param("reportId", reportId)
                .param("sessionId", sessionId)
                .update();
    }

    public List<PhotoRow> findSessionPhotos(Long sessionId) {
        return jdbc.sql("""
                        SELECT fr.id AS field_record_id,
                               fr.author_id,
                               fr.photo_file_id AS source_file_id,
                               ci.category,
                               d.id AS derivative_id,
                               d.status AS derivative_status,
                               d.derivative_file_id,
                               (d.id IS NOT NULL AND EXISTS (
                                   SELECT 1
                                   FROM report_publication_photo_approval pa
                                   JOIN field_record same ON same.id = pa.field_record_id
                                   WHERE pa.derivative_id = d.id
                                     AND same.session_id = fr.session_id
                                     AND same.author_id = fr.author_id
                                     AND same.photo_file_id = fr.photo_file_id
                                     AND same.deleted_at IS NULL
                               )) AS approved,
                               (d.id IS NOT NULL AND EXISTS (
                                   SELECT 1 FROM report_publication_photo_approval own
                                   WHERE own.field_record_id = fr.id AND own.derivative_id = d.id
                               )) AS approved_directly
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
                        rs.getLong("source_file_id"),
                        rs.getString("category"),
                        nullableLong(rs.getObject("derivative_id")),
                        rs.getString("derivative_status") == null
                                ? null
                                : FileDerivativeStatus.valueOf(rs.getString("derivative_status")),
                        nullableLong(rs.getObject("derivative_file_id")),
                        rs.getBoolean("approved"),
                        rs.getBoolean("approved_directly")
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

    /**
     * 그 사진 기록과, 같은 임장에서 같은 작성자가 같은 원본 사진으로 만든 다른 기록의 사본 승인을 모두 지우고
     * 지운 사본 ID를 돌려준다. 승인이 사진 단위로 보이므로 철회도 사진 단위여야 다른 기록의 승인으로 되살아나지 않는다.
     */
    public List<Long> deletePhotoApprovals(Long fieldRecordId) {
        return jdbc.sql("""
                        DELETE FROM report_publication_photo_approval
                        WHERE field_record_id = :fieldRecordId
                           OR field_record_id IN (
                               SELECT same.id
                               FROM field_record target
                               JOIN field_record same
                                 ON same.session_id = target.session_id
                                AND same.author_id = target.author_id
                                AND same.photo_file_id = target.photo_file_id
                               WHERE target.id = :fieldRecordId
                           )
                        RETURNING derivative_id
                        """)
                .param("fieldRecordId", fieldRecordId)
                .query(Long.class)
                .list()
                .stream()
                .distinct()
                .toList();
    }

    /**
     * 같은 원본 사진으로 만든 기록을 사진 한 장으로 묶는다. 사본과 승인 여부는 묶음 안에서 같다
     * ({@link #findSessionPhotos}).
     *
     * <p>대표는 직접 승인한 기록 중 기록 ID가 가장 작은 행이다. 그래야 공개본의 분류가 작성자가 승인한 기록의
     * 분류가 된다. 승인한 기록이 없으면(공개되지 않는 사진) 기록 ID가 가장 작은 행이다. 입력은 기록 ID 순서다.
     */
    public static List<PhotoRow> onePerPhoto(List<PhotoRow> rows) {
        Map<List<Long>, PhotoRow> byPhoto = new LinkedHashMap<>();
        for (PhotoRow row : rows) {
            byPhoto.merge(
                    List.of(row.authorId(), row.sourceFileId()),
                    row,
                    (chosen, next) -> !chosen.approvedDirectly() && next.approvedDirectly() ? next : chosen
            );
        }
        return List.copyOf(byPhoto.values());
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
                               CAST((fs.started_at AT TIME ZONE 'Asia/Seoul') AS DATE) AS visited_on,
                               r.generation_json ->> 'mode' AS generation_mode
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
                        rs.getObject("visited_on", LocalDate.class),
                        rs.getString("generation_mode")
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

    /**
     * BE-010 2단계: 스터디장이 가린 공개 문장. 지금은 HIDE만 읽는다(문장 고치기는 재동의 정책 결정 전까지 쓰지 않음,
     * replacement_text 열은 그때를 위해 비워 둔다).
     */
    public List<ReportPublicationTextOverride> findTextOverrides(Long reportId) {
        return jdbc.sql("""
                        SELECT field_key, source_text_sha256
                        FROM report_publication_text_override
                        WHERE report_id = :reportId
                          AND action = 'HIDE'
                        ORDER BY field_key
                        """)
                .param("reportId", reportId)
                .query((rs, row) -> new ReportPublicationTextOverride(
                        rs.getString("field_key"),
                        ReportPublicationTextOverride.Action.HIDE,
                        rs.getString("source_text_sha256")
                ))
                .list();
    }

    /** 같은 필드는 덮어쓴다. */
    public void upsertTextOverride(Long reportId, ReportPublicationTextOverride override, Long updatedBy) {
        jdbc.sql("""
                        INSERT INTO report_publication_text_override
                            (report_id, field_key, action, replacement_text, source_text_sha256, updated_by)
                        VALUES (:reportId, :fieldKey, :action, NULL, :sha, :updatedBy)
                        ON CONFLICT (report_id, field_key) DO UPDATE
                        SET action = EXCLUDED.action,
                            replacement_text = NULL,
                            source_text_sha256 = EXCLUDED.source_text_sha256,
                            updated_by = EXCLUDED.updated_by,
                            updated_at = now()
                        """)
                .param("reportId", reportId)
                .param("fieldKey", override.fieldKey())
                .param("action", override.action().name())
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
            Long sourceFileId,
            String category,
            Long derivativeId,
            FileDerivativeStatus derivativeStatus,
            Long derivativeFileId,
            boolean approved,
            boolean approvedDirectly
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
            LocalDate visitedOn,
            /** 원본 리포트의 {@code generation_json ->> 'mode'}. 옛 리포트는 null. */
            String generationMode
    ) {
    }

    public record ServablePhotoRow(Long derivativeId, Long derivativeFileId) {
    }
}

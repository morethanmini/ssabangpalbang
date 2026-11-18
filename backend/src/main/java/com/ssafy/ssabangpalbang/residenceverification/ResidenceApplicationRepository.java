package com.ssafy.ssabangpalbang.residenceverification;

import com.ssafy.ssabangpalbang.residenceverification.ResidenceApplicationTypes.DocumentType;
import com.ssafy.ssabangpalbang.residenceverification.ResidenceApplicationTypes.EndReason;
import com.ssafy.ssabangpalbang.residenceverification.ResidenceApplicationTypes.Status;
import com.ssafy.ssabangpalbang.residenceverification.ResidenceApplicationViews.AdminListItem;
import com.ssafy.ssabangpalbang.residenceverification.ResidenceApplicationViews.EventView;
import com.ssafy.ssabangpalbang.residenceverification.ResidenceApplicationViews.FileView;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** residence_application(V109) SQL. 잠금 순서는 회원, 신청, 본인확인 요청이다(identity-residence-binding 계약). */
@Repository
@RequiredArgsConstructor
public class ResidenceApplicationRepository {

    private static final String SELECT = """
            SELECT a.*, ap.name AS apartment_name, ap.address AS apartment_address, m.nickname,
                   (m.status = 'ACTIVE' AND m.deleted_at IS NULL) AS member_active
            FROM residence_application a
            JOIN apartment ap ON ap.id = a.apartment_id
            JOIN member m ON m.id = a.member_id
            """;

    private final JdbcTemplate jdbc;
    private final JdbcClient client;

    public record Row(
            UUID id, long memberId, String nickname, boolean memberActive, long apartmentId, String apartmentName,
            String apartmentAddress, DocumentType documentType, Status status, int round, UUID identityRequestId,
            Long reviewerAdminId, Boolean nameMatched, Boolean addressMatched, Boolean recentIssued,
            Boolean issuerVerified, String reasonCode, String reasonMessage, Instant supplementDueAt,
            Instant submittedAt, Instant decidedAt, Instant approvedAt, Instant validUntil, Instant endedAt,
            EndReason endReason
    ) {
    }

    /** 배지 기간 [approvedAt, until). */
    public record Interval(long memberId, Instant approvedAt, Instant until) {
    }

    public record Expiring(UUID id, long memberId, Instant validUntil) {
    }

    /** 회원 행을 잠그고 활성 회원인지 돌려준다. 없으면 empty. */
    public Optional<Boolean> lockMember(long memberId) {
        return jdbc.queryForList(
                "SELECT (status = 'ACTIVE' AND deleted_at IS NULL) FROM member WHERE id = ? FOR UPDATE",
                Boolean.class, memberId
        ).stream().findFirst();
    }

    public boolean apartmentExists(long apartmentId) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM apartment WHERE id = ?)", Boolean.class, apartmentId));
    }

    public boolean hasOpen(long memberId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM residence_application
                               WHERE member_id = ? AND status IN ('SUBMITTED', 'IN_REVIEW', 'SUPPLEMENT_REQUESTED'))
                """, Boolean.class, memberId));
    }

    public Optional<Row> find(UUID id) {
        return jdbc.query(SELECT + " WHERE a.id = ?", this::map, id).stream().findFirst();
    }

    public Optional<Row> lock(UUID id) {
        return jdbc.query(SELECT + " WHERE a.id = ? FOR UPDATE OF a", this::map, id).stream().findFirst();
    }

    public Optional<Row> lockApproved(long memberId) {
        return jdbc.query(SELECT + " WHERE a.member_id = ? AND a.status = 'APPROVED' FOR UPDATE OF a", this::map, memberId)
                .stream().findFirst();
    }

    /** 지금 유효한 배지. 만료 작업(10분 주기)이 돌기 전이라도 valid_until이 지났으면 없는 것으로 본다. */
    public Optional<Row> findApproved(long memberId, Instant now) {
        return jdbc.query(SELECT + " WHERE a.member_id = ? AND a.status = 'APPROVED' AND a.valid_until > ?", this::map,
                        memberId, Timestamp.from(now))
                .stream().findFirst();
    }

    public Optional<Row> findLatest(long memberId) {
        return jdbc.query(SELECT + " WHERE a.member_id = ? ORDER BY a.created_at DESC LIMIT 1", this::map, memberId)
                .stream().findFirst();
    }

    /**
     * 이 회원이 낼 수 있는 파일만 잠그고 센다: 본인 소유, 업로드 확인(STORED), 파기 예약 전, 다른 신청에 안 쓴 파일.
     * 잠금은 파기 작업(SKIP LOCKED)과 겹치지 않게 한다.
     */
    public int lockSubmittableFiles(long memberId, Collection<Long> fileIds, Instant now) {
        return client.sql("""
                        SELECT f.id FROM residence_evidence_file f
                        WHERE f.id IN (:fileIds) AND f.member_id = :memberId AND f.status = 'STORED'
                          AND (f.destroy_after IS NULL OR f.destroy_after > :now)
                          AND NOT EXISTS (SELECT 1 FROM residence_application_evidence e WHERE e.evidence_file_id = f.id)
                        FOR UPDATE OF f
                        """)
                .param("fileIds", fileIds)
                .param("memberId", memberId)
                .param("now", ts(now))
                .query(Long.class)
                .list()
                .size();
    }

    public void insert(UUID id, long memberId, long apartmentId, DocumentType documentType, UUID identityRequestId,
                       Instant now) {
        jdbc.update("""
                INSERT INTO residence_application (id, member_id, apartment_id, document_type, status, round,
                                                   identity_request_id, submitted_at, created_at, updated_at)
                VALUES (?, ?, ?, ?, 'SUBMITTED', 1, ?, ?, ?, ?)
                """, id, memberId, apartmentId, documentType.name(), identityRequestId, ts(now), ts(now), ts(now));
    }

    public void link(UUID id, Collection<Long> fileIds, int round) {
        for (Long fileId : fileIds) {
            jdbc.update(
                    "INSERT INTO residence_application_evidence (evidence_file_id, application_id, round) VALUES (?, ?, ?)",
                    fileId, id, round);
        }
    }

    public List<Long> fileIds(UUID id) {
        return jdbc.queryForList(
                "SELECT evidence_file_id FROM residence_application_evidence WHERE application_id = ? ORDER BY evidence_file_id",
                Long.class, id);
    }

    public List<FileView> files(UUID id, Instant now) {
        return jdbc.query("""
                SELECT e.evidence_file_id, e.round,
                       (f.status = 'STORED' AND (f.destroy_after IS NULL OR f.destroy_after > ?)) AS viewable
                FROM residence_application_evidence e JOIN residence_evidence_file f ON f.id = e.evidence_file_id
                WHERE e.application_id = ? ORDER BY e.round, e.evidence_file_id
                """, (rs, n) -> new FileView(rs.getLong(1), rs.getInt(2), rs.getBoolean(3)), ts(now), id);
    }

    public void event(UUID id, String action, Long adminId, String reasonCode, Instant now) {
        jdbc.update("""
                INSERT INTO residence_application_event (application_id, action, admin_id, reason_code, created_at)
                VALUES (?, ?, ?, ?, ?)
                """, id, action, adminId, reasonCode, ts(now));
    }

    public List<EventView> events(UUID id) {
        return jdbc.query("""
                SELECT action, admin_id, reason_code, created_at FROM residence_application_event
                WHERE application_id = ? ORDER BY id
                """, (rs, n) -> new EventView(rs.getString(1), (Long) rs.getObject(2), rs.getString(3),
                rs.getTimestamp(4).toInstant()), id);
    }

    /** 이 신청에 본인확인 결과가 소비돼 있는지. DB 복원 뒤에는 없을 수 있다(계약: 누락을 성공으로 보지 않는다). */
    public boolean identityClaimed(UUID id) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM identity_verification_request WHERE application_id = ? AND status = 'CLAIMED')
                """, Boolean.class, id));
    }

    public void startReview(UUID id, long adminId, Instant now) {
        jdbc.update("""
                UPDATE residence_application SET status = 'IN_REVIEW', reviewer_admin_id = ?, updated_at = ? WHERE id = ?
                """, adminId, ts(now), id);
    }

    public void requestSupplement(UUID id, long adminId, String reasonCode, String message, Instant dueAt, Instant now) {
        jdbc.update("""
                UPDATE residence_application
                SET status = 'SUPPLEMENT_REQUESTED', reviewer_admin_id = ?, reason_code = ?, reason_message = ?,
                    supplement_due_at = ?, updated_at = ?
                WHERE id = ?
                """, adminId, reasonCode, message, ts(dueAt), ts(now), id);
    }

    public void resubmit(UUID id, int round, UUID identityRequestId, Instant now) {
        jdbc.update("""
                UPDATE residence_application
                SET status = 'SUBMITTED', round = ?, identity_request_id = ?, reason_code = NULL, reason_message = NULL,
                    supplement_due_at = NULL, submitted_at = ?, updated_at = ?
                WHERE id = ?
                """, round, identityRequestId, ts(now), ts(now), id);
    }

    public void approve(UUID id, long adminId, Instant validUntil, Instant now) {
        jdbc.update("""
                UPDATE residence_application
                SET status = 'APPROVED', reviewer_admin_id = ?, name_matched = TRUE, address_matched = TRUE,
                    recent_issued = TRUE, issuer_verified = TRUE, reason_code = NULL, reason_message = NULL,
                    decided_at = ?, approved_at = ?, valid_until = ?, updated_at = ?
                WHERE id = ?
                """, adminId, ts(now), ts(now), ts(validUntil), ts(now), id);
    }

    public void reject(UUID id, long adminId, String reasonCode, String message, Boolean nameMatched,
                       Boolean addressMatched, Boolean recentIssued, Boolean issuerVerified, Instant now) {
        jdbc.update("""
                UPDATE residence_application
                SET status = 'REJECTED', reviewer_admin_id = ?, reason_code = ?, reason_message = ?, name_matched = ?,
                    address_matched = ?, recent_issued = ?, issuer_verified = ?, decided_at = ?, updated_at = ?
                WHERE id = ?
                """, adminId, reasonCode, message, nameMatched, addressMatched, recentIssued, issuerVerified,
                ts(now), ts(now), id);
    }

    public void cancel(UUID id, Instant now) {
        jdbc.update("""
                UPDATE residence_application SET status = 'CANCELED', supplement_due_at = NULL, updated_at = ? WHERE id = ?
                """, ts(now), id);
    }

    /** 이미 끝난 인증(만료·이사)을 심사자가 회수하면 끝난 시각은 그대로 둔다. */
    public void revoke(UUID id, EndReason endReason, String reasonCode, String message, Instant now) {
        jdbc.update("""
                UPDATE residence_application
                SET status = 'REVOKED', ended_at = COALESCE(ended_at, LEAST(?, valid_until)), end_reason = ?, reason_code = ?,
                    reason_message = ?, updated_at = ?
                WHERE id = ?
                """, ts(now), endReason.name(), reasonCode, message, ts(now), id);
    }

    public long count(Collection<Status> statuses) {
        return client.sql("SELECT count(*) FROM residence_application WHERE status IN (:statuses)")
                .param("statuses", names(statuses))
                .query(Long.class)
                .single();
    }

    /** 심사 대기열. 오래 기다린 신청부터. */
    public List<AdminListItem> page(Collection<Status> statuses, long offset, int size) {
        return client.sql(SELECT + " WHERE a.status IN (:statuses) ORDER BY a.submitted_at, a.id OFFSET :offset LIMIT :size")
                .param("statuses", names(statuses))
                .param("offset", offset)
                .param("size", size)
                .query((rs, n) -> {
                    Row row = map(rs, n);
                    return new AdminListItem(row.id(), row.memberId(), row.nickname(), row.apartmentId(),
                            row.apartmentName(), row.documentType(), row.status(), row.round(), row.submittedAt(),
                            row.reviewerAdminId());
                })
                .list();
    }

    /**
     * 리뷰 작성자들의 이 단지 거주 인증 기간. 활성 회원만(탈퇴 유예 중이면 내린다, PM-010 "탈퇴·회수 시 즉시 내림"),
     * 심사자 회수(ADMIN_REVOKED)는 기간 전체를 없앤다.
     */
    public List<Interval> intervals(long apartmentId, Collection<Long> memberIds) {
        if (memberIds.isEmpty()) {
            return List.of();
        }
        return client.sql("""
                        SELECT a.member_id, a.approved_at, COALESCE(a.ended_at, a.valid_until)
                        FROM residence_application a JOIN member m ON m.id = a.member_id
                        WHERE a.apartment_id = :apartmentId AND a.member_id IN (:memberIds) AND a.approved_at IS NOT NULL
                          AND (a.end_reason IS NULL OR a.end_reason <> 'ADMIN_REVOKED')
                          AND m.status = 'ACTIVE' AND m.deleted_at IS NULL
                        """)
                .param("apartmentId", apartmentId)
                .param("memberIds", memberIds)
                .query((rs, n) -> new Interval(rs.getLong(1), rs.getTimestamp(2).toInstant(),
                        rs.getTimestamp(3).toInstant()))
                .list();
    }

    /** 유효 기간이 지난 배지를 EXPIRED로 바꾸고 이력을 남긴다. 끝난 시각은 valid_until이다. */
    public int expireDue(Instant now) {
        List<UUID> ids = jdbc.queryForList("""
                UPDATE residence_application
                SET status = 'EXPIRED', ended_at = valid_until, end_reason = 'EXPIRED', updated_at = ?
                WHERE status = 'APPROVED' AND valid_until <= ?
                RETURNING id
                """, UUID.class, ts(now), ts(now));
        ids.forEach(id -> event(id, "EXPIRED", null, null, now));
        return ids.size();
    }

    public List<Expiring> expiringBetween(Instant from, Instant until) {
        return jdbc.query("""
                SELECT id, member_id, valid_until FROM residence_application
                WHERE status = 'APPROVED' AND valid_until > ? AND valid_until <= ?
                """, (rs, n) -> new Expiring(rs.getObject(1, UUID.class), rs.getLong(2), rs.getTimestamp(3).toInstant()),
                ts(from), ts(until));
    }

    public List<UUID> supplementOverdue(Instant now, int limit) {
        return jdbc.queryForList("""
                SELECT id FROM residence_application
                WHERE status = 'SUPPLEMENT_REQUESTED' AND supplement_due_at <= ? ORDER BY supplement_due_at LIMIT ?
                """, UUID.class, ts(now), limit);
    }

    /**
     * 업로드 확인만 하고 어느 신청에도 연결되지 않은 원본을 파기 예약한다(제출 실패·포기). 업로드 방치와 같은 기한을 쓴다.
     * 실제 삭제는 INF-007 파기 작업이 한다.
     */
    public int scheduleUnlinkedFiles(Instant uploadExpiredBefore, Instant now) {
        return jdbc.update("""
                UPDATE residence_evidence_file f
                SET destroy_after = ?, destroy_reason = 'UPLOAD_ABANDONED', updated_at = ?
                WHERE f.status = 'STORED' AND f.destroy_after IS NULL AND f.upload_expires_at <= ?
                  AND NOT EXISTS (SELECT 1 FROM residence_application_evidence e WHERE e.evidence_file_id = f.id)
                """, ts(now), ts(now), ts(uploadExpiredBefore));
    }

    private Row map(ResultSet rs, int n) throws SQLException {
        String endReason = rs.getString("end_reason");
        return new Row(
                rs.getObject("id", UUID.class),
                rs.getLong("member_id"),
                rs.getString("nickname"),
                rs.getBoolean("member_active"),
                rs.getLong("apartment_id"),
                rs.getString("apartment_name"),
                rs.getString("apartment_address"),
                DocumentType.valueOf(rs.getString("document_type")),
                Status.valueOf(rs.getString("status")),
                rs.getInt("round"),
                rs.getObject("identity_request_id", UUID.class),
                (Long) rs.getObject("reviewer_admin_id"),
                (Boolean) rs.getObject("name_matched"),
                (Boolean) rs.getObject("address_matched"),
                (Boolean) rs.getObject("recent_issued"),
                (Boolean) rs.getObject("issuer_verified"),
                rs.getString("reason_code"),
                rs.getString("reason_message"),
                instant(rs, "supplement_due_at"),
                instant(rs, "submitted_at"),
                instant(rs, "decided_at"),
                instant(rs, "approved_at"),
                instant(rs, "valid_until"),
                instant(rs, "ended_at"),
                endReason == null ? null : EndReason.valueOf(endReason)
        );
    }

    private static List<String> names(Collection<Status> statuses) {
        return statuses.stream().map(Status::name).toList();
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp value = rs.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }

    private static Timestamp ts(Instant value) {
        return value == null ? null : Timestamp.from(value);
    }
}

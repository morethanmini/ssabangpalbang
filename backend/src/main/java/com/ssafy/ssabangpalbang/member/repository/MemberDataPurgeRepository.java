package com.ssafy.ssabangpalbang.member.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

/**
 * 탈퇴 유예가 끝난 회원의 core 단계 개인 데이터를 정리한다.
 *
 * <p>게시글·댓글·채팅·보낸 쪽지·내가 쓴 스터디원 평가·아파트 리뷰는 남는다. 게시글·댓글·아파트 리뷰는 작성자가
 * "탈퇴한 회원"으로, 채팅·보낸 쪽지는 익명화된 닉네임(탈퇴회원#…)으로 보인다.
 * 회원이 탈퇴할 때 함께 삭제를 고른 경우에만 {@link #softDeleteContents}로 지운다.
 * 이미 만든 임장 리포트와 스터디장이 쓴 스터디 제목·소개·공지·일정은 스터디의 공동 기록이라 남긴다.
 * 이 범위를 바꾸면 docs/API.md "회원 탈퇴" 처리 기준과 {@code AccountDeletionPageController} 안내를 함께 고친다.
 *
 * <p>저장소의 사진·음성 원본은 여기서 {@code expires_at}만 지금으로 당겨 두고,
 * 트랜잭션이 끝난 뒤 {@link #findFilesToErase}로 골라 미디어 게이트웨이에서 지운다.
 */
@Repository
@RequiredArgsConstructor
public class MemberDataPurgeRepository {

    public static final String PURGED_POST_TITLE = "삭제된 글";
    public static final String PURGED_POST_CONTENT = "탈퇴한 회원이 삭제한 글입니다.";

    private final JdbcTemplate jdbcTemplate;

    public void deletePersonalData(Long memberId, Instant purgedAt) {
        // BE-074: remove encrypted verified names and member-bound requests at the existing account purge point.
        // Reviewer access evidence has no member FK/name and retains its independent one-year lifecycle.
        jdbcTemplate.update("DELETE FROM identity_verification_request WHERE member_id = ?", memberId);
        // BE-075: 거주 인증 심사 결과·이력은 탈퇴 시 파기(PM-010). 증빙 파일 연결·이력은 FK CASCADE로 같이 지워진다.
        jdbcTemplate.update("DELETE FROM residence_application WHERE member_id = ?", memberId);
        jdbcTemplate.update("DELETE FROM business_performance_event WHERE member_id = ?", memberId);
        jdbcTemplate.update("DELETE FROM business_metric_viewer WHERE member_id = ?", memberId);
        jdbcTemplate.update("UPDATE business_metric_grant_audit SET member_id = NULL WHERE member_id = ?", memberId);
        jdbcTemplate.update("DELETE FROM service_metric_event WHERE member_id = ?", memberId);
        jdbcTemplate.update("DELETE FROM service_metric_consent WHERE member_id = ?", memberId);
        // BE-040: contact originals are erased; minimal consent/delivery evidence follows its approved snapshot period.
        jdbcTemplate.update("""
            UPDATE bm_inquiry SET contact_ciphertext=NULL,
              lifecycle=CASE WHEN lifecycle='ACTIVE' THEN 'WITHDRAWN' ELSE lifecycle END,
              deletion_follow_up=CASE WHEN delivery_status='DELIVERED' AND deletion_follow_up='NONE' THEN 'REQUIRED' ELSE deletion_follow_up END,
              finalized_at=COALESCE(finalized_at,?),evidence_expires_at=COALESCE(evidence_expires_at,CAST(? AS TIMESTAMPTZ)+evidence_retention_days*INTERVAL '1 day'),
              row_version=row_version+1,updated_at=? WHERE member_id=?
            """,java.sql.Timestamp.from(purgedAt),java.sql.Timestamp.from(purgedAt),java.sql.Timestamp.from(purgedAt),memberId);
        jdbcTemplate.update(
                "DELETE FROM social_account WHERE member_id = ?",
                memberId
        );
        jdbcTemplate.update(
                "DELETE FROM member_preference WHERE member_id = ?",
                memberId
        );
        jdbcTemplate.update(
                "DELETE FROM apartment_favorite WHERE member_id = ?",
                memberId
        );
        jdbcTemplate.update(
                "DELETE FROM report_favorite WHERE member_id = ?",
                memberId
        );
        jdbcTemplate.update(
                "DELETE FROM report_rating WHERE member_id = ?",
                memberId
        );
        jdbcTemplate.update(
                "DELETE FROM follow WHERE follower_id = ? OR following_id = ?",
                memberId,
                memberId
        );
        jdbcTemplate.update(
                "DELETE FROM member_block WHERE blocker_id = ? OR blocked_id = ?",
                memberId,
                memberId
        );
        jdbcTemplate.update(
                "DELETE FROM ugc_rules_agreement WHERE member_id = ?",
                memberId
        );
        jdbcTemplate.update(
                "DELETE FROM notification WHERE recipient_id = ?",
                memberId
        );
        // 다른 회원이 받은 팔로우·스터디 신청 알림은 본문에 보낸 사람의 당시 닉네임이 들어 있다.
        // actor_id 조회는 idx_notification_actor_id(V87)를 탄다.
        jdbcTemplate.update(
                """
                        DELETE FROM notification
                        WHERE actor_id = ?
                          AND type IN ('MEMBER_FOLLOWED', 'STUDY_APPLICATION_SUBMITTED')
                        """,
                memberId
        );
        // 신청 행과 상태는 스터디 이력이라 남기고, 본인이 쓴 소개글만 지운다.
        jdbcTemplate.update(
                "UPDATE study_application SET intro = NULL WHERE applicant_id = ? AND intro IS NOT NULL",
                memberId
        );
        jdbcTemplate.update(
                "DELETE FROM fcm_token WHERE member_id = ?",
                memberId
        );
        // PM-009 보존·탈퇴: 회원을 파기할 때 제재 기록도 함께 지운다(BE-022 member_sanction).
        jdbcTemplate.update("DELETE FROM member_sanction WHERE member_id = ?", memberId);
        // 신고 기록은 보존 기간 동안 남기고 신고자 연결만 끊는다(PM-010).
        jdbcTemplate.update(
                "UPDATE content_report SET reporter_id = NULL WHERE reporter_id = ?",
                memberId
        );
        jdbcTemplate.update(
                """
                        DELETE FROM chatbot_message
                        WHERE conversation_id IN (
                            SELECT id FROM chatbot_conversation WHERE member_id = ?
                        )
                        """,
                memberId
        );
        jdbcTemplate.update(
                "DELETE FROM chatbot_conversation WHERE member_id = ?",
                memberId
        );
        // 임장 시작 멱등 이력의 fingerprint는 시작 위치 좌표로 만든 해시다.
        jdbcTemplate.update(
                "DELETE FROM field_visit_start_request WHERE member_id = ?",
                memberId
        );
        // BE-032: 위치 동의 이력은 지운다. 위치정보 이용 기록 원장(location_usage_ledger)은 건드리지 않고
        // 보존 기간이 지나면 원장 파기 작업이 지운다(Q2=A, 기간은 미정 Q9).
        jdbcTemplate.update(
                "DELETE FROM location_consent_event WHERE member_id = ?",
                memberId
        );
        jdbcTemplate.update(
                "DELETE FROM member_review WHERE reviewee_id = ?",
                memberId
        );
        // 현장 기록은 리포트 근거·STT·사진 작업이 참조해 행을 지울 수 없다. 내용만 비운다.
        jdbcTemplate.update(
                """
                        DELETE FROM field_record_transcript_segment
                        WHERE field_record_id IN (
                            SELECT id FROM field_record WHERE author_id = ?
                        )
                        """,
                memberId
        );
        Timestamp now = Timestamp.from(purgedAt);
        jdbcTemplate.update(
                """
                        UPDATE field_record
                        SET text_content = NULL,
                            deleted_at = COALESCE(deleted_at, ?),
                            updated_at = ?
                        WHERE author_id = ?
                        """,
                now,
                now,
                memberId
        );
        jdbcTemplate.update(
                "UPDATE file_meta SET original_name = NULL WHERE owner_id = ?",
                memberId
        );
        // AI-019 팔방이 음성: 문장에 내 임장 통계·항목 제목이 들어 있다. 같은 문장을 쓰던 다른 회원은 다시 요청하면 새로 만든다.
        jdbcTemplate.update("DELETE FROM tts_job WHERE owner_id = ?", memberId);
        markFilesForErasure(memberId, now, "'FIELD_PHOTO', 'STT_AUDIO', 'TTS_AUDIO'");
        markResidenceEvidenceForDestruction(memberId, now);
    }

    /**
     * 거주 증빙 원본(INF-007/221)은 파기 시각만 {@code min(기존, 지금)}으로 당긴다. 저장소 삭제는
     * ResidenceEvidenceDestructionService가 한다. 더 이른 파기 예약이 이미 있으면 그 시각·사유를 둔다.
     */
    private void markResidenceEvidenceForDestruction(Long memberId, Timestamp now) {
        jdbcTemplate.update(
                """
                        UPDATE residence_evidence_file
                        SET destroy_reason = CASE
                                WHEN destroy_after IS NULL OR destroy_after > ? THEN 'MEMBER_PURGED'
                                ELSE destroy_reason
                            END,
                            destroy_after = LEAST(COALESCE(destroy_after, ?), ?),
                            updated_at = ?
                        WHERE member_id = ?
                          AND destroyed_at IS NULL
                        """,
                now,
                now,
                now,
                now,
                memberId
        );
    }

    /**
     * 자동 리포트 게시글은 회원이 삭제할 수 없는 공용 리포트라 남긴다.
     *
     * <p>게시글·댓글·아파트 리뷰는 삭제 표시와 함께 본문도 비운다(게시글은 제약 때문에 제목·본문을 고정 문구로 바꾼다).
     * 이미 지운 글도 본문이 DB에 남아 있으므로 같이 비운다. 신고 대응에 필요한 내용은 {@code content_report.snapshot}이 따로 보관한다.
     */
    public void softDeleteContents(Long memberId, Instant deletedAt) {
        Timestamp timestamp = Timestamp.from(deletedAt);
        // post.title·content는 ck_post_title_not_blank·ck_post_content_length(V6)로 비울 수 없어
        // 원문 대신 고정 문구를 넣는다.
        jdbcTemplate.update(
                """
                        UPDATE post
                        SET title = ?,
                            content = ?,
                            deleted_at = COALESCE(deleted_at, ?),
                            updated_at = ?
                        WHERE author_id = ?
                          AND is_auto_report = FALSE
                          AND (deleted_at IS NULL OR title <> ? OR content <> ?)
                        """,
                PURGED_POST_TITLE,
                PURGED_POST_CONTENT,
                timestamp,
                timestamp,
                memberId,
                PURGED_POST_TITLE,
                PURGED_POST_CONTENT
        );
        // post_comment.content는 NOT NULL이라 빈 문자열로 비운다.
        jdbcTemplate.update(
                """
                        UPDATE post_comment
                        SET content = '',
                            deleted_at = COALESCE(deleted_at, ?),
                            updated_at = ?
                        WHERE author_id = ?
                          AND (deleted_at IS NULL OR content <> '')
                        """,
                timestamp,
                timestamp,
                memberId
        );
        // 쪽지는 알림 행이 곧 본문이다. 글 삭제를 고르지 않았으면 남기고 발신자만 익명 닉네임으로 보인다.
        jdbcTemplate.update(
                "DELETE FROM notification WHERE actor_id = ? AND type = 'MESSAGE'",
                memberId
        );
        jdbcTemplate.update(
                """
                        UPDATE chat_message
                        SET content = NULL,
                            deleted_at = COALESCE(deleted_at, ?)
                        WHERE sender_id = ?
                        """,
                timestamp,
                memberId
        );
        jdbcTemplate.update(
                "DELETE FROM member_review WHERE reviewer_id = ?",
                memberId
        );
        jdbcTemplate.update(
                """
                        UPDATE apartment_review
                        SET content = NULL,
                            deleted_reason = CASE
                                WHEN status = 'DELETED' THEN deleted_reason
                                ELSE 'WITHDRAWAL'
                            END,
                            status = 'DELETED',
                            updated_at = ?
                        WHERE member_id = ?
                          AND (status <> 'DELETED' OR content IS NOT NULL)
                        """,
                timestamp,
                memberId
        );
        markFilesForErasure(memberId, timestamp, "'CHAT_IMAGE', 'POST_ATTACHMENT'");
    }

    /**
     * 파기가 끝난 회원의 지울 파일(저장소 원본이 남은 것)을 고른다. 게이트웨이 삭제가 실패하면
     * 그대로 남아 다음 실행에서 다시 고른다.
     */
    public List<FileToErase> findFilesToErase(Instant now, int limit) {
        return jdbcTemplate.query(
                """
                        SELECT f.id, f.owner_id
                        FROM file_meta f
                        WHERE f.expires_at <= ?
                          AND f.deleted_at IS NULL
                          AND f.upload_status = 'COMPLETED'
                          AND EXISTS (
                              SELECT 1
                              FROM member_withdrawal w
                              WHERE w.member_id = f.owner_id
                                AND w.status = 'COMPLETED'
                          )
                        -- 비식별 사본을 원본보다 먼저 지운다. 원본을 먼저 지우면 retireForDeletedSource가
                        -- 사본을 DB에서만 삭제 표시해 저장소 객체가 남는다.
                        ORDER BY EXISTS (
                                     SELECT 1 FROM file_derivative d WHERE d.derivative_file_id = f.id
                                 ) DESC,
                                 f.id
                        LIMIT ?
                        """,
                (rs, rowNum) -> new FileToErase(rs.getLong("id"), rs.getLong("owner_id")),
                Timestamp.from(now),
                limit
        );
    }

    private void markFilesForErasure(Long memberId, Timestamp now, String fileUsages) {
        jdbcTemplate.update(
                """
                        UPDATE file_meta
                        SET expires_at = ?
                        WHERE owner_id = ?
                          AND deleted_at IS NULL
                          AND file_usage IN (%s)
                        """.formatted(fileUsages),
                now,
                memberId
        );
    }

    public record FileToErase(Long fileId, Long ownerId) {
    }
}

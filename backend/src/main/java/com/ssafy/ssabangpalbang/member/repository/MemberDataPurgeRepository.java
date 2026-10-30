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
 * <p>게시글·댓글·채팅·쪽지·내가 쓴 스터디원 평가·아파트 리뷰는 작성자 표시만 "탈퇴한 회원"으로 바뀌고 남는다.
 * 회원이 탈퇴할 때 함께 삭제를 고른 경우에만 {@link #softDeleteContents}로 지운다.
 * 이미 만든 임장 리포트는 스터디의 공동 결과물이라 남긴다.
 *
 * <p>저장소의 사진·음성 원본은 여기서 {@code expires_at}만 지금으로 당겨 두고,
 * 트랜잭션이 끝난 뒤 {@link #findFilesToErase}로 골라 미디어 게이트웨이에서 지운다.
 */
@Repository
@RequiredArgsConstructor
public class MemberDataPurgeRepository {

    private final JdbcTemplate jdbcTemplate;

    public void deletePersonalData(Long memberId, Instant purgedAt) {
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
        // ponytail: actor_id 인덱스가 없어 회원당 한 번 전체를 훑는다. 알림이 많이 쌓이면 idx_notification_actor_id
        jdbcTemplate.update(
                """
                        DELETE FROM notification
                        WHERE actor_id = ?
                          AND type IN ('MEMBER_FOLLOWED', 'STUDY_APPLICATION_SUBMITTED')
                        """,
                memberId
        );
        jdbcTemplate.update(
                "DELETE FROM fcm_token WHERE member_id = ?",
                memberId
        );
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
        markFilesForErasure(memberId, now, "'FIELD_PHOTO', 'STT_AUDIO'");
    }

    /**
     * 자동 리포트 게시글은 회원이 삭제할 수 없는 공용 리포트라 남긴다.
     */
    public void softDeleteContents(Long memberId, Instant deletedAt) {
        Timestamp timestamp = Timestamp.from(deletedAt);
        jdbcTemplate.update(
                """
                        UPDATE post
                        SET deleted_at = ?,
                            updated_at = ?
                        WHERE author_id = ?
                          AND is_auto_report = FALSE
                          AND deleted_at IS NULL
                        """,
                timestamp,
                timestamp,
                memberId
        );
        jdbcTemplate.update(
                """
                        UPDATE post_comment
                        SET deleted_at = ?,
                            updated_at = ?
                        WHERE author_id = ?
                          AND deleted_at IS NULL
                        """,
                timestamp,
                timestamp,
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
        // 쪽지는 받은 회원의 알림으로만 저장된다.
        jdbcTemplate.update(
                "DELETE FROM notification WHERE actor_id = ? AND type = 'MESSAGE'",
                memberId
        );
        jdbcTemplate.update(
                "DELETE FROM member_review WHERE reviewer_id = ?",
                memberId
        );
        jdbcTemplate.update(
                """
                        UPDATE apartment_review
                        SET status = 'DELETED',
                            deleted_reason = 'WITHDRAWAL',
                            updated_at = ?
                        WHERE member_id = ?
                          AND status <> 'DELETED'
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

package com.ssafy.ssabangpalbang.member.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;

/**
 * 탈퇴 유예가 끝난 회원의 core 단계 개인 데이터를 정리한다.
 *
 * <p>게시글·댓글은 작성자 표시만 "탈퇴한 회원"으로 바뀌고 남는다. 회원이 탈퇴할 때
 * 함께 삭제를 고른 경우에만 {@link #softDeleteContents}로 지운다. 채팅·챗봇·사진·음성
 * 같은 GPS/후속 단계 데이터는 아직 다루지 않는다.
 */
@Repository
@RequiredArgsConstructor
public class MemberDataPurgeRepository {

    private final JdbcTemplate jdbcTemplate;

    public void deletePersonalData(Long memberId) {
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
                "DELETE FROM notification WHERE recipient_id = ?",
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
    }
}

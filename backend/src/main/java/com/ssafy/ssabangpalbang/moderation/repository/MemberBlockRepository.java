package com.ssafy.ssabangpalbang.moderation.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;

@Repository
@RequiredArgsConstructor
public class MemberBlockRepository {

    private static final RowMapper<BlockedMemberRow> ROW_MAPPER = (rs, rowNum) -> new BlockedMemberRow(
            rs.getLong("block_id"),
            rs.getLong("member_id"),
            rs.getString("nickname"),
            rs.getString("profile_image_url"),
            rs.getString("selected_character_id"),
            rs.getTimestamp("created_at").toInstant()
    );

    private final JdbcClient jdbc;

    /** 이미 차단한 회원이면 아무것도 넣지 않고 false다. 동시 요청도 유니크 제약이 하나만 남긴다. */
    public boolean insertIfAbsent(Long blockerId, Long blockedId) {
        return jdbc.sql("""
                        INSERT INTO member_block (blocker_id, blocked_id)
                        VALUES (:blockerId, :blockedId)
                        ON CONFLICT (blocker_id, blocked_id) DO NOTHING
                        """)
                .param("blockerId", blockerId)
                .param("blockedId", blockedId)
                .update() > 0;
    }

    public boolean delete(Long blockerId, Long blockedId) {
        return jdbc.sql("DELETE FROM member_block WHERE blocker_id = :blockerId AND blocked_id = :blockedId")
                .param("blockerId", blockerId)
                .param("blockedId", blockedId)
                .update() > 0;
    }

    public boolean exists(Long blockerId, Long blockedId) {
        return jdbc.sql("""
                        SELECT EXISTS (
                            SELECT 1 FROM member_block
                            WHERE blocker_id = :blockerId AND blocked_id = :blockedId
                        )
                        """)
                .param("blockerId", blockerId)
                .param("blockedId", blockedId)
                .query(Boolean.class)
                .single();
    }

    /** 둘 중 한쪽이라도 차단했는지. 1:1 소통(팔로우·쪽지)은 양쪽 모두 막는다. */
    public boolean existsEither(Long memberId, Long otherId) {
        return exists(memberId, otherId) || exists(otherId, memberId);
    }

    /** 내가 차단한 회원 ID. 콘텐츠 목록에서 작성자를 거를 때 쓴다. */
    public List<Long> findBlockedIds(Long blockerId) {
        return jdbc.sql("SELECT blocked_id FROM member_block WHERE blocker_id = :blockerId")
                .param("blockerId", blockerId)
                .query(Long.class)
                .list();
    }

    /** 최근 차단 순. 탈퇴 유예 중인 회원은 팔로잉 목록처럼 빼고, 계정을 복구하면 다시 보인다. */
    public List<BlockedMemberRow> findPage(Long blockerId, Long cursor, int limit) {
        return jdbc.sql("""
                        SELECT b.id AS block_id, m.id AS member_id, m.nickname,
                               m.profile_image_url, m.selected_character_id, b.created_at
                        FROM member_block b
                        JOIN member m ON m.id = b.blocked_id
                        WHERE b.blocker_id = :blockerId
                          AND m.status = 'ACTIVE'
                          AND m.deleted_at IS NULL
                          AND b.id < :cursor
                        ORDER BY b.id DESC
                        LIMIT :limit
                        """)
                .param("blockerId", blockerId)
                .param("cursor", cursor == null ? Long.MAX_VALUE : cursor)
                .param("limit", limit)
                .query(ROW_MAPPER)
                .list();
    }

    public record BlockedMemberRow(
            Long blockId,
            Long memberId,
            String nickname,
            String profileImageUrl,
            String selectedCharacterId,
            Instant blockedAt
    ) {
    }
}

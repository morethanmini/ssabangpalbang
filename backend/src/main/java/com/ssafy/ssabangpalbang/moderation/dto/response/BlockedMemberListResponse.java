package com.ssafy.ssabangpalbang.moderation.dto.response;

import com.ssafy.ssabangpalbang.moderation.repository.MemberBlockRepository.BlockedMemberRow;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;

public record BlockedMemberListResponse(
        List<BlockedMember> content,
        Long nextCursor,
        boolean hasNext
) {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    /** rows는 size + 1개까지 읽은 결과다. 남는 1개로 다음 페이지 여부를 판단한다. */
    public static BlockedMemberListResponse of(List<BlockedMemberRow> rows, int size) {
        boolean hasNext = rows.size() > size;
        List<BlockedMemberRow> page = hasNext ? rows.subList(0, size) : rows;
        return new BlockedMemberListResponse(
                page.stream().map(BlockedMember::from).toList(),
                hasNext ? page.get(page.size() - 1).blockId() : null,
                hasNext
        );
    }

    public record BlockedMember(
            Long memberId,
            String nickname,
            String profileImageUrl,
            String selectedCharacterId,
            OffsetDateTime blockedAt
    ) {

        static BlockedMember from(BlockedMemberRow row) {
            return new BlockedMember(
                    row.memberId(),
                    row.nickname(),
                    row.profileImageUrl(),
                    row.selectedCharacterId(),
                    row.blockedAt().atZone(SEOUL).toOffsetDateTime()
            );
        }
    }
}

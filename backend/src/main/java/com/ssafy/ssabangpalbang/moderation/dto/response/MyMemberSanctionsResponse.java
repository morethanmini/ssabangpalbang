package com.ssafy.ssabangpalbang.moderation.dto.response;

import com.ssafy.ssabangpalbang.moderation.domain.ContentReportReason;
import com.ssafy.ssabangpalbang.moderation.domain.MemberSanctionType;
import com.ssafy.ssabangpalbang.moderation.repository.MemberSanctionRepository.Row;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.List;

@Schema(description = "내 제재 조회(BE-025). 내부 메모·처리 관리자는 담지 않는다")
public record MyMemberSanctionsResponse(
        @Schema(description = "지금 소통 제한 중이면 연장까지 포함한 마지막 종료 시각(UTC), 아니면 null")
        Instant restrictedUntil,
        @Schema(description = "최근 시작 순")
        List<Item> sanctions
) {

    public record Item(
            Long sanctionId,
            MemberSanctionType type,
            ContentReportReason reasonCode,
            String publicReason,
            Instant startsAt,
            @Schema(description = "경고는 null") Instant endsAt,
            @Schema(description = "지금 효력이 있는 소통 제한인지. 경고는 false") boolean active,
            @Schema(description = "조기 해제 시각(BE-026), 없으면 null") Instant releasedAt
    ) {

        public static Item from(Row row, boolean active) {
            return new Item(
                    row.id(),
                    row.type(),
                    row.reasonCode(),
                    row.publicReason(),
                    row.startsAt(),
                    row.endsAt(),
                    active,
                    row.releasedAt()
            );
        }
    }
}

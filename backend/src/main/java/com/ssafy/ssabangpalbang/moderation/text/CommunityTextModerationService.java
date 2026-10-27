package com.ssafy.ssabangpalbang.moderation.text;

import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.moderation.domain.ContentReportTargetType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * BE-028 커뮤니티 글 저장 전 점검과 운영자 검토 접수.
 *
 * <p>호출 순서: 저장 전 {@link #rejectIfBlocked}, 저장 뒤(같은 트랜잭션) {@link #reportIfNeeded}.
 * 로그에는 사유 코드만 남기고 원문은 남기지 않는다.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CommunityTextModerationService {

    private final CommunityTextModerator moderator;
    private final AutoModerationReportRepository autoReportRepository;

    public TextModerationResult inspect(String... texts) {
        return moderator.inspect(texts);
    }

    /** 막아야 하는 글이면 사유를 담아 400으로 거부한다. 사용자는 고쳐서 다시 올릴 수 있다. */
    public void rejectIfBlocked(TextModerationResult result) {
        if (!result.blocked()) {
            return;
        }
        List<TextModerationReason> reasons = sorted(result.blockingReasons());
        log.info("[moderation] 저장 거부 · reasons={}", reasons);
        String labels = reasons.stream().map(TextModerationReason::label).collect(Collectors.joining(", "));
        throw new BusinessException(
                ErrorCode.CONTENT_MODERATION_BLOCKED,
                "올릴 수 없는 내용이 있어요(" + labels + "). 고친 뒤 다시 올려 주세요.",
                Map.of("reasons", reasons.stream().map(Enum::name).toList())
        );
    }

    /** 저장은 하되 운영자 검토가 필요한 글이면 자동 신고를 남긴다. */
    public void reportIfNeeded(
            TextModerationResult result,
            ContentReportTargetType targetType,
            Long targetId,
            Long ownerId,
            String snapshot
    ) {
        if (!result.needsReview()) {
            return;
        }
        List<TextModerationReason> reasons = sorted(result.reviewReasons());
        autoReportRepository.upsertOpen(
                targetType,
                targetId,
                ownerId,
                reasons.get(0).reportReason(),
                "자동 점검: " + reasons.stream().map(Enum::name).collect(Collectors.joining(",")),
                snapshot
        );
        log.info("[moderation] 검토 접수 · target={}:{} · reasons={}", targetType, targetId, reasons);
    }

    private static List<TextModerationReason> sorted(Set<TextModerationReason> reasons) {
        return reasons.stream().sorted(Comparator.comparingInt(Enum::ordinal)).toList();
    }
}

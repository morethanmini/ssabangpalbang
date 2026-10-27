package com.ssafy.ssabangpalbang.moderation.text;

import java.util.EnumSet;
import java.util.Set;

/**
 * @param reasons 걸린 사유(원문 조각은 담지 않는다)
 */
public record TextModerationResult(Set<TextModerationReason> reasons) {

    public static final TextModerationResult CLEAN = new TextModerationResult(Set.of());

    public TextModerationResult {
        reasons = reasons.isEmpty() ? Set.of() : Set.copyOf(EnumSet.copyOf(reasons));
    }

    public boolean blocked() {
        return reasons.stream().anyMatch(TextModerationReason::blocking);
    }

    public boolean needsReview() {
        return !blocked() && !reasons.isEmpty();
    }

    public Set<TextModerationReason> blockingReasons() {
        EnumSet<TextModerationReason> blocking = EnumSet.noneOf(TextModerationReason.class);
        reasons.stream().filter(TextModerationReason::blocking).forEach(blocking::add);
        return blocking;
    }

    public Set<TextModerationReason> reviewReasons() {
        EnumSet<TextModerationReason> review = EnumSet.noneOf(TextModerationReason.class);
        reasons.stream().filter(reason -> !reason.blocking()).forEach(review::add);
        return review;
    }
}

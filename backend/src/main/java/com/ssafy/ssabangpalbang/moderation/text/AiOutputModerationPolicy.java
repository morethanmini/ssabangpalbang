package com.ssafy.ssabangpalbang.moderation.text;

import com.ssafy.ssabangpalbang.moderation.domain.ContentReportReason;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * AI가 만든 문장(리포트 공개본·챗봇 답변·챗봇 출처 제목·장소 카드 이름)에 BE-028 커뮤니티 금칙어 규칙을 적용한다
 * (AI-014 AC2, 정책 P11-D3 "기존 금칙어 검사").
 *
 * <p>판정 규칙은 {@link CommunityTextModerator}를 그대로 쓰고, 그중 <b>BE-028이 저장 전에 즉시 차단하는 사유</b>
 * ({@link TextModerationReason#blocking()})만 적용한다. 저장 뒤 검토로만 보내는 사유(욕설 문맥 오탐, 불법 관련 언급,
 * 단축 주소, 링크 다수, 연락처·이메일)는 AI 출력도 막지 않는다. 개인정보 사유(주민번호·휴대전화)는 제외한다:
 * 리포트는 BE-010 개인정보 검사가 이미 담당하고, 챗봇은 공개된 업체·기관 연락처를 오탐하지 않기 위해서다.
 * 기존 {@link CommunityTextModerationService}와 그 호출부의 동작은 바꾸지 않는다.</p>
 *
 * <p>결과에는 사유 코드만 담고 원문 조각은 담지 않는다. 호출부도 원문을 로그에 남기지 않는다.</p>
 */
@Component
@RequiredArgsConstructor
public class AiOutputModerationPolicy {

    /** AI 출력에서 거르는 사유: BE-028 즉시 차단 사유 중 개인정보가 아닌 것. */
    static final Set<TextModerationReason> AI_OUTPUT_REASONS = Collections.unmodifiableSet(
            Arrays.stream(TextModerationReason.values())
                    .filter(TextModerationReason::blocking)
                    .filter(reason -> reason.reportReason() != ContentReportReason.PRIVACY)
                    .collect(() -> EnumSet.noneOf(TextModerationReason.class), Set::add, Set::addAll)
    );

    private final CommunityTextModerator moderator;

    /** 걸린 사유(정렬). 빈 목록이면 통과다. 비었거나 null인 문장은 통과다. */
    public List<TextModerationReason> harmfulReasons(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        return moderator.inspect(text).reasons().stream()
                .filter(AI_OUTPUT_REASONS::contains)
                .sorted(Comparator.comparingInt(Enum::ordinal))
                .toList();
    }

    public boolean isHarmful(String text) {
        return !harmfulReasons(text).isEmpty();
    }
}

package com.ssafy.ssabangpalbang.moderation.text;

import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.privacy.PublicTextPrivacyInspector;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * BE-028 스터디 채팅 점검. 참여자끼리 약속을 잡는 대화라 주민등록번호·불법 홍보만 막고, 신고 큐에는 올리지 않는다.
 */
class StudyChatTextModerationTest {

    private final AutoModerationReportRepository reportRepository = mock(AutoModerationReportRepository.class);
    private final CommunityTextModerationService service = new CommunityTextModerationService(
            new CommunityTextModerator(new PublicTextPrivacyInspector()),
            reportRepository
    );

    @Test
    void 채팅_차단_사유는_커뮤니티에서도_막는_사유다() {
        // 채팅은 커뮤니티보다 좁게만 막는다. 커뮤니티에서 검토로 낮춘 사유를 채팅에서 막으면 정책이 뒤집힌다.
        assertThat(CommunityTextModerationService.STUDY_CHAT_BLOCKING).allMatch(TextModerationReason::blocking);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "제 번호 900101-1234567 확인용",
            "토토 사이트 추천합니다 가입코드 777",
            "조건 만남 원하시는 분"
    })
    void 주민등록번호와_불법_홍보는_막는다(String content) {
        assertThatThrownBy(() -> service.rejectIfBlockedInStudyChat(content))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.CONTENT_MODERATION_BLOCKED);
        verifyNoInteractions(reportRepository);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "늦으면 010-1234-5678로 연락 주세요",
            "오픈채팅 open.kakao.com/o/sAbCdEf 들어오세요",
            "ㅅㅂ 엘베 또 고장",
            "관리사무소 02-123-4567로 민원 넣으세요",
            "분양 정보 여기서 확인 https://bit.ly/3abcd",
            "단지에서 마약 판매하는 것 같아 신고했어요",
            "다들 몇 시에 모일까요?"
    })
    void 연락처_링크_욕설은_막지_않고_신고도_하지_않는다(String content) {
        assertThatCode(() -> service.rejectIfBlockedInStudyChat(content)).doesNotThrowAnyException();
        verifyNoInteractions(reportRepository);
    }
}

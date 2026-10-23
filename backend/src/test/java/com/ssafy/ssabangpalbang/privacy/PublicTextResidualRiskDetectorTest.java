package com.ssafy.ssabangpalbang.privacy;

import com.ssafy.ssabangpalbang.privacy.PublicTextResidualRiskDetector.ResidualRiskType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class PublicTextResidualRiskDetectorTest {

    private final PublicTextResidualRiskDetector detector =
            new PublicTextResidualRiskDetector();
    private final PublicTextPrivacyInspector inspector =
            new PublicTextPrivacyInspector();

    static Stream<Arguments> 위험_사례() {
        return Stream.of(
                Arguments.of("문의 ０１０-１２３４-５６７８", ResidualRiskType.FULL_WIDTH_DIGIT),
                Arguments.of("１２０３호 누수", ResidualRiskType.FULL_WIDTH_DIGIT),
                Arguments.of("연락처 공일공일이삼사오육칠팔", ResidualRiskType.KOREAN_DIGIT_SEQUENCE),
                Arguments.of("연락처 공일공-일이삼사-오육칠팔", ResidualRiskType.KOREAN_DIGIT_SEQUENCE),
                Arguments.of("연락처 공일공 일이삼사 오육칠팔", ResidualRiskType.KOREAN_DIGIT_SEQUENCE),
                Arguments.of("연락처 공일공 일이삼 사오육칠", ResidualRiskType.KOREAN_DIGIT_SEQUENCE),
                Arguments.of("B-1203호 세대 누수", ResidualRiskType.LATIN_UNIT_NUMBER),
                Arguments.of("b–902 호 앞", ResidualRiskType.LATIN_UNIT_NUMBER),
                Arguments.of("에이-1203호 누수", ResidualRiskType.LATIN_UNIT_NUMBER),
                Arguments.of("가동-902호 앞", ResidualRiskType.LATIN_UNIT_NUMBER),
                Arguments.of("manager@example 로 연락", ResidualRiskType.EMAIL_LIKE),
                Arguments.of("manager @ 관리사무소 메일", ResidualRiskType.EMAIL_LIKE),
                Arguments.of("user＠example.com", ResidualRiskType.EMAIL_LIKE),
                Arguments.of("계좌 1234567 확인", ResidualRiskType.LONG_DIGIT_SEQUENCE),
                Arguments.of("번호 20261023115 남김", ResidualRiskType.LONG_DIGIT_SEQUENCE)
        );
    }

    @ParameterizedTest
    @MethodSource("위험_사례")
    void 가림_뒤에도_남은_위험을_찾는다(String text, ResidualRiskType expected) {
        String redacted = inspector.redact(text).text();

        assertThat(detector.detect(redacted)).contains(expected);
        assertThat(detector.hasRisk(redacted)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "래미안 옥수 리버젠 101동 앞 놀이터가 넓습니다.",
            "서울 강남구 테헤란로 123 단지 정문, 옥수동 220-1 일대, 역삼1동 737 주변",
            "101동 102동 사이, 101-103동 구간",
            "임장일은 2026-10-23이고 2026.10.23에 다시 방문했습니다.",
            "전용 84.97㎡ 기준 12억 3,000만 원에 거래됐습니다.",
            "관리사무소 대표번호 1588-1234로 문의하세요.",
            "2020-2026년 시세 흐름과 2020-2026 세대 변화를 봤습니다.",
            "관리사무소 운영시간 0900-1800입니다.",
            "총 1200세대, 15개 동 규모, 2호선 도보 10분, 302호실 커뮤니티",
            "이사 일정과 오일장, 사이 공간을 확인했습니다.",
            "공사 이삼일 이사 예정, 이 사이 일이 오래 걸렸습니다.",
            "총 15동 1200세대, 800-1000세대, 1000-1200가구 규모 단지",
            "임장일 2026/10/23, 관리비 1,200원, 매매가 12억 3,000만 원"
    })
    void 단지_주소_날짜_면적_가격_대표번호는_위험이_아니다(String text) {
        assertThat(detector.detect(text)).isEmpty();
        assertThat(inspector.inspect(text)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "101-1203 세대 공지",
            "102-1504세대 민원",
            "101-1203가구 거주자",
            "101 - 1203 가구"
    })
    void 세대_가구가_붙은_동호_조합은_원문에서_위험이고_가림_뒤에는_남지_않는다(String text) {
        assertThat(detector.detect(text))
                .contains(ResidualRiskType.DASHED_HOUSEHOLD);

        String redacted = inspector.redact(text).text();

        assertThat(redacted).startsWith("[호수 비공개]");
        assertThat(detector.detect(redacted)).isEmpty();
    }

    @Test
    void 긴_한글_숫자열도_스택_넘침_없이_찾는다() {
        assertThat(detector.detect("일".repeat(2000)))
                .containsExactly(ResidualRiskType.KOREAN_DIGIT_SEQUENCE);
        assertThat(detector.detect("일-".repeat(1000)))
                .containsExactly(ResidualRiskType.KOREAN_DIGIT_SEQUENCE);
        assertThat(detector.detect("공일공 일이삼사 오육칠팔 ".repeat(150)))
                .containsExactly(ResidualRiskType.KOREAN_DIGIT_SEQUENCE);
    }

    @Test
    void 치환_문구는_위험으로_보지_않는다() {
        String text = "[호수 비공개] [연락처 비공개] [이메일 비공개] [식별번호 비공개] "
                + PublicTextResidualRiskDetector.HELD_PLACEHOLDER;

        assertThat(detector.detect(text)).isEmpty();
    }

    @Test
    void 치환_문구_앞뒤_숫자를_이어_붙여_오탐하지_않는다() {
        assertThat(detector.detect("1234[호수 비공개]567")).isEmpty();
    }

    @Test
    void 가린_공지문_복합_사례는_위험이_남지_않는다() {
        String redacted = inspector.redact(
                "[관리사무소 공지] 101동 1203호 010-9876-5432, "
                        + "manager@example.com, 대표번호 1588-1234"
        ).text();

        assertThat(detector.detect(redacted)).isEmpty();
    }

    @Test
    void null과_빈_문자열은_위험이_없다() {
        assertThat(detector.detect(null)).isEmpty();
        assertThat(detector.detect("")).isEmpty();
        assertThat(detector.hasRisk(null)).isFalse();
    }
}

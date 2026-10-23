package com.ssafy.ssabangpalbang.privacy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class PublicTextPrivacyInspectorTest {

    private final PublicTextPrivacyInspector inspector =
            new PublicTextPrivacyInspector();

    @ParameterizedTest
    @ValueSource(strings = {
            "010-1234-5678",
            "010 1234 5678",
            "010.1234.5678",
            "01012345678",
            "011-123-4567",
            "+82-10-1234-5678",
            "+82 10 1234 5678",
            "02-123-4567",
            "(02) 1234-5678",
            "031-123-4567",
            "070-1234-5678",
            "0504-1234-5678",
            "010 - 1234 - 5678",
            "010–1234–5678",
            "010~1234~5678",
            "010_1234_5678",
            "010/1234/5678",
            "010,1234,5678",
            "010 / 1234 / 5678",
            "010, 1234, 5678",
            "82-10-1234-5678",
            "82 10 1234 5678"
    })
    void 전화번호_형식별로_가린다(String phone) {
        RedactionResult result = inspector.redact("문의 " + phone + " 로 연락");

        assertThat(result.text()).isEqualTo("문의 [연락처 비공개] 로 연락");
        assertThat(result.findings())
                .extracting(PrivacyFinding::type)
                .containsExactly(PrivacyFindingType.PHONE);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "관리사무소 대표번호 1588-1234로 문의하세요.",
            "임장일은 2026-10-22이고 2026.10.22에 다시 방문했습니다.",
            "전용 84.97㎡ 기준 12억 3,000만 원에 거래됐습니다.",
            "2020-2026년 시세 흐름을 확인했습니다.",
            "3000-4000만원 사이 매물이 많습니다.",
            "도보 10분, 버스 5-10분 간격입니다.",
            "관리사무소 운영시간 0900-1800, 토요일 0930-1300입니다.",
            "임장일은 2026/10/23이고 2026/1/5에도 방문했습니다.",
            "관리비 1,200원, 거래 1,200건, 매매가 1,200,000,000원입니다.",
            "매물 1,200, 2,300, 3,400 순으로 많았습니다.",
            "대표번호 1588 - 1234, 2020 - 2026 시세, 운영시간 0900 - 1800",
            "주차 경쟁률 850/1000, 배정률 1/2 수준입니다.",
            "점수 82점, 82-10 승리, 82 10 경기"
    })
    void 대표번호와_날짜_숫자는_가리지_않는다(String text) {
        assertThat(inspector.inspect(text)).isEmpty();
        assertThat(inspector.redact(text).text()).isEqualTo(text);
    }

    @Test
    void 동호수를_가리고_노선_호기는_유지한다() {
        String text = "101동 1203호, 102-1504, 1203호, 103동 902 앞에서 "
                + "2호선과 3호기, 지하 1층, 302호실을 확인했습니다.";

        RedactionResult result = inspector.redact(text);

        assertThat(result.text()).isEqualTo(
                "[호수 비공개], [호수 비공개], [호수 비공개], [호수 비공개] 앞에서 "
                        + "2호선과 3호기, 지하 1층, 302호실을 확인했습니다."
        );
        assertThat(result.findings())
                .extracting(PrivacyFinding::type)
                .containsOnly(PrivacyFindingType.UNIT_NUMBER)
                .hasSize(4);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "101동-1203호",
            "101동 / 1203호",
            "101동–1203",
            "102–1504",
            "101동 제1203호",
            "101동 제 1203호",
            "101동_1203호",
            "101 - 1203",
            "101/1203",
            "101_1203"
    })
    void 동과_호_사이_구분자_변형도_가린다(String unit) {
        assertThat(inspector.redact("문의 " + unit + "에 누수").text())
                .isEqualTo("문의 [호수 비공개]에 누수");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "101동 1203세대",
            "101동 1203 세대",
            "101동 1203가구",
            "101동 1203 가구",
            "101-1203세대",
            "101-1203 세대",
            "101-1203가구",
            "101-1203 가구",
            "101 - 1203 세대"
    })
    void 동_번호와_세대_가구_표기는_특정_세대로_가린다(String household) {
        RedactionResult result = inspector.redact(household + " 주민 민원");

        assertThat(result.text())
                .startsWith("[호수 비공개]")
                .doesNotContain("1203")
                .doesNotContain("101");
        assertThat(result.findings())
                .extracting(PrivacyFinding::type)
                .containsExactly(PrivacyFindingType.UNIT_NUMBER);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "총 1200세대 규모입니다.",
            "15개 동 1200세대 단지입니다.",
            "총 15동 1200세대, 15동 1200가구 단지입니다.",
            "800-1000세대, 1000-1200가구 규모 단지가 많습니다.",
            "2020-2026 세대 변화를 봤습니다."
    })
    void 동_번호_없는_세대_수량은_유지한다(String text) {
        assertThat(inspector.inspect(text)).isEmpty();
    }

    @Test
    void 긴_이메일형_입력에서도_스택_넘침_없이_가린다() {
        String text = "a@b" + ".c".repeat(998) + ".com";

        RedactionResult result = inspector.redact(text);

        assertThat(result.text()).isEqualTo("[이메일 비공개]");
    }

    @Test
    void 붙어_있는_호수를_모두_가린다() {
        assertThat(inspector.redact("1203호1204호 공지").text())
                .isEqualTo("[호수 비공개][호수 비공개] 공지");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "래미안 옥수 리버젠 101동 앞 놀이터가 넓습니다.",
            "서울 강남구 테헤란로 123 단지 정문에서 만났습니다.",
            "서울 성동구 옥수동 220-1 일대를 걸었습니다.",
            "역삼1동 737 주변 상가를 확인했습니다.",
            "101동 102동 사이, 101동/102동 사이, 101-103동 구간을 걸었습니다.",
            "정문에서 600-800미터, 114-135제곱미터 평형입니다.",
            "총 1200세대, 15개 동 규모입니다."
    })
    void 단지명과_단지_주소는_유지한다(String text) {
        assertThat(inspector.inspect(text)).isEmpty();
    }

    @Test
    void 공지문_연락처와_호수_복합_사례() {
        String notice = "[관리사무소 공지] 누수 점검: 101동 1203호 세대는 "
                + "010-9876-5432 또는 manager@example.com 으로 연락 바랍니다. "
                + "대표번호 1588-1234";

        RedactionResult result = inspector.redact(notice);

        assertThat(result.text()).isEqualTo(
                "[관리사무소 공지] 누수 점검: [호수 비공개] 세대는 "
                        + "[연락처 비공개] 또는 [이메일 비공개] 으로 연락 바랍니다. "
                        + "대표번호 1588-1234"
        );
        assertThat(result.findings())
                .extracting(PrivacyFinding::type)
                .containsExactly(
                        PrivacyFindingType.UNIT_NUMBER,
                        PrivacyFindingType.PHONE,
                        PrivacyFindingType.EMAIL
                );
        assertThat(result.text())
                .doesNotContain("1203")
                .doesNotContain("9876")
                .doesNotContain("manager");
    }

    @Test
    void 이메일과_주민번호_형식을_가린다() {
        RedactionResult result = inspector.redact(
                "user.name+tag@mail.co.kr / 900101-1234567 / 9001011234567"
                        + " / 900101 - 1234567"
        );

        assertThat(result.text()).isEqualTo(
                "[이메일 비공개] / [식별번호 비공개] / [식별번호 비공개]"
                        + " / [식별번호 비공개]"
        );
    }

    @Test
    void 발견_위치는_원문_기준이고_시작_순서로_정렬된다() {
        String text = "1203호 010-1234-5678";

        assertThat(inspector.inspect(text)).containsExactly(
                new PrivacyFinding(PrivacyFindingType.UNIT_NUMBER, 0, 5),
                new PrivacyFinding(PrivacyFindingType.PHONE, 6, 19)
        );
    }

    @Test
    void null과_빈_문자열은_그대로_둔다() {
        assertThat(inspector.inspect(null)).isEmpty();
        assertThat(inspector.redact(null).text()).isNull();
        assertThat(inspector.redact("").text()).isEmpty();
        assertThat(inspector.redact("").redacted()).isFalse();
    }
}

package com.ssafy.ssabangpalbang.tts.service;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TtsScriptsTest {

    @Test
    void 개수는_고유어로_읽고_백_이상은_숫자로_둔다() {
        assertThat(TtsScripts.count(1)).isEqualTo("한 개");
        assertThat(TtsScripts.count(3)).isEqualTo("세 개");
        assertThat(TtsScripts.count(20)).isEqualTo("스무 개");
        assertThat(TtsScripts.count(21)).isEqualTo("스물한 개");
        assertThat(TtsScripts.count(99)).isEqualTo("아흔아홉 개");
        assertThat(TtsScripts.count(120)).isEqualTo("120개");
        assertThat(TtsScripts.sheets(12)).isEqualTo("열두 장");
    }

    @Test
    void 추천이_없으면_고정_문장() {
        assertThat(TtsScripts.photoSuggestions(List.of())).isEqualTo(TtsScripts.NO_SUGGESTION);
    }

    @Test
    void 추천은_본_것과_항목을_한_문장으로_묶는다() {
        assertThat(TtsScripts.photoSuggestions(List.of(
                new TtsScripts.PhotoLine("외벽 상태", "외벽에 금이 간 곳이 보입니다."),
                new TtsScripts.PhotoLine("외벽 상태", "외벽 아래가 젖어 있습니다."),
                new TtsScripts.PhotoLine("방범 시설", "입구 기둥에 CCTV가 있음"))))
                .isEqualTo("사진을 살펴봤어요. 외벽에 금이 간 곳이 보여서 '외벽 상태' 항목을 추천해요. "
                        + "입구 기둥에 CCTV가 있어서 '방범 시설' 항목도 추천해요. 체크리스트에서 확인해 보세요.");
    }

    @Test
    void 근거를_못_이으면_제목만_읽고_넷째부터는_개수로_묶는다() {
        assertThat(TtsScripts.photoSuggestions(List.of(
                new TtsScripts.PhotoLine("주차 공간", "주차장이 넓다"),
                new TtsScripts.PhotoLine("관리비", null),
                new TtsScripts.PhotoLine("놀이터", "놀이터가 보입니다. 그네도 있습니다."),
                new TtsScripts.PhotoLine("조명", "가로등이 보입니다."),
                new TtsScripts.PhotoLine(null, "내가 쓴 항목"))))
                .isEqualTo("사진을 살펴봤어요. '주차 공간' 항목을 추천해요. '관리비' 항목도 추천해요. "
                        + "'놀이터' 항목도 추천해요. 그 밖에 두 개 항목도 추천해요. 체크리스트에서 확인해 보세요.");
        assertThat(TtsScripts.photoSuggestions(List.of(new TtsScripts.PhotoLine(null, null),
                new TtsScripts.PhotoLine(" ", null))))
                .isEqualTo("사진을 살펴봤어요. 추천할 체크리스트 항목이 두 개 있어요. 체크리스트에서 확인해 보세요.");
    }

    @Test
    void 마무리는_문장을_이어서_말하고_0인_것은_뺀다() {
        assertThat(TtsScripts.visitWrapUp(20, 17, 12, 3))
                .isEqualTo("오늘의 임장을 성공적으로 마쳤어요! 체크리스트 스무 개 중 열일곱 개를 확인하고, "
                        + "사진 열두 장과 녹음 세 개도 남겼네요. 지금 리포트를 만들고 있으니 잠시만 기다려 주세요!");
        assertThat(TtsScripts.visitWrapUp(5, 5, 1, 0))
                .isEqualTo("오늘의 임장을 성공적으로 마쳤어요! 체크리스트 다섯 개를 모두 확인하고, 사진 한 장도 남겼네요. "
                        + TtsScripts.WRAP_UP_CLOSING);
        assertThat(TtsScripts.visitWrapUp(5, 5, 0, 0))
                .isEqualTo("오늘의 임장을 성공적으로 마쳤어요! 체크리스트 다섯 개를 모두 확인했어요. " + TtsScripts.WRAP_UP_CLOSING);
        assertThat(TtsScripts.visitWrapUp(5, 0, 1, 0))
                .isEqualTo("오늘의 임장을 성공적으로 마쳤어요! 사진 한 장을 남겼어요. " + TtsScripts.WRAP_UP_CLOSING);
        assertThat(TtsScripts.visitWrapUp(0, 0, 0, 2))
                .isEqualTo("오늘의 임장을 성공적으로 마쳤어요! 녹음 두 개를 남겼어요. " + TtsScripts.WRAP_UP_CLOSING);
        assertThat(TtsScripts.visitWrapUp(0, 0, 0, 0))
                .isEqualTo("오늘의 임장을 성공적으로 마쳤어요! " + TtsScripts.WRAP_UP_CLOSING);
    }

    @Test
    void 리포트_요약은_좋은_점과_주의할_점_이름만_골라_브리핑한다() {
        assertThat(TtsScripts.reportBriefing("래미안", List.of("넓은 주차장", "조용한 단지", "학교"), List.of("언덕길"), "요약"))
                .isEqualTo("래미안 임장 리포트를 들려 드릴게요. 좋은 점은 넓은 주차장과 조용한 단지고, "
                        + "주의할 점은 언덕길이에요. 자세한 내용은 리포트에서 확인해 보세요.");
        assertThat(TtsScripts.reportBriefing(null, List.of("역세권"), List.of(), "요약"))
                .isEqualTo("이번 임장 리포트를 들려 드릴게요. 좋은 점은 역세권이에요. 자세한 내용은 리포트에서 확인해 보세요.");
        assertThat(TtsScripts.reportBriefing("단지", List.of(), List.of("관리비", "노후 배관"), "요약"))
                .contains("주의할 점은 관리비와 노후 배관이에요.");
        // 쓸 이름이 없으면(너무 길거나 비었으면) 예전처럼 요약을 읽는다.
        assertThat(TtsScripts.reportBriefing("단지", List.of("가".repeat(31)), List.of(" "), "한 줄 요약."))
                .isEqualTo("리포트를 요약해 드릴게요. 한 줄 요약.");
    }

    @Test
    void AI_없이_만든_리포트는_고정_요약_원문을_읽지_않는다() {
        String staticSummary = "현장 기록에서 분석 가능한 의견이 부족하여 스터디원 의견을 충분히 분석하지 못했습니다. "
                + "체크리스트 통계만 반영했으며, 구체적인 의견이 포함된 추가 TEXT·STT 기록이 필요합니다.";
        String speech = TtsScripts.reportBriefing("단지", List.of(), List.of(), staticSummary, true);
        assertThat(speech).isEqualTo(TtsScripts.NO_REPORT_SUMMARY);
        assertThat(speech).doesNotContain("TEXT").doesNotContain("STT").doesNotContain("분석 가능한");
        // 브리핑할 항목이 있으면 고정 요약 여부와 상관없이 항목 이름만 읽는다.
        assertThat(TtsScripts.reportBriefing("단지", List.of("역세권"), List.of(), staticSummary, true))
                .contains("좋은 점은 역세권이에요.").doesNotContain("TEXT");
        // AI 요약이면 예전처럼 요약을 읽는다.
        assertThat(TtsScripts.reportBriefing("단지", List.of(), List.of(), "한 줄 요약.", false))
                .isEqualTo("리포트를 요약해 드릴게요. 한 줄 요약.");
    }

    @Test
    void 받침에_맞춰_조사를_고른다() {
        assertThat(TtsScripts.hasBatchim("주차장")).isTrue();
        assertThat(TtsScripts.hasBatchim("학교")).isFalse();
        assertThat(TtsScripts.hasBatchim("GS25")).isFalse();
        assertThat(TtsScripts.hasBatchim("3")).isTrue();
        assertThat(TtsScripts.hasBatchim("")).isFalse();
    }

    @Test
    void 기호는_말로_바꾸고_못_읽는_문자는_지운다() {
        assertThat(TtsScripts.normalize("84㎡ 단지, 10~15% 🙂  **좋음**"))
                .isEqualTo("84제곱미터 단지, 10 에서 15퍼센트 좋음");
    }

    @Test
    void 긴_요약은_문장_끝에서_자른다() {
        String sentence = "가".repeat(99) + ". ";
        String summary = TtsScripts.reportSummary(sentence.repeat(10));
        assertThat(summary).startsWith("리포트를 요약해 드릴게요. ").endsWith(".");
        assertThat(summary.length()).isLessThanOrEqualTo(TtsScripts.MAX_LENGTH);
    }
}

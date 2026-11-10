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
        assertThat(TtsScripts.photoSuggestions(null, List.of(), 0)).isEqualTo(TtsScripts.NO_SUGGESTION);
    }

    @Test
    void 추천은_관찰문과_읽을_수_있는_제목으로_말하고_못_읽는_항목은_개수로() {
        assertThat(TtsScripts.photoSuggestions("외벽에 균열이 보임", List.of("외벽 상태", "외벽 상태"), 2))
                .isEqualTo("사진을 살펴봤어요. 외벽에 균열이 보임. '외벽 상태' 등 항목을 추천해요.");
        assertThat(TtsScripts.photoSuggestions(null, List.of(), 2))
                .isEqualTo("사진을 살펴봤어요. 추천할 체크리스트 항목이 두 개 있어요.");
    }

    @Test
    void 마무리는_개수와_못_본_항목을_말한다() {
        assertThat(TtsScripts.visitWrapUp(20, 17, 12, 3, 3, List.of("주차장", "관리비")))
                .isEqualTo("오늘 임장 수고 많았어요. 체크리스트 스무 개 중 열일곱 개를 확인했어요. "
                        + "사진 열두 장과 녹음 세 개를 남겼어요. 아직 '주차장', '관리비' 등 항목은 확인하지 않았어요. "
                        + "리포트가 완성되면 알려 드릴게요.");
        assertThat(TtsScripts.visitWrapUp(5, 5, 0, 0, 0, List.of()))
                .isEqualTo("오늘 임장 수고 많았어요. 체크리스트 다섯 개를 모두 확인했어요. 리포트가 완성되면 알려 드릴게요.");
        assertThat(TtsScripts.visitWrapUp(5, 4, 1, 0, 1, List.of()))
                .contains("사진 한 장을 남겼어요.", "아직 확인하지 않은 항목이 한 개 있어요.");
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
        assertThat(summary).startsWith("팔방이가 리포트를 요약해 드릴게요. ").endsWith(".");
        assertThat(summary.length()).isLessThanOrEqualTo(TtsScripts.MAX_LENGTH);
    }
}

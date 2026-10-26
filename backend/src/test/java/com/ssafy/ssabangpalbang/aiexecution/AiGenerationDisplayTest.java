package com.ssafy.ssabangpalbang.aiexecution;

import com.ssafy.ssabangpalbang.aiexecution.AiExecutionQueryService.RecordState;
import com.ssafy.ssabangpalbang.aiexecution.AiExecutionQueryService.Run;
import com.ssafy.ssabangpalbang.aiexecution.AiGenerationDisplay.Result;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/** AI-014 1단계 — 기록이 보장하는 사실만 표시 상태로 만들고, 모르면 추측하지 않는다. */
class AiGenerationDisplayTest {

    private static final RecordState DONE = RecordState.COMPLETE;

    private static Result of(String status, RecordState rs, String reuse, Boolean called, Boolean adopted,
                             String tier) {
        return AiGenerationDisplay.of(status, rs, reuse, called, adopted, tier);
    }

    @Test
    void AI_결과를_채택해_성공하면_AI_GENERATED이다() {
        Result r = of("SUCCEEDED", DONE, null, true, true, "NONE");

        assertThat(r.state()).isEqualTo(AiGenerationDisplayState.AI_GENERATED);
        assertThat(r.disclosure()).isEqualTo(AiCallDisclosure.CALLED);
    }

    @ParameterizedTest
    @CsvSource({"CATALOG", "HARDCODED", "DETERMINISTIC"})
    void 기본_양식_단계는_DEFAULT_FORM이다(String tier) {
        Result r = of("SUCCEEDED", DONE, null, false, false, tier);

        assertThat(r.state()).isEqualTo(AiGenerationDisplayState.DEFAULT_FORM);
        assertThat(r.disclosure()).isEqualTo(AiCallDisclosure.NOT_CALLED);
    }

    @Test
    void AI를_호출했지만_결과를_쓰지_않은_기본_양식은_미호출이나_무료로_판정하지_않는다() {
        Result r = of("SUCCEEDED", DONE, null, true, false, "HARDCODED");

        assertThat(r.state()).isEqualTo(AiGenerationDisplayState.DEFAULT_FORM);
        assertThat(r.disclosure()).isEqualTo(AiCallDisclosure.CALLED);
    }

    @Test
    void 호출_여부가_기록되지_않았으면_호출_공개는_UNKNOWN이다() {
        Result r = of("SUCCEEDED", DONE, null, null, false, "CATALOG");

        assertThat(r.state()).isEqualTo(AiGenerationDisplayState.DEFAULT_FORM);
        assertThat(r.disclosure()).isEqualTo(AiCallDisclosure.UNKNOWN);
    }

    @ParameterizedTest
    @CsvSource({"EXISTING_RESULT", "CONCURRENT_RESULT"})
    void 재사용은_REUSED이며_호출_여부를_단정하지_않는다(String reuse) {
        Result r = of("SUCCEEDED", DONE, reuse, true, true, "NONE");

        assertThat(r.state()).isEqualTo(AiGenerationDisplayState.REUSED);
        assertThat(r.disclosure()).isEqualTo(AiCallDisclosure.UNKNOWN);
    }

    @Test
    void 알_수_없는_재사용_값은_UNKNOWN이다() {
        assertThat(of("SUCCEEDED", DONE, "SOMETHING_NEW", true, true, "NONE").state())
                .isEqualTo(AiGenerationDisplayState.UNKNOWN);
    }

    @Test
    void 실패는_FAILED이고_호출_여부는_기록대로다() {
        Result r = of("FAILED", DONE, null, true, false, "HARDCODED");

        assertThat(r.state()).isEqualTo(AiGenerationDisplayState.FAILED);
        assertThat(r.disclosure()).isEqualTo(AiCallDisclosure.CALLED);
    }

    @ParameterizedTest
    @CsvSource({"PENDING", "IN_PROGRESS"})
    void 열려_있고_최근_갱신된_실행은_IN_PROGRESS이다(String status) {
        assertThat(of(status, RecordState.IN_PROGRESS, null, null, null, null).state())
                .isEqualTo(AiGenerationDisplayState.IN_PROGRESS);
    }

    @Test
    void 오래_열린_실행은_성공이나_실패로_보이지_않고_UNKNOWN이다() {
        for (String status : new String[]{"PENDING", "IN_PROGRESS", "SUCCEEDED", "FAILED"}) {
            Result r = of(status, RecordState.INCOMPLETE, null, true, true, "NONE");

            assertThat(r.state()).as(status).isEqualTo(AiGenerationDisplayState.UNKNOWN);
            assertThat(r.disclosure()).as(status).isEqualTo(AiCallDisclosure.UNKNOWN);
        }
    }

    @Test
    void 기록이_없으면_UNKNOWN이다() {
        Result r = AiGenerationDisplay.of((Run) null);

        assertThat(r.state()).isEqualTo(AiGenerationDisplayState.UNKNOWN);
        assertThat(r.disclosure()).isEqualTo(AiCallDisclosure.UNKNOWN);
    }

    @Test
    void 성공인데_판정에_필요한_필드가_없거나_모순이면_UNKNOWN이다() {
        // 폴백 단계 없음
        assertThat(of("SUCCEEDED", DONE, null, true, true, null).state())
                .isEqualTo(AiGenerationDisplayState.UNKNOWN);
        // NONE이지만 결과를 채택했다는 기록이 없음
        assertThat(of("SUCCEEDED", DONE, null, true, null, "NONE").state())
                .isEqualTo(AiGenerationDisplayState.UNKNOWN);
        assertThat(of("SUCCEEDED", DONE, null, true, false, "NONE").state())
                .isEqualTo(AiGenerationDisplayState.UNKNOWN);
        // 알 수 없는 폴백 단계
        assertThat(of("SUCCEEDED", DONE, null, true, true, "NEW_TIER").state())
                .isEqualTo(AiGenerationDisplayState.UNKNOWN);
    }

    @Test
    void 알_수_없는_상태_문자열이나_null은_UNKNOWN이다() {
        assertThat(of("WEIRD", DONE, null, true, true, "NONE").state())
                .isEqualTo(AiGenerationDisplayState.UNKNOWN);
        assertThat(of(null, DONE, null, true, true, "NONE").state())
                .isEqualTo(AiGenerationDisplayState.UNKNOWN);
        assertThat(of("SUCCEEDED", null, null, true, true, "NONE").state())
                .isEqualTo(AiGenerationDisplayState.UNKNOWN);
    }

    @Test
    void Run_레코드를_그대로_판정한다() {
        Run run = new Run(1L, "k", "REPORT", "USER_REQUEST", 2L, 3L, 4L, 5L, "SUCCEEDED", null,
                true, true, "NONE", null, null, 1, Instant.now(), Instant.now(), Instant.now(), DONE);

        Result r = AiGenerationDisplay.of(run);

        assertThat(r.state()).isEqualTo(AiGenerationDisplayState.AI_GENERATED);
        assertThat(r.disclosure()).isEqualTo(AiCallDisclosure.CALLED);
    }

    @Test
    void 일부_기본_항목은_이_단계의_상태에_없다() {
        assertThat(AiGenerationDisplayState.values())
                .extracting(Enum::name)
                .doesNotContain("PARTIAL_DEFAULT");
    }
}

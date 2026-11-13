package com.ssafy.ssabangpalbang.report.domain;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class ReportSummarySourceTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void 생성_방식_기록이_있으면_요약_문장과_상관없이_그대로_판정한다() {
        assertThat(ReportSummarySource.of("LLM", ReportSummarySource.LEGACY_STATIC_SUMMARY))
                .isEqualTo(ReportSummarySource.AI);
        assertThat(ReportSummarySource.of("STATIC", "아무 문장"))
                .isEqualTo(ReportSummarySource.STATIC);
    }

    @Test
    void 생성_방식_기록이_없는_옛_리포트만_고정_요약_원문으로_판정한다() {
        assertThat(ReportSummarySource.of((String) null, ReportSummarySource.LEGACY_STATIC_SUMMARY))
                .isEqualTo(ReportSummarySource.STATIC);
        assertThat(ReportSummarySource.of((String) null, "  " + ReportSummarySource.LEGACY_STATIC_SUMMARY + "\n"))
                .isEqualTo(ReportSummarySource.STATIC);
        assertThat(ReportSummarySource.of((String) null, "주차가 편하다는 의견이 많았어요."))
                .isEqualTo(ReportSummarySource.UNKNOWN);
        assertThat(ReportSummarySource.of((String) null, null)).isEqualTo(ReportSummarySource.UNKNOWN);
        assertThat(ReportSummarySource.of("FUTURE_MODE", "요약")).isEqualTo(ReportSummarySource.UNKNOWN);
    }

    @Test
    void generation_json_노드에서_mode를_읽는다() throws IOException {
        assertThat(ReportSummarySource.of(objectMapper.readTree("{\"mode\":\"STATIC\"}"), "요약"))
                .isEqualTo(ReportSummarySource.STATIC);
        assertThat(ReportSummarySource.of(objectMapper.readTree("{\"mode\":\"LLM\",\"provider\":\"x\"}"), "요약"))
                .isEqualTo(ReportSummarySource.AI);
        assertThat(ReportSummarySource.of(objectMapper.readTree("{\"mode\":1}"), "요약"))
                .isEqualTo(ReportSummarySource.UNKNOWN);
        assertThat(ReportSummarySource.of((com.fasterxml.jackson.databind.JsonNode) null, "요약"))
                .isEqualTo(ReportSummarySource.UNKNOWN);
    }

    @Test
    void 옛_리포트_판정_문장은_AI_서버_고정_요약과_같다() throws IOException {
        Path source = Path.of("..", "ai", "app", "services", "report_generation.py");
        assumeTrue(Files.isRegularFile(source), "AI 서버 소스가 없는 빌드 환경");
        String python = Files.readString(source, StandardCharsets.UTF_8);
        Matcher block = Pattern.compile("INSUFFICIENT_REPORT_SUMMARY = \\(([\\s\\S]*?)\\n\\)").matcher(python);
        assertThat(block.find()).isTrue();
        StringBuilder text = new StringBuilder();
        Matcher part = Pattern.compile("\"([^\"]*)\"").matcher(block.group(1));
        while (part.find()) {
            text.append(part.group(1));
        }
        assertThat(ReportSummarySource.LEGACY_STATIC_SUMMARY).isEqualTo(text.toString());
    }
}

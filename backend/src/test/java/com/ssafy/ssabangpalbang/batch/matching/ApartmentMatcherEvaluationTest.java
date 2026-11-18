package com.ssafy.ssabangpalbang.batch.matching;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.batch.gap.GapReasonCode;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchSnapshot.ApartmentRow;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchSnapshot.MatchRuleRow;
import com.ssafy.ssabangpalbang.batch.matching.MatchResult.Matched;
import com.ssafy.ssabangpalbang.batch.matching.MatchResult.Unmatched;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/**
 * 단지 매칭 평가(골격). 실제 API 응답으로 만든 픽스처가 있을 때만 실행하고, 없으면 건너뛴다.
 * 픽스처는 공공데이터 키 사용 승인 후에 수집한다(스펙 Deferred). 형식·실행 방법은 docs/BATCH_INGEST.md 9.6.
 *
 * <p>기준선 82.5%는 강남구(11680) 2026-06 한 달 표본의 도로명 단계 매칭률이다. 다른 구·기간 픽스처에는
 * 이 기준을 그대로 쓰지 않는다.
 */
@Tag("matching-eval")
class ApartmentMatcherEvaluationTest {

    private static final String DIR_PROPERTY = "matching.eval.dir";
    private static final double ROAD_ADDRESS_BASELINE_PERCENT = 82.5;
    private static final double ROAD_ADDRESS_TOLERANCE_PERCENT = 1.0;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void 강남구_202606_픽스처로_단계별_매칭률을_출력하고_도로명_비율을_기준선과_비교한다() throws IOException {
        Path dir = Path.of(System.getProperty(DIR_PROPERTY, "src/test/resources/matching-eval"));
        Path apartmentsFile = dir.resolve("apartments.json");
        Path tradesFile = dir.resolve("trades.json");
        Path rulesFile = dir.resolve("match-rules.json");
        Assumptions.assumeTrue(
                Files.isRegularFile(apartmentsFile) && Files.isRegularFile(tradesFile),
                "평가 픽스처가 없어 건너뜁니다: " + dir.toAbsolutePath()
        );

        List<ApartmentRow> apartments = objectMapper.readValue(apartmentsFile.toFile(), new TypeReference<>() {
        });
        List<TradeMatchInput> trades = objectMapper.readValue(tradesFile.toFile(), new TypeReference<>() {
        });
        List<MatchRuleRow> rules = Files.isRegularFile(rulesFile)
                ? objectMapper.readValue(rulesFile.toFile(), new TypeReference<>() {
                })
                : List.of();
        Assumptions.assumeTrue(!trades.isEmpty(), "거래 픽스처가 비어 있어 건너뜁니다.");

        ApartmentMatcher matcher = new ApartmentMatcher(ApartmentMatchSnapshot.of(apartments, rules));
        Map<MatchMethod, Integer> matched = new EnumMap<>(MatchMethod.class);
        Map<GapReasonCode, Integer> unmatched = new EnumMap<>(GapReasonCode.class);
        for (TradeMatchInput trade : trades) {
            MatchResult result = matcher.match(trade);
            if (result instanceof Matched hit) {
                matched.merge(hit.method(), 1, Integer::sum);
            } else if (result instanceof Unmatched miss) {
                unmatched.merge(miss.reasonCode(), 1, Integer::sum);
            }
        }

        int total = trades.size();
        StringBuilder report = new StringBuilder()
                .append("[matching-eval] matcherVersion=").append(ApartmentMatcher.MATCHER_VERSION)
                .append(", 아파트 ").append(apartments.size()).append("건, 수동 규칙 ").append(rules.size())
                .append("건, 거래 ").append(total).append("건\n");
        for (MatchMethod method : MatchMethod.values()) {
            int count = matched.getOrDefault(method, 0);
            report.append(String.format("[matching-eval]   %-13s %7d건 %6.2f%%%n", method, count, percent(count, total)));
        }
        for (GapReasonCode reason : GapReasonCode.values()) {
            int count = unmatched.getOrDefault(reason, 0);
            report.append(String.format("[matching-eval]   %-19s %7d건 %6.2f%%%n", reason, count, percent(count, total)));
        }
        System.out.print(report);

        assertThat(percent(matched.getOrDefault(MatchMethod.ROAD_ADDRESS, 0), total))
                .as("도로명 단계 매칭률이 이전 실측(강남구 2026-06) 82.5%%와 ±1%%p 안이어야 한다")
                .isCloseTo(ROAD_ADDRESS_BASELINE_PERCENT, within(ROAD_ADDRESS_TOLERANCE_PERCENT));
    }

    private static double percent(int count, int total) {
        return total == 0 ? 0.0 : count * 100.0 / total;
    }
}

package com.ssafy.ssabangpalbang.apartment.admin.transaction;

import com.ssafy.ssabangpalbang.apartment.admin.transaction.AdminTransactionGapRepository.GapRow;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.AdminTransactionGapRepository.RuleRow;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.MatchRuleCoverageEvaluator.Coverage;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptTradeItem;
import com.ssafy.ssabangpalbang.batch.exclusion.IngestExclusionSnapshot;
import com.ssafy.ssabangpalbang.batch.exclusion.IngestExclusionSnapshot.ActiveRule;
import com.ssafy.ssabangpalbang.batch.exclusion.IngestExclusionTarget;
import com.ssafy.ssabangpalbang.batch.transaction.TradeNormalizer;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static com.ssafy.ssabangpalbang.apartment.admin.transaction.AdminTransactionPostgresFixtures.json;
import static com.ssafy.ssabangpalbang.apartment.admin.transaction.AdminTransactionPostgresFixtures.trade;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * S15P31F104-207 미리보기의 "다시 매칭될 결손" 판정(DB 불필요): 단지 전체·동 규칙, 다른 동 규칙 우선, 필드 오류·제외 규칙은 덮지 않음.
 */
class MatchRuleCoverageEvaluatorTest {

    private static final String X = "T207U-X";
    private static final long A = 100L;
    private static final long B = 200L;

    @Test
    void 단지_전체_규칙은_모든_동을_덮고_동_규칙은_그_동만_덮는다() {
        List<GapRow> gaps = gaps();

        Coverage complex = MatchRuleCoverageEvaluator.evaluate(gaps, X, "", A, List.of(), IngestExclusionSnapshot.empty());
        Coverage dong = MatchRuleCoverageEvaluator.evaluate(gaps, X, "101", A, List.of(), IngestExclusionSnapshot.empty());

        assertThat(complex.covered()).isEqualTo(5);
        assertThat(complex.notCovered()).isZero();
        assertThat(dong.covered()).isEqualTo(3);
        assertThat(dong.notCovered()).isEqualTo(2);
    }

    @Test
    void 다른_동_규칙이_있으면_그_동은_단지_전체_규칙으로_덮이지_않는다() {
        List<RuleRow> rules = List.of(new RuleRow(1L, X, "102", B, "다른단지", null, null, null, null));

        Coverage coverage = MatchRuleCoverageEvaluator.evaluate(gaps(), X, "", A, rules, IngestExclusionSnapshot.empty());

        assertThat(coverage.covered()).isEqualTo(3);
        assertThat(coverage.notCovered()).isEqualTo(2);
    }

    @Test
    void 법정동_코드가_없거나_payload를_읽지_못하거나_제외_규칙_범위면_덮지_않는다() {
        List<GapRow> gaps = new ArrayList<>(gaps());
        AptTradeItem noUmd = new AptTradeItem(
                "미등록", X, "2026", "9", "15", "100,000", "84.9612", "9", null, "없는길", "00001", "00000",
                "11680", null, "101", null, "역삼동"
        );
        gaps.add(row(90L, noUmd));
        gaps.add(new GapRow(91L, "k", "[]", "APARTMENT_NOT_FOUND", null, null, 0, null, null, null));
        IngestExclusionSnapshot exclusions = IngestExclusionSnapshot.of(List.of(
                new ActiveRule(7L, IngestExclusionTarget.transaction(gaps.get(0).gapKey()))
        ));

        Coverage coverage = MatchRuleCoverageEvaluator.evaluate(gaps, X, "", A, List.of(), exclusions);

        assertThat(coverage.covered()).isEqualTo(4);
        assertThat(coverage.notCovered()).isEqualTo(3);
        assertThat(coverage.coveredGapIds()).doesNotContain(1L, 90L, 91L);
    }

    /** 101동 3건(id 1~3), 102동 2건(id 4~5). */
    private static List<GapRow> gaps() {
        List<GapRow> gaps = new ArrayList<>();
        for (int floor = 1; floor <= 3; floor++) {
            gaps.add(row(floor, trade(X, "101", 9, floor)));
        }
        for (int floor = 1; floor <= 2; floor++) {
            gaps.add(row(3 + floor, trade(X, "102", 9, floor)));
        }
        return gaps;
    }

    private static GapRow row(long id, AptTradeItem item) {
        TradeNormalizer.Result normalized = TradeNormalizer.normalize(item);
        String gapKey = normalized instanceof TradeNormalizer.Normalized trade
                ? trade.dedupKey()
                : ((TradeNormalizer.Invalid) normalized).gapKey();
        return new GapRow(id, gapKey, json(item), "APARTMENT_NOT_FOUND", null, "match-v1", 0, null, null, null);
    }
}

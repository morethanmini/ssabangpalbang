package com.ssafy.ssabangpalbang.apartment.admin.transaction;

import com.ssafy.ssabangpalbang.apartment.admin.transaction.AdminTransactionGapRepository.GapRow;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.AdminTransactionGapRepository.RuleRow;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptTradeItem;
import com.ssafy.ssabangpalbang.batch.exclusion.IngestExclusionSnapshot;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchSnapshot;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchSnapshot.MatchRuleRow;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatcher;
import com.ssafy.ssabangpalbang.batch.matching.MatchMethod;
import com.ssafy.ssabangpalbang.batch.transaction.TransactionSyncItem;
import com.ssafy.ssabangpalbang.batch.transaction.TransactionSyncProcessor;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * 수동 매칭 규칙 미리보기의 "다시 매칭될 결손 수"(S15P31F104-207). 재처리(161)와 같은 코드로 판정한다: payload →
 * {@link TransactionSyncProcessor}(정규화 + 제외 규칙 + 159 매처). 매처 스냅샷에는 아파트를 넣지 않고 수동 규칙만 넣는다
 * (같은 aptSeq의 다른 살아 있는 규칙 + 제안 규칙). 그래서 결과가 {@code MANUAL_RULE}로 제안 아파트에 매칭되는 결손만 센다.
 * 동 규칙이 단지 전체 규칙보다 먼저인 매처 순서, sggCd·umdCd 형식 검사, 필드 오류, 제외 규칙이 그대로 반영된다.
 */
final class MatchRuleCoverageEvaluator {

    private MatchRuleCoverageEvaluator() {
    }

    /**
     * @param gaps       이 aptSeq의 PENDING 결손 전부
     * @param otherRules 이 aptSeq의 살아 있는 규칙(같은 키 규칙은 제안 규칙으로 바꿔 넣는다)
     */
    static Coverage evaluate(
            List<GapRow> gaps,
            String aptSeq,
            String aptDong,
            long apartmentId,
            List<RuleRow> otherRules,
            IngestExclusionSnapshot exclusions
    ) {
        List<MatchRuleRow> rules = new ArrayList<>();
        for (RuleRow rule : otherRules) {
            if (!(rule.aptSeq().equals(aptSeq) && rule.aptDong().equals(aptDong))) {
                rules.add(new MatchRuleRow(rule.aptSeq(), rule.aptDong(), rule.apartmentId(), false));
            }
        }
        rules.add(new MatchRuleRow(aptSeq, aptDong, apartmentId, false));
        TransactionSyncProcessor processor = new TransactionSyncProcessor(
                new ApartmentMatcher(ApartmentMatchSnapshot.of(List.of(), rules)), exclusions
        );

        List<Long> covered = new ArrayList<>();
        int notCovered = 0;
        for (GapRow gap : gaps) {
            if (exclusions.matchGapKey(gap.gapKey()) != null) {
                notCovered++;
                continue;
            }
            Optional<AptTradeItem> item = TransactionGapPayloads.item(gap.payloadJson());
            if (item.isEmpty()) {
                notCovered++;
                continue;
            }
            TransactionSyncItem result = processor.process(item.get());
            if (result instanceof TransactionSyncItem.Upsert upsert
                    && upsert.row().apartmentId() == apartmentId
                    && upsert.row().matchMethod() == MatchMethod.MANUAL_RULE) {
                covered.add(gap.id());
            } else {
                notCovered++;
            }
        }
        return new Coverage(List.copyOf(covered), notCovered);
    }

    /** @param coveredGapIds 제안 규칙으로 다시 매칭될 결손 id */
    record Coverage(List<Long> coveredGapIds, int notCovered) {

        int covered() {
            return coveredGapIds.size();
        }
    }
}

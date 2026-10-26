package com.ssafy.ssabangpalbang.apartment.admin;

import com.ssafy.ssabangpalbang.apartment.admin.dto.response.MatchingImpactWarning;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptTradeItem;
import com.ssafy.ssabangpalbang.apartment.dataload.support.RoadAddressKey;
import com.ssafy.ssabangpalbang.batch.gap.TradePayloadReader;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchSnapshot;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchSnapshot.ApartmentRow;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchSnapshot.MatchRuleRow;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatcher;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentNameKey;
import com.ssafy.ssabangpalbang.batch.matching.MatchMethod;
import com.ssafy.ssabangpalbang.batch.matching.MatchResult;
import com.ssafy.ssabangpalbang.batch.matching.TradeMatchInput;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * 수동 단지 수정·{@code confirmDistinct} 등록이 다음 수집의 매칭을 바꿀 수 있는 저장 거래 수를 센다(2026-10-26 결정 D1). 경고만 하고
 * 막지 않는다. 다음 정기 수집은 최근 3개월만 다시 매칭하고, 매칭에 실패한 거래는 행 삭제 + 결손(D2)이 된다.
 *
 * <ul>
 *   <li>같은 시군구(변경 전·후 시군구 모두)의 아파트·흡수 별칭·수동 규칙으로 변경 전·후 매칭 스냅샷을 만든다. 이 단지만 변경 전 값과
 *       변경 후 값으로 바꾼다(신규 등록이면 변경 전에는 없다).</li>
 *   <li>자동 매칭 저장 거래(수동 규칙 거래는 규칙이 이기므로 제외)를 최근 원문으로 두 스냅샷에 매칭해, 연결 아파트(또는 미매칭)가 달라지면
 *       센다. 159 매처를 그대로 쓰므로 키 정규화·단계·모호 판정이 수집과 같다.</li>
 *   <li>원문이 없는 거래는 다시 매칭할 수 없다. 이 단지에 붙어 있고 그 매칭 방식의 키(도로명 키 또는 법정동+단지명 키, 방식이 없으면 둘 중
 *       하나)가 바뀌면 센다.</li>
 * </ul>
 */
@Component
@RequiredArgsConstructor
public class ManualMatchingImpactCalculator {

    private final MatchingImpactRepository repository;

    /**
     * @param apartmentId 대상 단지 id(신규 등록이면 등록한 id, 중복 확인 미리보기면 없는 id)
     * @param before      변경 전 매칭 키 값. 신규 등록이면 null
     * @param after       변경 후 매칭 키 값
     * @return 바뀔 수 있는 거래가 없으면 null
     */
    public MatchingImpactWarning estimate(long apartmentId, MatchingKeys before, MatchingKeys after) {
        Objects.requireNonNull(after, "after");
        if (before != null && before.sameKeysAs(after)) {
            return null;
        }
        Set<String> districts = new LinkedHashSet<>();
        if (before != null && before.districtCode() != null) {
            districts.add(before.districtCode());
        }
        if (after.districtCode() != null) {
            districts.add(after.districtCode());
        }
        if (districts.isEmpty()) {
            return null;
        }

        List<ApartmentRow> others = repository.findApartments(districts).stream()
                .filter(row -> row.id() != apartmentId)
                .toList();
        List<ApartmentRow> aliases = repository.findAbsorbedAliases(districts);
        List<MatchRuleRow> rules = repository.findMatchRules();
        ApartmentMatcher current = matcher(others, before == null ? null : before.toRow(apartmentId), aliases, rules);
        ApartmentMatcher changed = matcher(others, after.toRow(apartmentId), aliases, rules);

        Counter counter = new Counter();
        repository.forEachAutoMatchedTransaction(districts, transaction -> {
            AptTradeItem item = readOrNull(transaction.payloadJson());
            if (item == null) {
                if (transaction.apartmentId() == apartmentId && before != null
                        && keyChanged(transaction.matchMethod(), before, after)) {
                    counter.fromThis++;
                    counter.withoutSource++;
                }
                return;
            }
            TradeMatchInput input = input(item);
            if (!Objects.equals(apartmentOf(current.match(input)), apartmentOf(changed.match(input)))) {
                if (transaction.apartmentId() == apartmentId) {
                    counter.fromThis++;
                } else {
                    counter.fromOther++;
                }
            }
        });
        int affected = counter.fromThis + counter.fromOther;
        if (affected == 0) {
            return null;
        }
        return new MatchingImpactWarning(
                MatchingImpactWarning.MATCHING_MAY_CHANGE,
                affected,
                counter.fromThis,
                counter.fromOther,
                counter.withoutSource,
                "이 변경으로 다음 수집에서 매칭이 바뀔 수 있는 저장 거래가 " + affected + "건 있습니다(이 단지 "
                        + counter.fromThis + "건, 다른 단지 " + counter.fromOther + "건). 정기 수집은 최근 3개월을 다시 매칭하고 "
                        + "매칭에 실패한 거래는 결손이 됩니다. 유지하려면 수동 매칭 규칙·재연결로 먼저 고정해 주세요."
        );
    }

    private static ApartmentMatcher matcher(
            List<ApartmentRow> others,
            ApartmentRow target,
            List<ApartmentRow> aliases,
            List<MatchRuleRow> rules
    ) {
        List<ApartmentRow> apartments = new ArrayList<>(others);
        if (target != null) {
            apartments.add(target);
        }
        return new ApartmentMatcher(ApartmentMatchSnapshot.of(apartments, aliases, rules));
    }

    /** 매칭 방식에 해당하는 키가 바뀌었는지. 방식이 없으면(재적재 전 행) 어느 키든 바뀌면 true. */
    private static boolean keyChanged(String matchMethod, MatchingKeys before, MatchingKeys after) {
        if (MatchMethod.ROAD_ADDRESS.name().equals(matchMethod)) {
            return !before.roadKey().equals(after.roadKey());
        }
        if (MatchMethod.NAME.name().equals(matchMethod) || MatchMethod.NAME_PARTIAL.name().equals(matchMethod)) {
            return !before.nameKey().equals(after.nameKey());
        }
        return !before.sameKeysAs(after);
    }

    private static Long apartmentOf(MatchResult result) {
        return result instanceof MatchResult.Matched matched ? matched.apartmentId() : null;
    }

    private static AptTradeItem readOrNull(String payloadJson) {
        if (payloadJson == null) {
            return null;
        }
        try {
            return TradePayloadReader.read(payloadJson);
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    private static TradeMatchInput input(AptTradeItem item) {
        return new TradeMatchInput(
                item.sigunguCode(),
                item.legalDongCode(),
                item.legalDongName(),
                item.aptName(),
                item.aptSeq(),
                item.aptDong(),
                item.roadName(),
                item.roadMainNumber(),
                item.roadSubNumber()
        );
    }

    /**
     * 매칭에 쓰는 단지 값(159 스냅샷 {@link ApartmentRow}와 같은 컬럼).
     *
     * @param districtCode 시군구 코드 5자리(법정동코드 앞 5자리)
     */
    public record MatchingKeys(
            String name,
            String address,
            String dongName,
            String legalDongCode,
            String districtCode
    ) {

        ApartmentRow toRow(long id) {
            return new ApartmentRow(id, name, address, dongName, legalDongCode, districtCode);
        }

        /** 시군구 + 도로명 키(159 도로명 인덱스 키와 같은 구성). 도로명 주소가 아니면 시군구만 남는다. */
        String roadKey() {
            return trim(districtCode) + "|" + RoadAddressKey.fromFullAddress(address);
        }

        /** 법정동 + 정규화 단지명(159 단지명·부분일치 인덱스 키와 같은 구성). */
        String nameKey() {
            return trim(legalDongCode) + "|" + ApartmentNameKey.of(name, dongName);
        }

        boolean sameKeysAs(MatchingKeys other) {
            return roadKey().equals(other.roadKey()) && nameKey().equals(other.nameKey());
        }

        private static String trim(String value) {
            return value == null ? "" : value.trim();
        }
    }

    private static final class Counter {
        private int fromThis;
        private int fromOther;
        private int withoutSource;
    }
}

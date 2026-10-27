package com.ssafy.ssabangpalbang.apartment.admin.matchkey;

import com.ssafy.ssabangpalbang.apartment.admin.matchkey.MatchKeySet.MatchKeyValue;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptTradeItem;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchKeys;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchKeys.Keys;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchSnapshot;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatcher;
import com.ssafy.ssabangpalbang.batch.matching.TradeMatchInput;
import com.ssafy.ssabangpalbang.region.domain.SeoulDistrict;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * 관리자 응답의 매칭 기준 값({@link MatchKeySet}) 계산(S15P31F104-227 후속, 상태 없음). 비교 키는 {@link ApartmentMatchKeys}(매처와
 * 같은 정규화)이고, 여기서는 사람이 읽는 표시 값과 툴팁용 원래 값만 더한다.
 */
public final class MatchKeySets {

    private MatchKeySets() {
    }

    /** 실거래 원문 → 매처 입력. 수집({@code TransactionSyncProcessor})·재처리와 같은 필드 매핑이다. */
    public static TradeMatchInput tradeInput(AptTradeItem item) {
        Objects.requireNonNull(item, "item");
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

    /** 실거래 원문 쪽 기준 값. */
    public static MatchKeySet ofTrade(AptTradeItem item) {
        Keys keys = ApartmentMatchKeys.trade(tradeInput(item));
        String legalDongCode = trim(item.sigunguCode()) + trim(item.legalDongCode());
        return new MatchKeySet(
                new MatchKeyValue(keys.roadKey(), roadDisplay(keys.roadKey()), tradeRoadRaw(item)),
                new MatchKeyValue(
                        keys.legalDongCode(),
                        legalDongDisplay(keys.legalDongCode(), item.legalDongName()),
                        legalDongRaw(item.legalDongName(), legalDongCode)
                ),
                new MatchKeyValue(keys.nameKey(), keys.nameKey(), blankToNull(item.aptName()))
        );
    }

    /**
     * 아파트 행(또는 흡수 별칭) 쪽 기준 값.
     *
     * @param districtCode 시군구 코드 5자리. 흡수 별칭은 대표 아파트 값이다(스냅샷과 같다)
     */
    public static MatchKeySet ofApartment(
            String name,
            String address,
            String dongName,
            String legalDongCode,
            String districtCode
    ) {
        Keys keys = ApartmentMatchKeys.apartment(name, address, dongName, legalDongCode, districtCode);
        return new MatchKeySet(
                new MatchKeyValue(keys.roadKey(), roadDisplay(keys.roadKey()), blankToNull(address)),
                new MatchKeyValue(
                        keys.legalDongCode(),
                        legalDongDisplay(keys.legalDongCode(), dongName),
                        legalDongRaw(dongName, trim(legalDongCode))
                ),
                new MatchKeyValue(keys.nameKey(), keys.nameKey(), blankToNull(name))
        );
    }

    /**
     * 대표 원문을 지금 스냅샷으로 다시 비교한다: 같은 도로명 키·같은 법정동+단지명 키의 아파트와 매처 판정.
     *
     * @param variantCount 묶음 결손의 서로 다른 키 조합 수
     */
    public static MatchKeyCompare compare(AptTradeItem representative, int variantCount, ApartmentMatchSnapshot snapshot) {
        Objects.requireNonNull(snapshot, "snapshot");
        MatchKeySet source = ofTrade(representative);
        List<Long> sameRoad = source.roadAddress().key() == null
                ? List.of()
                : snapshot.roadCandidateIds(
                        representative.sigunguCode(),
                        representative.roadName(),
                        representative.roadMainNumber(),
                        representative.roadSubNumber()
                );
        List<Long> sameName = source.legalDong().key() == null || source.name().key() == null
                ? List.of()
                : snapshot.nameCandidateIds(source.legalDong().key(), source.name().key());
        return new MatchKeyCompare(
                source,
                variantCount,
                sameRoad,
                sameName,
                MatchKeyCompare.Verdict.of(new ApartmentMatcher(snapshot).match(tradeInput(representative)))
        );
    }

    /** 도로명 키 {@code lawd|road|main|sub} → "{구 이름} {road} {main}[-{sub}]". 구 이름이 없으면 시군구 코드 그대로. */
    static String roadDisplay(String roadKey) {
        if (roadKey == null) {
            return null;
        }
        String[] parts = roadKey.split("\\|", -1);
        if (parts.length != 4) {
            return roadKey;
        }
        String district = SeoulDistrict.findByCode(parts[0]).map(SeoulDistrict::getDistrictName).orElse(parts[0]);
        StringBuilder display = new StringBuilder(district).append(' ').append(parts[1]).append(' ').append(parts[2]);
        if (!"0".equals(parts[3])) {
            display.append('-').append(parts[3]);
        }
        return display.toString();
    }

    /** 원문 도로명 원래 값 "{roadNm} {본번}-{부번}"(빈 조각과 그 구분자 생략). 도로명이 없으면 null. */
    private static String tradeRoadRaw(AptTradeItem item) {
        String road = trim(item.roadName());
        if (road.isEmpty()) {
            return null;
        }
        String number = String.join("-", nonBlank(item.roadMainNumber(), item.roadSubNumber()));
        return number.isEmpty() ? road : road + " " + number;
    }

    private static String legalDongDisplay(String key, String dongName) {
        if (key == null) {
            return null;
        }
        String name = trim(dongName);
        return name.isEmpty() ? key : name;
    }

    /** "{이름} ({코드})". 이름이 없으면 코드만, 코드가 없으면 이름만, 둘 다 없으면 null. */
    private static String legalDongRaw(String dongName, String code) {
        String name = trim(dongName);
        String trimmedCode = trim(code);
        if (name.isEmpty()) {
            return trimmedCode.isEmpty() ? null : trimmedCode;
        }
        return trimmedCode.isEmpty() ? name : name + " (" + trimmedCode + ")";
    }

    private static List<String> nonBlank(String... values) {
        return Arrays.stream(values).map(MatchKeySets::trim).filter(value -> !value.isEmpty()).toList();
    }

    private static String blankToNull(String value) {
        String trimmed = trim(value);
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }
}

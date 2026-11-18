package com.ssafy.ssabangpalbang.batch.matching;

import com.ssafy.ssabangpalbang.apartment.dataload.support.RoadAddressKey;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * 매처가 비교하는 세 키(도로명 키, 법정동코드, 정규화 단지명)를 거래·아파트 각각에서 계산한다(S15P31F104-227 후속, 관리자 화면의
 * 매칭 기준 값 비교). 키 형식의 단일 출처이며 {@link ApartmentMatcher#match}·{@link ApartmentMatchSnapshot} 인덱스와 같은 원시 함수
 * 조합이다(매처 동작은 바꾸지 않는다). 거래 쪽 키는 결손 {@code reason_detail}의 {@code keys=[..]} {@code road=}·{@code name=} 값과 같다
 * ({@code name=} = {@code legalDongCode + "|" + nameKey}).
 */
public final class ApartmentMatchKeys {

    private static final Pattern FIVE_DIGITS = Pattern.compile("[0-9]{5}");

    private ApartmentMatchKeys() {
    }

    /**
     * 거래 원문의 키. {@code sggCd}·{@code umdCd}가 5자리 숫자가 아니면 매처가 {@code INVALID_FIELD}로 끝나 어떤 키도 시도하지 않으므로
     * 세 키 모두 null이다.
     */
    public static Keys trade(TradeMatchInput input) {
        Objects.requireNonNull(input, "input");
        String sggCd = ApartmentMatchSnapshot.trim(input.sggCd());
        String umdCd = ApartmentMatchSnapshot.trim(input.umdCd());
        if (!FIVE_DIGITS.matcher(sggCd).matches() || !FIVE_DIGITS.matcher(umdCd).matches()) {
            return Keys.NONE;
        }
        String roadPart = RoadAddressKey.fromParts(input.roadNm(), input.roadNmBonbun(), input.roadNmBubun());
        String roadKey = roadPart.isEmpty() ? null : ApartmentMatchSnapshot.roadKey(sggCd, roadPart);
        String nameKey = ApartmentNameKey.of(input.aptNm(), input.umdNm());
        return new Keys(roadKey, sggCd + umdCd, nameKey.isEmpty() ? null : nameKey);
    }

    /**
     * 아파트 행(또는 흡수 별칭, 시군구는 대표 아파트 값)의 키. 스냅샷 인덱스와 같은 조합이다.
     *
     * @param districtCode 시군구 코드 5자리({@code apartment.district_code})
     */
    public static Keys apartment(
            String name,
            String address,
            String dongName,
            String legalDongCode,
            String districtCode
    ) {
        String lawdCode = ApartmentMatchSnapshot.trim(districtCode);
        String roadPart = RoadAddressKey.fromFullAddress(address);
        String roadKey = lawdCode.isEmpty() || roadPart.isEmpty()
                ? null
                : ApartmentMatchSnapshot.roadKey(lawdCode, roadPart);
        String legalDong = ApartmentMatchSnapshot.trim(legalDongCode);
        String nameKey = ApartmentNameKey.of(name, dongName);
        return new Keys(roadKey, legalDong.isEmpty() ? null : legalDong, nameKey.isEmpty() ? null : nameKey);
    }

    /**
     * 비교 키. 계산할 수 없는 키는 null이다.
     *
     * @param roadKey       {@code {시군구5}|{도로명(공백 제거)}|{본번}|{부번}}
     * @param legalDongCode 법정동코드 10자리(거래: sggCd + umdCd, 아파트: legal_dong_code)
     * @param nameKey       {@link ApartmentNameKey#of(String, String)}
     */
    public record Keys(String roadKey, String legalDongCode, String nameKey) {

        static final Keys NONE = new Keys(null, null, null);
    }
}

package com.ssafy.ssabangpalbang.apartment.dataload.support;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class RoadAddressKeyTest {

    @Test
    void normalizesFullRoadAddresses() {
        assertThat(RoadAddressKey.fromFullAddress("서울특별시 강남구 테헤란로48길 10"))
                .isEqualTo("테헤란로48길|10|0");
        assertThat(RoadAddressKey.fromFullAddress("서울특별시 강남구 학동로 432"))
                .isEqualTo("학동로|432|0");
        assertThat(RoadAddressKey.fromFullAddress("경기도 성남시 분당구 판교로 100-2"))
                .isEqualTo("판교로|100|2");
    }

    @Test
    void returnsEmptyForNonRoadOrMissingFullAddress() {
        assertThat(RoadAddressKey.fromFullAddress("서울특별시 강남구 도곡동 953")).isEmpty();
        assertThat(RoadAddressKey.fromFullAddress("서울 강남구 개포동 12")).isEmpty();
        assertThat(RoadAddressKey.fromFullAddress(null)).isEmpty();
        assertThat(RoadAddressKey.fromFullAddress("")).isEmpty();
    }

    @Test
    void normalizesRoadAddressParts() {
        assertThat(RoadAddressKey.fromParts("학동로", "00432", "00000"))
                .isEqualTo("학동로|432|0");
        assertThat(RoadAddressKey.fromParts("광평로47길", "00017", "00003"))
                .isEqualTo("광평로47길|17|3");
        assertThat(RoadAddressKey.fromParts("학동로", "", "")).isEmpty();
    }

    @Test
    void fullAddressAndPartsProduceSameKey() {
        assertThat(RoadAddressKey.fromFullAddress("서울특별시 강남구 학동로 432"))
                .isEqualTo(RoadAddressKey.fromParts("학동로", "00432", "00000"));
    }

    /**
     * 카카오 주소 검색 road_address.address_name은 시도를 약칭으로 준다("서울 강남구 …"). K-apt·정식 주소와 같은 키여야 한다
     * (2026-10-26 검토 B High).
     */
    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource(delimiter = '|', value = {
            "서울 강남구 개포로 311|서울특별시 강남구 개포로 311|개포로|311|0",
            "부산 해운대구 해운대로 100|부산광역시 해운대구 해운대로 100|해운대로|100|0",
            "대구 수성구 달구벌대로 2450|대구광역시 수성구 달구벌대로 2450|달구벌대로|2450|0",
            "인천 연수구 센트럴로 123|인천광역시 연수구 센트럴로 123|센트럴로|123|0",
            "광주 광산구 첨단중앙로 10|광주광역시 광산구 첨단중앙로 10|첨단중앙로|10|0",
            "대전 유성구 대학로 99|대전광역시 유성구 대학로 99|대학로|99|0",
            "울산 남구 삼산로 1|울산광역시 남구 삼산로 1|삼산로|1|0",
            "세종 한누리대로 2130|세종특별자치시 한누리대로 2130|한누리대로|2130|0",
            "경기 성남시 분당구 판교로 100-2|경기도 성남시 분당구 판교로 100-2|판교로|100|2",
            "경기 광주시 경안로 1|경기도 광주시 경안로 1|경안로|1|0",
            "강원 춘천시 중앙로 1|강원특별자치도 춘천시 중앙로 1|중앙로|1|0",
            "충북 청주시 상당구 상당로 82|충청북도 청주시 상당구 상당로 82|상당로|82|0",
            "충남 천안시 동남구 만남로 1|충청남도 천안시 동남구 만남로 1|만남로|1|0",
            "전북 전주시 완산구 효자로 225|전북특별자치도 전주시 완산구 효자로 225|효자로|225|0",
            "전남 목포시 영산로 1|전라남도 목포시 영산로 1|영산로|1|0",
            "경북 포항시 남구 시청로 1|경상북도 포항시 남구 시청로 1|시청로|1|0",
            "경남 창원시 의창구 중앙대로 151|경상남도 창원시 의창구 중앙대로 151|중앙대로|151|0",
            "제주 제주시 문연로 6|제주특별자치도 제주시 문연로 6|문연로|6|0"
    })
    void stripsShortProvinceNamesFromKakaoAddresses(
            String kakaoAddress,
            String fullAddress,
            String roadName,
            String mainNumber,
            String subNumber
    ) {
        String expected = roadName + "|" + mainNumber + "|" + subNumber;

        assertThat(RoadAddressKey.fromFullAddress(kakaoAddress)).isEqualTo(expected);
        assertThat(RoadAddressKey.fromFullAddress(fullAddress)).isEqualTo(expected);
    }

    @Test
    void oldProvinceNamesAndSpecialSelfGoverningProvincesProduceSameKey() {
        assertThat(RoadAddressKey.fromFullAddress("강원도 춘천시 중앙로 1"))
                .isEqualTo(RoadAddressKey.fromFullAddress("강원특별자치도 춘천시 중앙로 1"));
        assertThat(RoadAddressKey.fromFullAddress("전라북도 전주시 완산구 효자로 225"))
                .isEqualTo(RoadAddressKey.fromFullAddress("전북특별자치도 전주시 완산구 효자로 225"));
        assertThat(RoadAddressKey.fromFullAddress("제주도 제주시 문연로 6"))
                .isEqualTo(RoadAddressKey.fromFullAddress("제주특별자치도 제주시 문연로 6"));
    }

    @Test
    void kakaoAddressMatchesTradeRoadParts() {
        assertThat(RoadAddressKey.fromFullAddress("서울 강남구 개포로 311"))
                .isEqualTo(RoadAddressKey.fromParts("개포로", "00311", "00000"));
        assertThat(RoadAddressKey.fromFullAddress("서울  강남구   언주로7길 6"))
                .isEqualTo(RoadAddressKey.fromParts("언주로7길", "00006", "00000"));
    }
}

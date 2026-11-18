package com.ssafy.ssabangpalbang.batch.transaction;

import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptTradeItem;

/**
 * 테스트용 실거래 API 항목 빌더. 값은 모두 가짜다(실제 API 응답이 아니다).
 * 기본값: 강남구(11680) 역삼동(10100) {@code 백육십로 160} 단지, 2026-09-15, 84.9612㎡, 12층, 101동, 285,000만원.
 */
final class TradeItemFixture {

    String aptName = "백육십테스트아파트";
    String aptSeq = "11680-9160";
    String dealYear = "2026";
    String dealMonth = "9";
    String dealDay = "15";
    String dealAmount = "285,000";
    String exclusiveArea = "84.9612";
    String floor = "12";
    String cancellationType;
    String roadName = "백육십로";
    String roadMainNumber = "00160";
    String roadSubNumber = "00000";
    String sigunguCode = "11680";
    String legalDongCode = "10100";
    String aptDong = "101";
    String cancellationDay;
    String legalDongName = "역삼동";
    String jibun;
    String buildYear;

    static TradeItemFixture trade() {
        return new TradeItemFixture();
    }

    TradeItemFixture aptName(String value) {
        aptName = value;
        return this;
    }

    TradeItemFixture aptSeq(String value) {
        aptSeq = value;
        return this;
    }

    TradeItemFixture dealDay(String value) {
        dealDay = value;
        return this;
    }

    TradeItemFixture dealMonth(String value) {
        dealMonth = value;
        return this;
    }

    TradeItemFixture dealAmount(String value) {
        dealAmount = value;
        return this;
    }

    TradeItemFixture area(String value) {
        exclusiveArea = value;
        return this;
    }

    TradeItemFixture floor(String value) {
        floor = value;
        return this;
    }

    TradeItemFixture canceled(String type, String day) {
        cancellationType = type;
        cancellationDay = day;
        return this;
    }

    TradeItemFixture road(String name, String mainNumber) {
        roadName = name;
        roadMainNumber = mainNumber;
        return this;
    }

    TradeItemFixture sigunguCode(String value) {
        sigunguCode = value;
        return this;
    }

    TradeItemFixture legalDongCode(String value) {
        legalDongCode = value;
        return this;
    }

    TradeItemFixture aptDong(String value) {
        aptDong = value;
        return this;
    }

    /** S15P31F104-207 원문 보관 필드(정규화·매칭에는 쓰지 않는다). */
    TradeItemFixture source(String jibunValue, String buildYearValue) {
        jibun = jibunValue;
        buildYear = buildYearValue;
        return this;
    }

    AptTradeItem build() {
        return new AptTradeItem(
                aptName, aptSeq, dealYear, dealMonth, dealDay, dealAmount, exclusiveArea, floor,
                cancellationType, roadName, roadMainNumber, roadSubNumber, sigunguCode, legalDongCode,
                aptDong, cancellationDay, legalDongName, jibun, buildYear
        );
    }
}

package com.ssafy.ssabangpalbang.apartment.dataload;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class DataLoadPropertiesTest {

    @Test
    void 공공데이터_API_주소의_기본값은_K_apt_후속_버전과_실거래_API다() {
        DataLoadProperties properties = bind(Map.of());

        assertThat(properties.getKaptListUrl())
                .isEqualTo("https://apis.data.go.kr/1613000/AptListService4/getSigunguAptList4");
        assertThat(properties.getKaptBasicInfoUrl())
                .isEqualTo("https://apis.data.go.kr/1613000/AptBasisInfoServiceV5/getAphusBassInfoV5");
        assertThat(properties.getKaptDetailInfoUrl())
                .isEqualTo("https://apis.data.go.kr/1613000/AptBasisInfoServiceV5/getAphusDtlInfoV5");
        assertThat(properties.getAptTradeUrl())
                .isEqualTo("https://apis.data.go.kr/1613000/RTMSDataSvcAptTradeDev/getRTMSDataSvcAptTradeDev");
    }

    @Test
    void 설정한_주소를_쓰고_빈_값이면_기본값을_쓴다() {
        DataLoadProperties properties = bind(Map.of(
                "dataload.kapt-list-url", "https://example.test/AptListService9/getSigunguAptList9",
                "dataload.kapt-basic-info-url", " ",
                "dataload.kapt-detail-info-url", "",
                "dataload.apt-trade-url", " https://example.test/trade "
        ));

        assertThat(properties.getKaptListUrl()).isEqualTo("https://example.test/AptListService9/getSigunguAptList9");
        assertThat(properties.getKaptBasicInfoUrl()).isEqualTo(DataLoadProperties.DEFAULT_KAPT_BASIC_INFO_URL);
        assertThat(properties.getKaptDetailInfoUrl()).isEqualTo(DataLoadProperties.DEFAULT_KAPT_DETAIL_INFO_URL);
        assertThat(properties.getAptTradeUrl()).isEqualTo("https://example.test/trade");
    }

    @Test
    void 호출_간격_기본값은_실거래_120ms_K_apt_2000ms다() {
        DataLoadProperties properties = bind(Map.of());

        assertThat(properties.getRequestDelayMs()).isEqualTo(120);
        assertThat(properties.getKaptRequestDelayMs()).isEqualTo(2000);
    }

    @Test
    void K_apt_호출_간격은_실거래_간격과_따로_바인딩된다() {
        DataLoadProperties properties = bind(Map.of(
                "dataload.request-delay-ms", "0",
                "dataload.kapt-request-delay-ms", "3000"
        ));

        assertThat(properties.getRequestDelayMs()).isZero();
        assertThat(properties.getKaptRequestDelayMs()).isEqualTo(3000);
    }

    private DataLoadProperties bind(Map<String, String> values) {
        return new Binder(new MapConfigurationPropertySource(values))
                .bindOrCreate("dataload", DataLoadProperties.class);
    }
}

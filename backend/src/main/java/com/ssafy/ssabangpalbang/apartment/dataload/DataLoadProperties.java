package com.ssafy.ssabangpalbang.apartment.dataload;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * 공공데이터·카카오 적재 클라이언트 공용 설정({@code dataload.*}): 호출 간격·타임아웃·공공데이터 API 주소.
 * 옛 {@code dataload}/{@code dataload-tx} 프로필 적재기와 그 설정(sigungu-codes, deal-year-months, dry-run)은
 * S15P31F104-163에서 제거했다. 적재 대상·기간은 {@code batch.ingest.*}와 파이프라인 요청이 정한다.
 *
 * <p>공공데이터포털은 API 버전을 올리면서 옛 operation을 폐기한다(2026-10 {@code AptListService3}·
 * {@code AptBasisInfoServiceV4} 폐기). 주소는 operation까지 포함한 전체 URL이며, 다음 교체 때 응답 필드가 같으면
 * 환경변수만 바꾸면 된다. 빈 값이면 기본값을 쓴다(compose의 {@code ${VAR:-}} 전달 대비).
 *
 * <p>호출 간격은 둘이다. {@code request-delay-ms}는 실거래(RTMS)·카카오, {@code kapt-request-delay-ms}는 K-apt
 * 단지목록·기본정보·상세정보다. K-apt V4·V5는 연속 호출이 빠르면 HTTP 200 + 게이트웨이 봉투
 * {@code returnReasonCode=04}를 준다(2026-10-27 실측: 0.15초 전부 실패, 약 1초 약 70% 성공, 3초 전부 성공).
 * 0 이하면 간격을 두지 않는다.
 */
@ConfigurationProperties(prefix = "dataload")
public class DataLoadProperties {

    public static final String DEFAULT_KAPT_LIST_URL =
            "https://apis.data.go.kr/1613000/AptListService4/getSigunguAptList4";
    public static final String DEFAULT_KAPT_BASIC_INFO_URL =
            "https://apis.data.go.kr/1613000/AptBasisInfoServiceV5/getAphusBassInfoV5";
    public static final String DEFAULT_KAPT_DETAIL_INFO_URL =
            "https://apis.data.go.kr/1613000/AptBasisInfoServiceV5/getAphusDtlInfoV5";
    public static final String DEFAULT_APT_TRADE_URL =
            "https://apis.data.go.kr/1613000/RTMSDataSvcAptTradeDev/getRTMSDataSvcAptTradeDev";

    private long requestDelayMs = 120;
    private long kaptRequestDelayMs = 2000;
    private Duration connectTimeout = Duration.ofSeconds(5);
    private Duration readTimeout = Duration.ofSeconds(15);
    private String kaptListUrl = DEFAULT_KAPT_LIST_URL;
    private String kaptBasicInfoUrl = DEFAULT_KAPT_BASIC_INFO_URL;
    private String kaptDetailInfoUrl = DEFAULT_KAPT_DETAIL_INFO_URL;
    private String aptTradeUrl = DEFAULT_APT_TRADE_URL;

    public long getRequestDelayMs() {
        return requestDelayMs;
    }

    public void setRequestDelayMs(long requestDelayMs) {
        this.requestDelayMs = requestDelayMs;
    }

    /** K-apt 단지목록·기본정보·상세정보 API 호출 간격(ms). 실거래 API 간격과 따로 둔다. */
    public long getKaptRequestDelayMs() {
        return kaptRequestDelayMs;
    }

    public void setKaptRequestDelayMs(long kaptRequestDelayMs) {
        this.kaptRequestDelayMs = kaptRequestDelayMs;
    }

    public Duration getConnectTimeout() {
        return connectTimeout;
    }

    public void setConnectTimeout(Duration connectTimeout) {
        this.connectTimeout = connectTimeout;
    }

    public Duration getReadTimeout() {
        return readTimeout;
    }

    public void setReadTimeout(Duration readTimeout) {
        this.readTimeout = readTimeout;
    }

    /** K-apt 시군구 단지목록 API 전체 URL(operation 포함). */
    public String getKaptListUrl() {
        return orDefault(kaptListUrl, DEFAULT_KAPT_LIST_URL);
    }

    public void setKaptListUrl(String kaptListUrl) {
        this.kaptListUrl = kaptListUrl;
    }

    /** K-apt 단지 기본정보 API 전체 URL(operation 포함). */
    public String getKaptBasicInfoUrl() {
        return orDefault(kaptBasicInfoUrl, DEFAULT_KAPT_BASIC_INFO_URL);
    }

    public void setKaptBasicInfoUrl(String kaptBasicInfoUrl) {
        this.kaptBasicInfoUrl = kaptBasicInfoUrl;
    }

    /** K-apt 단지 상세정보 API 전체 URL(operation 포함). */
    public String getKaptDetailInfoUrl() {
        return orDefault(kaptDetailInfoUrl, DEFAULT_KAPT_DETAIL_INFO_URL);
    }

    public void setKaptDetailInfoUrl(String kaptDetailInfoUrl) {
        this.kaptDetailInfoUrl = kaptDetailInfoUrl;
    }

    /** 국토부 아파트 매매 실거래 API 전체 URL(operation 포함). */
    public String getAptTradeUrl() {
        return orDefault(aptTradeUrl, DEFAULT_APT_TRADE_URL);
    }

    public void setAptTradeUrl(String aptTradeUrl) {
        this.aptTradeUrl = aptTradeUrl;
    }

    private static String orDefault(String value, String defaultValue) {
        return value == null || value.isBlank() ? defaultValue : value.trim();
    }
}

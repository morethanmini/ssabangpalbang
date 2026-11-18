package com.ssafy.ssabangpalbang.batch.integration;

import com.ssafy.ssabangpalbang.apartment.dataload.client.AptListClient;
import com.ssafy.ssabangpalbang.apartment.dataload.client.AptTradeClient;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptBasisInfo;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptListItem;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptTradeItem;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.TradeFetchResult;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;
import org.testcontainers.containers.PostgreSQLContainer;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * S15P31F104-164 통합 테스트 픽스처. 값은 모두 가짜다(실제 공공데이터·카카오 API 응답이 아니다). 서비스 키를 쓰지 않는다.
 *
 * <ul>
 *   <li>실거래 응답은 {@code batch/fixtures/trade-*.xml} 템플릿으로 XML 페이지(1,000건 단위)를 만들고, 실제
 *       {@link AptTradeClient}가 {@link MockRestServiceServer}로 받아 해석한 결과를 돌려준다. 그래서 페이지 수·
 *       {@code totalCount} 검증은 운영과 같은 코드가 한다(1,350건 → 2페이지).</li>
 *   <li>단지목록 응답은 {@code batch/fixtures/apartment-list-*.json} 템플릿을 실제 {@link AptListClient}로 해석한다.</li>
 *   <li>지역: 강남구 {@code 11680}(역삼동 {@code 10100}, 도로 {@code 백육십사로}),
 *       서초구 {@code 11650}(서초동 {@code 10800}, 도로 {@code 백육십사서초로}). 단지 n의 도로명 주소는 {@code 도로 n}이다.</li>
 *   <li>단지코드 {@code T164-{lawd}-{nnn}}, 실거래 aptSeq {@code T164{G|S}-{n}}(미매칭은 {@code T164{G|S}U-{n}}).
 *       정리는 {@code T164} 접두사로 한다.</li>
 * </ul>
 */
final class IngestFixtures {

    static final String PREFIX = "T164";
    static final String AUG = "202608";
    static final String SEP = "202609";

    private static final String FIXTURE_DIR = "batch/fixtures/";
    private static final MediaType XML_UTF_8 = new MediaType("application", "xml", StandardCharsets.UTF_8);
    private static final int PAGE_SIZE = 1000;
    private static final Pattern COMPLEX_CODE = Pattern.compile("T164-(\\d{5})-(\\d{3})");
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{(\\w+)}}");

    private IngestFixtures() {
    }

    /** 가짜 지역. 단지명·도로명은 다른 테스트 데이터와 겹치지 않는 값이다. */
    enum District {
        GANGNAM("11680", "강남구", "역삼동", "10100", "백육십사로", "백육십사강남단지", "G"),
        SEOCHO("11650", "서초구", "서초동", "10800", "백육십사서초로", "백육십사서초단지", "S");

        final String lawdCode;
        final String guName;
        final String dongName;
        final String umdCode;
        final String roadName;
        final String apartmentNamePrefix;
        final String seqLetter;

        District(
                String lawdCode,
                String guName,
                String dongName,
                String umdCode,
                String roadName,
                String apartmentNamePrefix,
                String seqLetter
        ) {
            this.lawdCode = lawdCode;
            this.guName = guName;
            this.dongName = dongName;
            this.umdCode = umdCode;
            this.roadName = roadName;
            this.apartmentNamePrefix = apartmentNamePrefix;
            this.seqLetter = seqLetter;
        }

        String legalDongCode() {
            return lawdCode + umdCode;
        }

        String complexCode(int number) {
            return "%s-%s-%03d".formatted(PREFIX, lawdCode, number);
        }

        String apartmentName(int number) {
            return apartmentNamePrefix + number;
        }

        String roadAddress(int number) {
            return "서울특별시 " + guName + " " + roadName + " " + number;
        }

        String aptSeq(int number) {
            return PREFIX + seqLetter + "-" + number;
        }

        String unmatchedAptSeq(int number) {
            return PREFIX + seqLetter + "U-" + number;
        }

        static District ofLawdCode(String lawdCode) {
            for (District district : values()) {
                if (district.lawdCode.equals(lawdCode)) {
                    return district;
                }
            }
            throw new IllegalArgumentException("픽스처 지역이 아닙니다: " + lawdCode);
        }
    }

    // ---------------------------------------------------------------------
    // Postgres·정리
    // ---------------------------------------------------------------------

    static void registerPostgres(DynamicPropertyRegistry registry, PostgreSQLContainer<?> postgres) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.flyway.locations", () -> "classpath:db/migration");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.data.redis.host", () -> "127.0.0.1");
        registry.add("spring.data.redis.port", () -> 6379);
        registry.add("spring.kafka.bootstrap-servers", () -> "127.0.0.1:9092");
    }

    /** 원장·결손·규칙은 전부, 실거래·아파트는 픽스처 접두사 행만 지운다. */
    static void cleanup(JdbcTemplate jdbcTemplate) {
        jdbcTemplate.update("DELETE FROM ingest_gap");
        jdbcTemplate.update("DELETE FROM transaction_ingest_task");
        jdbcTemplate.update("DELETE FROM apartment_ingest_task");
        jdbcTemplate.update("DELETE FROM apartment_match_rule");
        jdbcTemplate.update("DELETE FROM apartment_transaction WHERE apt_seq LIKE 'T164%'");
        jdbcTemplate.update("DELETE FROM apartment WHERE complex_code LIKE 'T164%'");
    }

    /** 지정한 Job 이름의 Batch 메타(실행·Step·컨텍스트·파라미터·인스턴스)를 지운다. */
    static void deleteBatchMetadata(JdbcTemplate jdbcTemplate, List<String> jobNames) {
        String executionIds = """
                SELECT e.job_execution_id FROM batch_job_execution e
                JOIN batch_job_instance i ON i.job_instance_id = e.job_instance_id
                WHERE i.job_name = ?
                """;
        String stepIds = "SELECT step_execution_id FROM batch_step_execution WHERE job_execution_id IN ("
                + executionIds + ")";
        for (String jobName : jobNames) {
            jdbcTemplate.update("DELETE FROM batch_step_execution_context WHERE step_execution_id IN (" + stepIds + ")",
                    jobName);
            jdbcTemplate.update("DELETE FROM batch_step_execution WHERE job_execution_id IN (" + executionIds + ")",
                    jobName);
            jdbcTemplate.update("DELETE FROM batch_job_execution_context WHERE job_execution_id IN ("
                    + executionIds + ")", jobName);
            jdbcTemplate.update("DELETE FROM batch_job_execution_params WHERE job_execution_id IN ("
                    + executionIds + ")", jobName);
            jdbcTemplate.update("""
                    DELETE FROM batch_job_execution WHERE job_instance_id IN (
                        SELECT job_instance_id FROM batch_job_instance WHERE job_name = ?
                    )
                    """, jobName);
            jdbcTemplate.update("DELETE FROM batch_job_instance WHERE job_name = ?", jobName);
        }
    }

    // ---------------------------------------------------------------------
    // 아파트
    // ---------------------------------------------------------------------

    /** 아파트 Job 없이 단지를 직접 넣는다. 값은 아파트 Job이 같은 픽스처로 만드는 행과 같다. */
    static List<Long> seedApartments(JdbcTemplate jdbcTemplate, District district, int count) {
        List<Long> ids = new ArrayList<>();
        for (int number = 1; number <= count; number++) {
            ids.add(jdbcTemplate.queryForObject("""
                    INSERT INTO apartment (
                        complex_code, name, address, district_code, district_name, dong_name, legal_dong_code,
                        longitude, latitude
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, 127.03, 37.50)
                    RETURNING id
                    """, Long.class,
                    district.complexCode(number), district.apartmentName(number), district.roadAddress(number),
                    district.lawdCode, district.guName, district.dongName, district.legalDongCode()
            ));
        }
        return ids;
    }

    /** 단지목록 API 항목 {@code count}건(JSON 픽스처를 실제 {@link AptListClient}로 해석한 결과). */
    static List<AptListItem> apartmentList(District district, int count) {
        List<AptListItem> items = new ArrayList<>();
        for (int number = 1; number <= count; number++) {
            items.add(new AptListItem(
                    district.complexCode(number), district.apartmentName(number), district.legalDongCode(),
                    district.guName, district.dongName
            ));
        }
        return parseApartmentList(district.lawdCode, items);
    }

    static List<AptListItem> parseApartmentList(String lawdCode, List<AptListItem> items) {
        String itemTemplate = resource("apartment-list-item.json").strip();
        List<String> rendered = new ArrayList<>();
        for (AptListItem item : items) {
            rendered.add(render(itemTemplate, Map.of(
                    "kaptCode", json(item.kaptCode()),
                    "kaptName", json(item.kaptName()),
                    "bjdCode", json(item.bjdCode()),
                    "as2", json(item.as2()),
                    "as3", json(item.as3())
            )));
        }
        String body = render(resource("apartment-list-response.json"), Map.of(
                "items", String.join(",", rendered),
                "totalCount", Integer.toString(items.size())
        ));
        RestTemplate restTemplate = new RestTemplate();
        MockRestServiceServer server = MockRestServiceServer.bindTo(restTemplate).build();
        server.expect(requestTo(containsString("sigunguCode=" + lawdCode)))
                .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
        List<AptListItem> parsed = new AptListClient(restTemplate, "", 0).findBySigunguCode(lawdCode);
        server.verify();
        return parsed;
    }

    /** 단지 기본정보(기본값). 픽스처 단지코드가 아니면 비어 있다. */
    static Optional<AptBasisInfo> basisInfo(String complexCode) {
        if (complexCode == null) {
            return Optional.empty();
        }
        Matcher matcher = COMPLEX_CODE.matcher(complexCode);
        if (!matcher.matches()) {
            return Optional.empty();
        }
        District district = District.ofLawdCode(matcher.group(1));
        int number = Integer.parseInt(matcher.group(2));
        return Optional.of(new AptBasisInfo(
                district.roadAddress(number),
                "서울특별시 " + district.guName + " " + district.dongName + " " + number,
                "100",
                "20050301"
        ));
    }

    // ---------------------------------------------------------------------
    // 실거래
    // ---------------------------------------------------------------------

    /** 단지 {@code apartmentNumber}(1부터)에 도로명 주소로 매칭되는 거래. 계약일은 그 달 15일, 101동. */
    static AptTradeItem matchedTrade(District district, int apartmentNumber, String dealYm, int floor) {
        return new AptTradeItem(
                district.apartmentName(apartmentNumber),
                district.aptSeq(apartmentNumber),
                dealYm.substring(0, 4),
                Integer.toString(Integer.parseInt(dealYm.substring(4))),
                "15",
                "100,000",
                "84.9612",
                Integer.toString(floor),
                null,
                district.roadName,
                "%05d".formatted(apartmentNumber),
                "00000",
                district.lawdCode,
                district.umdCode,
                "101",
                null,
                district.dongName
        );
    }

    /**
     * 매칭 거래 {@code count}건. i번째(0부터)는 단지 {@code i % apartmentCount + 1}, 층 {@code i / apartmentCount + 1}이라
     * dedup_key가 모두 다르다.
     */
    static List<AptTradeItem> matchedTrades(District district, int apartmentCount, int count, String dealYm) {
        List<AptTradeItem> trades = new ArrayList<>();
        for (int index = 0; index < count; index++) {
            trades.add(matchedTrade(district, index % apartmentCount + 1, dealYm, index / apartmentCount + 1));
        }
        return trades;
    }

    /** K-apt 미등록 가정(어느 단계에서도 후보가 없는) 거래. 사유는 {@code APARTMENT_NOT_FOUND}. */
    static AptTradeItem unmatchedTrade(District district, int number, String dealYm) {
        return new AptTradeItem(
                "미등록" + number + "호",
                district.unmatchedAptSeq(number),
                dealYm.substring(0, 4),
                Integer.toString(Integer.parseInt(dealYm.substring(4))),
                "20",
                "90,000",
                "59.9",
                "7",
                null,
                "없는길",
                "%05d".formatted(number),
                "00000",
                district.lawdCode,
                district.umdCode,
                "",
                null,
                district.dongName
        );
    }

    static List<AptTradeItem> unmatchedTrades(District district, int count, String dealYm) {
        List<AptTradeItem> trades = new ArrayList<>();
        for (int number = 1; number <= count; number++) {
            trades.add(unmatchedTrade(district, number, dealYm));
        }
        return trades;
    }

    /** 237/231/6: 단지 231개에 매칭되는 거래 231건 + 미매칭 6건(앞쪽에 섞는다). */
    static List<AptTradeItem> trades237(District district, String dealYm) {
        List<AptTradeItem> trades = new ArrayList<>(unmatchedTrades(district, 6, dealYm));
        trades.addAll(matchedTrades(district, 231, 231, dealYm));
        return trades;
    }

    /** 정정: 거래금액만 바꾼다(dedup_key 그대로). */
    static AptTradeItem withPrice(AptTradeItem item, String dealAmount) {
        return new AptTradeItem(
                item.aptName(), item.aptSeq(), item.dealYear(), item.dealMonth(), item.dealDay(), dealAmount,
                item.exclusiveArea(), item.floor(), item.cancellationType(), item.roadName(), item.roadMainNumber(),
                item.roadSubNumber(), item.sigunguCode(), item.legalDongCode(), item.aptDong(),
                item.cancellationDay(), item.legalDongName()
        );
    }

    /** 해제: {@code cdealType}·{@code cdealDay}만 채운다(dedup_key 그대로). */
    static AptTradeItem canceled(AptTradeItem item, String cancellationDay) {
        return new AptTradeItem(
                item.aptName(), item.aptSeq(), item.dealYear(), item.dealMonth(), item.dealDay(), item.dealAmount(),
                item.exclusiveArea(), item.floor(), "O", item.roadName(), item.roadMainNumber(),
                item.roadSubNumber(), item.sigunguCode(), item.legalDongCode(), item.aptDong(),
                cancellationDay, item.legalDongName()
        );
    }

    /** aptSeq를 바꾼다(빈 값이면 키를 만들 수 없어 {@code INVALID_FIELD}, {@code RAW:} 키). */
    static AptTradeItem withAptSeq(AptTradeItem item, String aptSeq) {
        return new AptTradeItem(
                item.aptName(), aptSeq, item.dealYear(), item.dealMonth(), item.dealDay(), item.dealAmount(),
                item.exclusiveArea(), item.floor(), item.cancellationType(), item.roadName(), item.roadMainNumber(),
                item.roadSubNumber(), item.sigunguCode(), item.legalDongCode(), item.aptDong(),
                item.cancellationDay(), item.legalDongName()
        );
    }

    /** 단지명·도로명을 바꾼다(복수 후보 만들기용). */
    static AptTradeItem withNameAndRoad(AptTradeItem item, String aptName, String roadName, String roadMainNumber) {
        return new AptTradeItem(
                aptName, item.aptSeq(), item.dealYear(), item.dealMonth(), item.dealDay(), item.dealAmount(),
                item.exclusiveArea(), item.floor(), item.cancellationType(), roadName, roadMainNumber,
                item.roadSubNumber(), item.sigunguCode(), item.legalDongCode(), item.aptDong(),
                item.cancellationDay(), item.legalDongName()
        );
    }

    /**
     * 실거래 API 응답. {@code items}를 1,000건씩 XML 페이지로 만들고(0건이면 {@code totalCount=0} 1페이지),
     * 실제 {@link AptTradeClient}가 해석한 결과를 돌려준다.
     */
    static TradeFetchResult tradeResponse(String lawdCode, String dealYm, List<AptTradeItem> items) {
        RestTemplate restTemplate = new RestTemplate();
        MockRestServiceServer server = MockRestServiceServer.bindTo(restTemplate).build();
        int pages = Math.max(1, (items.size() + PAGE_SIZE - 1) / PAGE_SIZE);
        for (int page = 1; page <= pages; page++) {
            List<AptTradeItem> pageItems = items.subList(
                    Math.min(items.size(), (page - 1) * PAGE_SIZE),
                    Math.min(items.size(), page * PAGE_SIZE)
            );
            server.expect(requestTo(containsString("pageNo=" + page + "&")))
                    .andRespond(withSuccess(tradePageXml(pageItems, items.size(), page), XML_UTF_8));
        }
        TradeFetchResult result = new AptTradeClient(restTemplate, "", 0).fetch(lawdCode, dealYm);
        server.verify();
        return result;
    }

    static String tradePageXml(List<AptTradeItem> pageItems, int totalCount, int pageNo) {
        String itemTemplate = resource("trade-item.xml");
        StringBuilder items = new StringBuilder();
        for (AptTradeItem item : pageItems) {
            items.append(render(itemTemplate, Map.ofEntries(
                    Map.entry("aptDong", xml(item.aptDong())),
                    Map.entry("aptNm", xml(item.aptName())),
                    Map.entry("aptSeq", xml(item.aptSeq())),
                    Map.entry("cdealDay", xml(item.cancellationDay())),
                    Map.entry("cdealType", xml(item.cancellationType())),
                    Map.entry("dealAmount", xml(item.dealAmount())),
                    Map.entry("dealDay", xml(item.dealDay())),
                    Map.entry("dealMonth", xml(item.dealMonth())),
                    Map.entry("dealYear", xml(item.dealYear())),
                    Map.entry("excluUseAr", xml(item.exclusiveArea())),
                    Map.entry("floor", xml(item.floor())),
                    Map.entry("roadNm", xml(item.roadName())),
                    Map.entry("roadNmBonbun", xml(item.roadMainNumber())),
                    Map.entry("roadNmBubun", xml(item.roadSubNumber())),
                    Map.entry("sggCd", xml(item.sigunguCode())),
                    Map.entry("umdCd", xml(item.legalDongCode())),
                    Map.entry("umdNm", xml(item.legalDongName()))
            )));
        }
        return render(resource("trade-response.xml"), Map.of(
                "items", items.toString(),
                "pageNo", Integer.toString(pageNo),
                "totalCount", Integer.toString(totalCount)
        ));
    }

    // ---------------------------------------------------------------------
    // 템플릿
    // ---------------------------------------------------------------------

    private static String render(String template, Map<String, String> values) {
        Matcher matcher = PLACEHOLDER.matcher(template);
        StringBuilder result = new StringBuilder();
        while (matcher.find()) {
            String value = values.get(matcher.group(1));
            if (value == null) {
                throw new IllegalArgumentException("픽스처 자리 값이 없습니다: " + matcher.group(1));
            }
            matcher.appendReplacement(result, Matcher.quoteReplacement(value));
        }
        matcher.appendTail(result);
        return result.toString();
    }

    private static String resource(String name) {
        try (InputStream input = new ClassPathResource(FIXTURE_DIR + name).getInputStream()) {
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new UncheckedIOException("픽스처를 읽지 못했습니다: " + name, exception);
        }
    }

    private static String xml(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static String json(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}

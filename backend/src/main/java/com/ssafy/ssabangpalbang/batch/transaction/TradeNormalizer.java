package com.ssafy.ssabangpalbang.batch.transaction;

import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptTradeItem;
import com.ssafy.ssabangpalbang.batch.gap.GapReasonCode;
import com.ssafy.ssabangpalbang.batch.gap.RawGapKey;
import com.ssafy.ssabangpalbang.batch.matching.MatchMethod;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 실거래 API 항목 1건을 저장 값과 {@code dedup_key}로 바꾸거나, 결손 사유로 분류한다(docs/BATCH_INGEST.md 2·3절).
 *
 * <ul>
 *   <li>{@code dedup_key} = {@code aptSeq|계약일(yyyy-MM-dd)|전용면적(소수 2자리 HALF_UP)|층|aptDong}.
 *       값이 없는 면적·층·동은 빈 문자열이다.</li>
 *   <li>키를 만들 수 없으면(aptSeq 없음·20자 초과, aptDong 30자 초과, 계약일 없음·날짜 아님, 키 200자 초과)
 *       {@code INVALID_FIELD}, {@code gap_key}는 {@code RAW:} 키다.</li>
 *   <li>가격(필수)·면적·층 숫자를 해석하지 못하면 {@code PARSE_ERROR}, {@code gap_key}는 dedup_key다.
 *       가격을 NULL로 저장하지 않는다.</li>
 *   <li>해제 = {@code cdealType}이 비어 있지 않음. 해제일 {@code cdealDay}({@code yy.MM.dd})를 해석하지 못하면
 *       해제일만 NULL이다(결손 아님).</li>
 * </ul>
 */
public final class TradeNormalizer {

    static final int MAX_APT_SEQ_LENGTH = 20;
    static final int MAX_APT_DONG_LENGTH = 30;
    static final int MAX_DEDUP_KEY_LENGTH = 200;
    // exclusive_area NUMERIC(8,2): 정수부 6자리까지
    private static final int MAX_AREA_INTEGER_DIGITS = 6;
    // cdealDay 원문 형식 가정(yy.MM.dd, 예: 26.09.20). 실제 응답으로 확인하기 전이다(160 Ask First).
    private static final Pattern CANCELLATION_DAY = Pattern.compile("(\\d{2})\\.(\\d{2})\\.(\\d{2})");
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    private TradeNormalizer() {
    }

    public static Result normalize(AptTradeItem item) {
        Objects.requireNonNull(item, "item");
        String aptSeq = trim(item.aptSeq());
        if (aptSeq.isEmpty()) {
            return invalid(item, "aptSeq가 비어 있습니다.");
        }
        if (aptSeq.length() > MAX_APT_SEQ_LENGTH) {
            return invalid(item, "aptSeq가 " + MAX_APT_SEQ_LENGTH + "자를 넘습니다.");
        }
        String aptDong = trim(item.aptDong());
        if (aptDong.length() > MAX_APT_DONG_LENGTH) {
            return invalid(item, "aptDong이 " + MAX_APT_DONG_LENGTH + "자를 넘습니다.");
        }
        LocalDate dealDate = dealDate(item.dealYear(), item.dealMonth(), item.dealDay());
        if (dealDate == null) {
            return invalid(item, "계약일(dealYear·dealMonth·dealDay)이 없거나 날짜가 아닙니다.");
        }

        List<String> parseErrors = new ArrayList<>();
        String rawArea = trim(item.exclusiveArea());
        BigDecimal area = null;
        if (!rawArea.isEmpty()) {
            area = exclusiveArea(rawArea);
            if (area == null) {
                parseErrors.add("excluUseAr");
            }
        }
        String rawFloor = trim(item.floor());
        Integer floor = null;
        if (!rawFloor.isEmpty()) {
            floor = floor(rawFloor);
            if (floor == null) {
                parseErrors.add("floor");
            }
        }
        Long price = price(item.dealAmount());
        if (price == null) {
            parseErrors.add("dealAmount");
        }

        String dedupKey = aptSeq + "|" + dealDate + "|"
                + (area != null ? area.toPlainString() : rawArea) + "|"
                + (floor != null ? floor.toString() : rawFloor) + "|"
                + aptDong;
        if (dedupKey.length() > MAX_DEDUP_KEY_LENGTH) {
            return invalid(item, "dedup_key가 " + MAX_DEDUP_KEY_LENGTH + "자를 넘습니다.");
        }
        if (!parseErrors.isEmpty()) {
            return new Invalid(
                    GapReasonCode.PARSE_ERROR,
                    dedupKey,
                    "숫자로 해석하지 못한 필드: " + String.join(", ", parseErrors)
            );
        }

        boolean canceled = !trim(item.cancellationType()).isEmpty();
        return new Normalized(
                dedupKey,
                aptSeq,
                aptDong,
                dealDate,
                area,
                price,
                floor,
                canceled,
                canceled ? cancellationDay(item.cancellationDay()) : null
        );
    }

    /**
     * 결손 payload(실거래)이자 원문 보관 payload(207). 161 재처리가 이 값만으로 다시 정규화·매칭할 수 있도록 API 원문
     * 필드명을 쓴다. 값은 앞뒤 공백을 제거하고 빈 값은 뺀다(RAW 키 규칙, BATCH_INGEST 3.3). 서비스 키는 들어가지 않는다.
     * 207에서 {@code jibun}·{@code buildYear}를 더했다(검수용 원문, 정규화·매칭에는 쓰지 않는다).
     */
    public static Map<String, String> payload(AptTradeItem item) {
        Map<String, String> payload = keyPayload(item);
        put(payload, "jibun", item.jibun());
        put(payload, "buildYear", item.buildYear());
        return payload;
    }

    /**
     * {@code RAW:} 결손 키를 계산하는 payload: 160 계약 17개 필드만 쓴다. 207에서 payload에 더한 {@code jibun}·{@code buildYear}를
     * 키에서 빼, 같은 거래의 RAW 키가 기능 배포 전후로 바뀌지 않게 한다(바뀌면 같은 결손이 PENDING 2행이 된다).
     */
    static Map<String, String> keyPayload(AptTradeItem item) {
        Map<String, String> payload = new LinkedHashMap<>();
        put(payload, "sggCd", item.sigunguCode());
        put(payload, "umdCd", item.legalDongCode());
        put(payload, "umdNm", item.legalDongName());
        put(payload, "aptNm", item.aptName());
        put(payload, "aptSeq", item.aptSeq());
        put(payload, "aptDong", item.aptDong());
        put(payload, "dealYear", item.dealYear());
        put(payload, "dealMonth", item.dealMonth());
        put(payload, "dealDay", item.dealDay());
        put(payload, "dealAmount", item.dealAmount());
        put(payload, "excluUseAr", item.exclusiveArea());
        put(payload, "floor", item.floor());
        put(payload, "cdealType", item.cancellationType());
        put(payload, "cdealDay", item.cancellationDay());
        put(payload, "roadNm", item.roadName());
        put(payload, "roadNmBonbun", item.roadMainNumber());
        put(payload, "roadNmBubun", item.roadSubNumber());
        return payload;
    }

    /** {@code cdealDay}({@code yy.MM.dd}) → 날짜. 형식이 다르거나 없는 날짜면 null. 연도는 2000년대로 본다. */
    static LocalDate cancellationDay(String value) {
        Matcher matcher = CANCELLATION_DAY.matcher(trim(value));
        if (!matcher.matches()) {
            return null;
        }
        try {
            return LocalDate.of(
                    2000 + Integer.parseInt(matcher.group(1)),
                    Integer.parseInt(matcher.group(2)),
                    Integer.parseInt(matcher.group(3))
            );
        } catch (DateTimeException exception) {
            return null;
        }
    }

    private static LocalDate dealDate(String year, String month, String day) {
        String y = trim(year);
        String m = trim(month);
        String d = trim(day);
        if (y.isEmpty() || m.isEmpty() || d.isEmpty()) {
            return null;
        }
        try {
            return LocalDate.of(Integer.parseInt(y), Integer.parseInt(m), Integer.parseInt(d));
        } catch (NumberFormatException | DateTimeException exception) {
            return null;
        }
    }

    private static BigDecimal exclusiveArea(String value) {
        try {
            BigDecimal area = new BigDecimal(value).setScale(2, RoundingMode.HALF_UP);
            if (area.signum() < 0 || area.precision() - area.scale() > MAX_AREA_INTEGER_DIGITS) {
                return null;
            }
            return area;
        } catch (NumberFormatException | ArithmeticException exception) {
            return null;
        }
    }

    private static Integer floor(String value) {
        try {
            return Integer.valueOf(value);
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private static Long price(String value) {
        String normalized = WHITESPACE.matcher(trim(value).replace(",", "")).replaceAll("");
        if (normalized.isEmpty()) {
            return null;
        }
        try {
            long price = Long.parseLong(normalized);
            return price < 0 ? null : price;
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private static Invalid invalid(AptTradeItem item, String detail) {
        return new Invalid(GapReasonCode.INVALID_FIELD, RawGapKey.of(keyPayload(item)), detail);
    }

    private static void put(Map<String, String> payload, String key, String value) {
        String trimmed = trim(value);
        if (!trimmed.isEmpty()) {
            payload.put(key, trimmed);
        }
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }

    /** 정규화 결과. 저장 대상({@link Normalized}) 또는 결손({@link Invalid}). */
    public sealed interface Result permits Normalized, Invalid {
    }

    /**
     * @param exclusiveArea 소수 2자리. 원문에 없으면 null
     * @param floor         원문에 없으면 null
     * @param canceledDate  해제가 아니거나 해제일을 해석하지 못하면 null
     */
    public record Normalized(
            String dedupKey,
            String aptSeq,
            String aptDong,
            LocalDate dealDate,
            BigDecimal exclusiveArea,
            long price,
            Integer floor,
            boolean canceled,
            LocalDate canceledDate
    ) implements Result {

        public TransactionRow toRow(long apartmentId, MatchMethod matchMethod, String matcherVersion) {
            return new TransactionRow(
                    apartmentId, dealDate, exclusiveArea, price, floor, canceled, canceledDate,
                    aptSeq, aptDong, matchMethod, matcherVersion
            );
        }
    }

    /**
     * @param gapKey dedup_key, 계산할 수 없으면 {@code RAW:} 키
     */
    public record Invalid(GapReasonCode reason, String gapKey, String detail) implements Result {
    }
}

package com.ssafy.ssabangpalbang.chatbot.service;

import com.ssafy.ssabangpalbang.chatbot.client.ChatbotAiAnswerResponse;
import com.ssafy.ssabangpalbang.chatbot.repository.ChatbotSourceReferenceRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * AI 답변 출처를 저장하기 전에 서버가 검증·정리한다(BE-001 근거 계약 v2 「서버 출처 검증」).
 *
 * <p>AI는 검색 결과로 출처를 만들고 LLM은 번호만 고르지만, 서버는 그 결과를 믿지 않고 한 번 더 거른다.
 * 가리키는 리포트가 이 단지의 완료 리포트가 아니거나, 웹 주소가 안전한 절대 주소가 아니거나, 유형이 맞지 않는
 * 출처는 버린다. 출처가 있었는데 모두 버려지면 근거 있는 답변으로 표시하지 않는다(NONE).</p>
 *
 * <p>{@code retrievedAt}(조회 시점)은 서버가 AI 응답을 받은 시각으로 기록한다. 조회는 그 호출 안에서 끝나므로
 * 실제 조회 시각의 상한이다. {@code sourceAt}(기준 시점)은 ISO 날짜·일시로 읽힐 때만 남긴다.</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ChatbotSourceValidator {

    static final String NONE_BASIS_TYPE = "NONE";
    static final int MAX_URL_LENGTH = 2048;
    /** 답변 하나의 출처 상한. 넘는 항목은 버린다(깨진 응답이 큰 IN 목록·저장을 만들지 않게). */
    static final int MAX_SOURCES = 20;
    static final int MAX_TITLE_LENGTH = 300;
    static final int MAX_SECTION_LABEL_LENGTH = 100;
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private final ChatbotSourceReferenceRepository referenceRepository;

    /** 저장되는 출처 한 건. 키 이름은 기존 {@code sources_json}과 같고 {@code retrievedAt}만 더한다. */
    public record StoredSource(
            String sourceType,
            Long sourceId,
            Long reportId,
            String title,
            String sectionLabel,
            String url,
            String sourceAt,
            String retrievedAt,
            ChatbotAiAnswerResponse.TransactionFilter transactionFilter
    ) {
    }

    /** 검증 결과. {@code reportIds}는 검증을 통과한 리포트 출처의 ID다. */
    public record Result(
            String basisType,
            String basisLabel,
            List<StoredSource> sources,
            List<Long> reportIds
    ) {
    }

    enum DropReason {
        NULL_ENTRY, UNKNOWN_TYPE, INVALID_TITLE, REPORT_ID_MISMATCH, REPORT_NOT_IN_APARTMENT,
        UNSAFE_URL, TOO_MANY
    }

    enum Kind { REPORT, WEB, REAL_ESTATE_TRANSACTION }

    public Result validate(Long apartmentId, ChatbotAiAnswerResponse response, Instant retrievedAt) {
        List<ChatbotAiAnswerResponse.Source> all = response.sourcesOrEmpty();
        List<ChatbotAiAnswerResponse.Source> given = all.size() > MAX_SOURCES ? all.subList(0, MAX_SOURCES) : all;
        String retrieved = retrievedAt.atZone(SEOUL).toOffsetDateTime()
                .truncatedTo(ChronoUnit.SECONDS)
                .format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
        Set<Long> validReports = referenceRepository.findDoneReportIds(apartmentId, given.stream()
                .filter(Objects::nonNull)
                .filter(source -> Kind.REPORT.name().equals(source.sourceType()))
                .map(ChatbotAiAnswerResponse.Source::reportId)
                .filter(Objects::nonNull)
                .distinct()
                .toList());

        Map<DropReason, Integer> dropped = new EnumMap<>(DropReason.class);
        if (all.size() > given.size()) {
            dropped.put(DropReason.TOO_MANY, all.size() - given.size());
        }
        List<StoredSource> kept = new ArrayList<>();
        for (ChatbotAiAnswerResponse.Source source : given) {
            DropReason reason = dropReason(source, validReports);
            if (reason != null) {
                dropped.merge(reason, 1, Integer::sum);
                continue;
            }
            kept.add(normalize(source, retrieved));
        }
        if (!dropped.isEmpty()) {
            // 출처 내용(URL·제목)은 남기지 않는다.
            log.warn("AI 출처 일부를 버렸습니다. apartmentId={}, kept={}, dropped={}", apartmentId, kept.size(), dropped);
        }

        boolean allDropped = !all.isEmpty() && kept.isEmpty();
        return new Result(
                allDropped ? NONE_BASIS_TYPE : response.basisType(),
                allDropped ? null : response.basisLabel(),
                List.copyOf(kept),
                kept.stream()
                        .filter(source -> Kind.REPORT.name().equals(source.sourceType()))
                        .map(StoredSource::reportId)
                        .toList()
        );
    }

    private static DropReason dropReason(ChatbotAiAnswerResponse.Source source, Set<Long> validReports) {
        if (source == null) {
            return DropReason.NULL_ENTRY;
        }
        Kind kind = kindOf(source.sourceType());
        if (kind == null) {
            return DropReason.UNKNOWN_TYPE;
        }
        if (displayableTitleOrNull(source.title()) == null) {
            return DropReason.INVALID_TITLE;
        }
        return switch (kind) {
            case REPORT -> {
                if (source.reportId() == null
                        || (source.sourceId() != null && !source.sourceId().equals(source.reportId()))) {
                    yield DropReason.REPORT_ID_MISMATCH;
                }
                yield validReports.contains(source.reportId()) ? null : DropReason.REPORT_NOT_IN_APARTMENT;
            }
            case WEB -> isSafeWebUrl(source.url()) ? null : DropReason.UNSAFE_URL;
            case REAL_ESTATE_TRANSACTION -> null;
        };
    }

    /** 유형에 맞지 않는 필드는 버리고, 형식이 맞지 않는 기준 시점은 null로 둔다. */
    private static StoredSource normalize(ChatbotAiAnswerResponse.Source source, String retrievedAt) {
        Kind kind = kindOf(source.sourceType());
        return new StoredSource(
                source.sourceType(),
                kind == Kind.REPORT ? source.sourceId() : null,
                kind == Kind.REPORT ? source.reportId() : null,
                displayableTitleOrNull(source.title()),
                displayableLabelOrNull(source.sectionLabel()),
                kind == Kind.WEB ? source.url() : null,
                isoTimeOrNull(source.sourceAt()),
                retrievedAt,
                kind == Kind.REAL_ESTATE_TRANSACTION ? source.transactionFilter() : null
        );
    }

    /**
     * 화면에 보일 제목. 숨은 서식 문자(U+202E 방향 바꿈, U+200B·U+200D 폭 없음 등)는 지우고 제어 문자는 공백으로 바꾼다
     * (이모지 결합 문자 때문에 정상 출처를 버리지 않도록 버리지 않고 정리한다). 정리 뒤 비었거나 300자를 넘으면 null이다.
     */
    static String displayableTitleOrNull(String title) {
        String cleaned = cleanText(title);
        return cleaned == null || cleaned.length() > MAX_TITLE_LENGTH ? null : cleaned;
    }

    /** 항목 라벨도 같은 방식으로 정리하고, 비었거나 100자를 넘으면 null이다. */
    static String displayableLabelOrNull(String label) {
        String cleaned = cleanText(label);
        return cleaned == null || cleaned.length() > MAX_SECTION_LABEL_LENGTH ? null : cleaned;
    }

    private static String cleanText(String value) {
        if (value == null) {
            return null;
        }
        StringBuilder cleaned = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (Character.getType(c) == Character.FORMAT) {
                continue;
            }
            cleaned.append(Character.isISOControl(c) ? ' ' : c);
        }
        String result = cleaned.toString().strip();
        return result.isEmpty() ? null : result;
    }

    private static Kind kindOf(String sourceType) {
        if (sourceType == null) {
            return null;
        }
        for (Kind kind : Kind.values()) {
            if (kind.name().equals(sourceType)) {
                return kind;
            }
        }
        return null;
    }

    static boolean isSafeWebUrl(String value) {
        if (value == null || value.isBlank() || value.length() > MAX_URL_LENGTH) {
            return false;
        }
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            // 양방향·폭 없는 문자(U+202E, U+200B 등)로 화면에 보이는 주소를 속이지 못하게 한다.
            // 역슬래시는 브라우저가 '/'로 읽어 호스트를 바꿀 수 있어 거부한다.
            if (Character.isWhitespace(c) || Character.isISOControl(c)
                    || Character.getType(c) == Character.FORMAT || c == '\\') {
                return false;
            }
        }
        // java.net.URI는 실제 검색 결과 주소(쿼리의 '|', 한글 도메인, '_' 호스트)를 거절해서 쓰지 않는다.
        // 스킴과 호스트만 직접 확인한다.
        String lower = value.toLowerCase(Locale.ROOT);
        int schemeEnd = lower.startsWith("https://") ? 8 : lower.startsWith("http://") ? 7 : -1;
        if (schemeEnd < 0) {
            return false;
        }
        int authorityEnd = value.length();
        for (int i = schemeEnd; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '/' || c == '?' || c == '#') {
                authorityEnd = i;
                break;
            }
        }
        String authority = value.substring(schemeEnd, authorityEnd);
        if (authority.isEmpty() || authority.indexOf('@') >= 0) {
            return false;
        }
        int portStart = authority.lastIndexOf(':');
        String host = portStart >= 0 ? authority.substring(0, portStart) : authority;
        String port = portStart >= 0 ? authority.substring(portStart + 1) : "";
        if (host.isEmpty() || host.startsWith(".") || host.startsWith("-")) {
            return false;
        }
        for (int i = 0; i < host.length(); i++) {
            char c = host.charAt(i);
            if (!(Character.isLetterOrDigit(c) || c == '-' || c == '.' || c == '_')) {
                return false;
            }
        }
        for (int i = 0; i < port.length(); i++) {
            if (!Character.isDigit(port.charAt(i)) || port.length() > 5) {
                return false;
            }
        }
        return portStart < 0 || !port.isEmpty();
    }

    static String isoTimeOrNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            LocalDate.parse(value);
            return value;
        } catch (DateTimeParseException ignored) {
            // 날짜가 아니면 일시를 시도한다.
        }
        try {
            OffsetDateTime.parse(value);
            return value;
        } catch (DateTimeParseException ignored) {
            // 오프셋 없는 일시를 시도한다.
        }
        try {
            LocalDateTime.parse(value);
            return value;
        } catch (DateTimeParseException ignored) {
            return null;
        }
    }
}

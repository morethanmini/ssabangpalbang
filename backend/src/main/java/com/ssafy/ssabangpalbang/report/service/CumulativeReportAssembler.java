package com.ssafy.ssabangpalbang.report.service;

import com.ssafy.ssabangpalbang.report.domain.ReportSummarySource;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.report.dto.response.CumulativeReportResponse;
import com.ssafy.ssabangpalbang.report.repository.CumulativeReportQueryRepository.SourceRow;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * AI-011(S15P31F104-49) 같은 단지 방문 리포트를 규칙으로 합친다. 모델을 쓰지 않고 리포트에 이미 있는
 * 제목·요약·분야별 요약과 의견 수만 쓴다(참여자 의견 문장·근거 기록은 읽지 않는다).
 *
 * <ul>
 *   <li>반복: 같은 분야에 주의(또는 좋다는) 의견이 있었던 방문이 2번 이상</li>
 *   <li>상충: 같은 분야에 좋다는 의견과 주의 의견이 모두 있었음(한 방문 안이든 여러 방문에 걸쳐서든)</li>
 *   <li>최근 변화: 의견이 있었던 직전 방문일과 최근 방문일을 비교(같은 날 방문은 한 날로 묶음). 주의 → 주의 없음이면
 *       IMPROVED, 주의 없음 → 주의 생김이면 WORSENED</li>
 *   <li>새 관찰: 방문일이 2개 이상인데 그 분야 의견이 최근 방문일에만 있음</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CumulativeReportAssembler {

    static final String REPEATED_CAUTION = "REPEATED_CAUTION";
    static final String REPEATED_POSITIVE = "REPEATED_POSITIVE";
    static final String CONFLICTING = "CONFLICTING";
    static final String NEW_IN_LATEST = "NEW_IN_LATEST";
    static final String IMPROVED = "IMPROVED";
    static final String WORSENED = "WORSENED";

    private static final String SUMMARY_CATEGORY = "현장 총평";
    private static final int MAX_COUNT = 100_000;
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy년 M월 d일");
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    /** 분야 이름 맞추기·정렬·신호 규칙을 바꾸면 올린다. 같은 출처여도 결과가 달라지므로 출처 버전에 섞는다. */
    static final String RULE_VERSION = "v1";

    /**
     * 예전 리포트의 분야 이름을 지금 체크리스트 분야 이름으로 맞춘다. 2026-10-28 운영 리포트에서 확인한 이름이며
     * {@code JdbcPastReportCautionReader.LEGACY_CATEGORY_ALIASES}와 같은 목록이다.
     */
    static final Map<String, String> LEGACY_CATEGORY_NAMES = Map.ofEntries(
            Map.entry("단지환경", "단지 외부"),
            Map.entry("주차환경", "주차·차량"),
            Map.entry("상권·생활편의", "생활 편의"),
            Map.entry("생활환경", "생활 편의"),
            Map.entry("교통", "교통 접근"),
            Map.entry("소음환경", "소음·환경"),
            Map.entry("교육환경", "교육·보육"),
            Map.entry("학군", "교육·보육"),
            Map.entry("보행환경", "보행 환경"),
            Map.entry("보행", "보행 환경"),
            Map.entry("안전", "안전·재난")
    );

    private final ObjectMapper objectMapper;

    public CumulativeReportResponse assemble(
            Long apartmentId,
            List<SourceRow> rows,
            Instant generatedAt,
            int refreshingSourceCount
    ) {
        List<ParsedVisit> visits = new ArrayList<>();
        for (SourceRow row : rows) {
            parse(row).ifPresent(visits::add);
        }
        return assembleParsed(apartmentId, visits, generatedAt, refreshingSourceCount);
    }

    static CumulativeReportResponse assembleParsed(
            Long apartmentId,
            List<ParsedVisit> parsedVisits,
            Instant generatedAt,
            int refreshingSourceCount
    ) {
        OffsetDateTime generated = generatedAt.atZone(SEOUL).toOffsetDateTime();
        List<ParsedVisit> newestFirst = parsedVisits.stream()
                .sorted(Comparator.comparing(ParsedVisit::visitedOn).reversed()
                        .thenComparing(Comparator.comparingLong(ParsedVisit::reportId).reversed()))
                .toList();
        if (newestFirst.isEmpty()) {
            return new CumulativeReportResponse(apartmentId, 0, null, null, List.of(), List.of(),
                    generated, null, CumulativeReportResponse.ACCESS_SCOPE_ACTIVE_MEMBER, refreshingSourceCount);
        }
        ParsedVisit latest = newestFirst.get(0);

        Map<String, List<CumulativeReportResponse.Entry>> entriesByCategory = new LinkedHashMap<>();
        for (ParsedVisit visit : newestFirst) {
            Map<String, CumulativeReportResponse.Entry> merged = new LinkedHashMap<>();
            for (ParsedCategory category : visit.categories()) {
                String name = canonicalName(category.name());
                if (name == null) {
                    continue;
                }
                // 예전 이름과 지금 이름이 한 리포트에 같이 있으면 한 방문으로 합친다.
                merged.merge(name, entry(visit, category), CumulativeReportAssembler::mergeEntry);
            }
            merged.forEach((name, entry) ->
                    entriesByCategory.computeIfAbsent(name, ignored -> new ArrayList<>()).add(entry));
        }

        long visitDateCount = newestFirst.stream().map(ParsedVisit::visitedOn).distinct().count();
        List<CumulativeReportResponse.Category> categories = new ArrayList<>();
        entriesByCategory.forEach((name, entries) ->
                categories.add(category(name, entries, latest, visitDateCount)));
        categories.sort(Comparator
                .comparing((CumulativeReportResponse.Category c) -> needsAttention(c) ? 0 : 1)
                .thenComparing(c -> -c.entries().size())
                .thenComparing(CumulativeReportResponse.Category::category));

        return new CumulativeReportResponse(
                apartmentId,
                newestFirst.size(),
                newestFirst.get(newestFirst.size() - 1).visitedOn(),
                latest.visitedOn(),
                newestFirst.stream()
                        .map(v -> new CumulativeReportResponse.Visit(v.reportId(), v.visitedOn(), v.title(), v.summary(),
                                v.completedAt() == null ? null : v.completedAt().atZone(SEOUL).toOffsetDateTime()))
                        .toList(),
                List.copyOf(categories),
                generated,
                sourceVersion(newestFirst),
                CumulativeReportResponse.ACCESS_SCOPE_ACTIVE_MEMBER,
                refreshingSourceCount
        );
    }

    /**
     * 규칙 버전과 출처 리포트 ID·방문일·완료 시각으로 만든 버전(BE-014). 출처가 빠지거나 더해지거나 다시 생성되거나
     * 규칙이 바뀌면 바뀐다. 읽을 수 없어 뺀 리포트는 결과에도 없으므로 버전에도 넣지 않는다. 내용 원문은 넣지 않는다.
     */
    static String sourceVersion(List<ParsedVisit> visits) {
        StringBuilder key = new StringBuilder(RULE_VERSION).append('|');
        visits.stream()
                .sorted(Comparator.comparingLong(ParsedVisit::reportId))
                .forEach(v -> key.append(v.reportId()).append(':').append(v.visitedOn()).append(':')
                        .append(v.completedAt() == null ? "" : v.completedAt().getEpochSecond() + "." + v.completedAt().getNano())
                        .append(';'));
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(key.toString().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest, 0, 8);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private static CumulativeReportResponse.Category category(
            String name,
            List<CumulativeReportResponse.Entry> newestFirst,
            ParsedVisit latestVisit,
            long visitDateCount
    ) {
        List<CumulativeReportResponse.Entry> withOpinion = newestFirst.stream()
                .filter(e -> e.positiveOpinionCount() > 0 || e.cautionOpinionCount() > 0)
                .toList();
        long cautionVisits = withOpinion.stream().filter(e -> e.cautionOpinionCount() > 0).count();
        long positiveVisits = withOpinion.stream().filter(e -> e.positiveOpinionCount() > 0).count();

        List<String> signals = new ArrayList<>();
        if (cautionVisits >= 2) {
            signals.add(REPEATED_CAUTION);
        }
        if (positiveVisits >= 2) {
            signals.add(REPEATED_POSITIVE);
        }
        if (cautionVisits > 0 && positiveVisits > 0) {
            signals.add(CONFLICTING);
        }
        // 같은 날 여러 스터디가 다녀온 방문은 앞뒤가 없으므로 날짜 단위로 묶어 비교한다. 같은 날 안의 차이는 상충으로만 본다.
        Map<LocalDate, int[]> countsByDate = new LinkedHashMap<>();
        for (CumulativeReportResponse.Entry entry : withOpinion) {
            int[] counts = countsByDate.computeIfAbsent(entry.visitedOn(), ignored -> new int[2]);
            counts[0] += entry.positiveOpinionCount();
            counts[1] += entry.cautionOpinionCount();
        }
        List<LocalDate> opinionDates = List.copyOf(countsByDate.keySet());
        boolean latestDateHasOpinion = !opinionDates.isEmpty()
                && opinionDates.get(0).equals(latestVisit.visitedOn());

        if (visitDateCount >= 2 && opinionDates.size() == 1 && latestDateHasOpinion) {
            signals.add(NEW_IN_LATEST);
        }

        String recentChange = null;
        if (opinionDates.size() >= 2 && latestDateHasOpinion) {
            int latestCaution = countsByDate.get(opinionDates.get(0))[1];
            int previousCaution = countsByDate.get(opinionDates.get(1))[1];
            if (previousCaution > 0 && latestCaution == 0) {
                recentChange = IMPROVED;
            } else if (previousCaution == 0 && latestCaution > 0) {
                recentChange = WORSENED;
            }
        }

        return new CumulativeReportResponse.Category(
                name,
                List.copyOf(signals),
                recentChange,
                note(signals, recentChange, withOpinion.size(), cautionVisits, positiveVisits, latestVisit.visitedOn()),
                List.copyOf(newestFirst)
        );
    }

    /** 사실처럼 단정하지 않고 "몇 번의 방문에서 어떤 의견이 나왔다"만 말한다. */
    static String note(
            List<String> signals,
            String recentChange,
            int opinionVisits,
            long cautionVisits,
            long positiveVisits,
            LocalDate latestVisitedOn
    ) {
        List<String> parts = new ArrayList<>();
        if (signals.contains(REPEATED_CAUTION)) {
            parts.add("의견이 있었던 방문 " + opinionVisits + "번 중 " + cautionVisits + "번 주의 의견이 나왔어요.");
        } else if (signals.contains(REPEATED_POSITIVE)) {
            parts.add("의견이 있었던 방문 " + opinionVisits + "번 중 " + positiveVisits + "번 좋다는 의견이 나왔어요.");
        }
        if (signals.contains(CONFLICTING)) {
            parts.add("좋다는 의견과 주의 의견이 함께 있어요.");
        }
        String latest = DATE.format(latestVisitedOn);
        if (IMPROVED.equals(recentChange)) {
            parts.add("직전 방문과 달리 최근 방문(" + latest + ")에서는 주의 의견이 없었어요.");
        } else if (WORSENED.equals(recentChange)) {
            parts.add("직전 방문과 달리 최근 방문(" + latest + ")에서 주의 의견이 나왔어요.");
        }
        if (signals.contains(NEW_IN_LATEST)) {
            parts.add("최근 방문(" + latest + ")에서 처음 의견이 나온 분야예요.");
        }
        return parts.isEmpty() ? null : String.join(" ", parts);
    }

    private static boolean needsAttention(CumulativeReportResponse.Category category) {
        return category.signals().contains(REPEATED_CAUTION)
                || category.signals().contains(CONFLICTING)
                || category.recentChange() != null;
    }

    static String canonicalName(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String trimmed = raw.trim();
        if (SUMMARY_CATEGORY.equals(trimmed)) {
            return null;
        }
        return LEGACY_CATEGORY_NAMES.getOrDefault(trimmed, trimmed);
    }

    private static CumulativeReportResponse.Entry entry(ParsedVisit visit, ParsedCategory category) {
        return new CumulativeReportResponse.Entry(
                visit.reportId(),
                visit.visitedOn(),
                category.summary(),
                category.positiveCount(),
                category.cautionCount()
        );
    }

    private static CumulativeReportResponse.Entry mergeEntry(
            CumulativeReportResponse.Entry a,
            CumulativeReportResponse.Entry b
    ) {
        String summary = a.summary() == null ? b.summary()
                : b.summary() == null ? a.summary()
                : a.summary() + " " + b.summary();
        return new CumulativeReportResponse.Entry(
                a.reportId(),
                a.visitedOn(),
                summary,
                Math.min(a.positiveOpinionCount() + b.positiveOpinionCount(), MAX_COUNT),
                Math.min(a.cautionOpinionCount() + b.cautionOpinionCount(), MAX_COUNT)
        );
    }

    /** 읽을 수 없는 리포트 JSON은 그 리포트만 빼고 계속한다. 로그에는 리포트 ID만 남긴다. */
    Optional<ParsedVisit> parse(SourceRow row) {
        if (row.visitedOn() == null || row.resultJson() == null || row.resultJson().isBlank()) {
            return Optional.empty();
        }
        try {
            JsonNode root = objectMapper.readTree(row.resultJson());
            if (root == null || !root.isObject()) {
                log.warn("누적 리포트 원본 JSON이 객체가 아닙니다. reportId={}", row.reportId());
                return Optional.empty();
            }
            List<ParsedCategory> categories = new ArrayList<>();
            JsonNode categoryNodes = root.get("categories");
            if (categoryNodes != null && categoryNodes.isArray()) {
                for (JsonNode node : categoryNodes) {
                    if (node.isObject()) {
                        categories.add(new ParsedCategory(
                                text(node.get("category")),
                                // 의견이 부족한 분야(dataSufficient=false)의 요약은 AI 서버 고정 문장이라 보이지 않는다.
                                // 의견 수는 실제 기록이라 그대로 둔다.
                                insufficient(node) ? null : text(node.get("summary")),
                                count(node.get("positiveOpinionCount")),
                                count(node.get("cautionOpinionCount"))
                        ));
                    }
                }
            }
            return Optional.of(new ParsedVisit(
                    row.reportId(),
                    row.visitedOn(),
                    row.completedAt(),
                    text(root.get("title")),
                    visitSummary(row, text(root.get("summary"))),
                    List.copyOf(categories)
            ));
        } catch (JsonProcessingException exception) {
            log.warn("누적 리포트 원본 JSON을 읽지 못했습니다. reportId={}", row.reportId());
            return Optional.empty();
        }
    }

    /** 리포트 결과 계약(ReportGenerationResultRequest.Category)에서 dataSufficient는 필수다. 없으면 숨기지 않는다. */
    private static boolean insufficient(JsonNode category) {
        JsonNode sufficient = category.get("dataSufficient");
        return sufficient != null && sufficient.isBoolean() && !sufficient.booleanValue();
    }

    /** AI 없이 만든 리포트(STATIC)의 요약은 고정 문장이라 방문 요약으로 내보내지 않는다. */
    private static String visitSummary(SourceRow row, String summary) {
        return ReportSummarySource.of(row.generationMode(), summary).isStatic() ? null : summary;
    }

    private static String text(JsonNode node) {
        return node != null && node.isTextual() ? node.textValue() : null;
    }

    /** 숫자가 아닌 의견 수(예전·수동 데이터)는 0으로 본다. */
    private static int count(JsonNode node) {
        if (node == null || !node.isNumber()) {
            return 0;
        }
        double value = node.asDouble();
        if (value <= 0) {
            return 0;
        }
        return (int) Math.min(value, MAX_COUNT);
    }

    record ParsedVisit(long reportId, LocalDate visitedOn, Instant completedAt, String title, String summary,
                       List<ParsedCategory> categories) {
    }

    record ParsedCategory(String name, String summary, int positiveCount, int cautionCount) {
    }
}

package com.ssafy.ssabangpalbang.fieldvisit.repository;

import com.ssafy.ssabangpalbang.fieldvisit.catalog.ChecklistCatalog;
import com.ssafy.ssabangpalbang.fieldvisit.catalog.ChecklistCatalogItem;
import com.ssafy.ssabangpalbang.fieldvisit.catalog.PastReportCaution;
import com.ssafy.ssabangpalbang.fieldvisit.catalog.PastReportCautionReader;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * AI-010(S15P31F104-47) 같은 단지 과거 리포트의 분류별 주의 의견 수를 읽는다.
 *
 * <ul>
 *   <li>열람 가능한 리포트만: 생성 완료(DONE)이고 스터디가 삭제·취소되지 않음, 스터디·단지·임장 세션이 맞음
 *       (리포트 상세 source_valid와 같은 기준). 열람 기준이 바뀌면 함께 고친다.</li>
 *   <li>숫자가 아닌 의견 수(예전·수동 데이터)는 0으로 보고 그 행만 무시한다. 한 리포트 때문에 단지 전체 신호가 빠지지 않게 한다.</li>
 *   <li>지금 임장 중인 스터디의 리포트는 뺀다. 최근 리포트 {@value #RECENT_REPORT_LIMIT}개만 본다.</li>
 *   <li>리포트 원문·참여자 의견 문장은 읽지 않고 분류별 집계 숫자만 쓴다.</li>
 *   <li>분류 이름은 카탈로그 분류 제목으로 맞추고, 예전 리포트의 다른 이름은 {@link #LEGACY_CATEGORY_ALIASES}로 맞춘다.
 *       현장 총평(SUM)과 맞출 수 없는 이름은 버린다.</li>
 * </ul>
 */
@Repository
@RequiredArgsConstructor
public class JdbcPastReportCautionReader implements PastReportCautionReader {

    static final int RECENT_REPORT_LIMIT = 10;
    private static final String SUMMARY_CATEGORY = "SUM";

    /** 2026-10-28 운영 리포트에서 확인한 예전 분류 이름. */
    static final Map<String, String> LEGACY_CATEGORY_ALIASES = Map.ofEntries(
            Map.entry("단지환경", "EXT"),
            Map.entry("주차환경", "PRK"),
            Map.entry("상권·생활편의", "CON"),
            Map.entry("생활환경", "CON"),
            Map.entry("교통", "TRN"),
            Map.entry("소음환경", "ENV"),
            Map.entry("교육환경", "EDU"),
            Map.entry("학군", "EDU"),
            Map.entry("보행환경", "PED"),
            Map.entry("보행", "PED"),
            Map.entry("안전", "SAF")
    );

    private static final String SQL = """
            WITH recent AS (
                SELECT r.id,
                       r.result_json -> 'categories' AS categories,
                       (fs.started_at AT TIME ZONE 'Asia/Seoul')::date AS visited_on
                FROM report r
                JOIN study s ON s.id = r.study_id
                JOIN field_session fs ON fs.id = r.field_session_id
                WHERE r.apartment_id = :apartmentId
                  AND r.status = 'DONE'
                  AND r.study_id <> :excludeStudyId
                  AND s.apartment_id = r.apartment_id
                  AND fs.study_id = r.study_id
                  AND s.deleted_at IS NULL
                  AND s.canceled_at IS NULL
                  AND s.status <> 'CANCELED'
                  AND jsonb_typeof(r.result_json -> 'categories') = 'array'
                ORDER BY r.completed_at DESC, r.id DESC
                LIMIT :limit
            )
            SELECT recent.id AS report_id,
                   recent.visited_on,
                   category ->> 'category' AS category,
                   CASE WHEN jsonb_typeof(category -> 'cautionOpinionCount') = 'number'
                        THEN LEAST((category ->> 'cautionOpinionCount')::numeric, 100000)::int
                        ELSE 0 END AS caution_count,
                   CASE WHEN jsonb_typeof(category -> 'positiveOpinionCount') = 'number'
                        THEN LEAST((category ->> 'positiveOpinionCount')::numeric, 100000)::int
                        ELSE 0 END AS positive_count
            FROM recent, jsonb_array_elements(recent.categories) AS category
            WHERE jsonb_typeof(category) = 'object'
            """;

    private final JdbcClient jdbc;

    @Override
    public Map<String, PastReportCaution> read(Long apartmentId, Long excludeStudyId, ChecklistCatalog catalog) {
        if (apartmentId == null || catalog == null) {
            return Map.of();
        }
        List<Row> rows = jdbc.sql(SQL)
                .param("apartmentId", apartmentId)
                .param("excludeStudyId", excludeStudyId == null ? -1L : excludeStudyId)
                .param("limit", RECENT_REPORT_LIMIT)
                .query((rs, rowNum) -> new Row(
                        rs.getLong("report_id"),
                        rs.getObject("visited_on", LocalDate.class),
                        rs.getString("category"),
                        rs.getInt("caution_count"),
                        rs.getInt("positive_count")
                ))
                .list();
        return aggregate(rows, categoryCodesByTitle(catalog));
    }

    static Map<String, PastReportCaution> aggregate(List<Row> rows, Map<String, String> codesByTitle) {
        Map<String, Set<Long>> cautionReports = new LinkedHashMap<>();
        Map<String, LocalDate> lastVisit = new HashMap<>();
        Set<String> positiveSeen = new HashSet<>();
        for (Row row : rows) {
            String code = categoryCode(row.category(), codesByTitle);
            if (code == null || row.visitedOn() == null) {
                continue;
            }
            if (row.positiveCount() > 0) {
                positiveSeen.add(code);
            }
            if (row.cautionCount() <= 0) {
                continue;
            }
            cautionReports.computeIfAbsent(code, ignored -> new HashSet<>()).add(row.reportId());
            lastVisit.merge(code, row.visitedOn(), (a, b) -> a.isAfter(b) ? a : b);
        }
        Map<String, PastReportCaution> result = new LinkedHashMap<>();
        cautionReports.forEach((code, reports) -> result.put(code, new PastReportCaution(
                code, reports.size(), lastVisit.get(code), positiveSeen.contains(code)
        )));
        return Map.copyOf(result);
    }

    private static String categoryCode(String title, Map<String, String> codesByTitle) {
        if (title == null) {
            return null;
        }
        String trimmed = title.trim();
        String code = codesByTitle.getOrDefault(trimmed, LEGACY_CATEGORY_ALIASES.get(trimmed));
        return SUMMARY_CATEGORY.equals(code) ? null : code;
    }

    static Map<String, String> categoryCodesByTitle(ChecklistCatalog catalog) {
        Map<String, String> codes = new HashMap<>();
        for (ChecklistCatalogItem item : catalog.items()) {
            if (item.categoryTitle() != null && item.categoryCode() != null) {
                codes.putIfAbsent(item.categoryTitle().trim(), item.categoryCode());
            }
        }
        return codes;
    }

    record Row(long reportId, LocalDate visitedOn, String category, int cautionCount, int positiveCount) {
    }
}

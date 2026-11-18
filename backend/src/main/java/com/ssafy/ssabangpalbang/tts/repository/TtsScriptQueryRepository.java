package com.ssafy.ssabangpalbang.tts.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * 팔방이 문장 재료를 읽는다. 체크리스트 제목은 서비스가 만든 항목(AI 선택·기본 양식)만 읽고,
 * 직접 추가했거나 출처를 모르는 항목은 제목 대신 개수로만 말한다.
 */
@Repository
@RequiredArgsConstructor
public class TtsScriptQueryRepository {

    private static final String READABLE_SOURCE = "ci.item_source IN ('AI_SELECTED', 'DEFAULT_TEMPLATE')";

    private final JdbcTemplate jdbcTemplate;

    public record ChecklistLine(String title, boolean readable, boolean checked) {
    }

    public record VisitStats(List<ChecklistLine> items, int photos, int recordings) {
    }

    /** 이 리포트의 임장에 참여해 내 체크리스트가 있을 때만 값을 준다. */
    public Optional<VisitStats> findVisitStats(Long reportId, Long memberId) {
        List<Long> sessions = jdbcTemplate.queryForList("""
                SELECT r.field_session_id
                FROM report r
                JOIN checklist c ON c.session_id = r.field_session_id AND c.member_id = ?
                WHERE r.id = ?
                """, Long.class, memberId, reportId);
        if (sessions.isEmpty() || sessions.get(0) == null) {
            return Optional.empty();
        }
        Long sessionId = sessions.get(0);
        List<ChecklistLine> items = jdbcTemplate.query("""
                SELECT ci.title,
                       (%s) AS readable,
                       (COALESCE(a.is_completed, FALSE) OR EXISTS (
                            SELECT 1 FROM field_record fr
                            WHERE fr.checklist_item_id = ci.id AND fr.deleted_at IS NULL
                       )) AS checked
                FROM checklist_item ci
                JOIN checklist c ON c.id = ci.checklist_id
                LEFT JOIN checklist_answer a ON a.checklist_item_id = ci.id
                WHERE c.session_id = ? AND c.member_id = ?
                ORDER BY ci.display_order
                """.formatted(READABLE_SOURCE),
                (rs, rowNum) -> new ChecklistLine(
                        rs.getString("title"), rs.getBoolean("readable"), rs.getBoolean("checked")
                ),
                sessionId, memberId);
        Map<String, Integer> records = jdbcTemplate.query("""
                SELECT source_type, count(*) AS cnt
                FROM field_record
                WHERE session_id = ? AND author_id = ? AND deleted_at IS NULL
                  AND source_type IN ('PHOTO', 'STT')
                GROUP BY source_type
                """,
                (rs, rowNum) -> Map.entry(rs.getString("source_type"), rs.getInt("cnt")),
                sessionId, memberId).stream().collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
        return Optional.of(new VisitStats(items, records.getOrDefault("PHOTO", 0), records.getOrDefault("STT", 0)));
    }

    /** 읽어도 되는 체크리스트 항목 제목(id → 제목). */
    public Map<Long, String> findReadableTitles(Collection<Long> checklistItemIds) {
        if (checklistItemIds.isEmpty()) {
            return Map.of();
        }
        String placeholders = checklistItemIds.stream().map(id -> "?").collect(Collectors.joining(","));
        return jdbcTemplate.query("""
                SELECT ci.id, ci.title FROM checklist_item ci
                WHERE ci.id IN (%s) AND %s
                """.formatted(placeholders, READABLE_SOURCE),
                (rs, rowNum) -> Map.entry(rs.getLong("id"), rs.getString("title")),
                checklistItemIds.toArray()).stream()
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }
}

package com.ssafy.ssabangpalbang.apartment.admin.merge;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 흡수 아파트를 가리키는 모든 행을 대표 아파트로 옮긴다(S15P31F104-238). {@link #move}는 호출자 트랜잭션 안에서 부르고, 실패하면
 * 호출자가 전체를 롤백한다. {@link #count}는 같은 규칙으로 건수만 센다(미리보기).
 *
 * <p>이전 대상은 스키마의 {@code REFERENCES apartment} 전수와 같아야 한다({@link #referenceColumns()},
 * {@code ApartmentReferenceCoveragePostgresTest}). 새 FK 테이블이 생기면 그 테스트가 실패하므로 여기에 규칙을 추가한다.
 *
 * <ul>
 *   <li>그대로 이전: {@link #PLAIN_TABLES}. {@code apartment_match_rule}은 지운 규칙도 옮긴다.</li>
 *   <li>FK 없이 아파트 id를 들고 있는 {@link #UNREFERENCED_TABLES}도 그대로 옮긴다(흡수 id가 남지 않게).</li>
 *   <li>{@code apartment_favorite}(UNIQUE {@code member_id, apartment_id}): 같은 회원이 대표를 찜했거나 다른 흡수 아파트를 먼저
 *       (더 작은 찜 id) 찜했으면 그 행을 지우고, 나머지는 옮긴다(회원당 1행).</li>
 *   <li>{@code apartment_image}(PK {@code apartment_id}): 대표에 이미지가 있으면 흡수 쪽 행을 모두 지운다. 없으면 흡수 아파트 중 id가
 *       가장 작은 아파트의 행을 옮기고 나머지는 지운다. 객체 파일은 지우지 않는다.</li>
 *   <li>{@code apartment_kapt_alias}: 흡수 아파트가 이전 병합의 대표였으면 그 별칭을 모두 대표로 옮기고 {@code ABSORBED}로 바꾼다.</li>
 *   <li>{@code apartment_review}: 옮기기 전에 같은 회원의 겹치는 리뷰를 정리한다({@link #REVIEW_CONFLICT_RETIRE}).</li>
 * </ul>
 *
 * <p>{@code updated_at}은 바꾸지 않는다(게시글·스터디·리포트의 "수정됨" 표시가 바뀌지 않게).
 */
@Component
@RequiredArgsConstructor
public class ApartmentReferenceMover {

    public static final String APARTMENT_FAVORITE = "apartment_favorite";
    public static final String APARTMENT_IMAGE = "apartment_image";
    public static final String APARTMENT_KAPT_ALIAS = "apartment_kapt_alias";

    /** UNIQUE 충돌이 없어 {@code apartment_id}만 바꾸는 테이블. 응답 {@code moves}의 순서이기도 하다. */
    static final List<String> PLAIN_TABLES = List.of(
            "apartment_transaction",
            "study",
            "report",
            "post",
            "chatbot_conversation",
            "apartment_rag_document",
            "apartment_match_rule",
            "apartment_kapt_link_decision",
            "property_listing",
            "apartment_review",
            // BE-075 거주 인증(V109): 회원당 유효 인증 1개라 아파트 단위 UNIQUE가 없다(PM-025 #9: 대표 아파트로 옮긴다)
            "residence_application"
    );

    /**
     * {@code apartment_review}: 회원당 지우지 않은 리뷰 1개(부분 유니크). 대표·흡수 아파트에 같은 회원의 리뷰가 겹치면 가장 최근에 고친
     * 것만 남기고 나머지는 {@code DELETED}(사유 {@code MERGE})로 바꾼 뒤 모두 옮긴다(PM-025 #9).
     */
    private static final String REVIEW_CONFLICT_RETIRE = """
            UPDATE apartment_review r
            SET status = 'DELETED', deleted_reason = 'MERGE'
            WHERE (r.apartment_id = ? OR r.apartment_id = ANY (?))
              AND r.status <> 'DELETED'
              AND EXISTS (
                  SELECT 1 FROM apartment_review o
                  WHERE o.member_id = r.member_id
                    AND (o.apartment_id = ? OR o.apartment_id = ANY (?))
                    AND o.status <> 'DELETED'
                    AND (o.updated_at, o.id) > (r.updated_at, r.id)
              )
            """;

    /**
     * FK 없이 {@code apartment_id}를 저장하는 테이블. 병합·이관을 막지 않으려고 FK를 두지 않았으므로 여기서 함께 옮긴다.
     * 응답 {@code moves}에서 {@link #PLAIN_TABLES} 바로 뒤에 온다.
     */
    static final List<String> UNREFERENCED_TABLES = List.of(
            "apartment_review_pending",
            // BE-073 2단계: 임장 인증 관리자 보정 이력(PM-025 #9: 인증은 대표 아파트로 옮긴다)
            "apartment_visit_certification_override"
    );

    private static final List<String> MOVED_TABLES = java.util.stream.Stream
            .concat(PLAIN_TABLES.stream(), UNREFERENCED_TABLES.stream())
            .toList();

    private static final String REFERENCE_COLUMN = "apartment_id";

    private static final String FAVORITE_CONFLICT_CONDITION = """
            f.apartment_id = ANY (?)
              AND (
                  EXISTS (
                      SELECT 1 FROM apartment_favorite r
                      WHERE r.member_id = f.member_id AND r.apartment_id = ?
                  )
                  OR EXISTS (
                      SELECT 1 FROM apartment_favorite o
                      WHERE o.member_id = f.member_id AND o.apartment_id = ANY (?) AND o.id < f.id
                  )
              )
            """;

    private static final String IMAGE_CONFLICT_CONDITION = """
            i.apartment_id = ANY (?)
              AND (
                  EXISTS (SELECT 1 FROM apartment_image r WHERE r.apartment_id = ?)
                  OR i.apartment_id <> (SELECT min(m.apartment_id) FROM apartment_image m WHERE m.apartment_id = ANY (?))
              )
            """;

    private final JdbcTemplate jdbcTemplate;

    /** 이전기가 다루는 {@code 테이블(컬럼)} 전체. 스키마의 {@code REFERENCES apartment} 전수와 같아야 한다. */
    public static Set<String> referenceColumns() {
        Set<String> columns = new LinkedHashSet<>();
        PLAIN_TABLES.forEach(table -> columns.add(table + "(" + REFERENCE_COLUMN + ")"));
        columns.add(APARTMENT_FAVORITE + "(" + REFERENCE_COLUMN + ")");
        columns.add(APARTMENT_IMAGE + "(" + REFERENCE_COLUMN + ")");
        columns.add(APARTMENT_KAPT_ALIAS + "(" + REFERENCE_COLUMN + ")");
        return Collections.unmodifiableSet(columns);
    }

    /** FK 없이 이전기가 옮기는 {@code 테이블.컬럼}. 스키마 대조 테스트가 FK 없는 아파트 id 컬럼 목록과 맞춰 본다. */
    public static Set<String> unreferencedColumns() {
        Set<String> columns = new LinkedHashSet<>();
        UNREFERENCED_TABLES.forEach(table -> columns.add(table + "." + REFERENCE_COLUMN));
        return Collections.unmodifiableSet(columns);
    }

    /** {@link #move}와 같은 규칙으로 이전·삭제될 행 수를 센다. 데이터를 바꾸지 않는다. */
    public MoveCounts count(long representativeId, List<Long> absorbedIds) {
        Long[] absorbed = MergeStatements.ids(absorbedIds);
        Map<String, Integer> moves = new LinkedHashMap<>();
        for (String table : MOVED_TABLES) {
            moves.put(table, countRows("SELECT COUNT(*) FROM " + table + " WHERE apartment_id = ANY (?)", (Object) absorbed));
        }
        int favorites = countRows("SELECT COUNT(*) FROM apartment_favorite WHERE apartment_id = ANY (?)", (Object) absorbed);
        int favoriteConflicts = countRows(
                "SELECT COUNT(*) FROM apartment_favorite f WHERE " + FAVORITE_CONFLICT_CONDITION,
                absorbed, representativeId, absorbed
        );
        int images = countRows("SELECT COUNT(*) FROM apartment_image WHERE apartment_id = ANY (?)", (Object) absorbed);
        int imageConflicts = countRows(
                "SELECT COUNT(*) FROM apartment_image i WHERE " + IMAGE_CONFLICT_CONDITION,
                absorbed, representativeId, absorbed
        );
        moves.put(APARTMENT_FAVORITE, favorites - favoriteConflicts);
        moves.put(APARTMENT_IMAGE, images - imageConflicts);
        moves.put(APARTMENT_KAPT_ALIAS,
                countRows("SELECT COUNT(*) FROM apartment_kapt_alias WHERE apartment_id = ANY (?)", (Object) absorbed));
        return new MoveCounts(moves, deletions(favoriteConflicts, imageConflicts));
    }

    /** 흡수 아파트를 가리키는 행을 대표로 옮긴다. 호출자 트랜잭션 안에서 부른다. */
    public MoveCounts move(long representativeId, List<Long> absorbedIds) {
        Long[] absorbed = MergeStatements.ids(absorbedIds);
        update(REVIEW_CONFLICT_RETIRE, representativeId, absorbed, representativeId, absorbed);
        Map<String, Integer> moves = new LinkedHashMap<>();
        for (String table : MOVED_TABLES) {
            moves.put(table, update(
                    "UPDATE " + table + " SET apartment_id = ? WHERE apartment_id = ANY (?)", representativeId, absorbed
            ));
        }
        int favoriteConflicts = update(
                "DELETE FROM apartment_favorite f WHERE " + FAVORITE_CONFLICT_CONDITION,
                absorbed, representativeId, absorbed
        );
        moves.put(APARTMENT_FAVORITE, update(
                "UPDATE apartment_favorite SET apartment_id = ? WHERE apartment_id = ANY (?)", representativeId, absorbed
        ));
        int imageConflicts = update(
                "DELETE FROM apartment_image i WHERE " + IMAGE_CONFLICT_CONDITION,
                absorbed, representativeId, absorbed
        );
        moves.put(APARTMENT_IMAGE, update(
                "UPDATE apartment_image SET apartment_id = ? WHERE apartment_id = ANY (?)", representativeId, absorbed
        ));
        moves.put(APARTMENT_KAPT_ALIAS, update("""
                        UPDATE apartment_kapt_alias
                        SET apartment_id = ?, role = 'ABSORBED', updated_at = now()
                        WHERE apartment_id = ANY (?)
                        """,
                representativeId, absorbed
        ));
        return new MoveCounts(moves, deletions(favoriteConflicts, imageConflicts));
    }

    private static Map<String, Integer> deletions(int favoriteConflicts, int imageConflicts) {
        Map<String, Integer> deletions = new LinkedHashMap<>();
        deletions.put(APARTMENT_FAVORITE, favoriteConflicts);
        deletions.put(APARTMENT_IMAGE, imageConflicts);
        return deletions;
    }

    private int countRows(String sql, Object... parameters) {
        Integer count = jdbcTemplate.query(
                connection -> MergeStatements.prepare(connection, sql, parameters),
                resultSet -> resultSet.next() ? resultSet.getInt(1) : 0
        );
        return count == null ? 0 : count;
    }

    private int update(String sql, Object... parameters) {
        return jdbcTemplate.update(connection -> MergeStatements.prepare(connection, sql, parameters));
    }

    /**
     * @param moves     테이블 → 대표로 옮긴(옮길) 행 수. {@link #PLAIN_TABLES}·{@link #UNREFERENCED_TABLES} 순서 뒤에 찜·이미지·별칭
     * @param deletions {@code apartment_favorite}·{@code apartment_image} → 충돌로 지운(지울) 행 수
     */
    public record MoveCounts(Map<String, Integer> moves, Map<String, Integer> deletions) {

        public MoveCounts {
            moves = Collections.unmodifiableMap(new LinkedHashMap<>(moves));
            deletions = Collections.unmodifiableMap(new LinkedHashMap<>(deletions));
        }
    }
}

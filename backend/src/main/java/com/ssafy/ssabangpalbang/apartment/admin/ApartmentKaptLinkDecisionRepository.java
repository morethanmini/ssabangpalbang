package com.ssafy.ssabangpalbang.apartment.admin;

import com.ssafy.ssabangpalbang.apartment.admin.domain.KaptLinkDecision;
import com.ssafy.ssabangpalbang.apartment.admin.dto.response.KaptLinkDecisionResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.Optional;

/**
 * K-apt 연결 결정({@code apartment_kapt_link_decision}, V69) JDBC 접근. kaptCode당 1행이며 마지막 결정으로 덮는다.
 * 동기화(ApartmentSyncJob)는 이 테이블을 {@code ApartmentSnapshotRepository#hasDistinctDecision}으로만 읽는다.
 */
@Repository
@RequiredArgsConstructor
public class ApartmentKaptLinkDecisionRepository {

    private final JdbcTemplate jdbcTemplate;

    /** 결정을 기록하거나 같은 kaptCode의 이전 결정을 덮는다. 호출자 트랜잭션 안에서 호출한다. */
    public void upsert(String kaptCode, KaptLinkDecision decision, Long apartmentId, Long decidedBy, String note) {
        jdbcTemplate.update("""
                        INSERT INTO apartment_kapt_link_decision (
                            kapt_code, decision, apartment_id, decided_by, decided_at, note
                        ) VALUES (?, ?, ?, ?, now(), ?)
                        ON CONFLICT (kapt_code) DO UPDATE SET
                            decision = EXCLUDED.decision,
                            apartment_id = EXCLUDED.apartment_id,
                            decided_by = EXCLUDED.decided_by,
                            decided_at = EXCLUDED.decided_at,
                            note = EXCLUDED.note
                        """,
                kaptCode, decision.name(), apartmentId, decidedBy, note
        );
    }

    public Optional<KaptLinkDecisionResponse> findByKaptCode(String kaptCode) {
        return jdbcTemplate.query("""
                        SELECT kapt_code, decision, apartment_id, decided_by, decided_at, note
                        FROM apartment_kapt_link_decision
                        WHERE kapt_code = ?
                        """,
                (resultSet, rowNumber) -> new KaptLinkDecisionResponse(
                        resultSet.getString("kapt_code"),
                        KaptLinkDecision.valueOf(resultSet.getString("decision")),
                        resultSet.getObject("apartment_id", Long.class),
                        resultSet.getObject("decided_by", Long.class),
                        AdminApartmentRepository.seoulTime(resultSet, "decided_at"),
                        resultSet.getString("note")
                ),
                kaptCode
        ).stream().findFirst();
    }

    /**
     * 단지와 관련된 결정: 이 단지로 전환한 결정({@code apartment_id}) 또는 이 단지 코드에 대한 결정(별개 확정 뒤 저장된
     * K-apt 단지). 둘 다 있으면 최근 결정이다.
     */
    public Optional<KaptLinkDecisionResponse> findForApartment(long apartmentId, String complexCode) {
        return jdbcTemplate.query("""
                        SELECT kapt_code, decision, apartment_id, decided_by, decided_at, note
                        FROM apartment_kapt_link_decision
                        WHERE apartment_id = ?
                           OR kapt_code = ?
                        ORDER BY decided_at DESC, kapt_code
                        LIMIT 1
                        """,
                (resultSet, rowNumber) -> new KaptLinkDecisionResponse(
                        resultSet.getString("kapt_code"),
                        KaptLinkDecision.valueOf(resultSet.getString("decision")),
                        resultSet.getObject("apartment_id", Long.class),
                        resultSet.getObject("decided_by", Long.class),
                        AdminApartmentRepository.seoulTime(resultSet, "decided_at"),
                        resultSet.getString("note")
                ),
                apartmentId,
                complexCode
        ).stream().findFirst();
    }
}

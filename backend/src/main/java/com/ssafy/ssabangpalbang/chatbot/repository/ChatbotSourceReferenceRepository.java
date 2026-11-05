package com.ssafy.ssabangpalbang.chatbot.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;

/**
 * 챗봇 답변 출처가 가리키는 리포트가 실제로 그 단지의 완료 리포트인지 확인한다(BE-001 서버 출처 검증).
 */
@Repository
@RequiredArgsConstructor
public class ChatbotSourceReferenceRepository {

    private final JdbcClient jdbc;

    /**
     * 주어진 ID 중 그 아파트의 DONE 리포트이고, 스터디가 삭제·취소되지 않았으며 스터디·세션 연결이 맞는 것만
     * 돌려준다(리포트 상세 API의 source_valid와 같은 조건).
     */
    public Set<Long> findDoneReportIds(Long apartmentId, Collection<Long> reportIds) {
        if (apartmentId == null || reportIds.isEmpty()) {
            return Set.of();
        }
        return new HashSet<>(jdbc.sql("""
                        SELECT r.id
                        FROM report r
                        JOIN study s ON s.id = r.study_id
                        JOIN field_session fs ON fs.id = r.field_session_id
                        WHERE r.apartment_id = :apartmentId
                          AND r.status = 'DONE'
                          AND s.apartment_id = r.apartment_id
                          AND fs.study_id = r.study_id
                          AND s.deleted_at IS NULL
                          AND s.canceled_at IS NULL
                          AND s.status <> 'CANCELED'
                          AND r.id IN (:ids)
                        """)
                .param("apartmentId", apartmentId)
                .param("ids", reportIds)
                .query(Long.class)
                .list());
    }
}

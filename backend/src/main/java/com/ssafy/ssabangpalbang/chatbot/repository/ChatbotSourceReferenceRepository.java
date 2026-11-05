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

    /** 주어진 ID 중 그 아파트의 DONE 리포트인 것만 돌려준다. */
    public Set<Long> findDoneReportIds(Long apartmentId, Collection<Long> reportIds) {
        if (apartmentId == null || reportIds.isEmpty()) {
            return Set.of();
        }
        return new HashSet<>(jdbc.sql("""
                        SELECT r.id
                        FROM report r
                        WHERE r.apartment_id = :apartmentId
                          AND r.status = 'DONE'
                          AND r.id IN (:ids)
                        """)
                .param("apartmentId", apartmentId)
                .param("ids", reportIds)
                .query(Long.class)
                .list());
    }
}

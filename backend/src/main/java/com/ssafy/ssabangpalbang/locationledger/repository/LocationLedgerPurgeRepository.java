package com.ssafy.ssabangpalbang.locationledger.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 원장 파기와 종료된 임장의 시작 위치 해시 삭제(BE-032, Q8=B). 호출하는 쪽의 트랜잭션 안에서만 쓴다.
 *
 * <p>원장 DELETE는 DB 트리거가 {@code ssabangpalbang.location_ledger_purge}가 'on'인 트랜잭션에서만 허용한다.
 * {@code SET LOCAL}은 트랜잭션이 끝나면 사라지므로 같은 트랜잭션의 다른 SQL에는 번지지 않는다.
 * 기준 시각은 DB의 now()이고 보존 기간은 실행 때의 설정값으로 계산한다(값을 바꾸면 기존 행에도 바로 적용).
 */
@Repository
@RequiredArgsConstructor
public class LocationLedgerPurgeRepository {

    private final JdbcTemplate jdbcTemplate;

    @Transactional(propagation = Propagation.MANDATORY)
    public int deleteExpiredLedgerRows(int retentionDays, int batchSize) {
        jdbcTemplate.execute("SET LOCAL ssabangpalbang.location_ledger_purge = 'on'");
        return jdbcTemplate.update(
                """
                        DELETE FROM location_usage_ledger
                        WHERE id IN (
                            SELECT id FROM location_usage_ledger
                            WHERE occurred_at <= now() - make_interval(days => ?)
                            ORDER BY id
                            LIMIT ?
                        )
                        """,
                retentionDays,
                batchSize
        );
    }

    /** 세션이 끝나고 기간이 지난 임장 시작 멱등 이력. fingerprint가 솔트 없는 좌표 해시라 오래 두지 않는다. */
    @Transactional(propagation = Propagation.MANDATORY)
    public int deleteEndedStartRequests(int retentionDays, int batchSize) {
        return jdbcTemplate.update(
                """
                        DELETE FROM field_visit_start_request
                        WHERE id IN (
                            SELECT request.id
                            FROM field_visit_start_request request
                            JOIN field_session session ON session.id = request.session_id
                            WHERE session.ended_at <= now() - make_interval(days => ?)
                            ORDER BY request.id
                            LIMIT ?
                        )
                        """,
                retentionDays,
                batchSize
        );
    }
}

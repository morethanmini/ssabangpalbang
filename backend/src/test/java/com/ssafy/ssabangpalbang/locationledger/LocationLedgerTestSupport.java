package com.ssafy.ssabangpalbang.locationledger;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Objects;

/**
 * PostgreSQL 테스트 정리용. 원장은 트리거가 DELETE를 막으므로 파기 작업과 같은 방식(SET LOCAL)으로 지운다.
 * 원장·동의 이력은 member를 참조하므로 회원을 지우기 전에 부른다.
 */
public final class LocationLedgerTestSupport {

    private LocationLedgerTestSupport() {
    }

    /** {@code memberCondition}은 member 테이블에 대한 WHERE 조건이다. 예: {@code "email LIKE 'be014-%'"}. */
    public static void deleteLedgerAndConsent(JdbcTemplate jdbcTemplate, String memberCondition) {
        String members = "SELECT id FROM member WHERE " + memberCondition;
        TransactionTemplate transaction = new TransactionTemplate(new DataSourceTransactionManager(
                Objects.requireNonNull(jdbcTemplate.getDataSource())
        ));
        transaction.executeWithoutResult(status -> {
            jdbcTemplate.execute("SET LOCAL ssabangpalbang.location_ledger_purge = 'on'");
            jdbcTemplate.update("DELETE FROM location_usage_ledger WHERE member_id IN (" + members + ")");
            jdbcTemplate.update("DELETE FROM location_consent_event WHERE member_id IN (" + members + ")");
        });
    }

    public static void deleteAll(JdbcTemplate jdbcTemplate) {
        deleteLedgerAndConsent(jdbcTemplate, "TRUE");
    }
}

package com.ssafy.ssabangpalbang.business;

import com.ssafy.ssabangpalbang.auth.token.JwtTokenProvider;
import com.ssafy.ssabangpalbang.business.service.BusinessAvailabilityService;
import com.ssafy.ssabangpalbang.member.domain.Member;
import com.ssafy.ssabangpalbang.member.repository.MemberRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import java.util.UUID;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(classes = AdminBusinessHttpTest.TestApplication.class, properties = {
        "spring.datasource.url=jdbc:h2:mem:business_availability;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "spring.jpa.hibernate.ddl-auto=create-drop", "spring.flyway.enabled=false"
})
class BusinessAvailabilityTest {
    @Autowired BusinessAvailabilityService availability;
    @Autowired MemberRepository members;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean JwtTokenProvider tokens;

    @Test
    void onlyActiveUndeletedManagedCompanyCanBeDisplayed() {
        String uuid = UUID.randomUUID().toString();
        long member = members.saveAndFlush(new Member(uuid + "@example.com", "unused", uuid)).getId();
        jdbc.update("""
                INSERT INTO business_account(created_by_member_id, updated_by_member_id, business_type,
                  business_name, contact_name, contact_phone, client_request_id, request_fingerprint,
                  status, row_version, created_at, updated_at)
                VALUES (?, ?, 'MOVING_PARTNER', '테스트', '담당자', '01012345678', ?, ?, 'ACTIVE', 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """, member, member, UUID.randomUUID(), "a".repeat(64));
        long id = jdbc.queryForObject("SELECT MAX(id) FROM business_account", Long.class);
        assertThat(availability.isDisplayEligible(id)).isTrue();
        for (String status : new String[]{"DRAFT", "PENDING_REVIEW", "SUSPENDED", "EXPIRED"}) {
            jdbc.update("UPDATE business_account SET status = ? WHERE id = ?", status, id);
            assertThat(availability.isDisplayEligible(id)).isFalse();
        }
        jdbc.update("UPDATE business_account SET status = 'ACTIVE', deleted_at = CURRENT_TIMESTAMP, deleted_by_member_id = ? WHERE id = ?", member, id);
        assertThat(availability.isDisplayEligible(id)).isFalse();
        jdbc.update("UPDATE business_account SET deleted_at = NULL, deleted_by_member_id = NULL, business_name = NULL WHERE id = ?", id);
        assertThat(availability.isDisplayEligible(id)).isFalse();
        assertThat(availability.isDisplayEligible(null)).isFalse();
        assertThat(availability.isDisplayEligible(-1L)).isFalse();
        assertThat(availability.isDisplayEligible(Long.MAX_VALUE)).isFalse();
    }
}

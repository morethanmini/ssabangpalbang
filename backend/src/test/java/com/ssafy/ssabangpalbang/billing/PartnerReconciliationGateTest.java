package com.ssafy.ssabangpalbang.billing;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.admin.service.AdminBmAccessService;
import com.ssafy.ssabangpalbang.global.error.*;
import com.ssafy.ssabangpalbang.inquiry.workflow.InquiryPolicy;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import java.time.Clock;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class PartnerReconciliationGateTest {
    @Test void defaultDisabledBillingDoesNotReadSourceOrLedger() {
        var access=mock(AdminBmAccessService.class);when(access.requireActiveBmAdmin()).thenReturn(1L);
        var jdbc=mock(JdbcTemplate.class);var clock=Clock.systemUTC();
        var billing=new BillingService(jdbc,clock,new ObjectMapper(),access,new BillingPolicy(false),mock(BillingSourceService.class));
        var report=new PartnerReconciliationService(billing,jdbc,mock(InquiryPolicy.class),clock);
        assertThatThrownBy(()->report.report(1,UUID.randomUUID(),0)).isInstanceOfSatisfying(BusinessException.class,
            e->assertThat(e.getErrorCode()).isEqualTo(ErrorCode.BILLING_DISABLED));
        verifyNoInteractions(jdbc);
    }
}

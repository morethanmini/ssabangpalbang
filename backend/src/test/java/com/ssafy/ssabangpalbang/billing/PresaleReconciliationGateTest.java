package com.ssafy.ssabangpalbang.billing;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.admin.service.AdminBmAccessService;
import com.ssafy.ssabangpalbang.global.error.*;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import java.time.Clock;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class PresaleReconciliationGateTest {
    @Test void defaultDisabledBillingBlocksReportBeforeAnyFinancialOrMetricRead() {
        var access=mock(AdminBmAccessService.class);when(access.requireActiveBmAdmin()).thenReturn(1L);
        var jdbc=mock(JdbcTemplate.class);var mapper=new ObjectMapper();var clock=Clock.systemUTC();
        var billing=new BillingService(jdbc,clock,mapper,access,new BillingPolicy(false),mock(BillingSourceService.class));
        var service=new PresaleReconciliationService(billing,jdbc,mapper,clock);
        assertThatThrownBy(()->service.report(1,UUID.randomUUID(),0)).isInstanceOfSatisfying(BusinessException.class,
            e->assertThat(e.getErrorCode()).isEqualTo(ErrorCode.BILLING_DISABLED));
    }
}

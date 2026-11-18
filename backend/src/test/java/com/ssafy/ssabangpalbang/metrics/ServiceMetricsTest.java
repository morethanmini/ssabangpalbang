package com.ssafy.ssabangpalbang.metrics;

import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class ServiceMetricsTest {
    @Test void clientCannotAssertContractsOrPayments() {
        assertThat(MetricType.AD_CLICK.clientAllowed()).isTrue();
        assertThat(MetricType.CONTRACT_SIGNED.clientAllowed()).isFalse();
        assertThat(MetricType.PAYMENT_RECEIVED.clientAllowed()).isFalse();
        assertThat(MetricType.INQUIRY_DELIVERED.clientAllowed()).isFalse();
    }
    @Test void unapprovedRetentionNeverEnablesCollection() {
        assertThat(new MetricsPolicy(true,7,"synthetic-v1",false).ready()).isFalse();
        assertThat(new MetricsPolicy(false,0,"",true).ready()).isFalse();
        assertThat(new MetricsPolicy(true,0,"v1",true).ready()).isFalse();
        assertThat(new MetricsPolicy(true,7,"synthetic-v1",true).ready()).isTrue();
    }
}

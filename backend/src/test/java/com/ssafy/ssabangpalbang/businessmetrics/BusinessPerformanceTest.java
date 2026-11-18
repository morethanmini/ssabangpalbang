package com.ssafy.ssabangpalbang.businessmetrics;
import org.junit.jupiter.api.Test;
import java.util.Set;
import static org.assertj.core.api.Assertions.*;
class BusinessPerformanceTest {
    @Test void unapprovedMeasurementNeverEnablesQualification() {
        assertThat(new PerformancePolicy(false,0,0,0,0,Set.of()).ready()).isFalse();
        assertThat(new PerformancePolicy(true,1000,50,3600,600,Set.of()).ready()).isTrue();
        assertThat(new PerformancePolicy(true,0,50,3600,600,Set.of()).ready()).isFalse();
        assertThat(new PerformancePolicy(true,1000,50,86400,1,Set.of()).ready()).isFalse();
    }
}

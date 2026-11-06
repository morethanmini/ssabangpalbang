package com.ssafy.ssabangpalbang.locationledger.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.context.ConfigurationPropertiesAutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LocationLedgerPropertiesTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(ConfigurationPropertiesAutoConfiguration.class))
            .withUserConfiguration(LocationLedgerConfiguration.class);

    @Test
    void 기본값은_180일_파기_꺼짐_지정_관리자_없음이다() {
        runner.run(context -> {
            LocationLedgerProperties properties = context.getBean(LocationLedgerProperties.class);
            assertThat(properties.retentionDays()).isEqualTo(180);
            assertThat(properties.startFingerprintRetentionDays()).isEqualTo(30);
            assertThat(properties.purge().enabled()).isFalse();
            assertThat(properties.purge().batchSize()).isEqualTo(1000);
            assertThat(properties.purge().cron()).isEqualTo("0 30 * * * *");
            assertThat(properties.viewerAdminIds()).isEmpty();
            assertThat(properties.isViewer(7L)).isFalse();
        });
    }

    @Test
    void 비어_있는_지정_목록은_전원_거부이고_쉼표_목록은_Set으로_받는다() {
        runner.withPropertyValues("ssabangpalbang.location-ledger.viewer-admin-ids=")
                .run(context -> assertThat(context.getBean(LocationLedgerProperties.class).isViewer(7L)).isFalse());
        runner.withPropertyValues("ssabangpalbang.location-ledger.viewer-admin-ids=7,9")
                .run(context -> {
                    LocationLedgerProperties properties = context.getBean(LocationLedgerProperties.class);
                    assertThat(properties.viewerAdminIds()).isEqualTo(Set.of(7L, 9L));
                    assertThat(properties.isViewer(7L)).isTrue();
                    assertThat(properties.isViewer(5L)).isFalse();
                    assertThat(properties.isViewer(null)).isFalse();
                });
    }

    @Test
    void 보존_기간과_배치_크기_범위를_벗어나면_기동하지_않는다() {
        for (String value : new String[]{"0", "3651", "-1"}) {
            runner.withPropertyValues("ssabangpalbang.location-ledger.retention-days=" + value)
                    .run(context -> assertThat(context).hasFailed());
        }
        for (String value : new String[]{"0", "5001"}) {
            runner.withPropertyValues("ssabangpalbang.location-ledger.purge.batch-size=" + value)
                    .run(context -> assertThat(context).hasFailed());
        }
        runner.withPropertyValues("ssabangpalbang.location-ledger.retention-days=3650")
                .run(context -> assertThat(context).hasNotFailed());
        assertThatThrownBy(() -> new LocationLedgerProperties(180, Set.of(), 0, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("start-fingerprint-retention-days");
    }
}

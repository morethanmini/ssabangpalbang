package com.ssafy.ssabangpalbang.locationledger.service;

import com.ssafy.ssabangpalbang.locationledger.config.LocationLedgerProperties;
import com.ssafy.ssabangpalbang.locationledger.repository.LocationLedgerPurgeRepository;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.context.ConfigurationPropertiesAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.transaction.PlatformTransactionManager;

import java.util.Set;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.assertj.core.api.Assertions.assertThat;

class LocationLedgerPurgeSchedulerTest {

    private final LocationLedgerPurgeRepository repository = mock(LocationLedgerPurgeRepository.class);
    private final LocationLedgerProperties properties = new LocationLedgerProperties(
            180, Set.of(), 30, new LocationLedgerProperties.Purge(true, "0 30 * * * *", 1000)
    );
    private final LocationLedgerPurgeScheduler scheduler = new LocationLedgerPurgeScheduler(
            repository,
            properties,
            mock(PlatformTransactionManager.class)
    );

    @Test
    void 설정의_보존_기간과_배치_크기로_두_대상을_지운다() {
        scheduler.purge();

        verify(repository).deleteExpiredLedgerRows(180, 1000);
        verify(repository).deleteEndedStartRequests(30, 1000);
    }

    @Test
    void 원장_파기가_실패해도_시작_위치_해시_삭제는_진행한다() {
        when(repository.deleteExpiredLedgerRows(180, 1000)).thenThrow(new QueryTimeoutException("timeout"));

        scheduler.purge();

        verify(repository).deleteEndedStartRequests(30, 1000);
    }

    @Test
    void 파기_플래그가_꺼져_있으면_스케줄러_빈이_없다() {
        ApplicationContextRunner runner = new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(ConfigurationPropertiesAutoConfiguration.class))
                .withBean(LocationLedgerPurgeRepository.class, () -> repository)
                .withBean(PlatformTransactionManager.class, () -> mock(PlatformTransactionManager.class))
                .withUserConfiguration(
                        com.ssafy.ssabangpalbang.locationledger.config.LocationLedgerConfiguration.class,
                        LocationLedgerPurgeScheduler.class
                );

        runner.run(context -> assertThat(context).doesNotHaveBean(LocationLedgerPurgeScheduler.class));
        runner.withPropertyValues("ssabangpalbang.location-ledger.purge.enabled=false")
                .run(context -> assertThat(context).doesNotHaveBean(LocationLedgerPurgeScheduler.class));
        runner.withPropertyValues("ssabangpalbang.location-ledger.purge.enabled=true")
                .run(context -> assertThat(context).hasSingleBean(LocationLedgerPurgeScheduler.class));
    }
}

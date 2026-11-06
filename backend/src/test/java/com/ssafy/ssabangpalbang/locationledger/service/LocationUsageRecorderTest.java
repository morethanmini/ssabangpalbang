package com.ssafy.ssabangpalbang.locationledger.service;

import com.ssafy.ssabangpalbang.locationledger.domain.LocationConsentEvent;
import com.ssafy.ssabangpalbang.locationledger.domain.LocationConsentState;
import com.ssafy.ssabangpalbang.locationledger.domain.LocationProcessingType;
import com.ssafy.ssabangpalbang.locationledger.domain.LocationUsageOutcome;
import com.ssafy.ssabangpalbang.locationledger.domain.LocationUsagePurpose;
import com.ssafy.ssabangpalbang.locationledger.domain.LocationUsageRecord;
import com.ssafy.ssabangpalbang.locationledger.repository.LocationConsentEventRepository;
import com.ssafy.ssabangpalbang.locationledger.repository.LocationUsageRecordRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class LocationUsageRecorderTest {

    private static final Instant NOW = Instant.parse("2026-11-04T01:00:00Z");

    private final LocationUsageRecordRepository recordRepository = mock(LocationUsageRecordRepository.class);
    private final LocationConsentEventRepository consentRepository = mock(LocationConsentEventRepository.class);
    private final PlatformTransactionManager transactionManager = mock(PlatformTransactionManager.class);
    private LocationUsageRecorder recorder;

    @BeforeEach
    void setUp() {
        recorder = new LocationUsageRecorder(
                recordRepository,
                consentRepository,
                transactionManager,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
        when(recordRepository.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void 동의_이력이_없으면_NONE으로_남기고_새_트랜잭션에서_커밋한다() {
        when(consentRepository.findFirstByMemberIdOrderByIdDesc(42L)).thenReturn(Optional.empty());

        recorder.record(42L, LocationUsagePurpose.FIELD_VISIT_START_CHECK, LocationUsageOutcome.WITHIN_RANGE, 7L, null);

        LocationUsageRecord saved = saved();
        assertThat(saved.getMemberId()).isEqualTo(42L);
        assertThat(saved.getPurpose()).isEqualTo(LocationUsagePurpose.FIELD_VISIT_START_CHECK);
        assertThat(saved.getProcessingType()).isEqualTo(LocationProcessingType.USE);
        assertThat(saved.getRecipient()).isNull();
        assertThat(saved.getOutcome()).isEqualTo(LocationUsageOutcome.WITHIN_RANGE);
        assertThat(saved.getStudyId()).isEqualTo(7L);
        assertThat(saved.getFieldSessionId()).isNull();
        assertThat(saved.getConsentState()).isEqualTo(LocationConsentState.NONE);
        assertThat(saved.getConsentEventId()).isNull();
        assertThat(saved.getConsentVersion()).isNull();
        assertThat(saved.getOccurredAt()).isEqualTo(NOW);

        ArgumentCaptor<TransactionDefinition> definition = ArgumentCaptor.forClass(TransactionDefinition.class);
        verify(transactionManager).getTransaction(definition.capture());
        assertThat(definition.getValue().getPropagationBehavior())
                .isEqualTo(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        verify(transactionManager).commit(any());
    }

    @Test
    void 최신_동의_이력이_철회면_WITHDRAWN과_그_이벤트_ID_버전을_남긴다() {
        LocationConsentEvent withdrawn = LocationConsentEvent.withdrawn(42L, "gps-location-v1", NOW);
        ReflectionTestUtils.setField(withdrawn, "id", 12L);
        when(consentRepository.findFirstByMemberIdOrderByIdDesc(42L)).thenReturn(Optional.of(withdrawn));

        recorder.record(42L, LocationUsagePurpose.HOME_WEATHER, LocationUsageOutcome.USED, null, null);

        LocationUsageRecord saved = saved();
        assertThat(saved.getConsentState()).isEqualTo(LocationConsentState.WITHDRAWN);
        assertThat(saved.getConsentEventId()).isEqualTo(12L);
        assertThat(saved.getConsentVersion()).isEqualTo("gps-location-v1");
    }

    @Test
    void 최신_동의_이력이_동의면_AGREED를_남긴다() {
        LocationConsentEvent agreed = LocationConsentEvent.agreed(42L, "gps-location-v2", NOW);
        ReflectionTestUtils.setField(agreed, "id", 13L);
        when(consentRepository.findFirstByMemberIdOrderByIdDesc(42L)).thenReturn(Optional.of(agreed));

        recorder.record(42L, LocationUsagePurpose.CHATBOT_LOCATION, LocationUsageOutcome.RECEIVED_UNUSED, null, null);

        LocationUsageRecord saved = saved();
        assertThat(saved.getConsentState()).isEqualTo(LocationConsentState.AGREED);
        assertThat(saved.getConsentEventId()).isEqualTo(13L);
        assertThat(saved.getConsentVersion()).isEqualTo("gps-location-v2");
    }

    @Test
    void INSERT가_실패하면_전용_예외로_감싸고_롤백한다() {
        when(consentRepository.findFirstByMemberIdOrderByIdDesc(42L)).thenReturn(Optional.empty());
        when(recordRepository.saveAndFlush(any())).thenThrow(new DataAccessResourceFailureException("db down"));

        assertThatThrownBy(() -> recorder.record(
                42L, LocationUsagePurpose.APARTMENT_NEARBY_SEARCH, LocationUsageOutcome.USED, null, null
        ))
                .isInstanceOf(LocationLedgerUnavailableException.class)
                .satisfies(ex -> assertThat(((LocationLedgerUnavailableException) ex).getPurpose())
                        .isEqualTo(LocationUsagePurpose.APARTMENT_NEARBY_SEARCH));
        verify(transactionManager).rollback(any());
        verify(transactionManager, never()).commit(any());
    }

    @Test
    void 트랜잭션을_열지_못해도_전용_예외로_감싼다() {
        when(transactionManager.getTransaction(any()))
                .thenThrow(new CannotCreateTransactionException("pool exhausted"));

        assertThatThrownBy(() -> recorder.record(
                42L, LocationUsagePurpose.FIELD_VISIT_START_CHECK, LocationUsageOutcome.OUT_OF_RANGE, 7L, 100L
        )).isInstanceOf(LocationLedgerUnavailableException.class);
        verify(recordRepository, never()).saveAndFlush(any());
    }

    private LocationUsageRecord saved() {
        ArgumentCaptor<LocationUsageRecord> captor = ArgumentCaptor.forClass(LocationUsageRecord.class);
        verify(recordRepository).saveAndFlush(captor.capture());
        return captor.getValue();
    }
}

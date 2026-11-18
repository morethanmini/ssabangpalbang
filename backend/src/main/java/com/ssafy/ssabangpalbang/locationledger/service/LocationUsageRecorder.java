package com.ssafy.ssabangpalbang.locationledger.service;

import com.ssafy.ssabangpalbang.locationledger.domain.LocationConsentSnapshot;
import com.ssafy.ssabangpalbang.locationledger.domain.LocationUsageOutcome;
import com.ssafy.ssabangpalbang.locationledger.domain.LocationUsagePurpose;
import com.ssafy.ssabangpalbang.locationledger.domain.LocationUsageRecord;
import com.ssafy.ssabangpalbang.locationledger.repository.LocationConsentEventRepository;
import com.ssafy.ssabangpalbang.locationledger.repository.LocationUsageRecordRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.util.Objects;

/**
 * 서버가 사용자 실제 좌표를 처리한 지점에서 원장 1행을 남긴다(BE-032).
 *
 * <p>별도 트랜잭션(REQUIRES_NEW)으로 커밋하므로 바깥 요청이 롤백돼도(예: 반경 밖 422) 기록은 남는다.
 * 트랜잭션 시작·커밋 실패까지 잡으려고 {@code @Transactional} 대신 TransactionTemplate을 쓴다.
 * 실패하면 {@link LocationLedgerUnavailableException}을 던지고, 로그에는 목적·회원 ID·예외 클래스만 남긴다.
 * 좌표는 이 클래스에 들어오지 않는다.
 */
@Component
public class LocationUsageRecorder {

    private static final Logger log = LoggerFactory.getLogger(LocationUsageRecorder.class);

    private final LocationUsageRecordRepository recordRepository;
    private final LocationConsentEventRepository consentEventRepository;
    private final TransactionTemplate requiresNew;
    private final Clock clock;

    public LocationUsageRecorder(
            LocationUsageRecordRepository recordRepository,
            LocationConsentEventRepository consentEventRepository,
            PlatformTransactionManager transactionManager,
            Clock clock
    ) {
        this.recordRepository = recordRepository;
        this.consentEventRepository = consentEventRepository;
        this.requiresNew = new TransactionTemplate(transactionManager);
        this.requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.clock = clock;
    }

    public void record(
            Long memberId,
            LocationUsagePurpose purpose,
            LocationUsageOutcome outcome,
            Long studyId,
            Long fieldSessionId
    ) {
        Objects.requireNonNull(memberId, "memberId");
        Objects.requireNonNull(purpose, "purpose");
        Objects.requireNonNull(outcome, "outcome");
        try {
            requiresNew.executeWithoutResult(status -> {
                LocationConsentSnapshot consent = LocationConsentSnapshot.of(
                        consentEventRepository.findFirstByMemberIdOrderByIdDesc(memberId).orElse(null)
                );
                recordRepository.saveAndFlush(LocationUsageRecord.use(
                        memberId,
                        purpose,
                        outcome,
                        studyId,
                        fieldSessionId,
                        consent,
                        clock.instant()
                ));
            });
        } catch (RuntimeException exception) {
            log.warn(
                    "[location-ledger] 기록 실패 purpose={} memberId={} exception={}",
                    purpose,
                    memberId,
                    exception.getClass().getSimpleName()
            );
            throw new LocationLedgerUnavailableException(purpose, exception);
        }
    }
}

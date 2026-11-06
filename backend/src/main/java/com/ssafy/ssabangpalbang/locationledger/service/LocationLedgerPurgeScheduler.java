package com.ssafy.ssabangpalbang.locationledger.service;

import com.ssafy.ssabangpalbang.locationledger.config.LocationLedgerProperties;
import com.ssafy.ssabangpalbang.locationledger.repository.LocationLedgerPurgeRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.function.IntSupplier;

/**
 * 보존 기간이 지난 원장 행과 종료 후 기간이 지난 임장 시작 위치 해시를 지운다(BE-032, Q8=B).
 *
 * <p>되돌릴 수 없는 작업이라 기본은 꺼짐이다(인벤토리 6절). 보존 기간은 미정(Q9)이고 144 결과로 확정된 뒤에 켠다.
 * 한 번 실행에 대상별로 batch-size건까지 지우고, 남은 행은 다음 실행에서 이어서 지운다.
 * 두 대상은 서로 다른 트랜잭션이라 한쪽이 실패해도 다른 쪽은 진행된다. 로그에는 건수와 예외 클래스만 남긴다.
 */
@Component
@ConditionalOnProperty(
        prefix = "ssabangpalbang.location-ledger.purge",
        name = "enabled",
        havingValue = "true"
)
public class LocationLedgerPurgeScheduler {

    private static final Logger log = LoggerFactory.getLogger(LocationLedgerPurgeScheduler.class);

    private final LocationLedgerPurgeRepository purgeRepository;
    private final LocationLedgerProperties properties;
    private final TransactionTemplate transactionTemplate;

    public LocationLedgerPurgeScheduler(
            LocationLedgerPurgeRepository purgeRepository,
            LocationLedgerProperties properties,
            PlatformTransactionManager transactionManager
    ) {
        this.purgeRepository = purgeRepository;
        this.properties = properties;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    // 회원 파기(매시 정각)와 겹치지 않게 30분에 돈다.
    @Scheduled(
            cron = "${ssabangpalbang.location-ledger.purge.cron:0 30 * * * *}",
            zone = "Asia/Seoul"
    )
    public void purge() {
        int batchSize = properties.purge().batchSize();
        int ledgerDeleted = purgeSafely("ledger", () -> purgeRepository.deleteExpiredLedgerRows(
                properties.retentionDays(),
                batchSize
        ));
        int startRequestsDeleted = purgeSafely("start-fingerprint", () -> purgeRepository.deleteEndedStartRequests(
                properties.startFingerprintRetentionDays(),
                batchSize
        ));
        if (ledgerDeleted > 0 || startRequestsDeleted > 0) {
            log.info(
                    "[location-ledger] 파기 완료 ledgerDeleted={} startRequestsDeleted={}",
                    ledgerDeleted,
                    startRequestsDeleted
            );
        }
    }

    private int purgeSafely(String target, IntSupplier deletion) {
        try {
            Integer deleted = transactionTemplate.execute(status -> deletion.getAsInt());
            return deleted == null ? 0 : deleted;
        } catch (RuntimeException exception) {
            log.warn(
                    "[location-ledger] 파기 실패, 다음 실행에 다시 시도합니다. target={} exception={}",
                    target,
                    exception.getClass().getSimpleName()
            );
            return 0;
        }
    }
}

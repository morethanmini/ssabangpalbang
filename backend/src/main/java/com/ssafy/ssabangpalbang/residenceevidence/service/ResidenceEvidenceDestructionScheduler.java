package com.ssafy.ssabangpalbang.residenceevidence.service;

import com.ssafy.ssabangpalbang.residenceevidence.config.ResidenceEvidenceProperties;
import com.ssafy.ssabangpalbang.residenceevidence.service.ResidenceEvidenceDestructionService.DestructionResult;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;

/**
 * 증빙 파기 주기 작업. 기능과 파기 스위치가 모두 켜졌을 때만 bean이 생긴다(기본 꺼짐).
 * 기능을 켜면 파기도 켜져 있어야 기동된다(ResidenceEvidenceProperties).
 */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(
        prefix = "ssabangpalbang.residence-evidence",
        name = {"enabled", "destruction.enabled"},
        havingValue = "true"
)
public class ResidenceEvidenceDestructionScheduler {

    private static final Logger log = LoggerFactory.getLogger(ResidenceEvidenceDestructionScheduler.class);

    private final ResidenceEvidenceDestructionService destructionService;
    private final ResidenceEvidenceProperties properties;
    private final Clock clock;

    @Scheduled(
            initialDelayString = "${ssabangpalbang.residence-evidence.destruction.poll-interval:10m}",
            fixedDelayString = "${ssabangpalbang.residence-evidence.destruction.poll-interval:10m}"
    )
    public void destroyDue() {
        try {
            DestructionResult result = destructionService.runOnce(
                    clock.instant(),
                    properties.destruction().batchSize()
            );
            if (result.destroyed() > 0 || result.failed() > 0) {
                log.info(
                        "[residence-evidence] 증빙 파기 주기를 마쳤습니다. destroyed={} failed={}",
                        result.destroyed(),
                        result.failed()
                );
            }
        } catch (RuntimeException exception) {
            log.warn(
                    "[residence-evidence] 증빙 파기 주기가 실패했습니다. 다음 주기에 다시 시도합니다. type={}",
                    exception.getClass().getSimpleName()
            );
        }
    }
}

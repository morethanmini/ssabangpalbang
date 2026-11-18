package com.ssafy.ssabangpalbang.residenceverification;

import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.function.IntSupplier;

/**
 * 거주 인증 주기 작업(BE-075): 배지 만료, 만료 14일 전 안내, 보완 기한 초과 취소, 신청에 안 쓴 원본 파기 예약.
 * 증빙 기능이 켜졌을 때만 bean이 생긴다(기본 꺼짐). 배지 표시는 이 작업과 상관없이 기간으로 계산하므로 늦어도 틀리지 않는다.
 */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "ssabangpalbang.residence-evidence", name = "enabled", havingValue = "true")
public class ResidenceApplicationLifecycleScheduler {

    private static final Logger log = LoggerFactory.getLogger(ResidenceApplicationLifecycleScheduler.class);

    private final ResidenceApplicationService service;

    @Scheduled(
            initialDelayString = "${ssabangpalbang.residence-verification.lifecycle-interval:10m}",
            fixedDelayString = "${ssabangpalbang.residence-verification.lifecycle-interval:10m}"
    )
    public void run() {
        step("expired", service::expireDue);
        step("expiring-checked", service::notifyExpiring);
        step("supplement-canceled", service::cancelOverdueSupplements);
        step("unlinked-files-scheduled", service::scheduleUnlinkedFiles);
    }

    private static void step(String name, IntSupplier work) {
        try {
            int count = work.getAsInt();
            if (count > 0) {
                log.info("[residence-verification] {}={}", name, count);
            }
        } catch (RuntimeException exception) {
            log.warn("[residence-verification] {} 작업이 실패했습니다. 다음 주기에 다시 시도합니다. type={}",
                    name, exception.getClass().getSimpleName());
        }
    }
}

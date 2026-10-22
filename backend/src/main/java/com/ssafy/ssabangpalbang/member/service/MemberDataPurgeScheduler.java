package com.ssafy.ssabangpalbang.member.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 되돌릴 수 없는 작업이라 기본값은 꺼 둔다.
 * 운영에서 검증한 뒤 {@code SSABANGPALBANG_MEMBER_PURGE_ENABLED=true}로 켠다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(
        prefix = "ssabangpalbang.member.purge",
        name = "enabled",
        havingValue = "true"
)
public class MemberDataPurgeScheduler {

    private static final int BATCH_SIZE = 100;

    private final MemberDataPurgeService memberDataPurgeService;

    // ponytail: 한 번에 100명만 처리한다. 밀리면 다음 시각에 이어서 처리된다.
    @Scheduled(
            cron = "${ssabangpalbang.member.purge.cron:0 0 * * * *}",
            zone = "Asia/Seoul"
    )
    public void purgeDueMembers() {
        int purgedCount = 0;
        for (Long withdrawalId : memberDataPurgeService.findPurgeDueIds(BATCH_SIZE)) {
            if (purgeSafely(withdrawalId)) {
                purgedCount++;
            }
        }
        if (purgedCount > 0) {
            log.info("탈퇴 회원 개인정보 파기 완료: purgedCount={}", purgedCount);
        }
    }

    private boolean purgeSafely(Long withdrawalId) {
        try {
            return memberDataPurgeService.purge(withdrawalId);
        } catch (RuntimeException exception) {
            log.error(
                    "탈퇴 회원 개인정보 파기에 실패했습니다. withdrawalId={}",
                    withdrawalId,
                    exception
            );
            return false;
        }
    }
}

package com.ssafy.ssabangpalbang.member.service;

import com.ssafy.ssabangpalbang.global.error.DatabaseFailureLogging;
import com.ssafy.ssabangpalbang.media.service.MediaService;
import com.ssafy.ssabangpalbang.member.repository.MemberDataPurgeRepository.FileToErase;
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
    private final MediaService mediaService;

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
        eraseFiles();
    }

    // 파기 트랜잭션이 끝난 뒤 저장소 원본을 지운다. 실패한 파일은 다음 실행에서 다시 고른다.
    // ponytail: 계속 실패하는 파일이 100개 쌓이면 뒤 파일이 밀린다. 그러면 시도 횟수 컬럼을 둔다.
    private void eraseFiles() {
        for (FileToErase file : memberDataPurgeService.findFilesToErase(BATCH_SIZE)) {
            try {
                mediaService.delete(file.ownerId(), file.fileId());
            } catch (RuntimeException exception) {
                log.warn(
                        "탈퇴 회원 파일 삭제에 실패했습니다. fileId={} type={}",
                        file.fileId(),
                        exception.getClass().getName()
                );
            }
        }
    }

    private boolean purgeSafely(Long withdrawalId) {
        try {
            return memberDataPurgeService.purge(withdrawalId);
        } catch (RuntimeException exception) {
            // 파기 SQL의 제약 위반 메시지에는 행 값(닉네임·본문)이 들어가므로 DB 예외는 클래스·SQLState만 남긴다.
            if (!DatabaseFailureLogging.logIfDatabaseFailure(
                    log,
                    "탈퇴 회원 개인정보 파기에 실패했습니다. withdrawalId=" + withdrawalId,
                    exception
            )) {
                log.error(
                        "탈퇴 회원 개인정보 파기에 실패했습니다. withdrawalId={}",
                        withdrawalId,
                        exception
                );
            }
            return false;
        }
    }
}

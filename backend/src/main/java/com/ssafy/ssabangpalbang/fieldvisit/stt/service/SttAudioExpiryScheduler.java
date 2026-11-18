package com.ssafy.ssabangpalbang.fieldvisit.stt.service;

import com.ssafy.ssabangpalbang.fieldvisit.stt.repository.SttAudioExpiryQueryRepository;
import com.ssafy.ssabangpalbang.fieldvisit.stt.repository.SttAudioExpiryQueryRepository.ExpiredAudio;
import com.ssafy.ssabangpalbang.media.service.MediaService;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;

/**
 * 전사에 성공한 음성은 {@link SttAudioCleanupScheduler}가 지운다. 실패했거나 요청하지 않은 음성은
 * 보관 기한(업로드 +24시간)이 지나면 여기서 지운다(BE-016 Q11).
 */
@Component
@RequiredArgsConstructor
@ConditionalOnExpression(
        "${ssabangpalbang.fieldvisit.stt.reliability.enabled:false} "
                + "and ${ssabangpalbang.media.gateway.enabled:false}"
)
public class SttAudioExpiryScheduler {

    private static final Logger log =
            LoggerFactory.getLogger(SttAudioExpiryScheduler.class);
    private static final int BATCH_SIZE = 100;

    private final SttAudioExpiryQueryRepository expiryQueryRepository;
    private final MediaService mediaService;
    private final Clock clock;

    // ponytail: 계속 실패하는 파일이 100개 쌓이면 뒤 파일이 밀린다. 그러면 시도 횟수 컬럼을 둔다.
    @Scheduled(
            fixedDelayString =
                    "${ssabangpalbang.fieldvisit.stt.reliability.audio-expiry-poll-interval:10m}"
    )
    public void deleteExpiredAudio() {
        for (ExpiredAudio audio : expiryQueryRepository.findExpiredAudio(
                clock.instant(),
                BATCH_SIZE
        )) {
            deleteSafely(audio);
        }
    }

    // 실패하면 파일이 그대로 남아 다음 주기에 다시 고른다.
    private void deleteSafely(ExpiredAudio audio) {
        try {
            mediaService.delete(audio.ownerId(), audio.fileId());
        } catch (RuntimeException failure) {
            log.warn(
                    "[stt-audio-expiry] 만료 음성 삭제에 실패했습니다. fileId={} type={}",
                    audio.fileId(),
                    failure.getClass().getName()
            );
        }
    }
}

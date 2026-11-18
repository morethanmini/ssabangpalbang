package com.ssafy.ssabangpalbang.fieldvisit.photodraft;

import com.ssafy.ssabangpalbang.fieldvisit.repository.FieldPhotoDraftRepository;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;

/**
 * BE-076: 임장 참여가 끝나고 7일이 지나도록 적용·취소하지 않은 사진 초안을 취소한다.
 * 끝난 참여에서는 사용자가 적용·취소할 수 없어 초안이 영원히 열려 있게 되기 때문이다.
 * 취소된 초안의 사진은 어디에도 연결되지 않으면 기존 미디어 정리 규칙을 따른다.
 */
@Component
@RequiredArgsConstructor
public class PhotoDraftExpiryScheduler {

    static final Duration RETENTION = Duration.ofDays(7);
    private static final int BATCH_SIZE = 100;
    private static final Logger log = LoggerFactory.getLogger(PhotoDraftExpiryScheduler.class);

    private final FieldPhotoDraftRepository draftRepository;
    private final PhotoDraftAnalysisService draftAnalysisService;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    @Scheduled(
            initialDelayString = "${ssabangpalbang.fieldvisit.photo-draft.expiry-poll-interval:1h}",
            fixedDelayString = "${ssabangpalbang.fieldvisit.photo-draft.expiry-poll-interval:1h}"
    )
    public void cancelAbandonedDrafts() {
        for (Long draftId : draftRepository.findAbandonedDraftIds(clock.instant().minus(RETENTION), BATCH_SIZE)) {
            try {
                transactionTemplate.executeWithoutResult(status -> cancel(draftId));
            } catch (RuntimeException failure) {
                // 실패한 초안은 열린 채로 남아 다음 주기에 다시 고른다.
                log.warn("[photo-draft-expiry] 방치 초안 취소에 실패했습니다. draftId={} type={}",
                        draftId, failure.getClass().getName());
            }
        }
    }

    // 고른 뒤 잠그기 전에 적용·취소됐을 수 있어 잠근 뒤 다시 확인한다.
    void cancel(Long draftId) {
        draftRepository.findByIdForUpdate(draftId)
                .filter(draft -> !draft.isApplied() && !draft.isCanceled())
                .ifPresent(draft -> {
                    draft.cancel(clock.instant());
                    draftAnalysisService.onDraftClosed(draftId);
                });
    }
}

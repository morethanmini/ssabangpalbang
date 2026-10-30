package com.ssafy.ssabangpalbang.fieldvisit.photojob.service;

import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJob;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJobStatus;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.repository.PhotoJobRepository;
import com.ssafy.ssabangpalbang.fieldvisit.photodraft.PhotoDraftAnalysisService;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;

@Service
@RequiredArgsConstructor
@ConditionalOnProperty(
        prefix = "ssabangpalbang.fieldvisit.photo-job",
        name = "enabled",
        havingValue = "true"
)
public class PhotoJobWatchdogProcessor {

    private final PhotoJobRepository photoJobRepository;
    private final PhotoJobProperties properties;
    private final PhotoDraftAnalysisService draftAnalysisService;

    /**
     * 잠금을 잡은 뒤 아직 같은 상태로 오래 머물러 있을 때만 실패 처리한다.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void failOne(
            Long jobId,
            PhotoJobStatus expectedStatus,
            String code,
            String reason,
            OffsetDateTime failedAt
    ) {
        PhotoJob job = photoJobRepository.findByIdForUpdate(jobId).orElse(null);
        if (job == null
                || job.getStatus() != expectedStatus
                || !isStillStale(job, expectedStatus, failedAt)) {
            return;
        }
        job.fail(code, reason, true, failedAt);
        if (job.isDraftJob()) {
            draftAnalysisService.onJobFailed(job);
        }
    }

    private boolean isStillStale(
            PhotoJob job,
            PhotoJobStatus expectedStatus,
            OffsetDateTime now
    ) {
        if (expectedStatus == PhotoJobStatus.PENDING) {
            return job.getLastDispatchedAt() != null
                    && !job.getLastDispatchedAt().isAfter(
                    now.minus(properties.pendingTimeout())
            );
        }
        if (expectedStatus == PhotoJobStatus.PROCESSING) {
            return job.getUpdatedAt() != null
                    && !job.getUpdatedAt().isAfter(
                    now.minus(properties.processingTimeout())
            );
        }
        return false;
    }
}

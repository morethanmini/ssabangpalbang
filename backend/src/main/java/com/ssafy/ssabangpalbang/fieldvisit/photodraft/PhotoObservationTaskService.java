package com.ssafy.ssabangpalbang.fieldvisit.photodraft;

import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJob;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJobStage;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.integration.kafka.PhotoJobResultMessage;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.repository.PhotoJobRepository;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.service.PhotoJobResultHandler;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.media.domain.FileMeta;
import com.ssafy.ssabangpalbang.media.domain.UploadStatus;
import com.ssafy.ssabangpalbang.media.repository.FileMetaRepository;
import com.ssafy.ssabangpalbang.media.service.MediaAccessUrl;
import com.ssafy.ssabangpalbang.media.service.MediaAccessUrlProvider;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Optional;

/**
 * GPU 워커가 관찰(AI-004) 작업을 맡고 결과를 돌려주는 창구. 맡은 작업은 PROCESSING이 되어 다른 워커가 못 가져가고,
 * 멈추면 기존 워치독이 FAILED로 끝낸다. 결과는 현재 attemptNo일 때만 반영하므로 따로 임대 토큰을 두지 않는다.
 *
 * <p>원본 사진을 내주므로 워커는 VLM에 넣기 전에 메모리에서 가려야 한다(계약 4장).</p>
 */
@Service
@RequiredArgsConstructor
public class PhotoObservationTaskService {

    private static final int MAX_SKIPS_PER_CLAIM = 5;
    private static final String PHOTO_UNAVAILABLE = "PHOTO_NOT_FOUND";

    private final PhotoJobRepository photoJobRepository;
    private final FileMetaRepository fileMetaRepository;
    private final MediaAccessUrlProvider accessUrlProvider;
    private final PhotoJobResultHandler resultHandler;
    private final PhotoDraftAnalysisService draftAnalysisService;
    private final Clock clock;

    public record Claim(
            String jobId,
            int attemptNo,
            Long draftId,
            String photoVersion,
            String contentType,
            Long sizeBytes,
            String downloadUrl,
            Instant downloadUrlExpiresAt
    ) {
    }

    @Transactional
    public Optional<Claim> claim() {
        OffsetDateTime now = OffsetDateTime.now(clock);
        for (int skipped = 0; skipped < MAX_SKIPS_PER_CLAIM; skipped++) {
            PhotoJob job = photoJobRepository.findNextPendingObservationForUpdate().orElse(null);
            if (job == null) {
                return Optional.empty();
            }
            FileMeta photo = fileMetaRepository.findById(job.getPhotoFileId())
                    .filter(file -> file.getUploadStatus() == UploadStatus.COMPLETED)
                    .filter(file -> file.getDeletedAt() == null)
                    .orElse(null);
            MediaAccessUrl download = photo == null ? null : downloadUrl(photo);
            if (download == null) {
                // 받을 수 없는 사진이 뒤 작업을 막지 않게 끝내고, 초안은 사용자가 직접 고르게 둔다.
                job.fail(PHOTO_UNAVAILABLE, "Photo is unavailable", false, now);
                draftAnalysisService.onJobFailed(job);
                continue;
            }
            job.start(now, now);
            return Optional.of(new Claim(
                    job.getJobId(),
                    job.getAttemptNo(),
                    job.getDraftId(),
                    PhotoDraftAnalysisService.photoVersion(photo),
                    photo.getContentType(),
                    photo.getSizeBytes(),
                    download.url(),
                    download.expiresAt()
            ));
        }
        return Optional.empty();
    }

    public void complete(String jobId, int attemptNo, PhotoJobResultMessage.Observation observation) {
        requireCurrent(resultHandler.handleObservationCompleted(
                jobId, attemptNo, observation, OffsetDateTime.now(clock)
        ));
    }

    public void fail(String jobId, int attemptNo, String failCode, String failReason, boolean retryable) {
        requireCurrent(resultHandler.handleFailure(
                jobId, attemptNo, PhotoJobStage.OBSERVATION, failCode, failReason, retryable, OffsetDateTime.now(clock)
        ));
    }

    /** 같은 결과 재전송·취소된 작업은 워커가 할 일이 없으므로 성공으로 끝낸다. */
    private static void requireCurrent(PhotoJobResultHandler.Outcome outcome) {
        switch (outcome) {
            case APPLIED, IGNORED_DUPLICATE -> {
            }
            case IGNORED_UNKNOWN -> throw new BusinessException(ErrorCode.DEID_TASK_NOT_FOUND);
            case IGNORED_STALE, IGNORED_FUTURE -> throw new BusinessException(ErrorCode.DEID_LEASE_INVALID);
        }
    }

    private MediaAccessUrl downloadUrl(FileMeta photo) {
        try {
            return accessUrlProvider.issue(photo.getId());
        } catch (BusinessException exception) {
            if (exception.getErrorCode() == ErrorCode.MEDIA_FILE_NOT_FOUND
                    || exception.getErrorCode() == ErrorCode.MEDIA_ACCESS_DENIED) {
                return null;
            }
            throw exception;
        }
    }
}

package com.ssafy.ssabangpalbang.media.deidentification;

import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.media.deidentification.config.DeidentificationProperties;
import com.ssafy.ssabangpalbang.media.deidentification.dto.DeidentificationDtos.ClaimResponse;
import com.ssafy.ssabangpalbang.media.deidentification.dto.DeidentificationDtos.CompleteRequest;
import com.ssafy.ssabangpalbang.media.deidentification.dto.DeidentificationDtos.FailRequest;
import com.ssafy.ssabangpalbang.media.deidentification.dto.DeidentificationDtos.TaskStatusResponse;
import com.ssafy.ssabangpalbang.media.deidentification.dto.DeidentificationDtos.UploadRequest;
import com.ssafy.ssabangpalbang.media.deidentification.dto.DeidentificationDtos.UploadResponse;
import com.ssafy.ssabangpalbang.media.domain.FileDerivative;
import com.ssafy.ssabangpalbang.media.domain.FileDerivativeKind;
import com.ssafy.ssabangpalbang.media.domain.FileMeta;
import com.ssafy.ssabangpalbang.media.domain.FileUsage;
import com.ssafy.ssabangpalbang.media.domain.UploadStatus;
import com.ssafy.ssabangpalbang.media.dto.response.MediaPrepareResponse;
import com.ssafy.ssabangpalbang.media.repository.FileDerivativeRepository;
import com.ssafy.ssabangpalbang.media.repository.FileMetaRepository;
import com.ssafy.ssabangpalbang.media.service.FileDerivativeService;
import com.ssafy.ssabangpalbang.media.service.MediaAccessUrl;
import com.ssafy.ssabangpalbang.media.service.MediaAccessUrlProvider;
import com.ssafy.ssabangpalbang.media.service.MediaMutationService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * AI-002 GPU 비식별화 처리기의 폴링 창구다.
 *
 * <p>흐름: 작업 맡기(claim) → 원본 다운로드(발급된 URL) → 사본 업로드 주소 받기 →
 * 업로드 → 완료 제출. 임대가 끝나도록 결과가 없으면 다른 처리기가 다시 맡는다.
 * 원본은 덮어쓰지 않고, 가린 사본은 BE-009 공개 사본(file_derivative)으로 연결된다.</p>
 */
@Service
@RequiredArgsConstructor
public class DeidentificationTaskService {

    public static final String PROCESSOR = "ai-002/gpu";
    static final String RETRY_EXHAUSTED = "DEID_RETRY_EXHAUSTED";
    static final String SOURCE_UNAVAILABLE = "DEID_SOURCE_UNAVAILABLE";
    private static final int MAX_SKIPS_PER_CLAIM = 5;

    private final FileDerivativeRepository derivativeRepository;
    private final FileMetaRepository fileMetaRepository;
    private final FileDerivativeService derivativeService;
    private final MediaMutationService mediaMutationService;
    private final MediaAccessUrlProvider accessUrlProvider;
    private final DeidentificationProperties properties;
    private final DeidReleaseCodec releaseCodec;
    private final Clock clock;

    @Transactional
    public Optional<ClaimResponse> claim(String workerId) {
        Instant now = clock.instant();
        for (int skipped = 0; skipped < MAX_SKIPS_PER_CLAIM; skipped++) {
            FileDerivative task = nextClaimable(now).orElse(null);
            if (task == null) {
                return Optional.empty();
            }
            if (task.getAttemptCount() >= properties.maxAttempts()) {
                task.fail(RETRY_EXHAUSTED, now);
                recoverFailedRelease(task);
                continue;
            }
            FileMeta source = fileMetaRepository.findById(task.getSourceFileId())
                    .filter(file -> file.getUploadStatus() == UploadStatus.COMPLETED)
                    .filter(file -> file.getDeletedAt() == null)
                    .orElse(null);
            MediaAccessUrl download = source == null ? null : downloadUrl(source);
            if (download == null) {
                // 원본이 지워졌거나 받을 수 없는 작업이 다른 작업을 막지 않게 끝낸다.
                task.fail(SOURCE_UNAVAILABLE, now);
                continue;
            }
            String leaseToken = UUID.randomUUID().toString();
            Instant leaseExpiresAt = now.plus(properties.leaseDuration());
            task.lease(leaseToken, workerId, leaseExpiresAt, now);
            return Optional.of(new ClaimResponse(
                    task.getId(),
                    leaseToken,
                    leaseExpiresAt,
                    task.getAttemptCount(),
                    source.getId(),
                    source.getContentType(),
                    source.getSizeBytes(),
                    download.url(),
                    download.expiresAt(),
                    releaseCodec.hasRelease(task.getDetections())
                            ? releaseCodec.releaseBoxes(task.getDetections())
                            : null
            ));
        }
        return Optional.empty();
    }

    @Transactional
    public UploadResponse issueUpload(Long taskId, UploadRequest request) {
        Instant now = clock.instant();
        FileDerivative task = lockedTask(taskId);
        requireLease(task, request.leaseToken(), now);
        FileMeta source = fileMetaRepository.findById(task.getSourceFileId())
                .orElseThrow(() -> new BusinessException(ErrorCode.DEID_TASK_NOT_FOUND));

        MediaPrepareResponse upload = mediaMutationService.prepareSystemUpload(
                source.getOwnerId(),
                source.getStudyId(),
                FileUsage.FIELD_PHOTO,
                request.contentType(),
                request.sizeBytes()
        );
        task.assignUpload(upload.fileId(), now);
        return new UploadResponse(
                upload.fileId(),
                upload.uploadUrl(),
                upload.method(),
                upload.requiredHeaders(),
                upload.uploadUrlExpiresAt()
        );
    }

    /**
     * 업로드된 사본을 검증하고 공개 사본으로 연결한다. 같은 결과를 다시 보내면
     * 현재 상태를 그대로 돌려준다.
     */
    @Transactional(noRollbackFor = BusinessException.class)
    public TaskStatusResponse complete(Long taskId, CompleteRequest request) {
        Instant now = clock.instant();
        FileDerivative task = lockedTask(taskId);
        if (!task.isPending()) {
            if (Objects.equals(task.getDerivativeFileId(), request.uploadFileId())) {
                return toStatus(task);
            }
            throw new BusinessException(ErrorCode.DEID_LEASE_INVALID);
        }
        // 임대가 조금 지났어도 아무도 다시 맡지 않았다면(토큰 그대로) 결과를 받는다.
        requireLeaseHolder(task, request.leaseToken());
        if (!Objects.equals(task.getUploadFileId(), request.uploadFileId())) {
            throw new BusinessException(ErrorCode.DEID_UPLOAD_INVALID);
        }

        mediaMutationService.completeSystemUpload(request.uploadFileId());
        task.recordDetections(
                request.pipelineVersion(),
                releaseCodec.mergeResult(task.getDetections(), detections(request)),
                now
        );
        FileDerivative completed = derivativeService.complete(
                task.getId(),
                request.uploadFileId(),
                request.reviewRequired()
        );
        return toStatus(completed);
    }

    /**
     * 처리기 실패를 기록한다. 재시도 가능하고 횟수가 남았으면 임대만 풀어 다시
     * 맡을 수 있게 하고, 아니면 사본 작업을 실패로 끝낸다.
     */
    @Transactional
    public TaskStatusResponse fail(Long taskId, FailRequest request) {
        Instant now = clock.instant();
        FileDerivative task = lockedTask(taskId);
        if (!task.isPending()) {
            return toStatus(task);
        }
        requireLeaseHolder(task, request.leaseToken());
        if (request.retryable() && task.getAttemptCount() < properties.maxAttempts()) {
            task.releaseLease(request.failCode(), now);
            return toStatus(task);
        }
        FileDerivative failed = derivativeService.fail(task.getId(), request.failCode());
        recoverFailedRelease(failed);
        return toStatus(failed);
    }

    /**
     * 가리기 취소 작업이 끝내 실패하면 그 버전이 최신이 되어 사진에 쓸 사본이 없어진다.
     * 원본에서 일반 가리기를 다시 하도록 다음 버전 작업을 만들고, 앱이 실패를 알 수 있게 표시해 둔다.
     */
    private void recoverFailedRelease(FileDerivative failed) {
        if (!releaseCodec.hasRelease(failed.getDetections())) {
            return;
        }
        // 원본이 지워졌으면 다시 만들 수 없다. request()가 던지면 트랜잭션 전체가 롤백되므로 먼저 거른다.
        boolean sourceUsable = fileMetaRepository.findById(failed.getSourceFileId())
                .filter(file -> file.getUploadStatus() == UploadStatus.COMPLETED)
                .filter(file -> file.getDeletedAt() == null)
                .isPresent();
        if (!sourceUsable) {
            return;
        }
        FileDerivative retry = derivativeService.request(
                failed.getSourceFileId(),
                FileDerivativeKind.PUBLIC_REDACTED,
                PROCESSOR
        );
        retry.recordDetections(null, releaseCodec.releaseFailedMarker(), clock.instant());
    }

    private Optional<FileDerivative> nextClaimable(Instant now) {
        Optional<FileDerivative> existing = derivativeRepository
                .lockNextClaimableRedactionId(now)
                .flatMap(derivativeRepository::findById);
        if (existing.isPresent()) {
            return existing;
        }
        Long sourceFileId = derivativeRepository.lockNextUnredactedPhotoId().orElse(null);
        if (sourceFileId == null) {
            return Optional.empty();
        }
        // 잠그기 직전에 다른 처리기가 만든 작업은 조회 시점에 안 보일 수 있어 다시 확인한다.
        if (derivativeRepository.existsBySourceFileIdAndKind(
                sourceFileId,
                FileDerivativeKind.PUBLIC_REDACTED
        )) {
            return derivativeRepository.lockNextClaimableRedactionId(now)
                    .flatMap(derivativeRepository::findById);
        }
        return Optional.of(derivativeService.request(
                sourceFileId,
                FileDerivativeKind.PUBLIC_REDACTED,
                PROCESSOR
        ));
    }

    private MediaAccessUrl downloadUrl(FileMeta source) {
        try {
            return accessUrlProvider.issue(source.getId());
        } catch (BusinessException exception) {
            if (exception.getErrorCode() == ErrorCode.MEDIA_FILE_NOT_FOUND
                    || exception.getErrorCode() == ErrorCode.MEDIA_ACCESS_DENIED) {
                return null;
            }
            throw exception;
        }
    }

    private FileDerivative lockedTask(Long taskId) {
        FileDerivative task = derivativeRepository.findByIdForUpdate(taskId)
                .orElseThrow(() -> new BusinessException(ErrorCode.DEID_TASK_NOT_FOUND));
        if (task.getKind() != FileDerivativeKind.PUBLIC_REDACTED) {
            throw new BusinessException(ErrorCode.DEID_TASK_NOT_FOUND);
        }
        return task;
    }

    private void requireLease(FileDerivative task, String leaseToken, Instant now) {
        if (!task.isLeasedBy(leaseToken, now)) {
            throw new BusinessException(ErrorCode.DEID_LEASE_INVALID);
        }
    }

    private void requireLeaseHolder(FileDerivative task, String leaseToken) {
        if (!task.holdsLease(leaseToken)) {
            throw new BusinessException(ErrorCode.DEID_LEASE_INVALID);
        }
    }

    private static Map<String, Object> detections(CompleteRequest request) {
        Map<String, Object> detections = new LinkedHashMap<>();
        detections.put("faces", request.faces());
        detections.put("plates", request.plates());
        detections.put(
                "reviewReasons",
                request.reviewReasons() == null ? List.of() : request.reviewReasons()
        );
        if (request.releaseResults() != null) {
            detections.put("releaseResults", request.releaseResults());
        }
        return detections;
    }

    private static TaskStatusResponse toStatus(FileDerivative task) {
        return new TaskStatusResponse(
                task.getId(),
                task.getStatus().name(),
                task.getDerivativeFileId(),
                task.getAttemptCount()
        );
    }
}

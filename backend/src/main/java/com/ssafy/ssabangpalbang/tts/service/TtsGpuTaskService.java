package com.ssafy.ssabangpalbang.tts.service;

import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.media.domain.FileUsage;
import com.ssafy.ssabangpalbang.media.dto.response.MediaPrepareResponse;
import com.ssafy.ssabangpalbang.media.service.MediaMutationService;
import com.ssafy.ssabangpalbang.tts.config.TtsProperties;
import com.ssafy.ssabangpalbang.tts.domain.TtsJob;
import com.ssafy.ssabangpalbang.tts.domain.TtsJobStatus;
import com.ssafy.ssabangpalbang.tts.repository.TtsJobRepository;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * AI-019 GPU 워커 창구. 워커는 맡고(claim) → 올릴 주소를 받고(upload) → 올린 뒤 완료(complete)하거나 실패(fail)를 알린다.
 * 계약: docs/contracts/ai-019-gpu-tts-worker.md. 로그에 문장·주소를 남기지 않는다.
 */
@Service
@RequiredArgsConstructor
public class TtsGpuTaskService {

    private static final Logger log = LoggerFactory.getLogger(TtsGpuTaskService.class);
    private static final int MAX_SKIPS_PER_CLAIM = 5;
    private static final SecureRandom RANDOM = new SecureRandom();
    static final String ATTEMPTS_EXHAUSTED = "ATTEMPTS_EXHAUSTED";

    private final TtsJobRepository repository;
    private final MediaMutationService mediaMutationService;
    private final TtsProperties properties;
    private final Clock clock;

    public record Claim(
            Long taskId,
            String leaseToken,
            int attemptNo,
            Instant leaseExpiresAt,
            String voice,
            String text
    ) {
    }

    public record Upload(
            Long uploadFileId,
            String uploadUrl,
            String method,
            Map<String, String> requiredHeaders,
            Instant uploadUrlExpiresAt
    ) {
    }

    @Transactional
    public Optional<Claim> claim(String workerId) {
        Instant now = clock.instant();
        for (int skipped = 0; skipped < MAX_SKIPS_PER_CLAIM; skipped++) {
            TtsJob job = repository.findNextClaimableForUpdate(now, now.minus(properties.claimWindow()))
                    .orElse(null);
            if (job == null) {
                return Optional.empty();
            }
            if (job.getAttemptCount() >= properties.maxAttempts()) {
                // 임대가 끝난 채 남은 작업인데 횟수를 다 썼다.
                job.fail(ATTEMPTS_EXHAUSTED, now);
                continue;
            }
            String token = HexFormat.of().formatHex(randomBytes());
            Instant leaseExpiresAt = now.plus(properties.leaseDuration());
            job.claim(token, leaseExpiresAt, now);
            log.info("팔방이 음성 작업을 맡겼습니다. taskId={}, attemptNo={}, workerId={}",
                    job.getId(), job.getAttemptCount(), workerId);
            return Optional.of(new Claim(job.getId(), token, job.getAttemptCount(), leaseExpiresAt,
                    job.getVoice().name(), job.getTextContent()));
        }
        return Optional.empty();
    }

    @Transactional
    public Upload issueUpload(Long taskId, String leaseToken, String contentType, long sizeBytes) {
        Instant now = clock.instant();
        TtsJob job = locked(taskId);
        if (!job.holdsLease(leaseToken) || job.leaseExpired(now)) {
            throw new BusinessException(ErrorCode.DEID_LEASE_INVALID);
        }
        // 같은 문장을 여러 사람이 함께 쓰는 음성이라 스터디에 묶지 않는다(처음 요청한 회원 소유).
        MediaPrepareResponse upload = mediaMutationService.prepareSystemUpload(
                job.getOwnerId(), null, FileUsage.TTS_AUDIO, contentType, sizeBytes
        );
        job.assignUpload(upload.fileId(), now);
        return new Upload(upload.fileId(), upload.uploadUrl(), upload.method(),
                upload.requiredHeaders(), upload.uploadUrlExpiresAt());
    }

    /** 같은 완료를 다시 보내면 그대로 성공한다. 임대가 조금 지났어도 아무도 다시 맡지 않았으면(토큰 그대로) 받는다. */
    @Transactional(noRollbackFor = BusinessException.class)
    public void complete(Long taskId, String leaseToken, Long uploadFileId, String model) {
        Instant now = clock.instant();
        TtsJob job = locked(taskId);
        if (job.getStatus() == TtsJobStatus.DONE && Objects.equals(job.getAudioFileId(), uploadFileId)) {
            return;
        }
        if (!job.holdsLease(leaseToken)) {
            throw new BusinessException(ErrorCode.DEID_LEASE_INVALID);
        }
        if (!Objects.equals(job.getUploadFileId(), uploadFileId)) {
            throw new BusinessException(ErrorCode.DEID_UPLOAD_INVALID);
        }
        mediaMutationService.completeSystemUpload(uploadFileId);
        job.complete(uploadFileId, now);
        log.info("팔방이 음성을 저장했습니다. taskId={}, attemptNo={}, model={}", taskId, job.getAttemptCount(), model);
    }

    /** 재시도 가능하고 횟수가 남았으면 대기로 돌리고, 아니면 실패로 끝낸다. 이미 끝났거나 임대가 바뀌었으면 무시한다. */
    @Transactional
    public void fail(Long taskId, String leaseToken, String failCode, boolean retryable) {
        Instant now = clock.instant();
        TtsJob job = locked(taskId);
        if (!job.holdsLease(leaseToken)) {
            if (job.getStatus() == TtsJobStatus.PROCESSING) {
                throw new BusinessException(ErrorCode.DEID_LEASE_INVALID);
            }
            return;
        }
        if (retryable && job.getAttemptCount() < properties.maxAttempts()) {
            job.release(failCode, now);
        } else {
            job.fail(failCode, now);
        }
        log.warn("팔방이 음성을 만들지 못했습니다. taskId={}, attemptNo={}, failCode={}, retryable={}",
                taskId, job.getAttemptCount(), failCode, retryable);
    }

    private TtsJob locked(Long taskId) {
        return repository.findByIdForUpdate(taskId)
                .orElseThrow(() -> new BusinessException(ErrorCode.DEID_TASK_NOT_FOUND));
    }

    private static byte[] randomBytes() {
        byte[] bytes = new byte[24];
        RANDOM.nextBytes(bytes);
        return bytes;
    }
}

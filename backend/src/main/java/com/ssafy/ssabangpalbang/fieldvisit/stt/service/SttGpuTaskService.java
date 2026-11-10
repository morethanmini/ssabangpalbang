package com.ssafy.ssabangpalbang.fieldvisit.stt.service;

import com.ssafy.ssabangpalbang.fieldvisit.stt.domain.SttDispatchOutbox;
import com.ssafy.ssabangpalbang.fieldvisit.stt.domain.SttJob;
import com.ssafy.ssabangpalbang.fieldvisit.stt.repository.SttDispatchOutboxRepository;
import com.ssafy.ssabangpalbang.fieldvisit.stt.repository.SttJobAttemptRepository;
import com.ssafy.ssabangpalbang.fieldvisit.stt.repository.SttJobRepository;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.media.service.MediaAccessUrl;
import com.ssafy.ssabangpalbang.media.service.MediaAccessUrlProvider;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * AI-015 GPU 워커가 녹음 변환 작업을 맡고 결과를 돌려주는 창구(사진 관찰 작업과 같은 방식).
 * 맡은 작업은 PROCESSING이 되어 다른 워커가 못 가져가고, 멈추면 기존 워치독이 processing-timeout 뒤 FAILED로 끝낸다.
 * 결과는 Kafka 결과와 같은 {@link SttResultHandler}로 반영하므로 현재 attemptNo일 때만 저장되고 중복은 무시된다.
 */
@Service
@RequiredArgsConstructor
public class SttGpuTaskService {

    private static final Logger log = LoggerFactory.getLogger(SttGpuTaskService.class);
    private static final int MAX_SKIPS_PER_CLAIM = 5;
    static final int MAX_SEGMENT_COUNT = 5000;
    static final int MAX_SEGMENT_TEXT_LENGTH = 2000;
    private static final String AUDIO_UNAVAILABLE = "AUDIO_NOT_FOUND";
    private static final String DISPATCH_MISSING = "DISPATCH_RECORD_MISSING";

    private final SttJobRepository sttJobRepository;
    private final SttJobAttemptRepository sttJobAttemptRepository;
    private final SttDispatchOutboxRepository outboxRepository;
    private final MediaAccessUrlProvider accessUrlProvider;
    private final SttResultHandler resultHandler;
    private final Clock clock;

    public record Claim(
            String sttId,
            int attemptNo,
            String contentType,
            String language,
            String downloadUrl,
            Instant downloadUrlExpiresAt
    ) {
    }

    @Transactional
    public Optional<Claim> claim(String workerId) {
        OffsetDateTime now = OffsetDateTime.now(clock);
        for (int skipped = 0; skipped < MAX_SKIPS_PER_CLAIM; skipped++) {
            SttJob job = sttJobRepository.findNextDispatchedPendingForUpdate().orElse(null);
            if (job == null) {
                return Optional.empty();
            }
            int attemptNo = sttJobAttemptRepository.findTopBySttJobIdOrderByAttemptNoDesc(job.getId())
                    .orElseThrow(() -> new IllegalStateException(
                            "STT 작업의 attempt 이력이 없습니다. sttId=" + job.getSttId()
                    ))
                    .getAttemptNo();
            SttDispatchOutbox outbox = outboxRepository.findBySttIdAndAttemptNo(job.getSttId(), attemptNo)
                    .orElse(null);
            if (outbox == null) {
                // 큐에 올라간 작업에는 항상 아웃박스가 있다. 없으면 뒤 작업을 막지 않게 재시도 가능한 실패로 끝낸다.
                failQuietly(job.getSttId(), attemptNo, DISPATCH_MISSING, "Dispatch record is missing", true, now);
                continue;
            }
            MediaAccessUrl download = downloadUrl(job.getAudioFileId());
            if (download == null) {
                // 녹음이 지워졌거나 만료됐으면 다시 해도 받을 수 없다.
                failQuietly(job.getSttId(), attemptNo, AUDIO_UNAVAILABLE, "Audio is unavailable", false, now);
                continue;
            }
            resultHandler.markProcessing(new SttProcessingResult(job.getSttId(), attemptNo, now));
            log.info("GPU STT 작업을 맡겼습니다. sttId={}, attemptNo={}, workerId={}",
                    job.getSttId(), attemptNo, workerId);
            return Optional.of(new Claim(
                    job.getSttId(),
                    attemptNo,
                    outbox.getContentType(),
                    outbox.getLanguage(),
                    download.url(),
                    download.expiresAt()
            ));
        }
        return Optional.empty();
    }

    /** @param model 비교용으로 로그에만 남긴다(저장하지 않음). */
    public void complete(
            String sttId,
            int attemptNo,
            String textContent,
            List<SttTranscriptSegment> segments,
            String model
    ) {
        validateSegments(segments);
        SttResultHandler.HandlingOutcome outcome = resultHandler.handleSuccess(new SttSuccessResult(
                sttId, attemptNo, textContent, OffsetDateTime.now(clock), segments
        ));
        log.info("GPU STT 결과를 받았습니다. sttId={}, attemptNo={}, segments={}, model={}, outcome={}",
                sttId, attemptNo, segments.size(), model, outcome);
        requireCurrent(outcome);
    }

    public void fail(String sttId, int attemptNo, String failCode, String failReason, boolean retryable) {
        requireCurrent(resultHandler.handleFailure(new SttFailureResult(
                sttId, attemptNo, failCode, failReason, retryable, OffsetDateTime.now(clock)
        )));
    }

    private void failQuietly(
            String sttId, int attemptNo, String code, String reason, boolean retryable, OffsetDateTime now
    ) {
        resultHandler.handleFailure(new SttFailureResult(sttId, attemptNo, code, reason, retryable, now));
        log.warn("GPU STT 작업을 맡기지 못해 실패로 끝냈습니다. sttId={}, attemptNo={}, failCode={}",
                sttId, attemptNo, code);
    }

    /** Kafka 결과(SttKafkaResultListener)와 같은 규칙: 시작 시각 오름차순, 글자 수는 코드 포인트로 센다. */
    static void validateSegments(List<SttTranscriptSegment> segments) {
        if (segments.size() > MAX_SEGMENT_COUNT) {
            throw invalid("segments");
        }
        int previousStart = 0;
        for (SttTranscriptSegment segment : segments) {
            if (segment.startMs() < 0 || segment.endMs() < segment.startMs()) {
                throw invalid("segments.endMs");
            }
            if (segment.startMs() < previousStart) {
                throw invalid("segments order");
            }
            String text = segment.text() == null ? "" : segment.text().strip();
            if (text.isEmpty() || text.codePointCount(0, text.length()) > MAX_SEGMENT_TEXT_LENGTH) {
                throw invalid("segments.text");
            }
            previousStart = segment.startMs();
        }
    }

    private static BusinessException invalid(String field) {
        return new BusinessException(ErrorCode.INVALID_INPUT_VALUE, Map.of("field", field));
    }

    /** 같은 결과 재전송·이미 끝난 작업은 워커가 할 일이 없으므로 성공으로 끝낸다. */
    private static void requireCurrent(SttResultHandler.HandlingOutcome outcome) {
        switch (outcome) {
            case APPLIED, IGNORED_DUPLICATE -> {
            }
            case IGNORED_UNKNOWN -> throw new BusinessException(ErrorCode.DEID_TASK_NOT_FOUND);
            case IGNORED_STALE, IGNORED_FUTURE -> throw new BusinessException(ErrorCode.DEID_LEASE_INVALID);
        }
    }

    private MediaAccessUrl downloadUrl(Long audioFileId) {
        try {
            return accessUrlProvider.issue(audioFileId);
        } catch (BusinessException exception) {
            if (exception.getErrorCode() == ErrorCode.MEDIA_FILE_NOT_FOUND
                    || exception.getErrorCode() == ErrorCode.MEDIA_ACCESS_DENIED) {
                return null;
            }
            throw exception;
        }
    }
}

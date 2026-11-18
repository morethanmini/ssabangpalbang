package com.ssafy.ssabangpalbang.fieldvisit.photojob.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Objects;

/**
 * 사진 작업 요청의 Kafka 발행 대기열이다. 작업 상태 변경과 같은 트랜잭션에서 쌓는다.
 */
@Getter
@Entity
@Table(
        name = "photo_job_outbox",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_photo_job_outbox_attempt",
                columnNames = {"job_id", "attempt_no"}
        )
)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PhotoJobOutbox {

    private static final int MAX_ERROR_LENGTH = 500;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "photo_job_id", nullable = false)
    private Long photoJobId;

    @Column(name = "job_id", nullable = false, length = 50)
    private String jobId;

    @Column(name = "attempt_no", nullable = false)
    private int attemptNo;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private PhotoJobStage stage;

    @Column(name = "photo_file_id", nullable = false)
    private Long photoFileId;

    @Column(name = "object_key", nullable = false, length = 500)
    private String objectKey;

    @Column(name = "content_type", nullable = false, length = 100)
    private String contentType;

    /** 분석 단계 요청의 추가 필드 JSON. 품질 점검은 null. */
    @Column(name = "request_payload", columnDefinition = "TEXT")
    private String requestPayload;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private PhotoJobOutboxStatus status;

    @Column(name = "attempt_count", nullable = false)
    private int attemptCount;

    @Column(name = "next_attempt_at", nullable = false)
    private OffsetDateTime nextAttemptAt;

    @Column(name = "last_error", length = MAX_ERROR_LENGTH)
    private String lastError;

    @Column(name = "published_at")
    private OffsetDateTime publishedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    public static PhotoJobOutbox pending(
            Long photoJobId,
            PhotoJobDispatchCommand command,
            OffsetDateTime createdAt
    ) {
        Objects.requireNonNull(command);
        PhotoJobOutbox outbox = new PhotoJobOutbox();
        outbox.photoJobId = Objects.requireNonNull(photoJobId);
        outbox.jobId = Objects.requireNonNull(command.jobId());
        outbox.attemptNo = command.attemptNo();
        outbox.stage = Objects.requireNonNull(command.stage());
        outbox.photoFileId = Objects.requireNonNull(command.photoFileId());
        outbox.objectKey = Objects.requireNonNull(command.objectKey());
        outbox.contentType = Objects.requireNonNull(command.contentType());
        outbox.requestPayload = command.draftPayload();
        outbox.status = PhotoJobOutboxStatus.PENDING;
        outbox.attemptCount = 0;
        outbox.nextAttemptAt = Objects.requireNonNull(createdAt);
        outbox.createdAt = createdAt;
        outbox.updatedAt = createdAt;
        return outbox;
    }

    public PhotoJobDispatchCommand toCommand() {
        return new PhotoJobDispatchCommand(
                jobId,
                attemptNo,
                stage,
                photoFileId,
                objectKey,
                contentType,
                requestPayload
        );
    }

    public boolean isReady(OffsetDateTime now) {
        return status == PhotoJobOutboxStatus.PENDING
                && !nextAttemptAt.isAfter(now);
    }

    public void markPublished(OffsetDateTime now) {
        status = PhotoJobOutboxStatus.PUBLISHED;
        attemptCount++;
        publishedAt = Objects.requireNonNull(now);
        lastError = null;
        updatedAt = now;
    }

    public void markObsolete(OffsetDateTime now) {
        status = PhotoJobOutboxStatus.FAILED;
        lastError = "Dispatch attempt is no longer current";
        updatedAt = Objects.requireNonNull(now);
    }

    /**
     * 발행 실패를 기록한다. 최대 횟수에 닿으면 true를 반환한다.
     */
    public boolean recordFailure(
            Throwable failure,
            int maxAttempts,
            Duration retryDelay,
            OffsetDateTime now
    ) {
        attemptCount++;
        lastError = safeMessage(failure);
        updatedAt = Objects.requireNonNull(now);
        if (attemptCount >= maxAttempts) {
            status = PhotoJobOutboxStatus.FAILED;
            return true;
        }
        nextAttemptAt = now.plus(Objects.requireNonNull(retryDelay));
        return false;
    }

    private static String safeMessage(Throwable failure) {
        String message = failure == null ? null : failure.getMessage();
        if (message == null || message.isBlank()) {
            message = failure == null
                    ? "Unknown dispatch failure"
                    : failure.getClass().getSimpleName();
        }
        return message.substring(0, Math.min(message.length(), MAX_ERROR_LENGTH));
    }
}

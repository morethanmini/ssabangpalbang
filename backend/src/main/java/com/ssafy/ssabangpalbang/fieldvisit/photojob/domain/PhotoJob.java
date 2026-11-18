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
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Objects;

/**
 * PHOTO 현장 기록 1건(BE-015) 또는 사진 초안 1건(BE-076 분석 단계)의 처리 단계 작업이다.
 * 둘 중 하나에만 연결한다.
 *
 * <p>재시도·사진 교체마다 {@code attemptNo}가 올라가며, 워커 결과는 현재
 * attemptNo와 같을 때만 반영한다.</p>
 */
@Getter
@Entity
@Table(
        name = "photo_job",
        uniqueConstraints = {
                @UniqueConstraint(name = "uk_photo_job_job_id", columnNames = "job_id"),
                @UniqueConstraint(
                        name = "uk_photo_job_record_stage",
                        columnNames = {"field_record_id", "stage"}
                )
        }
)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PhotoJob {

    public static final int MAX_FAIL_CODE_LENGTH = 100;
    public static final int MAX_FAIL_REASON_LENGTH = 500;
    public static final int MAX_QUALITY_ISSUES_LENGTH = 200;
    public static final int MAX_META_LENGTH = 100;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "job_id", nullable = false, length = 50)
    private String jobId;

    @Column(name = "field_record_id")
    private Long fieldRecordId;

    @Column(name = "draft_id")
    private Long draftId;

    @Column(name = "member_id", nullable = false)
    private Long memberId;

    @Column(name = "study_id", nullable = false)
    private Long studyId;

    @Column(name = "photo_file_id", nullable = false)
    private Long photoFileId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private PhotoJobStage stage;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private PhotoJobStatus status;

    @Column(name = "attempt_no", nullable = false)
    private int attemptNo;

    @Enumerated(EnumType.STRING)
    @Column(name = "quality_verdict", length = 30)
    private PhotoQualityVerdict qualityVerdict;

    @Column(name = "quality_issues", length = MAX_QUALITY_ISSUES_LENGTH)
    private String qualityIssues;

    @Enumerated(EnumType.STRING)
    @Column(name = "caption_policy", length = 30)
    private PhotoCaptionPolicy captionPolicy;

    @Column(name = "criteria_version", length = 50)
    private String criteriaVersion;

    @Column(name = "model_version", length = MAX_META_LENGTH)
    private String modelVersion;

    @Column(name = "prompt_version", length = MAX_META_LENGTH)
    private String promptVersion;

    @Enumerated(EnumType.STRING)
    @Column(name = "user_decision", length = 20)
    private PhotoQualityDecision userDecision;

    @Column(name = "decided_at")
    private OffsetDateTime decidedAt;

    @Column(name = "fail_code", length = MAX_FAIL_CODE_LENGTH)
    private String failCode;

    @Column(name = "fail_reason", length = MAX_FAIL_REASON_LENGTH)
    private String failReason;

    @Column(nullable = false)
    private boolean retryable;

    @Column(name = "retry_count", nullable = false)
    private int retryCount;

    @Column(name = "requested_at", nullable = false)
    private OffsetDateTime requestedAt;

    @Column(name = "started_at")
    private OffsetDateTime startedAt;

    @Column(name = "completed_at")
    private OffsetDateTime completedAt;

    @Column(name = "last_dispatched_at")
    private OffsetDateTime lastDispatchedAt;

    @Column(name = "dispatch_count", nullable = false)
    private int dispatchCount;

    @Version
    @Column(nullable = false)
    private Long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    public static PhotoJob create(
            String jobId,
            Long fieldRecordId,
            Long memberId,
            Long studyId,
            Long photoFileId,
            PhotoJobStage stage,
            OffsetDateTime requestedAt
    ) {
        PhotoJob job = new PhotoJob();
        job.jobId = Objects.requireNonNull(jobId);
        job.fieldRecordId = Objects.requireNonNull(fieldRecordId);
        job.memberId = Objects.requireNonNull(memberId);
        job.studyId = Objects.requireNonNull(studyId);
        job.photoFileId = Objects.requireNonNull(photoFileId);
        job.stage = Objects.requireNonNull(stage);
        job.status = PhotoJobStatus.PENDING;
        job.attemptNo = 1;
        job.retryable = false;
        job.retryCount = 0;
        job.dispatchCount = 0;
        job.requestedAt = Objects.requireNonNull(requestedAt);
        job.createdAt = requestedAt;
        job.updatedAt = requestedAt;
        return job;
    }

    /** BE-076: 사진 초안 분석 단계 작업. 같은 초안·단계에는 작업 하나만 두고, 다음 attempt로 다시 돌린다. */
    public static PhotoJob createForDraft(
            String jobId,
            Long draftId,
            Long memberId,
            Long studyId,
            Long photoFileId,
            PhotoJobStage stage,
            OffsetDateTime requestedAt
    ) {
        if (!stage.isDraftAnalysis()) {
            throw new IllegalArgumentException("not a draft analysis stage: " + stage);
        }
        PhotoJob job = new PhotoJob();
        job.jobId = Objects.requireNonNull(jobId);
        job.draftId = Objects.requireNonNull(draftId);
        job.memberId = Objects.requireNonNull(memberId);
        job.studyId = Objects.requireNonNull(studyId);
        job.photoFileId = Objects.requireNonNull(photoFileId);
        job.stage = stage;
        job.status = PhotoJobStatus.PENDING;
        job.attemptNo = 1;
        job.requestedAt = Objects.requireNonNull(requestedAt);
        job.createdAt = requestedAt;
        job.updatedAt = requestedAt;
        return job;
    }

    public boolean isDraftJob() {
        return draftId != null;
    }

    /** 워커 결과(처리 시작·완료·실패)를 받을 수 있는 상태인지. */
    public boolean acceptsWorkerResult() {
        return status == PhotoJobStatus.PENDING
                || status == PhotoJobStatus.PROCESSING;
    }

    public boolean isCancelable() {
        return acceptsWorkerResult()
                || status == PhotoJobStatus.REVIEW_REQUIRED;
    }

    public List<String> qualityIssueList() {
        if (qualityIssues == null || qualityIssues.isBlank()) {
            return List.of();
        }
        return List.of(qualityIssues.split(","));
    }

    public void start(OffsetDateTime startedAt, OffsetDateTime observedAt) {
        if (status != PhotoJobStatus.PENDING) {
            throw new IllegalStateException(
                    "처리를 시작할 수 없는 사진 작업입니다. jobId=" + jobId
            );
        }
        status = PhotoJobStatus.PROCESSING;
        this.startedAt = Objects.requireNonNull(startedAt);
        touch(observedAt);
    }

    public void recordDispatched(OffsetDateTime dispatchedAt) {
        lastDispatchedAt = Objects.requireNonNull(dispatchedAt);
        dispatchCount++;
        touch(dispatchedAt);
    }

    /**
     * 품질 점검 결과를 반영한다. 재촬영 권장이면 사용자 선택을 기다린다.
     */
    public void completeQualityCheck(
            PhotoQualityVerdict verdict,
            List<String> issues,
            PhotoCaptionPolicy captionPolicy,
            String criteriaVersion,
            OffsetDateTime completedAt,
            OffsetDateTime observedAt
    ) {
        requireWorkerResultAccepted();
        this.qualityVerdict = Objects.requireNonNull(verdict);
        this.qualityIssues = joinIssues(issues);
        this.captionPolicy = Objects.requireNonNull(captionPolicy);
        this.criteriaVersion = Objects.requireNonNull(criteriaVersion);
        this.status = verdict == PhotoQualityVerdict.OK
                ? PhotoJobStatus.COMPLETED
                : PhotoJobStatus.REVIEW_REQUIRED;
        this.failCode = null;
        this.failReason = null;
        this.retryable = false;
        this.completedAt = Objects.requireNonNull(completedAt);
        touch(observedAt);
    }

    /** 분석 단계 결과를 반영한다. 결과 내용은 초안 쪽 표에 저장하고, 작업에는 추적용 메타데이터만 남긴다. */
    public void completeDraftAnalysis(
            String modelVersion,
            String promptVersion,
            OffsetDateTime completedAt,
            OffsetDateTime observedAt
    ) {
        if (!isDraftJob()) {
            throw new IllegalStateException("not a draft analysis job: " + jobId);
        }
        requireWorkerResultAccepted();
        this.modelVersion = truncate(modelVersion, MAX_META_LENGTH);
        this.promptVersion = truncate(promptVersion, MAX_META_LENGTH);
        this.status = PhotoJobStatus.COMPLETED;
        this.failCode = null;
        this.failReason = null;
        this.retryable = false;
        this.completedAt = Objects.requireNonNull(completedAt);
        touch(observedAt);
    }

    /** 분석 단계를 처음부터 다시 돌린다(같은 초안에 관찰문이 새로 나와 항목 추천을 다시 하는 경우). */
    public void restartDraftAnalysis(OffsetDateTime requestedAt) {
        if (!isDraftJob()) {
            throw new IllegalStateException("not a draft analysis job: " + jobId);
        }
        retryCount = 0;
        resetForNextAttempt(requestedAt);
    }

    public void fail(
            String failCode,
            String failReason,
            boolean retryable,
            OffsetDateTime failedAt
    ) {
        requireWorkerResultAccepted();
        this.status = PhotoJobStatus.FAILED;
        this.failCode = truncate(failCode, MAX_FAIL_CODE_LENGTH);
        this.failReason = truncate(failReason, MAX_FAIL_REASON_LENGTH);
        this.retryable = retryable;
        this.completedAt = null;
        touch(failedAt);
    }

    /** 재촬영 권장 사진에 대한 사용자 선택을 저장한다. */
    public void decide(PhotoQualityDecision decision, OffsetDateTime decidedAt) {
        if (status != PhotoJobStatus.REVIEW_REQUIRED) {
            throw new IllegalStateException(
                    "검토가 필요한 사진 작업이 아닙니다. jobId=" + jobId
            );
        }
        this.userDecision = Objects.requireNonNull(decision);
        this.decidedAt = Objects.requireNonNull(decidedAt);
        this.status = decision == PhotoQualityDecision.USE_AS_IS
                ? PhotoJobStatus.COMPLETED
                : PhotoJobStatus.CANCELED;
        touch(decidedAt);
    }

    public void cancel(OffsetDateTime canceledAt) {
        if (!isCancelable()) {
            throw new IllegalStateException(
                    "취소할 수 없는 사진 작업입니다. jobId=" + jobId
            );
        }
        status = PhotoJobStatus.CANCELED;
        touch(canceledAt);
    }

    /** 재시도 가능한 실패 작업을 다음 attempt로 다시 대기시킨다. */
    public void prepareRetry(OffsetDateTime requestedAt) {
        if (status != PhotoJobStatus.FAILED || !retryable) {
            throw new IllegalStateException(
                    "재처리할 수 없는 사진 작업입니다. jobId=" + jobId
            );
        }
        retryCount++;
        resetForNextAttempt(requestedAt);
    }

    /**
     * BE-076: 같은 사진을 함께 쓰는 다른 기록으로 작업을 넘긴다. 작업을 가진 기록이 지워지거나 사진이 바뀌어도
     * 같은 사진의 다른 기록이 결과를 이어서 쓴다. 상태·결과는 그대로다.
     */
    public void reassignRecord(Long newFieldRecordId, OffsetDateTime now) {
        fieldRecordId = Objects.requireNonNull(newFieldRecordId);
        updatedAt = Objects.requireNonNull(now);
    }

    /** 기록의 사진이 바뀌면 새 사진으로 처음부터 다시 처리한다. */
    public void restartForNewPhoto(Long newPhotoFileId, OffsetDateTime requestedAt) {
        photoFileId = Objects.requireNonNull(newPhotoFileId);
        retryCount = 0;
        resetForNextAttempt(requestedAt);
    }

    private void resetForNextAttempt(OffsetDateTime requestedAt) {
        attemptNo++;
        status = PhotoJobStatus.PENDING;
        qualityVerdict = null;
        qualityIssues = null;
        captionPolicy = null;
        criteriaVersion = null;
        modelVersion = null;
        promptVersion = null;
        userDecision = null;
        decidedAt = null;
        failCode = null;
        failReason = null;
        retryable = false;
        startedAt = null;
        completedAt = null;
        lastDispatchedAt = null;
        this.requestedAt = Objects.requireNonNull(requestedAt);
        touch(requestedAt);
    }

    private void requireWorkerResultAccepted() {
        if (!acceptsWorkerResult()) {
            throw new IllegalStateException(
                    "워커 결과를 반영할 수 없는 사진 작업입니다. jobId=" + jobId
                            + ", status=" + status
            );
        }
    }

    private void touch(OffsetDateTime now) {
        Objects.requireNonNull(now);
        if (updatedAt == null || now.isAfter(updatedAt)) {
            updatedAt = now;
        }
    }

    private static String joinIssues(List<String> issues) {
        if (issues == null || issues.isEmpty()) {
            return null;
        }
        String joined = String.join(",", issues);
        if (joined.length() > MAX_QUALITY_ISSUES_LENGTH) {
            throw new IllegalArgumentException("quality issues are too long");
        }
        return joined;
    }

    private static String truncate(String value, int maxLength) {
        if (value == null) {
            return null;
        }
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }
}

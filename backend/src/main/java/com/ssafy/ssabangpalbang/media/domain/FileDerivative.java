package com.ssafy.ssabangpalbang.media.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;

/**
 * 사진 원본에서 만든 공개용 사본 1개 버전이다(BE-009).
 *
 * <p>사본 파일도 별도 {@link FileMeta} 행(별도 s3_key)으로 저장하며, 이 엔티티는
 * 원본 → 사본 연결과 버전, 처리 상태만 관리한다. 원본 파일은 변경하지 않는다.</p>
 */
@Getter
@Entity
@Table(name = "file_derivative")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class FileDerivative {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "source_file_id", nullable = false, updatable = false)
    private Long sourceFileId;

    @Column(name = "derivative_file_id")
    private Long derivativeFileId;

    @Enumerated(EnumType.STRING)
    @Column(
            name = "derivative_kind",
            nullable = false,
            updatable = false,
            length = 30
    )
    private FileDerivativeKind kind;

    @Column(name = "version", nullable = false, updatable = false)
    private int version;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private FileDerivativeStatus status;

    @Column(name = "source_etag", length = 200, updatable = false)
    private String sourceEtag;

    @Column(name = "processor", length = 100)
    private String processor;

    @Column(name = "failure_code", length = 50)
    private String failureCode;

    @Column(name = "lease_token", length = 64)
    private String leaseToken;

    @Column(name = "leased_by", length = 100)
    private String leasedBy;

    @Column(name = "lease_expires_at")
    private Instant leaseExpiresAt;

    @Column(name = "attempt_count", nullable = false)
    private int attemptCount;

    @Column(name = "upload_file_id")
    private Long uploadFileId;

    @Column(name = "pipeline_version", length = 50)
    private String pipelineVersion;

    // jsonb 컬럼은 JdbcTypeCode 없이 쓰면 varchar 로 전송돼 INSERT 가 거절된다.
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "detections", columnDefinition = "jsonb")
    private String detections;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public static FileDerivative pending(
            Long sourceFileId,
            FileDerivativeKind kind,
            int version,
            String sourceEtag,
            String processor,
            Instant now
    ) {
        FileDerivative derivative = new FileDerivative();
        derivative.sourceFileId = sourceFileId;
        derivative.kind = kind;
        derivative.version = version;
        derivative.status = FileDerivativeStatus.PENDING;
        derivative.sourceEtag = sourceEtag;
        derivative.processor = processor;
        derivative.createdAt = now;
        derivative.updatedAt = now;
        return derivative;
    }

    public boolean isPending() {
        return status == FileDerivativeStatus.PENDING;
    }

    public boolean isReviewRequired() {
        return status == FileDerivativeStatus.REVIEW_REQUIRED;
    }

    public void attach(
            Long derivativeFileId,
            FileDerivativeStatus resultStatus,
            Instant now
    ) {
        this.derivativeFileId = derivativeFileId;
        this.status = resultStatus;
        this.failureCode = null;
        clearLease();
        this.updatedAt = now;
    }

    /** 대기 중이고 아무도 맡지 않았거나 임대가 끝난 작업인지. */
    public boolean isClaimable(Instant now) {
        return isPending()
                && (leaseExpiresAt == null || !leaseExpiresAt.isAfter(now));
    }

    /** 처리기가 작업을 맡는다. 맡을 때마다 시도 횟수가 늘어난다. */
    public void lease(String token, String worker, Instant expiresAt, Instant now) {
        if (!isClaimable(now)) {
            throw new IllegalStateException(
                    "맡을 수 없는 사본 작업입니다. derivativeId=" + id
            );
        }
        this.leaseToken = token;
        this.leasedBy = worker;
        this.leaseExpiresAt = expiresAt;
        this.attemptCount++;
        this.uploadFileId = null;
        this.updatedAt = now;
    }

    /** 같은 처리기가 아직 임대 시간 안에 있는지. */
    public boolean isLeasedBy(String token, Instant now) {
        return isPending()
                && leaseToken != null
                && leaseToken.equals(token)
                && leaseExpiresAt != null
                && leaseExpiresAt.isAfter(now);
    }

    /** 임대 시간과 상관없이 마지막으로 맡은 토큰이 이 토큰인지(다시 맡긴 적 없음). */
    public boolean holdsLease(String token) {
        return isPending() && leaseToken != null && leaseToken.equals(token);
    }

    public void assignUpload(Long fileId, Instant now) {
        this.uploadFileId = fileId;
        this.updatedAt = now;
    }

    public void recordDetections(String pipelineVersion, String detectionsJson, Instant now) {
        this.pipelineVersion = pipelineVersion;
        this.detections = detectionsJson;
        this.updatedAt = now;
    }

    /** 처리기가 다시 시도할 수 있게 임대만 푼다. */
    public void releaseLease(String failureCode, Instant now) {
        clearLease();
        this.uploadFileId = null;
        this.failureCode = failureCode;
        this.updatedAt = now;
    }

    private void clearLease() {
        this.leaseToken = null;
        this.leasedBy = null;
        this.leaseExpiresAt = null;
    }

    public void approve(Instant now) {
        this.status = FileDerivativeStatus.READY;
        this.updatedAt = now;
    }

    public void fail(String failureCode, Instant now) {
        this.status = FileDerivativeStatus.FAILED;
        this.failureCode = failureCode;
        clearLease();
        this.updatedAt = now;
    }
}

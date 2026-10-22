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
        this.updatedAt = now;
    }

    public void approve(Instant now) {
        this.status = FileDerivativeStatus.READY;
        this.updatedAt = now;
    }

    public void fail(String failureCode, Instant now) {
        this.status = FileDerivativeStatus.FAILED;
        this.failureCode = failureCode;
        this.updatedAt = now;
    }
}

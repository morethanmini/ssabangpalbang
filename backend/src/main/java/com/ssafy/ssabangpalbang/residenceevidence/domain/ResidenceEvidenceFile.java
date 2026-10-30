package com.ssafy.ssabangpalbang.residenceevidence.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.Objects;

/**
 * 거주 증빙 원본의 저장소 메타데이터(INF-007/221). 원본 바이트는 저장소에만 있다.
 *
 * <p>파기 시각({@code destroyAfter})은 앞당기기만 한다. 여러 트리거(업로드 방치·심사 확정·취소·탈퇴)가 겹치면
 * 가장 이른 시각이 남고, 사유는 그 시각을 정한 트리거다. {@code DESTROYED} 행은 바뀌지 않는다.
 */
@Getter
@Entity
@Table(name = "residence_evidence_file")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ResidenceEvidenceFile {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "member_id", nullable = false)
    private Long memberId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ResidenceEvidenceStatus status;

    @Column(name = "upload_key", nullable = false, length = 500)
    private String uploadKey;

    @Column(name = "object_key", length = 500)
    private String objectKey;

    @Column(name = "content_type", nullable = false, length = 100)
    private String contentType;

    @Column(name = "size_bytes", nullable = false)
    private long sizeBytes;

    @Column(name = "content_etag", length = 200)
    private String contentEtag;

    @Column(name = "upload_expires_at", nullable = false)
    private Instant uploadExpiresAt;

    @Column(name = "destroy_after")
    private Instant destroyAfter;

    @Enumerated(EnumType.STRING)
    @Column(name = "destroy_reason", length = 30)
    private DestroyReason destroyReason;

    @Column(name = "destroyed_at")
    private Instant destroyedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** 업로드 예약. 확인되지 않으면 업로드 만료 + 유예 뒤 파기된다(사유 UPLOAD_ABANDONED). */
    public static ResidenceEvidenceFile reserve(
            Long memberId,
            String uploadKey,
            String contentType,
            long sizeBytes,
            Instant uploadExpiresAt,
            Instant abandonedDestroyAfter
    ) {
        ResidenceEvidenceFile file = new ResidenceEvidenceFile();
        file.memberId = Objects.requireNonNull(memberId);
        file.uploadKey = Objects.requireNonNull(uploadKey);
        file.contentType = Objects.requireNonNull(contentType);
        file.sizeBytes = sizeBytes;
        file.uploadExpiresAt = Objects.requireNonNull(uploadExpiresAt);
        file.status = ResidenceEvidenceStatus.PENDING;
        file.destroyAfter = Objects.requireNonNull(abandonedDestroyAfter);
        file.destroyReason = DestroyReason.UPLOAD_ABANDONED;
        return file;
    }

    public boolean isOwnedBy(Long memberId) {
        return this.memberId.equals(memberId);
    }

    public boolean isDestroyed() {
        return status == ResidenceEvidenceStatus.DESTROYED;
    }

    public boolean isStored() {
        return status == ResidenceEvidenceStatus.STORED;
    }

    /** 파기 시각이 지났으면(아직 지우지 못했어도) 열람·확인 대상이 아니다. */
    public boolean isDestroyDue(Instant now) {
        return destroyAfter != null && !destroyAfter.isAfter(now);
    }

    /** 열람 가능: STORED이고 파기 시각이 없거나 미래. */
    public boolean isViewable(Instant now) {
        return isStored() && !isDestroyDue(now);
    }

    /**
     * 업로드 확인. 업로드 방치 파기 예약만 풀고, 취소·탈퇴 같은 다른 파기 예약은 그대로 둔다.
     */
    public void markStored(String objectKey, String etag) {
        if (status != ResidenceEvidenceStatus.PENDING) {
            return;
        }
        this.objectKey = Objects.requireNonNull(objectKey);
        this.contentEtag = etag;
        this.status = ResidenceEvidenceStatus.STORED;
        if (destroyReason == DestroyReason.UPLOAD_ABANDONED) {
            this.destroyAfter = null;
            this.destroyReason = null;
        }
    }

    /**
     * 파기 시각을 {@code min(기존, at)}으로 당긴다. 더 이른 시각을 정한 트리거가 사유가 된다.
     *
     * @return 값이 바뀌었으면 true
     */
    public boolean scheduleDestroy(Instant at, DestroyReason reason) {
        Objects.requireNonNull(at);
        Objects.requireNonNull(reason);
        if (isDestroyed()) {
            return false;
        }
        if (destroyAfter != null && !at.isBefore(destroyAfter)) {
            return false;
        }
        this.destroyAfter = at;
        this.destroyReason = reason;
        return true;
    }

    public void markDestroyed(Instant now) {
        if (isDestroyed()) {
            return;
        }
        this.status = ResidenceEvidenceStatus.DESTROYED;
        this.destroyedAt = Objects.requireNonNull(now);
    }

    @PrePersist
    void prePersist() {
        Instant now = Instant.now();
        this.createdAt = now;
        this.updatedAt = now;
    }

    @PreUpdate
    void preUpdate() {
        this.updatedAt = Instant.now();
    }

    @Override
    public String toString() {
        return "ResidenceEvidenceFile[id=" + id + ", status=" + status + "]";
    }
}

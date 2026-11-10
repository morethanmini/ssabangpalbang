package com.ssafy.ssabangpalbang.tts.domain;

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
import java.util.Objects;

/** AI-019 팔방이 음성 작업. 문장(목소리 포함) 하나에 한 행이고, 만든 음성은 같은 문장을 원하는 모두가 함께 쓴다. */
@Getter
@Entity
@Table(name = "tts_job")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class TtsJob {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "text_hash", nullable = false, length = 64)
    private String textHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private TtsVoice voice;

    @Column(name = "text_content", nullable = false, columnDefinition = "text")
    private String textContent;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private TtsJobStatus status;

    @Column(name = "attempt_count", nullable = false)
    private int attemptCount;

    @Column(name = "lease_token", length = 64)
    private String leaseToken;

    @Column(name = "lease_expires_at")
    private Instant leaseExpiresAt;

    @Column(name = "upload_file_id")
    private Long uploadFileId;

    @Column(name = "audio_file_id")
    private Long audioFileId;

    @Column(name = "owner_id", nullable = false)
    private Long ownerId;

    @Column(name = "fail_code", length = 100)
    private String failCode;

    @Column(name = "requested_at", nullable = false)
    private Instant requestedAt;

    @Column(name = "finished_at")
    private Instant finishedAt;

    @Column(name = "created_at", nullable = false, updatable = false, insertable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public boolean holdsLease(String token) {
        return status == TtsJobStatus.PROCESSING && Objects.equals(leaseToken, token);
    }

    public boolean leaseExpired(Instant now) {
        return leaseExpiresAt == null || !leaseExpiresAt.isAfter(now);
    }

    /** 워커가 맡는다. 이전 워커의 임대는 새 토큰으로 무효가 된다. */
    public void claim(String token, Instant leaseExpiresAt, Instant now) {
        this.status = TtsJobStatus.PROCESSING;
        this.attemptCount++;
        this.leaseToken = token;
        this.leaseExpiresAt = leaseExpiresAt;
        this.uploadFileId = null;
        this.updatedAt = now;
    }

    public void assignUpload(Long fileId, Instant now) {
        this.uploadFileId = fileId;
        this.updatedAt = now;
    }

    public void complete(Long fileId, Instant now) {
        this.status = TtsJobStatus.DONE;
        this.audioFileId = fileId;
        this.failCode = null;
        this.leaseToken = null;
        this.leaseExpiresAt = null;
        this.finishedAt = now;
        this.updatedAt = now;
    }

    /** 다시 맡을 수 있게 대기로 돌린다. */
    public void release(String failCode, Instant now) {
        this.status = TtsJobStatus.PENDING;
        this.failCode = failCode;
        this.leaseToken = null;
        this.leaseExpiresAt = null;
        this.uploadFileId = null;
        this.updatedAt = now;
    }

    public void fail(String failCode, Instant now) {
        this.status = TtsJobStatus.FAILED;
        this.failCode = failCode;
        this.leaseToken = null;
        this.leaseExpiresAt = null;
        this.uploadFileId = null;
        this.finishedAt = now;
        this.updatedAt = now;
    }
}

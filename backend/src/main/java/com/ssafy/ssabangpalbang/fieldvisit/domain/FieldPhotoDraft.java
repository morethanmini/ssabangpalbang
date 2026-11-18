package com.ssafy.ssabangpalbang.fieldvisit.domain;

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

/**
 * BE-076(S15P31F104-236) 항목을 고르기 전 사진 초안. 리포트 근거가 아니며, 일괄 적용해야 항목별 기록이 된다.
 */
@Entity
@Table(name = "field_photo_draft")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class FieldPhotoDraft {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "session_id", nullable = false, updatable = false)
    private Long sessionId;

    @Column(name = "member_id", nullable = false, updatable = false)
    private Long memberId;

    @Column(name = "photo_file_id", nullable = false, updatable = false)
    private Long photoFileId;

    @Column(name = "client_request_id", nullable = false, updatable = false, unique = true, length = 100)
    private String clientRequestId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private FieldPhotoDraftStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "analysis_state", nullable = false, length = 20)
    private FieldPhotoDraftAnalysisState analysisState;

    @Column(name = "analysis_fail_code", length = 100)
    private String analysisFailCode;

    @Column(name = "suggestion_version", length = 64)
    private String suggestionVersion;

    @Column(name = "apply_request_id", unique = true, length = 100)
    private String applyRequestId;

    @Column(name = "apply_fingerprint", length = 128)
    private String applyFingerprint;

    @Column(name = "applied_at")
    private Instant appliedAt;

    @Column(name = "canceled_at")
    private Instant canceledAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** 바로 READY로 만든다. AI 분석을 켜 두었으면 {@link #startAnalysis}로 분석 중으로 바꾼다. 사용자는 언제든 직접 항목을 고를 수 있다. */
    public static FieldPhotoDraft create(
            Long sessionId,
            Long memberId,
            Long photoFileId,
            String clientRequestId,
            Instant now
    ) {
        FieldPhotoDraft draft = new FieldPhotoDraft();
        draft.sessionId = Objects.requireNonNull(sessionId);
        draft.memberId = Objects.requireNonNull(memberId);
        draft.photoFileId = Objects.requireNonNull(photoFileId);
        draft.clientRequestId = Objects.requireNonNull(clientRequestId);
        draft.status = FieldPhotoDraftStatus.READY;
        draft.analysisState = FieldPhotoDraftAnalysisState.NOT_RUN;
        draft.createdAt = Objects.requireNonNull(now);
        draft.updatedAt = now;
        return draft;
    }

    public boolean isApplied() {
        return status == FieldPhotoDraftStatus.APPLIED;
    }

    public boolean isCanceled() {
        return status == FieldPhotoDraftStatus.CANCELED;
    }

    public void markApplied(String applyRequestId, String applyFingerprint, Instant now) {
        if (isApplied() || isCanceled()) {
            throw new IllegalStateException("draft is not applicable: " + status);
        }
        this.status = FieldPhotoDraftStatus.APPLIED;
        this.applyRequestId = Objects.requireNonNull(applyRequestId);
        this.applyFingerprint = Objects.requireNonNull(applyFingerprint);
        this.appliedAt = Objects.requireNonNull(now);
        this.updatedAt = now;
    }

    public void cancel(Instant now) {
        if (isApplied()) {
            throw new IllegalStateException("applied draft cannot be canceled");
        }
        if (isCanceled()) {
            return;
        }
        this.status = FieldPhotoDraftStatus.CANCELED;
        this.canceledAt = Objects.requireNonNull(now);
        this.updatedAt = now;
    }

    public boolean isAnalyzing() {
        return status == FieldPhotoDraftStatus.ANALYZING;
    }

    /** BE-076 2단계: AI 분석(관찰 → 항목 추천)을 시작한다. 막 만든 초안에서만 한다. */
    public void startAnalysis(Instant now) {
        if (status != FieldPhotoDraftStatus.READY || analysisState != FieldPhotoDraftAnalysisState.NOT_RUN) {
            throw new IllegalStateException("analysis can start only on a new draft: " + status + "/" + analysisState);
        }
        this.status = FieldPhotoDraftStatus.ANALYZING;
        this.analysisState = FieldPhotoDraftAnalysisState.RUNNING;
        this.updatedAt = Objects.requireNonNull(now);
    }

    /** 분석이 끝났다. 추천이 없으면 version은 null이다. */
    public void finishAnalysis(FieldPhotoDraftAnalysisState state, String suggestionVersion, Instant now) {
        if (state != FieldPhotoDraftAnalysisState.SUCCEEDED && state != FieldPhotoDraftAnalysisState.FALLBACK) {
            throw new IllegalArgumentException("finished analysis must be SUCCEEDED or FALLBACK: " + state);
        }
        requireAnalyzing();
        this.status = FieldPhotoDraftStatus.READY;
        this.analysisState = state;
        this.analysisFailCode = null;
        this.suggestionVersion = suggestionVersion;
        this.updatedAt = Objects.requireNonNull(now);
    }

    /** 분석이 실패했다. 기본 항목을 채우지 않고, 사용자가 직접 고를 수 있게 READY로 둔다. */
    public void failAnalysis(String failCode, Instant now) {
        requireAnalyzing();
        this.status = FieldPhotoDraftStatus.READY;
        this.analysisState = FieldPhotoDraftAnalysisState.FAILED;
        this.analysisFailCode = failCode == null || failCode.length() <= 100 ? failCode : failCode.substring(0, 100);
        this.suggestionVersion = null;
        this.updatedAt = Objects.requireNonNull(now);
    }

    private void requireAnalyzing() {
        if (!isAnalyzing()) {
            throw new IllegalStateException("draft is not analyzing: " + status);
        }
    }
}

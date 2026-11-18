package com.ssafy.ssabangpalbang.member.domain;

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
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * 회원 탈퇴 요청부터 개인정보 파기까지의 처리 원장이다.
 *
 * <p>탈퇴 요청 후 {@link #GRACE_PERIOD} 동안은 로그인으로 복구할 수 있고,
 * 기간이 지나면 파기 스케줄러가 회원 정보를 익명화한 뒤 완료로 기록한다.
 */
@Getter
@Entity
@Table(name = "member_withdrawal")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class MemberWithdrawal {

    public static final Duration GRACE_PERIOD = Duration.ofDays(14);

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "member_id", nullable = false)
    private Long memberId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private MemberWithdrawalChannel channel;

    @Column(name = "delete_contents", nullable = false)
    private boolean deleteContents;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private MemberWithdrawalStatus status;

    @Column(name = "requested_at", nullable = false)
    private Instant requestedAt;

    @Column(name = "purge_scheduled_at", nullable = false)
    private Instant purgeScheduledAt;

    @Column(name = "cancelled_at")
    private Instant cancelledAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public static MemberWithdrawal request(
            Long memberId,
            MemberWithdrawalChannel channel,
            boolean deleteContents,
            Instant requestedAt
    ) {
        MemberWithdrawal withdrawal = new MemberWithdrawal();
        withdrawal.memberId = Objects.requireNonNull(memberId);
        withdrawal.channel = Objects.requireNonNull(channel);
        withdrawal.deleteContents = deleteContents;
        withdrawal.status = MemberWithdrawalStatus.PENDING;
        withdrawal.requestedAt = Objects.requireNonNull(requestedAt);
        withdrawal.purgeScheduledAt = requestedAt.plus(GRACE_PERIOD);
        return withdrawal;
    }

    public boolean isRestorableAt(Instant now) {
        return status == MemberWithdrawalStatus.PENDING
                && now.isBefore(purgeScheduledAt);
    }

    public boolean isPurgeDueAt(Instant now) {
        return status == MemberWithdrawalStatus.PENDING
                && !now.isBefore(purgeScheduledAt);
    }

    public void cancel(Instant cancelledAt) {
        requirePending();
        this.status = MemberWithdrawalStatus.CANCELLED;
        this.cancelledAt = Objects.requireNonNull(cancelledAt);
    }

    public void complete(Instant completedAt) {
        requirePending();
        this.status = MemberWithdrawalStatus.COMPLETED;
        this.completedAt = Objects.requireNonNull(completedAt);
    }

    private void requirePending() {
        if (status != MemberWithdrawalStatus.PENDING) {
            throw new IllegalStateException(
                    "처리 대기 중인 탈퇴 요청이 아닙니다. status=" + status
            );
        }
    }
}

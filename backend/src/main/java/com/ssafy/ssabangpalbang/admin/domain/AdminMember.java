package com.ssafy.ssabangpalbang.admin.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;

/** Trusted operator registry. Public signup/profile APIs cannot grant this permission. */
@Getter
@Entity
@Table(name = "admin_member")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AdminMember {
    @Id
    @Column(name = "member_id")
    private Long memberId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
}

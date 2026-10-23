package com.ssafy.ssabangpalbang.admin.domain;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

/**
 * 관리자 웹 전용 계정(BE-071). 앱 회원과 분리되어 있고 관리자 세션으로만 로그인한다.
 */
@Getter
@Entity
@Table(name = "admin_account")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AdminAccount {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "login_id", nullable = false, length = 50)
    private String loginId;

    @Column(name = "password_hash", nullable = false, length = 100)
    private String passwordHash;

    @Column(nullable = false, length = 50)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private AdminAccountStatus status;

    // 요청마다 세션 필터가 트랜잭션 밖에서 읽으므로 함께 불러온다. 권한은 최대 5개다.
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(
            name = "admin_account_permission",
            joinColumns = @JoinColumn(name = "admin_account_id")
    )
    @Enumerated(EnumType.STRING)
    @Column(name = "permission", nullable = false, length = 20)
    private Set<AdminPermission> permissions = new HashSet<>();

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public static AdminAccount create(
            String loginId,
            String passwordHash,
            String name,
            Set<AdminPermission> permissions
    ) {
        AdminAccount account = new AdminAccount();
        account.loginId = Objects.requireNonNull(loginId);
        account.passwordHash = Objects.requireNonNull(passwordHash);
        account.name = Objects.requireNonNull(name);
        account.status = AdminAccountStatus.ACTIVE;
        account.permissions = new HashSet<>(permissions);
        return account;
    }

    public boolean isActive() {
        return status == AdminAccountStatus.ACTIVE;
    }
}

package com.ssafy.ssabangpalbang.business.domain;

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

import java.time.Instant;

@Getter
@Entity
@Table(name = "business_application", uniqueConstraints = @UniqueConstraint(
        name = "uq_business_application_version", columnNames = {"business_id", "version"}
))
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class BusinessApplication {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "business_id", nullable = false, updatable = false)
    private Long businessId;

    @Column(nullable = false, updatable = false)
    private int version;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private BusinessApplicationStatus status;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public static BusinessApplication initialDraft(Long businessId, Instant now) {
        BusinessApplication application = new BusinessApplication();
        application.businessId = businessId;
        application.version = 1;
        application.status = BusinessApplicationStatus.DRAFT;
        application.createdAt = now;
        application.updatedAt = now;
        return application;
    }
}

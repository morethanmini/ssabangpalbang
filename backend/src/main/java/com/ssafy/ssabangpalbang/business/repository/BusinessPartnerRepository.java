package com.ssafy.ssabangpalbang.business.repository;

import com.ssafy.ssabangpalbang.business.domain.BusinessPartner;
import com.ssafy.ssabangpalbang.business.domain.BusinessStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface BusinessPartnerRepository extends JpaRepository<BusinessPartner, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT b FROM BusinessPartner b WHERE b.id = :id")
    Optional<BusinessPartner> findByIdForUpdate(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<BusinessPartner> findByCreatedByAdminIdAndClientRequestId(Long createdByMemberId, UUID clientRequestId);
    Optional<BusinessPartner> findByIdAndProfileBusinessNameIsNotNullAndDeletedAtIsNull(Long id);
    Page<BusinessPartner> findByProfileBusinessNameIsNotNullAndDeletedAtIsNull(Pageable pageable);
    Page<BusinessPartner> findByProfileBusinessTypeInAndProfileBusinessNameIsNotNullAndDeletedAtIsNull(
            java.util.Collection<com.ssafy.ssabangpalbang.business.domain.BusinessType> types, Pageable pageable);
    boolean existsByIdAndProfileBusinessNameIsNotNullAndStatusAndDeletedAtIsNull(Long id, BusinessStatus status);
    boolean existsByIdAndProfileBusinessNameIsNotNull(Long id);

    // 다른 도메인 표라 업체 슬라이스 테스트에 엔티티가 없어도 뜨도록 네이티브로 센다.
    @Query(value = "SELECT COUNT(*) FROM presale_campaign WHERE business_id = :id AND deleted_at IS NULL", nativeQuery = true)
    long countCampaigns(@Param("id") Long id);

    @Query(value = "SELECT COUNT(*) FROM partner_profile WHERE business_id = :id AND deleted_at IS NULL", nativeQuery = true)
    long countPartnerProfiles(@Param("id") Long id);

    @Query(value = "SELECT COUNT(*) FROM broker_office WHERE business_id = :id AND deleted_at IS NULL", nativeQuery = true)
    long countBrokerOffices(@Param("id") Long id);

    @Query(value = """
            SELECT COUNT(*) FROM property_listing l JOIN broker_office o ON o.id = l.office_id
            WHERE o.business_id = :id AND l.deleted_at IS NULL
            """, nativeQuery = true)
    long countListings(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT b FROM BusinessPartner b WHERE b.id = :id AND b.profile.businessName IS NOT NULL AND b.deletedAt IS NULL")
    Optional<BusinessPartner> findManagedByIdForUpdate(@Param("id") Long id);
}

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

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT b FROM BusinessPartner b WHERE b.id = :id AND b.profile.businessName IS NOT NULL AND b.deletedAt IS NULL")
    Optional<BusinessPartner> findManagedByIdForUpdate(@Param("id") Long id);
}

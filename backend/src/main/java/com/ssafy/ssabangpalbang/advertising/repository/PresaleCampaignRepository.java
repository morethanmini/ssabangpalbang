package com.ssafy.ssabangpalbang.advertising.repository;
import com.ssafy.ssabangpalbang.advertising.domain.PresaleCampaign;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import java.util.*;

public interface PresaleCampaignRepository extends JpaRepository<PresaleCampaign,Long> {
    interface Identity { Long getId();Long getBusinessId(); }
    Optional<Identity> findIdentityByCreatedByAdminIdAndClientRequestId(Long actorId,UUID requestId);
    @Query("SELECT c.businessId FROM PresaleCampaign c WHERE c.id=:id")
    Optional<Long> findBusinessId(@Param("id") Long id);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM PresaleCampaign c WHERE c.id=:id")
    Optional<PresaleCampaign> findForUpdate(@Param("id") Long id);
    Optional<PresaleCampaign> findByIdAndDeletedAtIsNull(Long id);
    Page<PresaleCampaign> findByDeletedAtIsNull(Pageable pageable);

    @Query("""
            SELECT new com.ssafy.ssabangpalbang.advertising.repository.CampaignFeedRow(c,r,b)
            FROM PresaleCampaign c
            JOIN CampaignRevision r ON r.campaignId=c.id AND r.revision=c.currentRevision
            JOIN BusinessPartner b ON b.id=c.businessId
            WHERE c.deletedAt IS NULL AND c.status=com.ssafy.ssabangpalbang.advertising.domain.CampaignStatus.APPROVED
              AND c.approvedRevision=c.currentRevision
              AND b.deletedAt IS NULL AND b.status=com.ssafy.ssabangpalbang.business.domain.BusinessStatus.ACTIVE
              AND b.profile.businessType=com.ssafy.ssabangpalbang.business.domain.BusinessType.DEVELOPER_ADVERTISER
              AND b.profile.businessName IS NOT NULL
              AND (:beforeId IS NULL OR c.id<:beforeId)
            ORDER BY c.id DESC
            """)
    List<CampaignFeedRow> scanFeed(@Param("beforeId") Long beforeId, Pageable pageable);
}

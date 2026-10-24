package com.ssafy.ssabangpalbang.advertising.repository;
import com.ssafy.ssabangpalbang.advertising.domain.PresaleCampaign;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import java.util.*;

public interface PresaleCampaignRepository extends JpaRepository<PresaleCampaign,Long> {
    interface Identity { Long getId();Long getBusinessId(); }
    Optional<Identity> findIdentityByCreatedByMemberIdAndClientRequestId(Long actorId,UUID requestId);
    @Query("SELECT c.businessId FROM PresaleCampaign c WHERE c.id=:id")
    Optional<Long> findBusinessId(@Param("id") Long id);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM PresaleCampaign c WHERE c.id=:id")
    Optional<PresaleCampaign> findForUpdate(@Param("id") Long id);
    Optional<PresaleCampaign> findByIdAndDeletedAtIsNull(Long id);
    Page<PresaleCampaign> findByDeletedAtIsNull(Pageable pageable);
}

package com.ssafy.ssabangpalbang.partner.repository;

import com.ssafy.ssabangpalbang.business.domain.BusinessType;
import com.ssafy.ssabangpalbang.partner.domain.PartnerProfile;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import java.util.*;

public interface PartnerProfileRepository extends JpaRepository<PartnerProfile,Long> {
    @Query("select p.id from PartnerProfile p where p.createdByAdminId=:actor and p.clientRequestId=:request")
    Optional<Long> findRequest(@Param("actor") Long actor,@Param("request") UUID request);
    @Query("select p.businessId from PartnerProfile p where p.id=:id") Optional<Long> findBusinessId(@Param("id") Long id);
    @Lock(LockModeType.PESSIMISTIC_WRITE) @Query("select p from PartnerProfile p where p.id=:id") Optional<PartnerProfile> lock(@Param("id") Long id);
    boolean existsByBusinessId(Long businessId);
    @Query("select distinct p from PartnerProfile p join fetch p.business left join fetch p.serviceRegionCodes where p.id=:id")
    Optional<PartnerProfile> findView(@Param("id") Long id);
    @Query("select distinct p from PartnerProfile p join fetch p.business left join fetch p.serviceRegionCodes where p.id in :ids and p.deletedAt is null")
    List<PartnerProfile> findViews(@Param("ids") Collection<Long> ids);
    @Query(value="""
        select p.id from PartnerProfile p where p.deletedAt is null and (:type is null or p.serviceType=:type)
        and (:region is null or :region='11' or :region member of p.serviceRegionCodes or '11' member of p.serviceRegionCodes)
        """,countQuery="""
        select count(p) from PartnerProfile p where p.deletedAt is null and (:type is null or p.serviceType=:type)
        and (:region is null or :region='11' or :region member of p.serviceRegionCodes or '11' member of p.serviceRegionCodes)
        """)
    Page<Long> pageIds(@Param("type") BusinessType type,@Param("region") String region,Pageable page);
    @Query("""
        select p.status as status,p.deletedAt as deletedAt,p.approvedBusinessVersion as approvedBusinessVersion,
        p.serviceType as serviceType,p.content as content,b.version as businessVersion,b.profile.businessType as businessType,
        b.status as businessStatus,b.deletedAt as businessDeletedAt,b.profile.businessName as businessName
        from PartnerProfile p join p.business b where p.id=:id
        """)
    Optional<PartnerReadinessRow> findReadiness(@Param("id") Long id);
}

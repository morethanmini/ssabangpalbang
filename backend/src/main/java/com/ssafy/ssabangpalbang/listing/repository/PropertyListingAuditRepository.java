package com.ssafy.ssabangpalbang.listing.repository;
import com.ssafy.ssabangpalbang.listing.domain.PropertyListingAudit;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import java.util.Optional;
public interface PropertyListingAuditRepository extends JpaRepository<PropertyListingAudit,Long> {
    Page<PropertyListingAudit> findByListingId(Long listingId,Pageable page);
    @Query("select a from PropertyListingAudit a where a.listingId=:id and a.detailsRevision=:revision and a.action in ('CREATE','UPDATE')")
    Optional<PropertyListingAudit> revision(@Param("id") Long id,@Param("revision") Long revision);
}

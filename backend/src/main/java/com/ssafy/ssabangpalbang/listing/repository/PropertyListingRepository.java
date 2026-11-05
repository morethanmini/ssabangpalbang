package com.ssafy.ssabangpalbang.listing.repository;

import com.ssafy.ssabangpalbang.listing.domain.*;
import com.ssafy.ssabangpalbang.listing.dto.ListingContent.TradeType;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import java.util.*;

public interface PropertyListingRepository extends JpaRepository<PropertyListing,Long> {
    String CONTEXT="""
        b.id as businessId,b.version as businessVersion,b.profile.businessType as businessType,b.status as businessStatus,
        b.profile.businessName as businessName,b.deletedAt as businessDeletedAt,
        o.id as officeId,o.version as officeVersion,o.status as officeStatus,o.deletedAt as officeDeletedAt,
        o.details as officeDetails,o.verification as officeVerification,o.confirmedBusinessVersion as confirmedBusinessVersion,
        a.id as apartmentId,a.complexCode as complexCode,a.name as apartmentName,a.address as apartmentAddress,a.districtCode as districtCode
        """;
    String ROW="""
        p.id as id,p.sourceReference as sourceReference,p.content as content,p.detailsRevision as detailsRevision,
        p.status as status,p.approval as approval,p.lifecycle as lifecycle,p.version as version,p.deletedAt as deletedAt,
        p.createdByAdminId as createdByAdminId,p.updatedByAdminId as updatedByAdminId,p.createdAt as createdAt,p.updatedAt as updatedAt,
        """+CONTEXT;
    @Query("select p.id from PropertyListing p where p.createdByAdminId=:actor and p.clientRequestId=:request")
    Optional<Long> findRequest(@Param("actor") Long actor,@Param("request") UUID request);
    @Query("select p.officeId from PropertyListing p where p.id=:id") Optional<Long> findOfficeId(@Param("id") Long id);
    boolean existsByOfficeIdAndSourceReference(Long officeId,String sourceReference);
    @Lock(LockModeType.PESSIMISTIC_WRITE) @Query("select p from PropertyListing p where p.id=:id")
    Optional<PropertyListing> lock(@Param("id") Long id);
    @Query("select "+CONTEXT+" from BrokerOffice o join o.business b, Apartment a where o.id=:office and a.id=:apartment")
    Optional<ListingContextRow> context(@Param("office") Long office,@Param("apartment") Long apartment);
    @Query("select "+ROW+" from PropertyListing p join p.office o join o.business b join p.apartment a where p.id=:id")
    Optional<ListingRow> row(@Param("id") Long id);
    @Query("select "+ROW+" from PropertyListing p join p.office o join o.business b join p.apartment a where p.id in :ids")
    List<ListingRow> rows(@Param("ids") Collection<Long> ids);
    @Query(value="""
        select p.id from PropertyListing p where (:includeDeleted=true or p.deletedAt is null) and (:office is null or p.officeId=:office)
        and (:apartment is null or p.apartmentId=:apartment) and (:type is null or p.tradeType=:type) and (:status is null or p.status=:status)
        """,countQuery="""
        select count(p) from PropertyListing p where (:includeDeleted=true or p.deletedAt is null) and (:office is null or p.officeId=:office)
        and (:apartment is null or p.apartmentId=:apartment) and (:type is null or p.tradeType=:type) and (:status is null or p.status=:status)
        """)
    Page<Long> pageIds(@Param("office") Long office,@Param("apartment") Long apartment,@Param("type") TradeType type,@Param("status") ListingStatus status,@Param("includeDeleted") boolean includeDeleted,Pageable page);

    @Query("select p.id from PropertyListing p where p.deletedAt is null and p.status=com.ssafy.ssabangpalbang.listing.domain.ListingStatus.ACTIVE and p.apartmentId=:apartment and (:before is null or p.id<:before) order by p.id desc")
    List<Long> publicIds(@Param("apartment") Long apartment,@Param("before") Long before,Pageable page);

    /** 매물 등록용 서울 단지 검색. APARTMENT 권한 없이 BM 관리자가 쓰므로 고르는 데 필요한 값만 준다. */
    interface ApartmentOption { Long getId(); String getName(); String getAddress(); String getDistrictName(); }

    @org.springframework.data.jpa.repository.Query("""
            SELECT a.id AS id, a.name AS name, a.address AS address, a.districtName AS districtName
            FROM Apartment a
            WHERE a.districtCode LIKE '11%'
              AND (a.name LIKE :pattern ESCAPE '!' OR a.address LIKE :pattern ESCAPE '!')
            ORDER BY a.name, a.id
            """)
    java.util.List<ApartmentOption> searchApartmentOptions(
            @org.springframework.data.repository.query.Param("pattern") String pattern,
            org.springframework.data.domain.Pageable pageable
    );
}

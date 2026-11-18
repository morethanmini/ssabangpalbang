package com.ssafy.ssabangpalbang.apartment.repository;

import com.ssafy.ssabangpalbang.apartment.domain.Apartment;
import com.ssafy.ssabangpalbang.apartment.catalog.ReviewedApartmentImages;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ApartmentRepository extends JpaRepository<Apartment, Long> {

    /** Bounded scalar PK lookup, including null district on an existing apartment. */
    interface ListingFeedDistrict { Long getId(); String getDistrictCode(); }

    @Query("select a.id as id,a.districtCode as districtCode from Apartment a where a.id=:id")
    Optional<ListingFeedDistrict> findListingFeedDistrict(@Param("id") Long id);

    Optional<Apartment> findByComplexCode(String complexCode);

    boolean existsByIdAndComplexCodeNotIn(Long id, java.util.Collection<String> excludedCodes);

    List<Apartment> findByDistrictCode(String districtCode);

    boolean existsByDistrictCode(String districtCode);

    boolean existsByLegalDongCode(String legalDongCode);

    default Optional<String> findImageObjectKeyByApartmentId(Long apartmentId) {
        return findImageObjectKeysByApartmentIds(List.of(apartmentId)).stream()
                .findFirst().map(ApartmentImageKeyRow::getObjectKey);
    }

    default List<ApartmentImageKeyRow> findImageObjectKeysByApartmentIds(List<Long> apartmentIds) {
        return apartmentIds.isEmpty() ? List.of() : findAvailableImageKeys(
                apartmentIds, ReviewedApartmentImages.CODES, ReviewedApartmentImages.PREFIX);
    }

    @Query(value = """
            SELECT a.id AS apartmentId,
                   COALESCE(i.object_key, CONCAT(:prefix, a.complex_code, '.webp')) AS objectKey
            FROM apartment a LEFT JOIN apartment_image i ON i.apartment_id = a.id
            WHERE a.id IN (:apartmentIds)
              AND (i.object_key IS NOT NULL OR a.complex_code IN (:reviewedCodes))
            """, nativeQuery = true)
    List<ApartmentImageKeyRow> findAvailableImageKeys(
            @Param("apartmentIds") List<Long> apartmentIds,
            @Param("reviewedCodes") java.util.Set<String> reviewedCodes,
            @Param("prefix") String prefix
    );
}

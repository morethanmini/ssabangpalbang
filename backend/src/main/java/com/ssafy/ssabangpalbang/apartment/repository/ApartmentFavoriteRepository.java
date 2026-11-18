package com.ssafy.ssabangpalbang.apartment.repository;

import com.ssafy.ssabangpalbang.apartment.domain.ApartmentFavorite;
import com.ssafy.ssabangpalbang.apartment.catalog.KaptCatalogExclusions;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface ApartmentFavoriteRepository extends JpaRepository<ApartmentFavorite, Long> {

    boolean existsByMemberIdAndApartmentId(Long memberId, Long apartmentId);

    long deleteByMemberIdAndApartmentId(Long memberId, Long apartmentId);

    long countByApartmentId(Long apartmentId);

    default Page<ApartmentFavorite> findByMemberIdOrderByCreatedAtDescIdDesc(
            Long memberId,
            Pageable pageable
    ) {
        return findVisibleFavorites(memberId, KaptCatalogExclusions.codes(), pageable);
    }

    @Query("select f from ApartmentFavorite f where f.memberId = :memberId "
            + "and not exists (select a.id from Apartment a where a.id = f.apartmentId and a.complexCode in :codes) "
            + "order by f.createdAt desc, f.id desc")
    Page<ApartmentFavorite> findVisibleFavorites(
            @Param("memberId") Long memberId, @Param("codes") Collection<String> codes, Pageable pageable
    );

    @Query("select f.apartmentId from ApartmentFavorite f "
            + "where f.memberId = :memberId and f.apartmentId in :apartmentIds")
    List<Long> findFavoritedApartmentIds(
            @Param("memberId") Long memberId,
            @Param("apartmentIds") Collection<Long> apartmentIds
    );
}

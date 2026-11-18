package com.ssafy.ssabangpalbang.apartment.repository;

import com.ssafy.ssabangpalbang.apartment.domain.ApartmentTransaction;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;

public interface ApartmentTransactionRepository extends JpaRepository<ApartmentTransaction, Long> {

    boolean existsByDedupKey(String dedupKey);

    /** 기간 조건이 없을 때 쓰는 전체 범위. */
    LocalDate UNBOUNDED_START = LocalDate.of(1, 1, 1);
    LocalDate UNBOUNDED_END = LocalDate.of(9999, 12, 31);

    /**
     * 기간이 없으면 전체 범위로 바꿔 조회한다. 날짜 null을 쿼리로 넘기면 PostgreSQL에서
     * `? is null`은 타입을 정하지 못하고(could not determine data type), 형변환을 붙여도
     * null이 bytea로 바인딩되면 `cannot cast type bytea to date`로 실패한다.
     */
    default Page<ApartmentTransaction> search(
            Long apartmentId,
            BigDecimal areaMin,
            BigDecimal areaMax,
            LocalDate startDate,
            LocalDate endDate,
            Pageable pageable
    ) {
        return searchWithin(
                apartmentId,
                areaMin,
                areaMax,
                startDate == null ? UNBOUNDED_START : startDate,
                endDate == null ? UNBOUNDED_END : endDate,
                pageable
        );
    }

    @Query("""
            select t from ApartmentTransaction t
            where t.apartmentId = :apartmentId
              and t.canceled = false
              and (:areaMin is null or t.exclusiveArea between :areaMin and :areaMax)
              and t.dealDate between :startDate and :endDate
            """)
    Page<ApartmentTransaction> searchWithin(
            @Param("apartmentId") Long apartmentId,
            @Param("areaMin") BigDecimal areaMin,
            @Param("areaMax") BigDecimal areaMax,
            @Param("startDate") LocalDate startDate,
            @Param("endDate") LocalDate endDate,
            Pageable pageable
    );

    @Query(value = """
            SELECT x.id, x.apartment_id, x.deal_date, x.exclusive_area,
                   x.price, x.floor, x.is_canceled, x.dedup_key, x.collected_at
            FROM (
              SELECT t.*, ROW_NUMBER() OVER (
                PARTITION BY t.apartment_id
                ORDER BY t.deal_date DESC, t.collected_at DESC, t.id DESC
              ) rn
              FROM apartment_transaction t
              WHERE t.apartment_id IN (:apartmentIds) AND t.is_canceled = false
            ) x WHERE x.rn = 1
            """, nativeQuery = true)
    List<ApartmentTransaction> findLatestNormalByApartmentIds(
            @Param("apartmentIds") Collection<Long> apartmentIds
    );
}

package com.ssafy.ssabangpalbang.locationledger.repository;

import com.ssafy.ssabangpalbang.locationledger.domain.LocationUsageRecord;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.repository.Repository;

/**
 * 원장은 INSERT와 조회만 연다. 삭제는 {@link LocationLedgerPurgeRepository}의 파기 경로만 쓴다.
 * {@code JpaRepository}를 쓰지 않는 이유는 delete·deleteAll 같은 메서드가 노출되지 않게 하기 위해서다.
 */
public interface LocationUsageRecordRepository extends Repository<LocationUsageRecord, Long> {

    LocationUsageRecord saveAndFlush(LocationUsageRecord record);

    Page<LocationUsageRecord> findByMemberId(Long memberId, Pageable pageable);
}

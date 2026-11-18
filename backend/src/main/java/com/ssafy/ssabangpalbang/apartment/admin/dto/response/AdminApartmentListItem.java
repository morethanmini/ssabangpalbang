package com.ssafy.ssabangpalbang.apartment.admin.dto.response;

import com.ssafy.ssabangpalbang.apartment.admin.domain.ApartmentSource;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 관리자 아파트 목록 1행.
 *
 * @param linkedTransactionCount 이 아파트에 연결된 저장 실거래 수(취소 거래, apt_seq 없는 옛 행 포함). 없으면 0
 * @param linkedAptSeqCount      그 거래의 서로 다른 aptSeq 수(null 제외). 없으면 0
 * @param linkedAptSeqs          aptSeq 최대 5개(거래 수 내림차순 → aptSeq 오름차순). 없으면 빈 목록
 */
public record AdminApartmentListItem(
        Long id,
        String complexCode,
        String name,
        String address,
        String districtName,
        String dongName,
        ApartmentSource source,
        Integer householdCount,
        OffsetDateTime updatedAt,
        long linkedTransactionCount,
        int linkedAptSeqCount,
        List<String> linkedAptSeqs
) {

    public AdminApartmentListItem {
        linkedAptSeqs = linkedAptSeqs == null ? List.of() : List.copyOf(linkedAptSeqs);
    }

    /** 연결 집계를 붙인다. */
    public AdminApartmentListItem withLinkedTransactions(long transactionCount, int aptSeqCount, List<String> aptSeqs) {
        return new AdminApartmentListItem(
                id, complexCode, name, address, districtName, dongName, source, householdCount, updatedAt,
                transactionCount, aptSeqCount, aptSeqs
        );
    }
}

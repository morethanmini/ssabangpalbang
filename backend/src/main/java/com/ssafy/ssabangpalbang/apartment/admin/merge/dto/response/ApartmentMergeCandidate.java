package com.ssafy.ssabangpalbang.apartment.admin.merge.dto.response;

import java.util.List;

/**
 * 병합 후보(S15P31F104-238): 저장된 실거래에서 같은 aptSeq가 같은 시군구 아파트 2개 이상에 연결된 경우. 자동 병합하지 않는다.
 *
 * @param apartments 연결된 아파트(id 오름차순, 이름에 {@code 임대}가 들어간 아파트 제외)
 */
public record ApartmentMergeCandidate(
        String aptSeq,
        List<LinkedApartment> apartments
) {

    public ApartmentMergeCandidate {
        apartments = List.copyOf(apartments);
    }

    /** @param transactionCount 이 aptSeq로 이 아파트에 연결된 저장 거래 수 */
    public record LinkedApartment(Long id, String name, long transactionCount) {
    }
}

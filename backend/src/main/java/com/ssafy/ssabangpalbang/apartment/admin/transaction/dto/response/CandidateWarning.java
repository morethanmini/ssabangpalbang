package com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response;

import java.util.List;

/**
 * 결손 후보 아파트 1개와 원문 비교 경고(S15P31F104-207, 2026-10-26 사용자 결정 D5). 226 검수 조회와 같은 규칙
 * ({@code SourceWarnings})이며 확인 필요 표시일 뿐 오매칭 확정이 아니다.
 *
 * @param apartmentId         후보 아파트 id({@code candidateApartmentIds}의 값)
 * @param exists              아파트 행이 있으면 true. 병합·삭제로 사라진 후보면 false이고 이름·주소·경고가 비어 있다
 * @param apartmentName       아파트 이름
 * @param address             아파트 주소
 * @param completionYearMonth 아파트 준공연월
 * @param warnings            경고 코드({@code ADDRESS_MISMATCH}, {@code BUILD_YEAR_GAP}, {@code MULTIPLE_ROAD_CANDIDATES}). 결손
 *                            묶음은 그 후보를 가진 결손의 원문마다 계산한 경고의 합집합이다
 */
public record CandidateWarning(
        long apartmentId,
        boolean exists,
        String apartmentName,
        String address,
        String completionYearMonth,
        List<String> warnings
) {
}

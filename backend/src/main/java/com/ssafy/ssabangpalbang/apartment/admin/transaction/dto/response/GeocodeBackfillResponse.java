package com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response;

/**
 * aptSeq 대표 주소 지오코딩 백필 결과(내부 배치 API).
 *
 * @param processed          이번에 처리한 aptSeq 수
 * @param unchangedRefreshed 대표 주소가 그대로라 카카오 호출 없이 원문 최대 id만 갱신한 수(다른 상태 수에 넣지 않는다)
 * @param kakaoCalls         이번 요청의 카카오 호출 수
 * @param remaining          처리 뒤 남은 대상 수(같은 조건)
 * @param aborted            연속 FAILED 5건으로 남은 대상을 건너뛰었다
 */
public record GeocodeBackfillResponse(
        String target,
        int processed,
        int geocoded,
        int notFound,
        int noAddress,
        int skippedNoApartment,
        int failed,
        int unchangedRefreshed,
        int kakaoCalls,
        int remaining,
        boolean aborted
) {
}

package com.ssafy.ssabangpalbang.apartment.dto.response;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * 단지가 속한 시군구의 실거래 자료 기준 시점과 수집 상태(BE-005, S15P31F104-22). 시각은 Asia/Seoul 오프셋이다.
 *
 * @param status          {@link TransactionDataState} 이름
 * @param latestDealDate  그 시군구의 해제되지 않은 실거래 최신 계약일. 없으면 null
 * @param targetFromYm    수집 대상 기간 시작(yyyyMM, 전 지역 {@code DONE} 실거래 원장의 최소 계약월). 없으면 null
 * @param targetToYm      수집 대상 기간 끝(yyyyMM, 전 지역 {@code DONE} 실거래 원장의 최대 계약월). 없으면 null
 * @param lastSucceededAt 그 시군구의 마지막 성공 수집 시각({@code DONE} 원장 {@code max(finished_at)}). 실패한 실행은 바꾸지 않는다
 * @param failedYms       대상 기간 시작 이후 가장 최근 수집 시도가 실패로 끝난 계약월(오름차순). 이전 성공 자료가 있으면 그 값이 보인다
 * @param missingYms      수집 대상 기간 안에서 한 번도 성공하지 못한 계약월(오름차순). 실패만 있는 달은 {@code failedYms}에도 있다
 * @param pendingGapCount 그 시군구에서 단지 매칭·필드 오류로 저장하지 못한 실거래 결손({@code PENDING}) 수
 */
public record TransactionDataStatus(
        String status,
        LocalDate latestDealDate,
        String targetFromYm,
        String targetToYm,
        OffsetDateTime lastSucceededAt,
        List<String> failedYms,
        List<String> missingYms,
        long pendingGapCount
) {
}

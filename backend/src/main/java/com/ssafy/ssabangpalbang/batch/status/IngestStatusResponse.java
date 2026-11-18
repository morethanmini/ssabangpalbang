package com.ssafy.ssabangpalbang.batch.status;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * 적재 수집 상태(S15P31F104-163, BE-005 제공용). 시각은 모두 Asia/Seoul 오프셋이다.
 *
 * @param latestDealDate         해제되지 않은 실거래의 최신 계약일. 없으면 null
 * @param coveredFromYm          {@code DONE} 실거래 원장의 최소 계약월(yyyyMM). 없으면 null
 * @param coveredToYm            {@code DONE} 실거래 원장의 최대 계약월(yyyyMM). 없으면 null
 * @param lastSuccessByLawdMonth 지역·계약월별 마지막 성공 수집 시각({@code DONE} 원장 {@code max(finished_at)}).
 *                               실패한 실행은 이 값을 바꾸지 않는다. lawdCode·dealYm 오름차순
 * @param latestRun              가장 최근 적재 실행(runKey 기준). 실행 기록이 없으면 null
 * @param pendingGaps            {@code PENDING} 결손 수(사유 코드 → 건수, 아파트·실거래 모두, 사유 코드 오름차순)
 */
public record IngestStatusResponse(
        LocalDate latestDealDate,
        String coveredFromYm,
        String coveredToYm,
        List<LawdMonthSuccess> lastSuccessByLawdMonth,
        LatestRun latestRun,
        Map<String, Long> pendingGaps
) {

    public record LawdMonthSuccess(String lawdCode, String dealYm, OffsetDateTime finishedAt) {
    }

    /**
     * @param runKey            실행 식별자(yyyyMMdd_NNN)
     * @param apartmentStatus   그 runKey의 마지막 아파트 Job 실행 상태(Spring Batch {@code BatchStatus}). 실행이 없으면 null
     * @param transactionStatus 그 runKey의 마지막 실거래 Job 실행 상태. 실행이 없으면(아직 시작 전·건너뜀) null
     * @param failedPartitions  그 runKey의 {@code FAILED} 원장 수(아파트 + 실거래)
     * @param startedAt         그 runKey 첫 실행의 시작 시각
     * @param finishedAt        마지막 종료 시각. 실행 중인 Job이 있으면 null
     */
    public record LatestRun(
            String runKey,
            String apartmentStatus,
            String transactionStatus,
            int failedPartitions,
            OffsetDateTime startedAt,
            OffsetDateTime finishedAt
    ) {
    }
}

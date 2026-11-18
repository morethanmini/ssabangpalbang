package com.ssafy.ssabangpalbang.batch.status;

import com.ssafy.ssabangpalbang.batch.run.IngestJobNames;
import lombok.RequiredArgsConstructor;
import org.springframework.batch.core.BatchStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * 적재 수집 상태 조회(S15P31F104-163). BE-005(S15P31F104-22) 화면·챗봇이 "최신 거래일·수집 기간·마지막 성공 시각·
 * 결손"을 보여 줄 때 쓰고, 내부 API {@code GET /internal/v1/batch/status}도 같은 결과를 돌려준다.
 *
 * <ul>
 *   <li>마지막 성공 시각은 {@code DONE} 원장에서만 계산한다. 실패한 실행은 이전 성공 값을 바꾸지 않는다.</li>
 *   <li>최근 실행({@code latestRun})은 적재 Job 실행에 쓰인 가장 큰 runKey(= 가장 최근에 만든 runKey) 기준이며 실패 정보도
 *       그대로 담는다. 이전 runKey를 나중에 재시작해도 최신 runKey가 가려지지 않는다.</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class IngestStatusQueryService {

    private final IngestStatusQueryRepository repository;

    /** @param lawdCode 지역·월별 마지막 성공 시각을 이 시군구 코드로 거른다. null이면 전체 */
    public IngestStatusResponse getStatus(String lawdCode) {
        IngestStatusQueryRepository.CoveredRange range = repository.findCoveredRange();
        return new IngestStatusResponse(
                repository.findLatestDealDate().orElse(null),
                range == null ? null : range.fromYm(),
                range == null ? null : range.toYm(),
                repository.findLastSuccessByLawdMonth(lawdCode),
                repository.findLatestRunKey().map(this::latestRun).orElse(null),
                repository.countPendingGapsByReason()
        );
    }

    private IngestStatusResponse.LatestRun latestRun(String runKey) {
        List<IngestStatusQueryRepository.RunExecution> executions = repository.findRunExecutions(runKey);
        boolean running = executions.stream()
                .anyMatch(execution -> BatchStatus.valueOf(execution.status()).isRunning());
        OffsetDateTime startedAt = executions.stream()
                .map(IngestStatusQueryRepository.RunExecution::startedAt)
                .filter(Objects::nonNull)
                .min(Comparator.naturalOrder())
                .orElse(null);
        OffsetDateTime finishedAt = running ? null : executions.stream()
                .map(IngestStatusQueryRepository.RunExecution::endedAt)
                .filter(Objects::nonNull)
                .max(Comparator.naturalOrder())
                .orElse(null);
        return new IngestStatusResponse.LatestRun(
                runKey,
                lastStatus(executions, IngestJobNames.APARTMENT_SYNC),
                lastStatus(executions, IngestJobNames.TRANSACTION_SYNC),
                repository.countFailedTasks(runKey),
                startedAt,
                finishedAt
        );
    }

    private static String lastStatus(List<IngestStatusQueryRepository.RunExecution> executions, String jobName) {
        return executions.stream()
                .filter(execution -> execution.jobName().equals(jobName))
                .max(Comparator.comparingLong(IngestStatusQueryRepository.RunExecution::jobExecutionId))
                .map(IngestStatusQueryRepository.RunExecution::status)
                .orElse(null);
    }
}

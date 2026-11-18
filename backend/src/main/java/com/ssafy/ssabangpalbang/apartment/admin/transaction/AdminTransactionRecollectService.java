package com.ssafy.ssabangpalbang.apartment.admin.transaction;

import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.request.TransactionRecollectRequest;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.TransactionRecollectResponse;
import com.ssafy.ssabangpalbang.batch.BatchIngestProperties;
import com.ssafy.ssabangpalbang.batch.run.IngestJobRunner;
import com.ssafy.ssabangpalbang.batch.run.PipelineTrigger;
import com.ssafy.ssabangpalbang.batch.run.TransactionRecollectResult;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 실거래 원문 보완 재수집(S15P31F104-207). 162/163 {@link IngestJobRunner}를 거쳐 지정 구·기간만 {@code transactionSyncJob}을
 * 실행한다(아파트 Job은 돌리지 않는다). 공공데이터 API는 Job 안에서만 부른다. 구 코드는 수집 설정
 * ({@code batch.ingest.lawd-codes})에 있는 값만 받는다.
 */
@Service
@RequiredArgsConstructor
public class AdminTransactionRecollectService {

    private final IngestJobRunner ingestJobRunner;
    private final BatchIngestProperties properties;

    /**
     * 실패 원인별 응답: 기간 검증 실패만 {@code 400 field=fromYm}, 구 코드는 {@code 400 field=lawdCodes}, 적재·다른 관리자 변경
     * 실행 중은 {@code 409 ADMIN_TRANSACTION_INGEST_RUNNING}, runKey 소진·Batch 등록 거절은 {@code 409 ADMIN_TRANSACTION_RECOLLECT_REJECTED}
     * ({@code data.cause}), Job 미등록(서버 설정 문제)은 500.
     *
     * @throws BusinessException 위 원인별 코드
     */
    public TransactionRecollectResponse recollect(TransactionRecollectRequest request) {
        List<String> lawdCodes = List.copyOf(new LinkedHashSet<>(request.lawdCodes().stream().map(String::trim).toList()));
        Set<String> configured = Set.copyOf(properties.getLawdCodes());
        List<String> unknown = lawdCodes.stream().filter(code -> !configured.contains(code)).toList();
        if (!unknown.isEmpty()) {
            throw AdminTransactionQueryParameters.invalid(
                    "lawdCodes", "수집 설정(batch.ingest.lawd-codes)에 없는 시군구 코드입니다: " + String.join(",", unknown)
            );
        }
        TransactionRecollectResult result = ingestJobRunner.startTransactionRecollect(
                lawdCodes, request.fromYm(), request.toYm(), PipelineTrigger.ADMIN_RECOLLECT
        );
        return switch (result.status()) {
            case STARTED -> new TransactionRecollectResponse(
                    result.runKey(), result.jobExecutionId(), lawdCodes, request.fromYm(), request.toYm()
            );
            case ALREADY_RUNNING -> throw new BusinessException(ErrorCode.ADMIN_TRANSACTION_INGEST_RUNNING);
            default -> throw invalid(result);
        };
    }

    private static BusinessException invalid(TransactionRecollectResult result) {
        TransactionRecollectResult.InvalidCause cause = result.cause() == null
                ? TransactionRecollectResult.InvalidCause.LAUNCH_REJECTED
                : result.cause();
        return switch (cause) {
            case PERIOD -> AdminTransactionQueryParameters.invalid("fromYm", result.message());
            case LAWD_CODES -> AdminTransactionQueryParameters.invalid("lawdCodes", result.message());
            case JOB_NOT_REGISTERED -> new BusinessException(ErrorCode.INTERNAL_SERVER_ERROR);
            case RUN_KEY_EXHAUSTED, LAUNCH_REJECTED -> new BusinessException(
                    ErrorCode.ADMIN_TRANSACTION_RECOLLECT_REJECTED, Map.of("cause", cause.name())
            );
        };
    }
}

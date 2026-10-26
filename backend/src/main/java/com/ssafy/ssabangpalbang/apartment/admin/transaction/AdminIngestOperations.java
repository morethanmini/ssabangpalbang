package com.ssafy.ssabangpalbang.apartment.admin.transaction;

import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.ReprocessSummary;
import com.ssafy.ssabangpalbang.batch.gap.ReprocessResult;
import com.ssafy.ssabangpalbang.batch.gap.ReprocessScope;
import com.ssafy.ssabangpalbang.batch.gap.TransactionGapReprocessor;
import com.ssafy.ssabangpalbang.batch.run.IngestJobRunner;
import com.ssafy.ssabangpalbang.batch.run.IngestJobRunningException;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.function.Supplier;

/**
 * 관리자 실거래 변경 API(S15P31F104-207)의 공통 실행 규칙.
 *
 * <ul>
 *   <li><b>적재 Job과 배타:</b> 규칙 적용·삭제, 제외 생성·해제는 162 {@link IngestJobRunner#runExclusive} 잠금 안에서 한다.
 *       적재 Job이 실행 중이거나 파이프라인이 진행 중이면 {@code 409 ADMIN_TRANSACTION_INGEST_RUNNING}이고 아무것도 바꾸지 않는다.
 *       다른 관리자 변경(238 병합, 226 재연결, 다른 207 변경)이 같은 잠금을 쥐고 있어도 기다리지 않고 409다(S15P31F104-226).
 *       Job은 시작 때 만든 매칭·제외 스냅샷으로 끝까지 수집하므로, 도중에 바뀐 규칙이 같은 실행 안에서 저장 거래를 조용히 바꾸거나
 *       제외 범위에 결손을 다시 만들지 않게 하기 위해서다. 수집 Writer와 재처리의 교착(BATCH_INGEST 11.4)도 피한다.</li>
 *   <li><b>즉시 재처리:</b> 규칙·제외 트랜잭션이 커밋된 뒤 같은 잠금 안에서 161 재처리를 부른다. 재처리가 실패해도 규칙은 남고
 *       응답 {@code reprocess.status=FAILED}로 알린다(다음 정기 실행의 마지막 Step이 처리한다).</li>
 *   <li><b>처리자:</b> BE-071 관리자 세션의 관리자 계정 id → {@code ADMIN:{id}}(223과 같다).</li>
 * </ul>
 */
@Component
@RequiredArgsConstructor
public class AdminIngestOperations {

    private static final Logger log = LoggerFactory.getLogger(AdminIngestOperations.class);

    private final IngestJobRunner ingestJobRunner;
    private final TransactionGapReprocessor reprocessor;

    /** 처리자 표기 {@code ADMIN:{관리자 계정 id}}. id가 없는 내부 호출만 {@code ADMIN:0}(V38·V71·V72 CHECK 형식). */
    public static String actor(Long memberId) {
        return "ADMIN:" + (memberId == null ? 0 : memberId);
    }

    /**
     * 적재 Job과 겹치지 않게 실행한다.
     *
     * @throws BusinessException {@code 409 ADMIN_TRANSACTION_INGEST_RUNNING}
     */
    public <T> T exclusive(String operation, Supplier<T> action) {
        try {
            return ingestJobRunner.runExclusive(action);
        } catch (IngestJobRunningException exception) {
            log.info("[admin-transaction] 적재 실행 중이라 거절 · operation={} · jobExecutionId={}",
                    operation, exception.getJobExecutionId());
            throw new BusinessException(ErrorCode.ADMIN_TRANSACTION_INGEST_RUNNING);
        }
    }

    /** 잠금 없이 본 적재 실행 여부(미리보기 안내용). */
    public boolean ingestRunning() {
        return ingestJobRunner.isIngestActive();
    }

    /**
     * 161 재처리를 실행한다. 호출자 트랜잭션 밖(규칙 커밋 뒤)에서 불러야 한다. 예기치 않은 예외도 응답의 실패로 바꾼다
     * (규칙은 이미 커밋됐다).
     */
    public ReprocessSummary reprocess(ReprocessScope scope, String actor) {
        try {
            ReprocessResult result = reprocessor.reprocess(scope, actor);
            return ReprocessSummary.of(result);
        } catch (RuntimeException exception) {
            // 예외 메시지는 남기지 않는다(SQL 오류 Detail에 payload 값이 담길 수 있다, BATCH_INGEST 11.4).
            log.error("[admin-transaction] 즉시 재처리 실패 · scope={} · actor={} · {}",
                    scope, actor, exception.getClass().getName());
            return ReprocessSummary.failed();
        }
    }
}

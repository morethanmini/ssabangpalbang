package com.ssafy.ssabangpalbang.batch.gap;

import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptTradeItem;
import com.ssafy.ssabangpalbang.batch.exclusion.IngestExclusionRuleRepository;
import com.ssafy.ssabangpalbang.batch.exclusion.IngestExclusionSnapshot;
import com.ssafy.ssabangpalbang.batch.gap.IngestGapRepository.ExcludedGap;
import com.ssafy.ssabangpalbang.batch.gap.IngestGapRepository.LockedGap;
import com.ssafy.ssabangpalbang.batch.gap.IngestGapRepository.RetriedGap;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchSnapshotLoader;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatcher;
import com.ssafy.ssabangpalbang.batch.transaction.TransactionSyncItem;
import com.ssafy.ssabangpalbang.batch.transaction.TransactionSyncProcessor;
import com.ssafy.ssabangpalbang.batch.transaction.TransactionUpsertRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * 실거래 결손 재처리(S15P31F104-161, docs/BATCH_INGEST.md 11절). 저장된 payload만으로 160과 같은 코드
 * ({@link TransactionSyncProcessor} = {@code TradeNormalizer} + {@link ApartmentMatcher},
 * {@link TransactionUpsertRepository})로 다시 정규화·매칭한다. 공공데이터 API를 호출하지 않는다.
 *
 * <ul>
 *   <li>대상: {@code data_type='TRANSACTION'}, {@code status='PENDING'}(사유 무관). 아파트 결손·RESOLVED·IGNORED는
 *       건드리지 않는다. 범위({@link ReprocessScope})로 더 좁힐 수 있다.</li>
 *   <li>결손 {@value #DEFAULT_BATCH_SIZE}건씩 묶음 1개 = 새 트랜잭션 1개({@code REQUIRES_NEW}, 호출자 트랜잭션과 무관).
 *       대상 행은 {@code FOR UPDATE SKIP LOCKED}로 잠가, 동시에 돈 다른 실행이 같은 결손을 이중 처리하지 않는다.</li>
 *   <li>성공: 실거래 UPSERT → 결손 id로 {@code RESOLVED}. 다시 실패: PENDING 유지, {@code retry_count+1}, 사유 갱신.
 *       둘 다 같은 묶음 트랜잭션이다.</li>
 *   <li>묶음 처리 중 예외(DB 오류 등)가 나면 그 묶음을 롤백하고 재처리를 멈춘다. 매칭 실패는 오류가 아니다.</li>
 *   <li>매칭 스냅샷은 실행마다 새로 만든다(대상이 1건 이상일 때, 첫 묶음에서 1회).</li>
 *   <li>제외 규칙(S15P31F104-207): 매칭 전에 살아 있는 제외 규칙을 본다(결손 {@code gap_key} → 다시 계산한 키·단지·동).
 *       걸리면 저장하지 않고 결손을 {@code IGNORED}({@code exclusion_rule_id}, {@code resolved_by})로 닫는다. 같은 묶음
 *       트랜잭션이며 결과 {@code excluded}로 센다. 제외 규칙 스냅샷도 실행마다 첫 묶음에서 1회 만든다.</li>
 * </ul>
 *
 * <p><b>호출 조건(207 관리자 호출 포함)</b>: 호출자 트랜잭션 밖에서, 수동 매칭 규칙·아파트 등록을 커밋한 뒤 호출해야 한다.
 * 묶음 트랜잭션은 {@code REQUIRES_NEW}라 별도 커넥션에서 스냅샷을 만들므로, 호출자가 아직 커밋하지 않은 규칙은 보이지
 * 않고 오류 없이 "해결 0건"(대상 결손은 다시 실패로 {@code retry_count+1})으로 끝난다. 호출자가 같은 트랜잭션에서
 * {@code ingest_gap} 행을 잠갔다면 그 행은 {@code SKIP LOCKED}로 조용히 건너뛴다.
 * 활성 트랜잭션 가드({@code TransactionSynchronizationManager.isActualTransactionActive()})는 두지 않는다. 마지막
 * Step의 Tasklet도 {@code ResourcelessTransactionManager} 트랜잭션 안에서 실행돼 그 값이 {@code true}이므로, 가드를
 * 두면 정상 경로인 Job 마지막 Step이 실패한다.
 *
 * <p><b>자동 재처리의 제외 대상</b>: Job 마지막 Step은 {@link ReprocessScope#allExceptJobExecution(long)}으로 호출해,
 * 같은 JobExecution의 수집 Partition이 방금 기록·재관측한 결손({@code task_type='TRANSACTION_INGEST'}이고
 * {@code task_id}가 그 실행의 원장 행. 재관측하면 {@code upsertPending}이 {@code task_id}를 바꾼다)을 뺀다. 그 결손은
 * 같은 코드와 Job 시작 때 만든 매칭 스냅샷으로 방금 매칭에 실패했으므로, 그 사이 규칙·아파트가 바뀌지 않았다면 다시
 * 돌려도 결과는 같고 {@code retry_count}만 오른다.
 * 이번 실행이 수집하지 않은 월의 결손, {@code task_id}가 NULL이거나 다른 원장 유형인 결손은 그대로 대상이다.
 * 관리자 호출({@code all}, {@code byAptSeq}, {@code byGapIds})은 아무것도 빼지 않는다.
 * <br>한계: Job 시작(수집 스냅샷 생성) 뒤에 커밋된 수동 규칙·아파트는 이번 실행의 수집 결손에 반영되지 않고, 다음 수집
 * 실행(재관측 또는 그 실행의 마지막 Step)이나 관리자 재처리에서 반영된다. 실패한 JobExecution을 재시작하면 이전 실행에서
 * 이미 완료된 Partition의 원장은 {@code job_execution_id}가 이전 값이라 그 결손은 빠지지 않고 다시 시도된다
 * ({@code retry_count}만 더 오를 뿐 정합성 문제는 없다).
 */
@Service
public class TransactionGapReprocessor {

    public static final int DEFAULT_BATCH_SIZE = 500;
    public static final String RESOLVED_BY_BATCH = "BATCH";

    private static final Logger log = LoggerFactory.getLogger(TransactionGapReprocessor.class);
    // V38 ck_ingest_gap_resolved_by와 같은 형식
    private static final Pattern RESOLVED_BY = Pattern.compile("^(BATCH|ADMIN:[0-9]+)$");

    private final IngestGapRepository gapRepository;
    private final TransactionUpsertRepository upsertRepository;
    private final ApartmentMatchSnapshotLoader snapshotLoader;
    private final Supplier<IngestExclusionSnapshot> exclusionLoader;
    private final TransactionTemplate transactionTemplate;
    private final int batchSize;

    @Autowired
    public TransactionGapReprocessor(
            IngestGapRepository gapRepository,
            TransactionUpsertRepository upsertRepository,
            ApartmentMatchSnapshotLoader snapshotLoader,
            IngestExclusionRuleRepository exclusionRuleRepository,
            PlatformTransactionManager transactionManager
    ) {
        this(gapRepository, upsertRepository, snapshotLoader, exclusionRuleRepository::loadSnapshot,
                transactionManager, DEFAULT_BATCH_SIZE);
    }

    /** 제외 규칙 없이 만든다(207 이전 테스트용). */
    public TransactionGapReprocessor(
            IngestGapRepository gapRepository,
            TransactionUpsertRepository upsertRepository,
            ApartmentMatchSnapshotLoader snapshotLoader,
            PlatformTransactionManager transactionManager
    ) {
        this(gapRepository, upsertRepository, snapshotLoader, IngestExclusionSnapshot::empty, transactionManager,
                DEFAULT_BATCH_SIZE);
    }

    TransactionGapReprocessor(
            IngestGapRepository gapRepository,
            TransactionUpsertRepository upsertRepository,
            ApartmentMatchSnapshotLoader snapshotLoader,
            PlatformTransactionManager transactionManager,
            int batchSize
    ) {
        this(gapRepository, upsertRepository, snapshotLoader, IngestExclusionSnapshot::empty, transactionManager,
                batchSize);
    }

    TransactionGapReprocessor(
            IngestGapRepository gapRepository,
            TransactionUpsertRepository upsertRepository,
            ApartmentMatchSnapshotLoader snapshotLoader,
            Supplier<IngestExclusionSnapshot> exclusionLoader,
            PlatformTransactionManager transactionManager,
            int batchSize
    ) {
        if (batchSize <= 0) {
            throw new IllegalArgumentException("batchSize는 1 이상이어야 합니다.");
        }
        this.gapRepository = Objects.requireNonNull(gapRepository);
        this.upsertRepository = Objects.requireNonNull(upsertRepository);
        this.snapshotLoader = Objects.requireNonNull(snapshotLoader);
        this.exclusionLoader = Objects.requireNonNull(exclusionLoader);
        this.transactionTemplate = new TransactionTemplate(Objects.requireNonNull(transactionManager));
        this.transactionTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.batchSize = batchSize;
    }

    /**
     * 호출자 트랜잭션 밖에서, 수동 규칙을 커밋한 뒤 호출해야 한다(클래스 설명의 호출 조건). 미커밋 규칙은 보이지 않아
     * 오류 없이 해결 0건이 된다.
     *
     * @param scope      재처리 범위. 관리자 호출은 {@link ReprocessScope#all()}, {@code byAptSeq}, {@code byGapIds},
     *                   Job 마지막 Step은 {@link ReprocessScope#allExceptJobExecution(long)}
     * @param resolvedBy 자동 실행은 {@code BATCH}, 관리자 호출은 {@code ADMIN:{memberId}}
     * @throws IllegalArgumentException {@code resolvedBy} 형식이 다를 때(아무것도 처리하지 않는다)
     */
    public ReprocessResult reprocess(ReprocessScope scope, String resolvedBy) {
        Objects.requireNonNull(scope, "scope");
        if (resolvedBy == null || !RESOLVED_BY.matcher(resolvedBy).matches()) {
            throw new IllegalArgumentException("resolvedBy는 BATCH 또는 ADMIN:{memberId} 형식이어야 합니다.");
        }

        Run run = new Run();
        while (true) {
            Batch batch = new Batch();
            try {
                transactionTemplate.executeWithoutResult(status -> processBatch(scope, resolvedBy, run, batch));
            } catch (RuntimeException exception) {
                // 묶음 트랜잭션은 이미 롤백됐다. 원인을 모른 채 다음 묶음으로 넘어가지 않는다.
                run.targeted += batch.locked;
                run.failedWithError = Math.max(1, batch.locked);
                // 예외 메시지·스택은 남기지 않는다: PSQLException Detail("Failing row contains ...")에 payload 값이 담길 수 있다.
                log.error("[batch-gap-reprocess] 결손 재처리 묶음 실패로 중단합니다: scope={}, afterId={}, 묶음 {}건, "
                                + "오류={}, sqlState={}",
                        scope, run.afterId, batch.locked, exception.getClass().getName(), sqlState(exception));
                break;
            }
            if (batch.locked == 0) {
                break;
            }
            run.targeted += batch.locked;
            run.resolved += batch.resolved;
            run.stillFailed += batch.stillFailed;
            run.excluded += batch.excluded;
            run.skipped += batch.unreadable;
            run.afterId = batch.lastId;
            if (batch.locked < batchSize) {
                break;
            }
        }
        if (scope instanceof ReprocessScope.ByGapIds byGapIds) {
            run.skipped += Math.max(0, byGapIds.gapIds().size() - run.targeted);
        }

        ReprocessResult result = new ReprocessResult(
                run.targeted, run.resolved, run.stillFailed, run.skipped, run.failedWithError, run.excluded
        );
        log.info("[batch-gap-reprocess] 결손 재처리 종료: scope={}, resolvedBy={}, 대상={}, 해결={}, 여전히 실패={}, "
                        + "제외={}, 건너뜀={}, 오류로 롤백={}",
                scope, resolvedBy, result.targeted(), result.resolved(), result.stillFailed(),
                result.excluded(), result.skipped(), result.failedWithError());
        return result;
    }

    private void processBatch(ReprocessScope scope, String resolvedBy, Run run, Batch batch) {
        List<LockedGap> gaps = gapRepository.lockPendingTransactionGaps(scope, run.afterId, batchSize);
        batch.locked = gaps.size();
        if (gaps.isEmpty()) {
            return;
        }
        batch.lastId = gaps.get(gaps.size() - 1).id();
        if (run.processor == null) {
            run.exclusions = exclusionLoader.get();
            run.processor = new TransactionSyncProcessor(new ApartmentMatcher(snapshotLoader.load()), run.exclusions);
        }

        Map<String, TransactionSyncItem.Upsert> upserts = new LinkedHashMap<>();
        List<Long> resolvedIds = new ArrayList<>();
        List<RetriedGap> retried = new ArrayList<>();
        List<ExcludedGap> excluded = new ArrayList<>();
        for (LockedGap gap : gaps) {
            // 결손 키 그대로의 거래 제외 규칙(207)을 먼저 본다. RAW 키 결손이 이제 dedup_key를 만들 수 있게 됐어도 규칙은 결손 키로 만들었다.
            Long byGapKey = run.exclusions.matchGapKey(gap.gapKey());
            if (byGapKey != null) {
                excluded.add(new ExcludedGap(gap.id(), byGapKey));
                continue;
            }
            AptTradeItem item;
            try {
                item = TradePayloadReader.read(gap.payloadJson());
            } catch (IllegalArgumentException exception) {
                // 160 payload 계약과 다른 행은 바꾸지 않고 건너뛴다(사람이 확인할 대상).
                batch.unreadable++;
                log.warn("[batch-gap-reprocess] payload를 읽지 못해 건너뜁니다: gapId={}, 사유={}",
                        gap.id(), exception.getMessage());
                continue;
            }
            TransactionSyncItem processed = run.processor.process(item);
            if (processed instanceof TransactionSyncItem.Excluded skipped) {
                excluded.add(new ExcludedGap(gap.id(), skipped.exclusionRuleId()));
            } else if (processed instanceof TransactionSyncItem.Upsert upsert) {
                // 같은 묶음에서 같은 dedup_key가 다시 나오면 마지막 값만 UPSERT한다(160 Writer와 같다).
                upserts.put(upsert.dedupKey(), upsert);
                resolvedIds.add(gap.id());
            } else if (processed instanceof TransactionSyncItem.Gap failed) {
                retried.add(new RetriedGap(
                        gap.id(), failed.reason().name(), failed.detail(), failed.matcherVersion()
                ));
            }
        }

        upsertRepository.upsert(upserts.values());
        int closed = gapRepository.resolveById(resolvedIds, resolvedBy);
        if (closed != resolvedIds.size()) {
            // 잠근 행이라 일어나면 안 된다. UPSERT만 남지 않도록 묶음을 롤백한다.
            throw new IllegalStateException(
                    "결손 해결 행 수가 다릅니다: expected=" + resolvedIds.size() + ", actual=" + closed
            );
        }
        int marked = gapRepository.markRetried(retried);
        if (marked != retried.size()) {
            throw new IllegalStateException(
                    "결손 재시도 기록 행 수가 다릅니다: expected=" + retried.size() + ", actual=" + marked
            );
        }
        if (!excluded.isEmpty()) {
            int ignored = gapRepository.ignoreExcluded(excluded, resolvedBy);
            if (ignored != excluded.size()) {
                throw new IllegalStateException(
                        "제외 결손 기록 행 수가 다릅니다: expected=" + excluded.size() + ", actual=" + ignored
                );
            }
        }
        batch.resolved = resolvedIds.size();
        batch.stillFailed = retried.size();
        batch.excluded = excluded.size();
    }

    /** 원인 사슬에서 첫 SQLState. 없으면 {@code "-"}. */
    static String sqlState(Throwable exception) {
        Throwable cause = exception;
        for (int depth = 0; cause != null && depth < 16; depth++) {
            if (cause instanceof SQLException sqlException && sqlException.getSQLState() != null) {
                return sqlException.getSQLState();
            }
            cause = cause.getCause();
        }
        return "-";
    }

    private static final class Run {
        private long afterId;
        private int targeted;
        private int resolved;
        private int stillFailed;
        private int skipped;
        private int failedWithError;
        private int excluded;
        private TransactionSyncProcessor processor;
        private IngestExclusionSnapshot exclusions;
    }

    private static final class Batch {
        private int locked;
        private long lastId;
        private int resolved;
        private int stillFailed;
        private int unreadable;
        private int excluded;
    }
}

package com.ssafy.ssabangpalbang.batch.transaction;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.batch.gap.IngestGapRepository;
import com.ssafy.ssabangpalbang.batch.gap.IngestGapRepository.IngestDataType;
import com.ssafy.ssabangpalbang.batch.gap.IngestGapRepository.IngestTaskType;
import com.ssafy.ssabangpalbang.batch.gap.IngestGapRepository.PendingGap;
import com.ssafy.ssabangpalbang.batch.ledger.ApartmentPartitionLedgerListener;
import com.ssafy.ssabangpalbang.batch.ledger.IngestTaskLedgerRepository;
import com.ssafy.ssabangpalbang.batch.source.TransactionSourceRecord;
import com.ssafy.ssabangpalbang.batch.source.TransactionSourceRepository;
import com.ssafy.ssabangpalbang.batch.transaction.TransactionUpsertRepository.UpsertCounts;
import org.springframework.batch.core.StepExecution;
import org.springframework.batch.core.scope.context.StepContext;
import org.springframework.batch.core.scope.context.StepSynchronizationManager;
import org.springframework.batch.item.Chunk;
import org.springframework.batch.item.ItemWriter;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;

/**
 * Chunk 1개를 한 트랜잭션(Step의 Chunk 트랜잭션)에서 기록한다.
 *
 * <ol>
 *   <li>같은 Chunk 안의 같은 {@code dedup_key}는 마지막 1건만 남긴다. 한 INSERT 문에 같은 키가 두 번 있으면
 *       PostgreSQL이 {@code ON CONFLICT ... cannot affect row a second time} 오류를 낸다. Job에서는 Reader
 *       ({@link TradeDuplicateResolver})가 쌍둥이를 이미 같은 1건으로 바꿔 보내므로 어느 쪽이 남아도 값이 같다.</li>
 *   <li>{@code apartment_transaction} 다중 VALUES UPSERT({@link TransactionUpsertRepository}, 161 결손 재처리와 공용).</li>
 *   <li>저장(INSERT·UPDATE·변경없음)한 키의 PENDING 결손을 {@code RESOLVED}({@code resolved_by='BATCH'})로 닫는다.</li>
 *   <li>단지 매칭에 실패한 결손({@link TransactionSyncItem.Gap#matchingFailure()})과 dedup_key가 같은 저장 거래가 있으면
 *       그 행을 삭제한다(단지에서 떼어냄, 2026-10-21 사용자 결정 D2). 수동 규칙이 SQL로 지워졌거나 주소가 바뀌어 이전에
 *       저장된 거래가 이번에 매칭에 실패한 경우다. 같은 키가 저장 거래와 PENDING 결손에 동시에 남지 않는다(불변식 5).</li>
 *   <li>결손 거래를 PENDING으로 기록(또는 {@code last_seen_at} 갱신)한다.</li>
 *   <li>원장 카운터를 누적한다. 합쳐진 중복 건은 {@code matched}에만 세고 {@code inserted/updated}에는 세지 않는다.
 *       떼어낸 거래는 결손({@code gap})으로만 센다(삭제 카운터는 없다). 제외 규칙에 걸린 거래({@link TransactionSyncItem.Excluded},
 *       S15P31F104-207)는 저장·결손 없이 {@code excluded}로만 센다. {@code fetched = matched + gap + excluded}.</li>
 *   <li>항목마다 붙은 원문({@code source})을 {@code transaction_source_record}에 보관한다(내용 해시 UPSERT, 207).
 *       매칭 성공·결손·제외 모두 보관한다.</li>
 * </ol>
 */
public class TransactionSyncWriter implements ItemWriter<TransactionSyncItem> {

    static final int MAX_ROWS_PER_STATEMENT = TransactionUpsertRepository.MAX_ROWS_PER_STATEMENT;

    private final TransactionUpsertRepository upsertRepository;
    private final IngestGapRepository gapRepository;
    private final IngestTaskLedgerRepository ledgerRepository;
    private final TransactionSourceRepository sourceRepository;
    private final ObjectMapper objectMapper;

    public TransactionSyncWriter(
            TransactionUpsertRepository upsertRepository,
            IngestGapRepository gapRepository,
            IngestTaskLedgerRepository ledgerRepository,
            TransactionSourceRepository sourceRepository,
            ObjectMapper objectMapper
    ) {
        this.upsertRepository = Objects.requireNonNull(upsertRepository);
        this.gapRepository = Objects.requireNonNull(gapRepository);
        this.ledgerRepository = Objects.requireNonNull(ledgerRepository);
        this.sourceRepository = Objects.requireNonNull(sourceRepository);
        this.objectMapper = Objects.requireNonNull(objectMapper);
    }

    /** {@link JdbcTemplate}로 UPSERT·원문 저장소를 직접 만든다(빈 없이 쓰는 테스트용). */
    public TransactionSyncWriter(
            JdbcTemplate jdbcTemplate,
            IngestGapRepository gapRepository,
            IngestTaskLedgerRepository ledgerRepository,
            ObjectMapper objectMapper
    ) {
        this(
                new TransactionUpsertRepository(jdbcTemplate),
                gapRepository,
                ledgerRepository,
                new TransactionSourceRepository(jdbcTemplate),
                objectMapper
        );
    }

    @Override
    public void write(Chunk<? extends TransactionSyncItem> chunk) {
        write(currentTaskId(), chunk.getItems());
    }

    /** Chunk 트랜잭션 안에서 호출해야 한다. 원장 카운터에 더한 값을 돌려준다. */
    public WriteResult write(long taskId, List<? extends TransactionSyncItem> items) {
        Map<String, TransactionSyncItem.Upsert> upserts = new LinkedHashMap<>();
        List<TransactionSyncItem.Gap> gaps = new ArrayList<>();
        List<TransactionSourceRecord> sources = new ArrayList<>();
        int matched = 0;
        int excluded = 0;
        for (TransactionSyncItem item : items) {
            if (item.source() != null) {
                sources.add(item.source());
            }
            if (item instanceof TransactionSyncItem.Upsert upsert) {
                matched++;
                // 쌍둥이 거래 순번은 쓰지 않기로 했다(BATCH_INGEST 3.1 알려진 한계). 마지막 값이 남는다.
                // 어느 값이 "마지막"인지는 Reader가 Partition 단위로 정한다(BATCH_INGEST 10.5).
                upserts.put(upsert.dedupKey(), upsert);
            } else if (item instanceof TransactionSyncItem.Gap gap) {
                gaps.add(gap);
            } else if (item instanceof TransactionSyncItem.Excluded) {
                // 제외 규칙(207): 저장·결손·떼어내기 없이 건수만 센다. 범위 안 PENDING 결손은 규칙 생성 때 IGNORED가 됐다.
                excluded++;
            }
        }

        int inserted = 0;
        int updated = 0;
        if (!upserts.isEmpty()) {
            UpsertCounts counts = upsertRepository.upsert(upserts.values());
            inserted = counts.inserted();
            updated = counts.updated();
            gapRepository.resolveByBatch(IngestDataType.TRANSACTION, upserts.keySet());
        }
        if (!gaps.isEmpty()) {
            Set<String> detachKeys = new LinkedHashSet<>();
            for (TransactionSyncItem.Gap gap : gaps) {
                if (gap.matchingFailure() && !upserts.containsKey(gap.gapKey())) {
                    detachKeys.add(gap.gapKey());
                }
            }
            upsertRepository.deleteByDedupKeys(detachKeys);
            gapRepository.upsertPending(gaps.stream().map(gap -> toPendingGap(taskId, gap)).toList());
        }

        sourceRepository.upsert(taskId, sources);

        WriteResult result = new WriteResult(items.size(), matched, inserted, updated, gaps.size(), excluded);
        ledgerRepository.addTransactionCounts(
                taskId, result.fetched(), result.matched(), result.inserted(), result.updated(), result.gap(),
                result.excluded()
        );
        return result;
    }

    private PendingGap toPendingGap(long taskId, TransactionSyncItem.Gap gap) {
        return new PendingGap(
                IngestDataType.TRANSACTION,
                IngestTaskType.TRANSACTION_INGEST,
                taskId,
                gap.gapKey(),
                toJson(gap.payload()),
                gap.reason().name(),
                gap.detail(),
                gap.matcherVersion()
        );
    }

    private String toJson(Map<String, String> payload) {
        try {
            return objectMapper.writeValueAsString(new TreeMap<>(payload));
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("결손 payload를 JSON으로 바꾸지 못했습니다.", exception);
        }
    }

    private static long currentTaskId() {
        StepContext context = StepSynchronizationManager.getContext();
        if (context == null) {
            throw new IllegalStateException("Step 실행 컨텍스트 밖에서 호출했습니다.");
        }
        StepExecution stepExecution = context.getStepExecution();
        return stepExecution.getExecutionContext().getLong(ApartmentPartitionLedgerListener.TASK_ID_KEY);
    }

    /**
     * {@code fetched = matched + gap + excluded}, {@code matched >= inserted + updated}(차이 = 변경없음 + 합쳐진 중복).
     */
    public record WriteResult(int fetched, int matched, int inserted, int updated, int gap, int excluded) {

        /** 제외 없는 결과(excluded = 0). */
        public WriteResult(int fetched, int matched, int inserted, int updated, int gap) {
            this(fetched, matched, inserted, updated, gap, 0);
        }
    }
}

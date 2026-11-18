package com.ssafy.ssabangpalbang.batch.transaction;

import com.ssafy.ssabangpalbang.batch.ledger.ApartmentPartitionLedgerListener;
import com.ssafy.ssabangpalbang.batch.ledger.IngestTaskLedgerRepository;
import com.ssafy.ssabangpalbang.batch.ledger.TransactionPartitionLedgerListener;
import org.springframework.batch.core.partition.support.Partitioner;
import org.springframework.batch.item.ExecutionContext;

import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * {@code lawdCodes × [fromYm..toYm]}마다 Partition 1개(= {@code transaction_ingest_task} 1행)를 만든다.
 * 이름은 {@code {lawdCode}_{dealYm}}으로 결정적이다. 원장 행을 PENDING으로 미리 만든다(이미 있으면 그대로 둔다).
 */
public class TransactionPartitioner implements Partitioner {

    private final IngestTaskLedgerRepository ledgerRepository;
    private final List<String> lawdCodes;
    private final String runKey;
    private final YearMonth from;
    private final YearMonth to;

    public TransactionPartitioner(
            IngestTaskLedgerRepository ledgerRepository,
            List<String> lawdCodes,
            String runKey,
            String fromYm,
            String toYm
    ) {
        this.ledgerRepository = Objects.requireNonNull(ledgerRepository);
        this.lawdCodes = List.copyOf(Objects.requireNonNull(lawdCodes, "lawdCodes"));
        this.runKey = Objects.requireNonNull(runKey, "runKey");
        this.from = TransactionSyncJobParametersValidator.parseYearMonth(Objects.requireNonNull(fromYm, "fromYm"));
        this.to = TransactionSyncJobParametersValidator.parseYearMonth(Objects.requireNonNull(toYm, "toYm"));
    }

    @Override
    public Map<String, ExecutionContext> partition(int gridSize) {
        Map<String, ExecutionContext> partitions = new LinkedHashMap<>();
        for (String lawdCode : new LinkedHashSet<>(lawdCodes)) {
            if (lawdCode == null || !lawdCode.matches("\\d{5}")) {
                throw new IllegalArgumentException("batch.ingest.lawd-codes에 5자리 숫자가 아닌 값이 있습니다: " + lawdCode);
            }
            for (YearMonth month = from; !month.isAfter(to); month = month.plusMonths(1)) {
                String dealYm = TransactionSyncJobParametersValidator.format(month);
                ledgerRepository.createTransactionTaskIfAbsent(runKey, lawdCode, dealYm);
                ExecutionContext context = new ExecutionContext();
                context.putString(ApartmentPartitionLedgerListener.LAWD_CODE_KEY, lawdCode);
                context.putString(TransactionPartitionLedgerListener.DEAL_YM_KEY, dealYm);
                partitions.put(partitionName(lawdCode, dealYm), context);
            }
        }
        return partitions;
    }

    static String partitionName(String lawdCode, String dealYm) {
        return lawdCode + "_" + dealYm;
    }
}

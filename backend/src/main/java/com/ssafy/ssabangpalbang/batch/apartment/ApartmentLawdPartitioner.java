package com.ssafy.ssabangpalbang.batch.apartment;

import com.ssafy.ssabangpalbang.batch.ledger.ApartmentPartitionLedgerListener;
import com.ssafy.ssabangpalbang.batch.ledger.IngestTaskLedgerRepository;
import org.springframework.batch.core.partition.support.Partitioner;
import org.springframework.batch.item.ExecutionContext;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 설정된 lawd_code마다 Partition 1개를 만들고, 원장 행을 PENDING으로 미리 만든다(이미 있으면 그대로 둔다).
 */
public class ApartmentLawdPartitioner implements Partitioner {

    static final String PARTITION_PREFIX = "lawd-";

    private final IngestTaskLedgerRepository ledgerRepository;
    private final List<String> lawdCodes;
    private final String runKey;

    public ApartmentLawdPartitioner(
            IngestTaskLedgerRepository ledgerRepository,
            List<String> lawdCodes,
            String runKey
    ) {
        this.ledgerRepository = Objects.requireNonNull(ledgerRepository);
        this.lawdCodes = List.copyOf(Objects.requireNonNull(lawdCodes, "lawdCodes"));
        this.runKey = Objects.requireNonNull(runKey, "runKey");
    }

    @Override
    public Map<String, ExecutionContext> partition(int gridSize) {
        Map<String, ExecutionContext> partitions = new LinkedHashMap<>();
        for (String lawdCode : new LinkedHashSet<>(lawdCodes)) {
            if (lawdCode == null || !lawdCode.matches("\\d{5}")) {
                throw new IllegalArgumentException("batch.ingest.lawd-codes에 5자리 숫자가 아닌 값이 있습니다: " + lawdCode);
            }
            ledgerRepository.createApartmentTaskIfAbsent(runKey, lawdCode);
            ExecutionContext context = new ExecutionContext();
            context.putString(ApartmentPartitionLedgerListener.LAWD_CODE_KEY, lawdCode);
            partitions.put(PARTITION_PREFIX + lawdCode, context);
        }
        return partitions;
    }
}

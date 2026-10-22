package com.ssafy.ssabangpalbang.batch.transaction;

import com.ssafy.ssabangpalbang.batch.ledger.IngestTaskLedgerRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.batch.item.ExecutionContext;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class TransactionPartitionerTest {

    @Mock
    private IngestTaskLedgerRepository ledgerRepository;

    @Test
    void 지역과_계약월의_곱만큼_결정적인_이름으로_Partition과_PENDING_원장을_만든다() {
        TransactionPartitioner partitioner = new TransactionPartitioner(
                ledgerRepository, List.of("11680", "11650", "11680"), "20261020_001", "202511", "202602"
        );

        Map<String, ExecutionContext> partitions = partitioner.partition(1);

        assertThat(partitions.keySet()).containsExactly(
                "11680_202511", "11680_202512", "11680_202601", "11680_202602",
                "11650_202511", "11650_202512", "11650_202601", "11650_202602"
        );
        ExecutionContext context = partitions.get("11650_202601");
        assertThat(context.getString("lawdCode")).isEqualTo("11650");
        assertThat(context.getString("dealYm")).isEqualTo("202601");
        verify(ledgerRepository).createTransactionTaskIfAbsent("20261020_001", "11650", "202601");
        verify(ledgerRepository, times(8)).createTransactionTaskIfAbsent(anyString(), anyString(), anyString());
    }

    @Test
    void lawd_code가_5자리_숫자가_아니면_Partition을_만들기_전에_실패한다() {
        TransactionPartitioner partitioner = new TransactionPartitioner(
                ledgerRepository, List.of("1168"), "20261020_001", "202601", "202601"
        );

        assertThatThrownBy(() -> partitioner.partition(1)).isInstanceOf(IllegalArgumentException.class);
        verify(ledgerRepository, never()).createTransactionTaskIfAbsent(anyString(), anyString(), anyString());
    }
}

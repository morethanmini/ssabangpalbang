package com.ssafy.ssabangpalbang.batch.gap;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.ssafy.ssabangpalbang.batch.gap.IngestGapRepository.LockedGap;
import com.ssafy.ssabangpalbang.batch.gap.IngestGapRepository.RetriedGap;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchSnapshot;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchSnapshot.ApartmentRow;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchSnapshot.MatchRuleRow;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchSnapshotLoader;
import com.ssafy.ssabangpalbang.batch.transaction.TransactionSyncItem;
import com.ssafy.ssabangpalbang.batch.transaction.TransactionUpsertRepository;
import com.ssafy.ssabangpalbang.batch.transaction.TransactionUpsertRepository.UpsertCounts;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.springframework.batch.support.transaction.ResourcelessTransactionManager;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;

import java.sql.SQLException;
import java.util.Collection;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * S15P31F104-161 재처리 서비스의 입력 검증·집계·중단 규칙(DB 없이). 실제 잠금·원자성은
 * {@code TransactionGapReprocessorPostgresTest}가 확인한다. 값은 모두 가짜다.
 */
@ExtendWith(MockitoExtension.class)
class TransactionGapReprocessorTest {

    private static final String MATCHABLE = """
            {"aptDong":"101","aptNm":"백육십일아파트","aptSeq":"T161-X","dealAmount":"285,000","dealDay":"15",
             "dealMonth":"9","dealYear":"2026","excluUseAr":"84.9612","floor":"12","roadNm":"없는길",
             "roadNmBonbun":"00001","sggCd":"11680","umdCd":"10100","umdNm":"역삼동"}
            """;
    private static final String UNMATCHED = MATCHABLE.replace("T161-X", "T161-Y");

    @Mock
    private IngestGapRepository gapRepository;

    @Mock
    private TransactionUpsertRepository upsertRepository;

    @Mock
    private ApartmentMatchSnapshotLoader snapshotLoader;

    private TransactionGapReprocessor reprocessor;

    @BeforeEach
    void setUp() {
        reprocessor = new TransactionGapReprocessor(
                gapRepository, upsertRepository, snapshotLoader, new ResourcelessTransactionManager(), 2
        );
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"admin", "batch", "ADMIN:", "ADMIN:abc", "ADMIN:7 ", "BATCH|ADMIN:1", "SYSTEM"})
    void resolvedBy가_BATCH나_ADMIN_숫자가_아니면_아무것도_하지_않고_거부한다(String resolvedBy) {
        assertThatThrownBy(() -> reprocessor.reprocess(ReprocessScope.all(), resolvedBy))
                .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(gapRepository, upsertRepository, snapshotLoader);
    }

    @Test
    void 대상이_없으면_스냅샷을_만들지_않고_집계_0으로_끝난다() {
        when(gapRepository.lockPendingTransactionGaps(any(), anyLong(), anyInt())).thenReturn(List.of());

        ReprocessResult result = reprocessor.reprocess(ReprocessScope.all(), "BATCH");

        assertThat(result).isEqualTo(ReprocessResult.EMPTY);
        verifyNoInteractions(snapshotLoader, upsertRepository);
    }

    @Test
    void 묶음마다_직전_묶음의_마지막_id_뒤부터_조회하고_해결과_재시도를_나눠_기록한다() {
        givenSnapshotWithRuleForX();
        ReprocessScope scope = ReprocessScope.all();
        when(gapRepository.lockPendingTransactionGaps(scope, 0L, 2)).thenReturn(List.of(
                new LockedGap(10, "T161-X|2026-09-15|84.96|12|101", MATCHABLE),
                new LockedGap(11, "T161-Y|2026-09-15|84.96|12|101", UNMATCHED)
        ));
        when(gapRepository.lockPendingTransactionGaps(scope, 11L, 2)).thenReturn(List.of(
                new LockedGap(12, "T161-Y|x", UNMATCHED)
        ));
        when(upsertRepository.upsert(anyCollection())).thenReturn(new UpsertCounts(1, 0));
        when(gapRepository.resolveById(List.of(10L), "ADMIN:7")).thenReturn(1);
        when(gapRepository.resolveById(List.of(), "ADMIN:7")).thenReturn(0);
        when(gapRepository.markRetried(anyList())).thenAnswer(invocation -> ((List<?>) invocation.getArgument(0)).size());

        ReprocessResult result = reprocessor.reprocess(scope, "ADMIN:7");

        assertThat(result).isEqualTo(new ReprocessResult(3, 1, 2, 0, 0));
        verify(snapshotLoader).load();
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<RetriedGap>> retried = ArgumentCaptor.forClass(List.class);
        verify(gapRepository, org.mockito.Mockito.times(2)).markRetried(retried.capture());
        assertThat(retried.getAllValues().get(0)).singleElement().satisfies(gap -> {
            assertThat(gap.id()).isEqualTo(11L);
            assertThat(gap.reasonCode()).isEqualTo("APARTMENT_NOT_FOUND");
            assertThat(gap.matcherVersion()).isEqualTo("match-v1");
        });
    }

    @Test
    void payload를_읽지_못한_결손은_건너뛰고_상태를_바꾸지_않는다() {
        when(snapshotLoader.load()).thenReturn(ApartmentMatchSnapshot.of(List.of(), List.of()));
        when(gapRepository.lockPendingTransactionGaps(any(), eq(0L), anyInt())).thenReturn(List.of(
                new LockedGap(20, "RAW:x", "[]")
        ));

        ReprocessResult result = reprocessor.reprocess(ReprocessScope.all(), "BATCH");

        assertThat(result).isEqualTo(new ReprocessResult(1, 0, 0, 1, 0));
        verify(gapRepository).resolveById(List.of(), "BATCH");
        verify(gapRepository).markRetried(List.of());
    }

    @Test
    void id_범위에서_잠그지_못한_id는_건너뜀에_센다() {
        when(snapshotLoader.load()).thenReturn(ApartmentMatchSnapshot.of(List.of(), List.of()));
        ReprocessScope scope = ReprocessScope.byGapIds(List.of(1L, 2L, 3L, 3L));
        when(gapRepository.lockPendingTransactionGaps(scope, 0L, 2)).thenReturn(List.of(
                new LockedGap(1, "T161-Y|x", UNMATCHED)
        ));
        when(gapRepository.markRetried(anyList())).thenReturn(1);

        ReprocessResult result = reprocessor.reprocess(scope, "BATCH");

        assertThat(result).isEqualTo(new ReprocessResult(1, 0, 1, 2, 0));
    }

    @Test
    void 잠금_조회가_실패하면_failedWithError_1로_보고하고_멈춘다() {
        when(gapRepository.lockPendingTransactionGaps(any(), anyLong(), anyInt()))
                .thenThrow(new DataAccessResourceFailureException("연결 실패(테스트)"));

        ReprocessResult result = reprocessor.reprocess(ReprocessScope.all(), "BATCH");

        assertThat(result).isEqualTo(new ReprocessResult(0, 0, 0, 0, 1));
        assertThat(result.hasError()).isTrue();
    }

    @Test
    void 묶음_기록이_실패하면_그_묶음_크기를_failedWithError로_보고하고_다음_묶음을_조회하지_않는다() {
        givenSnapshotWithRuleForX();
        when(gapRepository.lockPendingTransactionGaps(any(), eq(0L), anyInt())).thenReturn(List.of(
                new LockedGap(10, "k1", MATCHABLE),
                new LockedGap(11, "k2", UNMATCHED)
        ));
        when(upsertRepository.upsert(anyCollection()))
                .thenThrow(new DataAccessResourceFailureException("UPSERT 실패(테스트)"));

        ReprocessResult result = reprocessor.reprocess(ReprocessScope.all(), "BATCH");

        assertThat(result).isEqualTo(new ReprocessResult(2, 0, 0, 0, 2));
        verify(gapRepository, never()).lockPendingTransactionGaps(any(), eq(11L), anyInt());
        verify(gapRepository, never()).resolveById(anyCollection(), any());
    }

    @Test
    void 묶음_오류_로그에는_예외_클래스와_SQLState만_남기고_메시지와_스택은_남기지_않는다() {
        givenSnapshotWithRuleForX();
        when(gapRepository.lockPendingTransactionGaps(any(), eq(0L), anyInt())).thenReturn(List.of(
                new LockedGap(10, "k1", MATCHABLE)
        ));
        // PSQLException Detail처럼 메시지에 행 값이 담긴 경우(값은 가짜)
        when(upsertRepository.upsert(anyCollection())).thenThrow(new DataIntegrityViolationException(
                "UPSERT 실패(테스트)",
                new SQLException("ERROR: violates check constraint Detail: Failing row contains (T161-SECRET)", "23514")
        ));
        Logger logger = (Logger) LoggerFactory.getLogger(TransactionGapReprocessor.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            ReprocessResult result = reprocessor.reprocess(ReprocessScope.all(), "BATCH");

            assertThat(result.failedWithError()).isEqualTo(1);
            assertThat(appender.list).filteredOn(event -> event.getLevel() == Level.ERROR).singleElement()
                    .satisfies(event -> {
                        assertThat(event.getThrowableProxy()).isNull();
                        assertThat(event.getFormattedMessage())
                                .contains(DataIntegrityViolationException.class.getName())
                                .contains("sqlState=23514")
                                .doesNotContain("Failing row")
                                .doesNotContain("T161-SECRET");
                    });
        } finally {
            logger.detachAppender(appender);
        }
    }

    @Test
    void SQLState를_찾지_못하면_대시로_남긴다() {
        assertThat(TransactionGapReprocessor.sqlState(new IllegalStateException("x"))).isEqualTo("-");
        assertThat(TransactionGapReprocessor.sqlState(new DataAccessResourceFailureException(
                "x", new RuntimeException(new SQLException("y", "08006"))
        ))).isEqualTo("08006");
    }

    @Test
    void 해결_행_수가_다르면_묶음을_실패로_본다() {
        givenSnapshotWithRuleForX();
        when(gapRepository.lockPendingTransactionGaps(any(), eq(0L), anyInt())).thenReturn(List.of(
                new LockedGap(10, "k1", MATCHABLE)
        ));
        when(upsertRepository.upsert(anyCollection())).thenReturn(new UpsertCounts(1, 0));
        when(gapRepository.resolveById(List.of(10L), "BATCH")).thenReturn(0);

        ReprocessResult result = reprocessor.reprocess(ReprocessScope.all(), "BATCH");

        assertThat(result.failedWithError()).isEqualTo(1);
        assertThat(result.resolved()).isZero();
    }

    @Test
    void 같은_묶음에서_같은_dedup_key가_두_번_나오면_한_번만_UPSERT하고_결손은_둘_다_닫는다() {
        givenSnapshotWithRuleForX();
        when(gapRepository.lockPendingTransactionGaps(any(), eq(0L), anyInt())).thenReturn(List.of(
                new LockedGap(10, "RAW:a", MATCHABLE),
                new LockedGap(11, "T161-X|2026-09-15|84.96|12|101", MATCHABLE.replace("285,000", "280,000"))
        ));
        when(upsertRepository.upsert(anyCollection())).thenReturn(new UpsertCounts(1, 0));
        when(gapRepository.resolveById(List.of(10L, 11L), "BATCH")).thenReturn(2);

        ReprocessResult result = reprocessor.reprocess(ReprocessScope.all(), "BATCH");

        assertThat(result).isEqualTo(new ReprocessResult(2, 2, 0, 0, 0));
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Collection<TransactionSyncItem.Upsert>> upserts = ArgumentCaptor.forClass(Collection.class);
        verify(upsertRepository).upsert(upserts.capture());
        assertThat(upserts.getValue()).singleElement()
                .satisfies(upsert -> assertThat(upsert.row().price()).isEqualTo(280_000L));
    }

    @Test
    void 범위_팩토리는_입력을_검증한다() {
        assertThat(ReprocessScope.byAptSeq("  11680-4220 ")).isEqualTo(ReprocessScope.byAptSeq("11680-4220"));
        assertThatThrownBy(() -> ReprocessScope.byAptSeq(" ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ReprocessScope.byAptSeq(null)).isInstanceOf(NullPointerException.class);
        assertThat(((ReprocessScope.ByGapIds) ReprocessScope.byGapIds(List.of(3L, 1L, 3L))).gapIds())
                .isEqualTo(Set.of(1L, 3L));
        assertThat(ReprocessScope.all()).isSameAs(ReprocessScope.all());
        assertThat(ReprocessScope.allExceptJobExecution(42L)).isEqualTo(ReprocessScope.allExceptJobExecution(42L))
                .isNotEqualTo(ReprocessScope.all())
                .hasToString("all(exceptJobExecution=42)");
        assertThatThrownBy(() -> ReprocessScope.allExceptJobExecution(0L))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ReprocessScope.allExceptJobExecution(-1L))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 제외_실행_범위는_묶음마다_그대로_잠금_조회에_넘기고_나머지_규칙은_전체_범위와_같다() {
        givenSnapshotWithRuleForX();
        ReprocessScope scope = ReprocessScope.allExceptJobExecution(42L);
        when(gapRepository.lockPendingTransactionGaps(scope, 0L, 2)).thenReturn(List.of(
                new LockedGap(10, "T161-X|2026-09-15|84.96|12|101", MATCHABLE),
                new LockedGap(11, "T161-Y|2026-09-15|84.96|12|101", UNMATCHED)
        ));
        when(gapRepository.lockPendingTransactionGaps(scope, 11L, 2)).thenReturn(List.of());
        when(upsertRepository.upsert(anyCollection())).thenReturn(new UpsertCounts(1, 0));
        when(gapRepository.resolveById(List.of(10L), "BATCH")).thenReturn(1);
        when(gapRepository.markRetried(anyList())).thenReturn(1);

        ReprocessResult result = reprocessor.reprocess(scope, "BATCH");

        assertThat(result).isEqualTo(new ReprocessResult(2, 1, 1, 0, 0));
        verify(gapRepository).lockPendingTransactionGaps(scope, 0L, 2);
        verify(gapRepository).lockPendingTransactionGaps(scope, 11L, 2);
        verify(gapRepository, never()).lockPendingTransactionGaps(eq(ReprocessScope.all()), anyLong(), anyInt());
    }

    private void givenSnapshotWithRuleForX() {
        when(snapshotLoader.load()).thenReturn(ApartmentMatchSnapshot.of(
                List.of(new ApartmentRow(1L, "다른단지", "서울특별시 강남구 다른로 1", "역삼동", "1168010100", "11680")),
                List.of(new MatchRuleRow("T161-X", "", 1L))
        ));
    }
}
